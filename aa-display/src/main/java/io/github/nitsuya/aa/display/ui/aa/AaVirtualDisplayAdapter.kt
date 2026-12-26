package io.github.nitsuya.aa.display.ui.aa

import android.annotation.SuppressLint
import android.app.ActivityOptions
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.*
import android.view.*
import android.window.TaskSnapshot
import androidx.core.graphics.drawable.toBitmap
import com.github.kyuubiran.ezxhelper.utils.*
import de.robv.android.xposed.XSharedPreferences
import io.github.nitsuya.aa.display.BuildConfig
import io.github.nitsuya.aa.display.model.RecentTask
import io.github.nitsuya.aa.display.model.RecentTaskInfo
import io.github.nitsuya.aa.display.service.ShellManagerService
import io.github.nitsuya.aa.display.util.AADisplayConfig
import io.github.nitsuya.aa.display.xposed.CoreManagerService
import io.github.nitsuya.aa.display.xposed.IShellManager
import io.github.nitsuya.aa.display.xposed.log
import io.github.nitsuya.aa.display.xposed.util.Instances
import io.github.nitsuya.aa.display.display.RenderSize
import io.github.nitsuya.aa.display.display.canMirrorToPhone
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class AaVirtualDisplayAdapter(
    private val context: Context,
    private val config: XSharedPreferences?
) {
    companion object {
        const val TAG = "AADisplay_AaVirtualDisplayAdapter"
        private const val DISPLAY_IME_POLICY_FALLBACK_DISPLAY = 1

        /** Package names to ignore in recent task list */
        private val IGNORE_RECENT_PACKAGE = setOf(
            BuildConfig.APPLICATION_ID,
            "com.android.launcher3"
        )
    }

    /** User-entered package or flattened component used to resolve the default app. */
    private var mLauncherSpec: String? = null

    /** Resolved launch activity. Resolution happens in system_server, outside app visibility limits. */
    private var mLauncherComponent: ComponentName? = null

    @Volatile var mDisplayId = Display.INVALID_DISPLAY
        private set
    @Volatile var mDensityDpi = 0
        private set
    private val mirrors = mutableMapOf<SurfaceControl, SurfaceControl>()
    lateinit var mVirtualDisplay: VirtualDisplay
        private set
    private lateinit var mDisplayWindowManager: WindowManager
    private lateinit var mForceView: View
    private val connected = CompletableDeferred<IShellManager>()
    private var bound = false
    private var shell: IShellManager? = null
    private var size: RenderSize? = null
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            connected.complete(IShellManager.Stub.asInterface(service))
        }
        override fun onServiceDisconnected(name: ComponentName) {
            if (!connected.isCompleted) onBindingDied(name)
        }
        override fun onBindingDied(name: ComponentName) {
            connected.completeExceptionally(IllegalStateException("Shell service unavailable"))
        }
        override fun onNullBinding(name: ComponentName) = onBindingDied(name)
    }

    suspend fun prepare() {
        refreshLauncherPackage("init")
        bound = CoreManagerService.systemContext.bindService(
            Intent(ShellManagerService::class.java.name).setPackage(BuildConfig.APPLICATION_ID),
            connection, Context.BIND_AUTO_CREATE
        )
        check(bound) { "Cannot bind ShellManagerService" }
        shell = connected.await()
        withContext(Dispatchers.IO) {
            if (shell?.createVirtualDisplayBefore() == false) log(TAG, "Pre-display command returned false")
        }
    }

    fun setSurface(surface: Surface?) {
        if (::mVirtualDisplay.isInitialized) mVirtualDisplay.surface = surface
    }

    @SuppressLint("WrongConstant")
    fun create(profile: RenderSize, surface: Surface) {
        val (width, height, densityDpi) = profile
        size = profile
        refreshLauncherPackage("connect")
        val indent = Binder.clearCallingIdentity()
        try {
            mVirtualDisplay = Instances.displayManager.createVirtualDisplay(
                "AADisplay-${System.currentTimeMillis()}",
                width,
                height,
                densityDpi,
                surface,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC
                    or DisplayManager.VIRTUAL_DISPLAY_FLAG_SECURE
                    // Keep this app display out of the presentation-display category.
                    or DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY
                    // Finish only content still assigned to this display. Never force-stop a package.
                    or (1 shl 8) // VIRTUAL_DISPLAY_FLAG_DESTROY_CONTENT_ON_REMOVAL
                    or (1 shl 10) //DisplayManager.VIRTUAL_DISPLAY_FLAG_TRUSTED
                    or (1 shl 11) //DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_DISPLAY_GROUP
                    or (1 shl 12) //DisplayManager.VIRTUAL_DISPLAY_FLAG_ALWAYS_UNLOCKED
                    or (1 shl 13) //DisplayManager.VIRTUAL_DISPLAY_FLAG_TOUCH_FEEDBACK_DISABLED
            )
        } finally {
            Binder.restoreCallingIdentity(indent)
        }
        mDisplayId = mVirtualDisplay.display.displayId
        mDensityDpi = densityDpi
        log(TAG, "virtual display created: id=$mDisplayId, ${width}x$height,$densityDpi, surface=${surface != null}, launcher=${mLauncherSpec.orEmpty()}")

        try {
            Instances.iWindowManager.apply {
                setDisplayImePolicy(mDisplayId, DISPLAY_IME_POLICY_FALLBACK_DISPLAY)
                setShouldShowWithInsecureKeyguard(mDisplayId, false)
                setShouldShowSystemDecors(mDisplayId, false)
                log(TAG, "virtual display IME policy: display=$mDisplayId requested=$DISPLAY_IME_POLICY_FALLBACK_DISPLAY effective=${getDisplayImePolicy(mDisplayId)}")
            }
        } catch (e : Throwable){
            log(TAG, "设置虚拟屏幕参数失败: ", e)
        }
        // ViewRoot can update a view's Context on a display change. Keep both the view
        // and its window manager scoped to this display, isolated from the phone UI.
        val orientationContext = context.createWindowContext(
            mVirtualDisplay.display, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null
        )
        mForceView = View(orientationContext)
        mDisplayWindowManager = requireNotNull(orientationContext.getSystemService(WindowManager::class.java)).apply {
            addView(
                mForceView,
                WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                            or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                    PixelFormat.TRANSPARENT
                ).also {
                    it.gravity = Gravity.START or Gravity.TOP
                    it.screenOrientation = if (width > height) {
                        ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                    } else {
                        ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                    }
                    it.alpha = 0f
                    it.width = 0
                    it.height = 0
                }
            )
        }
    }

    fun attach(profile: RenderSize, surface: Surface) {
        if (size != profile) {
            val (w, h, dpi) = profile
            val params = mForceView.layoutParams as WindowManager.LayoutParams
            params.screenOrientation = if (w > h) ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            mVirtualDisplay.resize(w, h, dpi)
            mDisplayWindowManager.updateViewLayout(mForceView, params)
            mDensityDpi = dpi
            size = profile
        }
        setSurface(surface)
        refreshLauncherPackage("reconnect")
    }

    fun release(): kotlinx.coroutines.Job? {
        mirrors.keys.toList().forEach(::removeMirror)
        if (::mDisplayWindowManager.isInitialized) tryOrNull { mDisplayWindowManager.removeView(mForceView) }
        val created = ::mVirtualDisplay.isInitialized
        val released = runCatching { if (created) mVirtualDisplay.release() }
            .onFailure { log(TAG, "Display release failed", it) }.isSuccess
        log(TAG, "display released id=$mDisplayId success=$released")
        mDisplayId = Display.INVALID_DISPLAY
        mDensityDpi = 0
        // Keep the binding through the post-display command. Do not block system_server's UI.
        val service = shell
        fun unbind() {
            if (bound) tryOrNull { CoreManagerService.systemContext.unbindService(connection) }
            bound = false
        }
        if (created && released && service != null) {
            return io.github.nitsuya.template.bases.runIO {
                try {
                    service.destroyVirtualDisplayAfter()
                } catch (e: Throwable) {
                    log(TAG, "Post-display command failed", e)
                } finally {
                    unbind()
                }
            }
        }
        unbind()
        return null
    }

    fun onTouch(event: MotionEvent) = injectInputEvent(event)

    fun onPressKey(action: Int) {
        // Keep Nitsuya's event shape. Some head-unit/phone combinations ignore BACK when it is
        // synthesized as a virtual hard key with FLAG_FROM_SYSTEM.
        val downTime = SystemClock.uptimeMillis()
        injectInputEvent(KeyEvent(downTime, downTime, KeyEvent.ACTION_DOWN, action, 0).apply {
            source = InputDevice.SOURCE_KEYBOARD
        })
        injectInputEvent(KeyEvent(downTime, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, action, 0).apply {
            source = InputDevice.SOURCE_KEYBOARD
        })
    }

    fun addMirror(view: SurfaceView): Boolean {
        // Verify the attached host, not just its requested display, before creating any layer.
        val host = view.display?.takeIf { it.isValid }?.displayId
        val contextId = view.context.display?.displayId
        if (!view.isAttachedToWindow || !canMirrorToPhone(mDisplayId, host, contextId)) {
            log(TAG, "Rejected mirror source=$mDisplayId host=$host context=$contextId")
            return false
        }
        val parent = view.surfaceControl
        if (!parent.isValid) return false
        log(TAG, "Phone mirror source=$mDisplayId host=$host context=$contextId")
        if (mirrors[parent]?.isValid == true) return true
        val sc = SurfaceControl::class.java.newInstance(args(), argTypes()) as SurfaceControl
        try {
            if (!Instances.iWindowManager.mirrorDisplay(mDisplayId, sc) || !sc.isValid) return false
            SurfaceControl.Transaction().use { tx ->
                tx.invokeMethod("show", args(sc), argTypes(SurfaceControl::class.java))
                tx.reparent(sc, parent).apply()
            }
            mirrors[parent] = sc
            return true
        } catch (e: Throwable) {
            log(TAG, "Cannot attach mirror", e)
            return false
        } finally {
            if (mirrors[parent] !== sc) sc.release()
        }
    }

    fun removeMirror(parent: SurfaceControl) {
        val sc = mirrors.remove(parent) ?: return
        try {
            SurfaceControl.Transaction().use { tx ->
                tx.invokeMethod("remove", args(sc), argTypes(SurfaceControl::class.java))
                tx.apply()
            }
        } catch (e: Throwable) {
            log(TAG, "Cannot detach mirror", e)
        } finally {
            sc.release()
        }
    }

    fun getRecentTask(): RecentTask {
        return try{
            RecentTask(
                recentTaskInfo(0),
                if(mDisplayId == Display.INVALID_DISPLAY) emptyList() else recentTaskInfo(mDisplayId)
            )
        } catch (e: Throwable){
            log(TAG, "RecentTask Exception", e)
            RecentTask(emptyList(), emptyList())
        }
    }

    /** Reopen the explicitly configured default app from the AA rail Home button. */
    fun startLauncher(){
        startDefaultPackage()
    }

    /**
     * Launch the app corresponding to default launch package name
     * Called when virtual display is created. If the app is already running, bring it to front; otherwise start a new instance
     */
    private fun startDefaultPackage(){
        val componentName = mLauncherComponent
        if(componentName == null) {
            log(TAG, "startDefaultPackage skipped: no configured package")
            return
        }
        val task = runCatching {
            Instances.iActivityTaskManager.getAllRootTaskInfosOnDisplay(mDisplayId).firstOrNull {
                it.baseActivity == componentName || it.topActivity == componentName
            }
        }.getOrNull()
        if (task == null || !moveTaskToFront(task.taskId)) startActivity(componentName, 0)
    }

    fun startActivity(packageName: String, userId: Int): Boolean{
        val componentName = resolveLaunchComponent(packageName) ?: return false
        return startActivity(componentName, userId)
    }

    private fun startActivity(componentName: ComponentName, userId: Int): Boolean{
        try {
            if(mDisplayId == Display.INVALID_DISPLAY) return false
            log(TAG, "startActivity: $componentName on display=$mDisplayId user=$userId")
            context.invokeMethod(
                "startActivityAsUser",
                args(
                    Intent().apply {
                        //addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        component = componentName
                        `package` = component?.packageName ?: return false
                        action = Intent.ACTION_VIEW
                        putExtra("displayId", mDisplayId)
                        //putExtra("isUcarMode", true)
                        setFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    },
                    ActivityOptions.makeBasic().apply {
                        launchDisplayId = mDisplayId
                        this.invokeMethod("setCallerDisplayId", args(mDisplayId), argTypes(Integer.TYPE))
                    }.toBundle(),
                    UserHandle::class.java.newInstance(
                        args(userId),
                        argTypes(Integer.TYPE)
                    )
                ), argTypes(Intent::class.java, Bundle::class.java, UserHandle::class.java)
            )
            return true
      } catch (e: Throwable) {
          log(TAG, "startActivity error:", e)
          return false
      }
    }

    private fun refreshLauncherPackage(reason: String) {
        config?.reload()
        val configured = AADisplayConfig.LauncherPackage.get(config)?.trim()?.takeIf { it.isNotEmpty() }
        val component = configured?.let(::resolveLaunchComponent)
        if (mLauncherSpec != configured || mLauncherComponent != component) {
            log(TAG, "launcher[$reason]: configured=${configured.orEmpty()}, resolved=${component?.flattenToShortString().orEmpty()}")
        }
        mLauncherSpec = configured
        mLauncherComponent = component
    }

    private fun resolveLaunchComponent(launchSpec: String): ComponentName? {
        val requested = launchSpec.trim()
        if (requested.isEmpty()) return null
        return if (requested.contains("/")) {
            val component = ComponentName.unflattenFromString(requested) ?: return null
            runCatching { Instances.packageManager.getActivityInfo(component, 0) }
                .map { component }
                .getOrElse {
                    log(TAG, "resolveLaunchComponent activity not found: $requested", it)
                    null
                }
        } else {
            Instances.packageManager.getLaunchIntentForPackage(requested)?.component
        }
    }


    fun startTaskId(taskId: Int?, packageName: String, userId: Int): Boolean {
        if(mDisplayId == Display.INVALID_DISPLAY) return false
        if(taskId == null){
            return startActivity(packageName, userId)
        }
        return try {
            moveTaskId(taskId, true)
        } catch (e: Throwable){
            log(TAG,"startTaskId error:", e)
            startActivity(packageName, userId)
        }
    }

    fun moveTaskId(taskId: Int, isVirtualDisplay: Boolean): Boolean {
        if(mDisplayId == Display.INVALID_DISPLAY) return false
        try {
            Instances.iActivityTaskManager.moveRootTaskToDisplay(taskId, if(isVirtualDisplay) mDisplayId else 0)
        } catch (e: Throwable){
            log(TAG,"moveTaskId error:", e)
            return false
        }
        return try {
            moveTaskToFront(taskId)
        } catch (e: Throwable){
            log(TAG,"moveTaskId error:", e)
            false
        }
    }

    @SuppressLint("MissingPermission")
    fun moveTaskToFront(taskId: Int): Boolean {
        if(mDisplayId == Display.INVALID_DISPLAY) return false
        return try {
            Instances.activityManager.moveTaskToFront(taskId, 0)
            true
        } catch (e: Throwable){
            log(TAG,"moveTaskToFront error:", e)
            false
        }
    }

    fun removeTask(taskId: Int): Boolean {
        if(mDisplayId == Display.INVALID_DISPLAY) return false
        return try {
            Instances.iActivityTaskManager.removeTask(taskId)
            true
        } catch (e: Throwable){
            log(TAG,"removeTask error:", e)
            false
        }
    }

    /** Move the second task on the virtual display to front. */
    fun moveSecondTaskToFront(){
        if(mDisplayId == Display.INVALID_DISPLAY)
            return
        val allRootTaskInfosOnDisplay = Instances.iActivityTaskManager.getAllRootTaskInfosOnDisplay(mDisplayId).filter { i -> i.topActivity != null }
        if(allRootTaskInfosOnDisplay.size < 2){
            return
        }
        moveTaskToFront(allRootTaskInfosOnDisplay[1].taskId)
    }

    private fun injectInputEvent(event: InputEvent): Boolean {
        if (mDisplayId == Display.INVALID_DISPLAY) return false
        return try {
            event.invokeMethod("setDisplayId", args(mDisplayId), argTypes(Integer.TYPE))
            val result = Instances.iInputManager.injectInputEvent(event, 0)
            if (!result) {
                log(TAG, "injectInputEvent failed: ${event.javaClass.simpleName}")
            }
            result
        } catch (e: Throwable) {
            log(TAG, "injectInputEvent exception:", e)
            false
        }
    }

    /**
     * Get recent task list for the specified display
     * Filter out ignored package names.
     */
    private fun recentTaskInfo(displayId: Int): List<RecentTaskInfo> {
        val allRootTaskInfosOnDisplay = Instances.iActivityTaskManager.getAllRootTaskInfosOnDisplay(displayId)
        log(TAG, "RecentTask $displayId, ${allRootTaskInfosOnDisplay.size}")
        return allRootTaskInfosOnDisplay
            .map { taskInfo ->
                val topActivity = taskInfo.topActivity ?: return@map null
                if(IGNORE_RECENT_PACKAGE.contains(topActivity.packageName)) {
                    return@map null
                }

                var taskDescription = taskInfo.taskDescription
                if(taskDescription == null){
                    taskDescription = Instances.iActivityTaskManager.getTaskDescription(taskInfo.taskId) ?: return@map null
                }

                var icon = runCatching { taskDescription.icon }.getOrNull()
                if (icon == null) {
                    icon = Instances.packageManager.getActivityIcon(topActivity).toBitmap()
                }
                var label = taskDescription.label
                if(label == null){
                    label = Instances.packageManager.getActivityInfo(topActivity, 0).loadLabel(Instances.packageManager).toString()
                }

                val packageName = topActivity.packageName

                var snapshot: Bitmap? = runCatching {
                    try {
                        if (Build.VERSION.SDK_INT >= 34) {//14+
                            Instances.iActivityTaskManager.getTaskSnapshot(taskInfo.taskId, true, true)
                        } else {
                            Instances.iActivityTaskManager.getTaskSnapshot(taskInfo.taskId, true)
                        }
                    } catch (e: Throwable){
                        Instances.iActivityTaskManager.getTaskSnapshot(taskInfo.taskId, true)
                    }?.let { taskSnapshot ->
                        taskSnapshot.hardwareBuffer?.let { buffer ->
                            Bitmap.wrapHardwareBuffer(buffer, taskSnapshot.colorSpace)
                        }
                    }
                }.let { result ->
                    if(result.isFailure){
                        log(TAG,"load snapshot exception", result.exceptionOrNull())
                        null
                    } else {
                        result.getOrNull()
                    }
                }

                log(TAG, "RecentTask: $packageName, ${taskInfo.taskId}, snapshot:${snapshot != null}")

                RecentTaskInfo(
                    icon,
                    taskInfo.taskId,
                    label,
                    snapshot
                )
            }
            .filterNotNull()
    }
}

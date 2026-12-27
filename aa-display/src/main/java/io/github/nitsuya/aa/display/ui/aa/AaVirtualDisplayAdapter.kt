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
import de.robv.android.xposed.XposedHelpers
import io.github.nitsuya.aa.display.display.hasKeyTarget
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
        refreshLauncherPackage()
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

        configureDisplayPolicies()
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

    private fun configureDisplayPolicies() {
        // OEMs can change these hidden APIs independently. A missing setter must not
        // prevent the remaining settings or the IME readback.
        val wm = Instances.iWindowManager
        runCatching { wm.setDisplayImePolicy(mDisplayId, DISPLAY_IME_POLICY_FALLBACK_DISPLAY) }
            .onFailure { log(TAG, "setDisplayImePolicy failed on display=$mDisplayId", it) }
        runCatching { wm.setShouldShowWithInsecureKeyguard(mDisplayId, false) }
            .onFailure { log(TAG, "setShouldShowWithInsecureKeyguard failed on display=$mDisplayId", it) }
        // Android 17 removed this setter. We never request SHOW_SYSTEM_DECORATIONS.
        if (Build.VERSION.SDK_INT < 37) {
            runCatching { wm.setShouldShowSystemDecors(mDisplayId, false) }
                .onFailure { log(TAG, "setShouldShowSystemDecors failed on display=$mDisplayId", it) }
        }
        runCatching { wm.getDisplayImePolicy(mDisplayId) }
            .onSuccess { log(TAG, "virtual display IME policy: display=$mDisplayId requested=$DISPLAY_IME_POLICY_FALLBACK_DISPLAY effective=$it") }
            .onFailure { log(TAG, "getDisplayImePolicy failed on display=$mDisplayId", it) }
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
        refreshLauncherPackage()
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

    private var focusCheckLogged = false

    // This runs in system_server. Query this display, not the top focused display
    // (often the phone). A resumed activity alone can have NO_WINDOW after a move.
    private fun hasFocusedWindow(): Boolean {
        if (mDisplayId <= 0) return false
        return try {
            val wm = Instances.iWindowManager
            val lock = XposedHelpers.getObjectField(wm, "mGlobalLock") ?: return false
            val root = XposedHelpers.getObjectField(wm, "mRoot") ?: return false
            synchronized(lock) {
                val display = XposedHelpers.callMethod(root, "getDisplayContent", mDisplayId)
                    ?: return false
                val focus = XposedHelpers.getObjectField(display, "mCurrentFocus") ?: return false
                hasKeyTarget(mDisplayId, XposedHelpers.callMethod(focus, "getDisplayId") as? Int,
                    XposedHelpers.callMethod(focus, "isVisible") == true)
            }
        } catch (e: Throwable) {
            if (!focusCheckLogged) log(TAG, "Cannot verify key focus on display=$mDisplayId", e)
            focusCheckLogged = true
            false
        }
    }

    fun onPressKey(action: Int) {
        if (!hasFocusedWindow()) return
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

    /** First connection and Home both open the configured app on this display only. */
    fun startLauncher() {
        val spec = mLauncherSpec ?: return
        val intent = resolveLaunchIntent(spec) ?: return
        val entry = intent.component ?: return
        val task = runCatching {
            Instances.iActivityTaskManager.getAllRootTaskInfosOnDisplay(mDisplayId).firstOrNull {
                // An entry activity can finish after forwarding to the real main activity.
                val top = it.topActivity ?: return@firstOrNull false
                top == entry || it.baseActivity == entry || it.baseIntent?.component == entry ||
                    ('/' !in spec && top.packageName == entry.packageName &&
                        it.baseActivity?.packageName == entry.packageName)
            }
        }.onFailure { log(TAG, "Cannot query tasks on display=$mDisplayId", it) }.getOrNull()
        if (task != null && moveTaskToFront(task.taskId)) {
            log(TAG, "Reused task=${task.taskId} on display=$mDisplayId for $entry")
            return
        }
        startActivity(intent, 0)
    }

    fun startActivity(packageName: String, userId: Int): Boolean {
        val intent = resolveLaunchIntent(packageName) ?: return false
        return startActivity(intent, userId)
    }

    private fun startActivity(intent: Intent, userId: Int): Boolean {
        if (mDisplayId == Display.INVALID_DISPLAY || intent.component == null) return false
        return try {
            log(TAG, "startActivity: ${intent.component} action=${intent.action} on display=$mDisplayId user=$userId")
            context.invokeMethod(
                "startActivityAsUser",
                args(
                    Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("displayId", mDisplayId),
                    ActivityOptions.makeBasic().apply {
                        launchDisplayId = mDisplayId
                        this.invokeMethod("setCallerDisplayId", args(mDisplayId), argTypes(Integer.TYPE))
                    }.toBundle(),
                    UserHandle::class.java.newInstance(args(userId), argTypes(Integer.TYPE))
                ), argTypes(Intent::class.java, Bundle::class.java, UserHandle::class.java)
            )
            true
        } catch (e: Throwable) {
            log(TAG, "startActivity error:", e)
            false
        }
    }

    private fun refreshLauncherPackage() {
        config?.reload()
        mLauncherSpec = AADisplayConfig.LauncherPackage.get(config)?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun resolveLaunchIntent(launchSpec: String): Intent? {
        val spec = launchSpec.trim()
        if (spec.isEmpty()) return null
        return try {
            val pm = Instances.packageManager
            val intent = if ('/' in spec) {
                ComponentName.unflattenFromString(spec)?.let { entry ->
                    pm.getActivityInfo(entry, 0)
                    Intent(Intent.ACTION_MAIN).setComponent(entry).setPackage(entry.packageName)
                }
            } else {
                // Keep the system-selected action, categories, component and flags intact.
                pm.getLaunchIntentForPackage(spec)
            }
            if (intent?.component == null) {
                log(TAG, "No launch activity for $spec")
                null
            } else intent
        } catch (e: Exception) {
            log(TAG, "Cannot resolve launch target $spec", e)
            null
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

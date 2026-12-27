package io.github.nitsuya.aa.display.xposed

import android.annotation.SuppressLint
import android.app.*
import android.content.*
import android.os.*
import io.github.nitsuya.aa.display.display.*
import android.view.*
import com.github.kyuubiran.ezxhelper.utils.*
import de.robv.android.xposed.XSharedPreferences
import io.github.nitsuya.aa.display.BuildConfig
import io.github.nitsuya.aa.display.model.RecentTask
import io.github.nitsuya.aa.display.ui.aa.AaVirtualDisplayAdapter
import io.github.nitsuya.aa.display.ui.window.DisplayWindow
import io.github.nitsuya.aa.display.util.AADisplayConfig
import io.github.nitsuya.aa.display.xposed.util.Instances
import io.github.nitsuya.template.bases.runIO
import io.github.nitsuya.template.bases.runMain
import io.github.qauxv.ui.CommonContextWrapper
import kotlinx.coroutines.*

class CoreManagerService private constructor(): ICoreManager.Stub() {
    companion object {
        const val TAG = "CoreManagerService"

        val instance: CoreManagerService by lazy {
            CoreManagerService().apply {
                log(TAG, "AADisplay service initialized")
            }
        }

        @SuppressLint("StaticFieldLeak")
        private lateinit var systemContextHost: Context
        var systemContext: Context
            get() = systemContextHost
            set(value) {
                log(TAG, "SystemContext.params is null: ${value.params}")
                systemContextHost = value.createContext(value.params ?: ContextParams.Builder().build())
            }

        val config: XSharedPreferences? by lazy {
            XSharedPreferences(BuildConfig.APPLICATION_ID, AADisplayConfig.ConfigName).let { config ->
                if(!config.file.canRead()) {
                    log(TAG, "config unreadable: ${config.file}; using defaults")
                    null
                } else {
                    config
                }
            }
        }

        @Volatile private var mAaVirtualDisplayAdapter: AaVirtualDisplayAdapter? = null

        fun systemReady() {
            TipUtil.init(systemContext, "[AADisplay] ")
            Instances.init(systemContext)
        }

        fun getDisplayId(): Int{
            return mAaVirtualDisplayAdapter?.mDisplayId ?: Display.INVALID_DISPLAY
        }

        fun getDensityDpi(): Int{
            return mAaVirtualDisplayAdapter?.mDensityDpi ?: 0
        }
    }

    override fun getVersionName(): String {
        return BuildConfig.VERSION_NAME
    }

    override fun getVersionCode(): Int {
        return BuildConfig.VERSION_CODE
    }

    override fun getUid(): Int {
        return Process.myUid()
    }

    override fun getBuildTime(): Long {
        return BuildConfig.BUILD_TIME
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main + CoroutineExceptionHandler { _, e ->
        log(TAG, "Display session error", e)
    })
    private val lease = OutputLease()
    private var window: DisplayWindow? = null
    private var preparing: Job? = null
    private var closing: Job? = null
    private var timeout: Job? = null
    private var pending: Request? = null
    private var client: IBinder? = null
    private var death: IBinder.DeathRecipient? = null

    private class Request(val owner: Long, val revision: Long, val size: RenderSize,
                          val surface: Surface, val listener: IVirtualDisplayCreatedListener)

    private fun unlink() {
        death?.let { runCatching { client?.unlinkToDeath(it, 0) } }
        death = null
        client = null
    }

    override fun onCreateDisplay(owner: Long, revision: Long, width: Int, height: Int, densityDpi: Int,
                                 surface: Surface?, listener: IVirtualDisplayCreatedListener) {
        val caller = Binder.getCallingUid()
        scope.launch {
            if (surface == null || !lease.offer(owner, revision)) {
                surface?.release()
                return@launch
            }
            outputUid = caller
            timeout?.cancel()
            timeout = null
            pending?.surface?.release()
            pending = Request(owner, revision, RenderSize(width, height, densityDpi), surface, listener)
            unlink()
            val binder = listener.asBinder()
            val recipient = IBinder.DeathRecipient {
                scope.launch { if (client === binder) end(owner) }
            }
            try {
                binder.linkToDeath(recipient, 0)
                client = binder
                death = recipient
                check(width > 0 && height > 0 && densityDpi > 0 && surface.isValid)
                config?.reload()
                val existing = mAaVirtualDisplayAdapter
                if (existing != null) {
                    attachLatest(existing, false)
                } else if (preparing == null) {
                    prepare()
                }
            } catch (e: Throwable) {
                fail(e)
            }
        }
    }

    private fun prepare() {
        preparing = scope.launch {
            var candidate: AaVirtualDisplayAdapter? = null
            try {
                closing?.join()
                if (pending == null) return@launch
                val next = AaVirtualDisplayAdapter(systemContext, config)
                candidate = next
                withTimeout(15_000L) { next.prepare() }
                if (pending == null) return@launch
                mAaVirtualDisplayAdapter = next
                candidate = null
                attachLatest(next, true)
            } catch (e: Throwable) {
                fail(e)
            } finally {
                candidate?.release()
                preparing = null
            }
        }
    }

    private fun attachLatest(adapter: AaVirtualDisplayAdapter, create: Boolean) {
        val request = pending ?: return
        val size = request.size
        check(request.surface.isValid && lease.accepts(request.revision))
        if (create) {
            adapter.create(size, request.surface)
            // Never let a resize of the virtual display retarget the phone overlay.
            val phone = requireNotNull(Instances.displayManager.getDisplay(Display.DEFAULT_DISPLAY))
            val phoneContext = systemContext.createWindowContext(
                phone, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null
            )
            window = DisplayWindow(CommonContextWrapper.createAppCompatContext(phoneContext), adapter, size)
            adapter.startLauncher()
        } else {
            adapter.attach(size, request.surface)
            window?.resume(size)
        }
        log(TAG, "displayProfile revision=${request.revision} id=${adapter.mDisplayId} source=$size create=$create")
        request.listener.onAvailableDisplay(adapter.mDisplayId, create)
        // setSurface holds the parcelled Surface until the next attach or detach.
        if (output !== request.surface) output?.release()
        output = request.surface
        pending = null
    }

    private var output: Surface? = null
    @Volatile private var outputUid = -1

    private fun fail(e: Throwable) {
        log(TAG, "Display connection failed", e)
        val request = pending
        if (request != null) lease.detach(request.owner, request.revision)
        closeSession()
        request?.let { runCatching { it.listener.onAvailableDisplay(Display.INVALID_DISPLAY, false) } }
    }

    private fun clearOutput() {
        outputUid = -1
        pending?.surface?.release()
        pending = null
        runCatching { mAaVirtualDisplayAdapter?.setSurface(null) }
        output?.release()
        output = null
    }

    private fun closeSession() {
        unlink()
        clearOutput()
        runCatching { window?.close() }.onFailure { log(TAG, "Window close failed", it) }
        window = null
        val old = mAaVirtualDisplayAdapter
        mAaVirtualDisplayAdapter = null
        if (old != null) closing = old.release()
    }

    override fun detachDisplay(owner: Long, revision: Long) {
        scope.launch {
            if (lease.detach(owner, revision)) clearOutput()
        }
    }

    override fun onDestroyDisplay(owner: Long) {
        scope.launch { end(owner) }
    }

    private fun end(owner: Long) {
        if (!lease.retire(owner)) return
        unlink()
        clearOutput()
        if (mAaVirtualDisplayAdapter == null) return
        val seconds = AADisplayConfig.DelayDestroyTime.get(config).coerceAtLeast(0)
        if (seconds == 0) {
            closeSession()
            return
        }
        val deadline = SystemClock.elapsedRealtime() + seconds * 1000L
        val job = scope.launch(start = CoroutineStart.LAZY) {
            while (isActive) {
                val now = SystemClock.elapsedRealtime()
                val remaining = remainingSeconds(deadline, now)
                if (remaining == 0) break
                window?.countdown(remaining)
                delay((deadline - now - (remaining - 1) * 1000L).coerceIn(1L, 1000L))
            }
            timeout = null
            closeSession()
        }
        timeout = job
        window?.disconnect {
            if (timeout === job) {
                timeout = null
                job.cancel()
                closeSession()
            }
        }
        job.start()
    }

    override fun startLauncher() {
        scope.launch {
            mAaVirtualDisplayAdapter?.run {
                startLauncher()
            }
        }
    }

    override fun startActivity(packageName: String, userId: Int) {
        scope.launch {
            mAaVirtualDisplayAdapter?.run {
                startActivity(packageName, userId)
            }
        }
    }

    override fun startTaskId(taskId: Int, packageName: String, userId: Int) {
        scope.launch {
            mAaVirtualDisplayAdapter?.startTaskId(taskId, packageName, userId)
        }
    }

    override fun moveTaskId(taskId: Int, isVirtualDisplay: Boolean) {
        scope.launch {
            mAaVirtualDisplayAdapter?.moveTaskId(taskId, isVirtualDisplay)
        }
    }

    override fun moveTaskToFront(taskId: Int) {
        scope.launch {
            mAaVirtualDisplayAdapter?.moveTaskToFront(taskId)
        }
    }

    override fun moveSecondTaskToFront() {
        scope.launch {
            mAaVirtualDisplayAdapter?.moveSecondTaskToFront()
        }
    }

    @SuppressLint("MissingPermission")
    override fun removeTask(taskId: Int){
        scope.launch {
            mAaVirtualDisplayAdapter?.removeTask(taskId)
        }
    }

    override fun pressKey(revision: Long, action: Int) {
        val caller = Binder.getCallingUid()
        if (!isNavigationKey(action) || caller != outputUid || !lease.accepts(revision)) return
        scope.launch {
            if (caller == outputUid && lease.accepts(revision) && output?.isValid == true) {
                mAaVirtualDisplayAdapter?.onPressKey(action)
            }
        }
    }

    override fun touch(revision: Long, event: MotionEvent) {
        // Queue alongside attach/detach and key events. Binder owns the incoming event.
        // A queued pointer must not outlive the output that supplied its coordinates.
        val caller = Binder.getCallingUid()
        if (caller != outputUid || !lease.accepts(revision)) return
        val copy = MotionEvent.obtain(event)
        scope.launch {
            try {
                if (caller == outputUid && lease.accepts(revision) && output?.isValid == true) {
                    mAaVirtualDisplayAdapter?.onTouch(copy)
                }
            } finally {
                copy.recycle()
            }
        }
    }

    override fun toggleDisplayPower() {
        scope.launch {
            window?.toggleDisplayPower()
        }
    }

    override fun displayPower(displayPower: Boolean) {
        scope.launch {
            window?.toggleDisplayPower(displayPower)
        }
    }

    override fun getRecentTask(): RecentTask {
        return runBlocking(Dispatchers.IO){
            mAaVirtualDisplayAdapter?.getRecentTask() ?: RecentTask(emptyList(), emptyList())
        }
    }

    override fun testCode(action: String) = Unit

    override fun toast(msg: String){
        runMain {
            TipUtil.showToast(msg)
        }
    }

    override fun printLog(tag: String, msg: String){
        runIO {
            log(tag, msg)
        }
    }
}

package io.github.nitsuya.aa.display.ui.aa.fragment

import android.annotation.SuppressLint
import io.github.nitsuya.aa.display.BuildConfig
import io.github.nitsuya.aa.display.display.CarFrame
import io.github.nitsuya.aa.display.display.RenderSize
import io.github.nitsuya.aa.display.display.remapTouch
import android.content.*
import android.graphics.SurfaceTexture
import android.os.SystemClock
import android.support.car.Car
import android.support.car.CarConnectionCallback
import android.util.Log
import android.view.*
import androidx.core.content.ContextCompat
import androidx.core.view.InputDeviceCompat
import com.github.kyuubiran.ezxhelper.utils.tryOrNull
import com.google.android.gms.car.CarFirstPartyManager
import com.topjohnwu.superuser.Shell
import io.github.duzhaokun123.template.bases.BaseFragment
import io.github.nitsuya.aa.display.CoreApi
import io.github.nitsuya.aa.display.databinding.FragmentAaMainBinding
import io.github.nitsuya.aa.display.ui.aa.AaDisplayActivityKt
import io.github.nitsuya.aa.display.util.AABroadcastConst
import io.github.nitsuya.aa.display.util.AADisplayConfig
import io.github.nitsuya.aa.display.util.SharedPreferencesAccess
import io.github.nitsuya.aa.display.util.getGmsCarFirstPartyManager
import io.github.nitsuya.aa.display.util.startCarAaDisplay
import io.github.nitsuya.aa.display.util.startCarTelecom
import io.github.nitsuya.aa.display.xposed.IVirtualDisplayCreatedListener
import io.github.nitsuya.template.bases.runMain


class AaMainFragment : BaseFragment<FragmentAaMainBinding>(FragmentAaMainBinding::class.java), TextureView.SurfaceTextureListener {
    companion object {
        private const val TAG = "AADisplay_AaMainFragment"
    }

    private var displayId: Int = Display.INVALID_DISPLAY
    private var repairDownTime = Long.MIN_VALUE
    private var lastTouch: MotionEvent? = null
    private var owner = 0L
    private var revision = 0L
    private var requested: RenderSize? = null
    private var active: RenderSize? = null
    private var retries = 0
    private var fallback = false
    private val submit = Runnable { requestDisplay() }
    private var isForeground = false
    private var isControlReceiverRegistered = false
    private var displaySurface: Surface? = null
    private var boundTexture: SurfaceTexture? = null
    private val layoutListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
        scheduleDisplay()
    }
    private lateinit var config: SharedPreferences

    private var car:Car? = null
    private var carManager: CarFirstPartyManager? = null
    private val carConnectionCallback = object: CarConnectionCallback(){
        override fun onConnected(car: Car) {
            if(carManager == null) {
                carManager = car.getGmsCarFirstPartyManager()
            }
        }
        override fun onDisconnected(car: Car) {
            carManager = null
        }
    }

    fun startActivity(){
        carManager.startCarAaDisplay()
    }

    private val broadcastReceiver = object : BroadcastReceiver() {
        val voiceAssistShell by lazy { AADisplayConfig.VoiceAssistShell.get(config) }
        fun startVoiceAssist() {
            voiceAssistShell?.let {
                CoreApi.displayPower(true)
                tryOrNull {
                    Shell.cmd(
                        it.let {
                            it.replace("\${DisplayId}", (if(displayId == Display.INVALID_DISPLAY) Display.DEFAULT_DISPLAY else displayId).toString())
                        }
                    ).submit()
                }
            }
        }
        override fun onReceive(context: Context?, intent: Intent) {
            when(intent.action){
                AABroadcastConst.ACTION_SCREEN_CONTROL -> {
                    when(val action = intent.getIntExtra(AABroadcastConst.EXTRA_ACTION, 0)){
                        KeyEvent.KEYCODE_FEATURED_APP_1 -> carManager.startCarTelecom()
                        KeyEvent.KEYCODE_SEARCH -> startVoiceAssist()
                        KeyEvent.KEYCODE_POWER -> CoreApi.toggleDisplayPower()
                        else -> {
                            if(!isForeground){
                                carManager.startCarAaDisplay()
                                return
                            }
                            when(action){
                                KeyEvent.KEYCODE_DEMO_APP_1 -> CoreApi.moveSecondTaskToFront()
                                KeyEvent.KEYCODE_BACK -> forwardKey(action)
                                KeyEvent.KEYCODE_HOME -> CoreApi.startLauncher()
                                KeyEvent.KEYCODE_APP_SWITCH -> runMain {
                                    AaDisplayActivityKt.showRecentTask(this@AaMainFragment.parentFragmentManager)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    fun forwardKey(action: Int) {
        if (!isForeground || active == null || revision == 0L) return
        runCatching { CoreApi.pressKey(revision, action) }
            .onFailure { Log.w(TAG, "Key forwarding failed", it) }
    }

    override fun initViews() {
        config = SharedPreferencesAccess.openForHooks(this.requireContext(), AADisplayConfig.ConfigName)
        Log.i(TAG, "initViews")
        owner = SystemClock.elapsedRealtimeNanos()
        retries = 0
        fallback = false
        baseBinding.tvDisplay.surfaceTextureListener = this
        baseBinding.root.addOnLayoutChangeListener(layoutListener)
        baseBinding.tvDisplay.addOnLayoutChangeListener(layoutListener)
        setupTouchForwarding()

        car?.disconnect()
        car = Car.createCar(this.requireContext(), carConnectionCallback).apply {
            connect()
        }
    }

    override fun onResume() {
        super.onResume()
        isForeground = true
        if (this::config.isInitialized) scheduleDisplay()
    }

    override fun onPause() {
        isForeground = false
        cancelTouch()
        super.onPause()
    }

    override fun onDestroyView() {
        val previous = owner
        owner = 0
        baseBinding.root.removeOnLayoutChangeListener(layoutListener)
        baseBinding.tvDisplay.removeOnLayoutChangeListener(layoutListener)
        baseBinding.tvDisplay.surfaceTextureListener = null
        clearSurface()
        if (previous != 0L) runCatching { CoreApi.onDestroyDisplay(previous) }
        if (isControlReceiverRegistered) tryOrNull {
            requireContext().unregisterReceiver(broadcastReceiver)
        }
        isControlReceiverRegistered = false
        displayId = Display.INVALID_DISPLAY
        car?.disconnect()
        car = null
        carManager = null
        super.onDestroyView()
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) = scheduleDisplay()
    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) = scheduleDisplay()
    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        if (boundTexture != null && boundTexture !== surface) return true
        cancelTouch()
        if (revision != 0L) runCatching { CoreApi.detachDisplay(owner, revision) }
        clearSurface()
        return true
    }

    private fun clearSurface() {
        cancelTouch()
        baseBinding.tvDisplay.removeCallbacks(submit)
        displaySurface?.release()
        displaySurface = null
        boundTexture = null
        revision = 0
        requested = null
        active = null
    }

    private fun scheduleDisplay() {
        if (owner == 0L) return
        baseBinding.tvDisplay.apply {
            removeCallbacks(submit)
            postOnAnimation(submit)
        }
    }

    @Suppress("DEPRECATION")
    private fun requestDisplay() {
        if (owner == 0L || !isAdded) return
        val view = baseBinding.tvDisplay
        val host = baseBinding.root
        if (host.width <= 0 || host.height <= 0) return
        val metrics = android.util.DisplayMetrics()
        requireContext().getSystemService(android.hardware.display.DisplayManager::class.java)
            ?.getDisplay(Display.DEFAULT_DISPLAY)?.getRealMetrics(metrics)
        val size = RenderSize.choose(host.width, host.height,
            AADisplayConfig.VirtualDisplayDpi.get(config), minOf(metrics.widthPixels, metrics.heightPixels),
            !fallback && AADisplayConfig.EnhancePreview.get(config))

        // Android recreates the hardware layer at the *view* size, sometimes without
        // recreating its SurfaceTexture. Keep both at source size across AA app switches.
        // ViewGroup inverse-transforms touch into local source pixels automatically.
        val frame = CarFrame(host.width, host.height, size)
        view.pivotX = 0f
        view.pivotY = 0f
        view.scaleX = frame.scaleX
        view.scaleY = frame.scaleY
        val params = view.layoutParams
        if (!frame.ready(params.width, params.height)) {
            params.width = size.width
            params.height = size.height
            view.layoutParams = params
        }
        if (!frame.ready(view.width, view.height)) {
            cancelTouch()
            active = null
            requested = null
            return // Layout and texture listeners will resubmit once the view has source dimensions.
        }
        val texture = view.surfaceTexture ?: return
        if (!view.isAvailable || texture.isReleased) return
        texture.setDefaultBufferSize(size.width, size.height)
        val reusable = boundTexture === texture && displaySurface?.isValid == true
        if (requested == size && reusable) return
        cancelTouch()
        if (!reusable) {
            displaySurface?.release()
            displaySurface = null
            boundTexture = texture
        }
        active = null
        requested = size
        val target = displaySurface?.takeIf { it.isValid } ?: Surface(texture).also { displaySurface = it }
        val seq = SystemClock.elapsedRealtimeNanos()
        revision = seq
        Log.i(TAG, "requestDisplay car=${host.width}x${host.height} source=$size revision=$seq")
        val callback = object : IVirtualDisplayCreatedListener.Stub() {
            override fun onAvailableDisplay(id: Int, create: Boolean) {
                view.post {
                    if (owner == 0L || revision != seq || requested != size || view.surfaceTexture !== texture ||
                        !view.isAvailable || !frame.ready(view.width, view.height)) return@post
                    if (id == Display.INVALID_DISPLAY) {
                        requested = null
                        fallback = true
                        if (retries++ < 2) view.postDelayed(submit, 750L)
                        return@post
                    }
                    retries = 0
                    displayId = id
                    active = size
                    registerControlReceivers()
                    Log.i(TAG, "attached display=$id create=$create source=$size")
                }
            }
        }
        runCatching {
            if (CoreApi.versionCode != BuildConfig.VERSION_CODE) {
                Log.w(TAG, "Core version mismatch, restart the device after updating")
                callback.onAvailableDisplay(Display.INVALID_DISPLAY, false)
            } else CoreApi.onCreateDisplay(owner, seq, size.width, size.height, size.dpi, target, callback)
        }.onFailure {
            Log.e(TAG, "Failed to attach AA display", it)
            callback.onAvailableDisplay(Display.INVALID_DISPLAY, false)
        }
    }

    // AA may pause the activity without sending UP or CANCEL. Finish the old gesture
    // before changing revision so a long press cannot continue behind another app.
    private fun cancelTouch() {
        repairDownTime = Long.MIN_VALUE
        val last = lastTouch ?: return
        lastTouch = null
        last.action = MotionEvent.ACTION_CANCEL
        runCatching { CoreApi.touch(revision, last) }
            .onFailure { Log.w(TAG, "Touch cancellation failed", it) }
        last.recycle()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupTouchForwarding() {
        baseBinding.tvDisplay.setOnTouchListener { view, event ->
            val source = active ?: return@setOnTouchListener false
            if (!isForeground || view.width != source.width || view.height != source.height)
                return@setOnTouchListener false
            val now = SystemClock.uptimeMillis()
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                cancelTouch()
                repairDownTime = now
            }
            if (repairDownTime == Long.MIN_VALUE) return@setOnTouchListener false
            val copy = remapTouch(event, view.width, view.height, source, repairDownTime, now)
            try {
                copy.source = InputDeviceCompat.SOURCE_TOUCHSCREEN
                CoreApi.touch(revision, copy)
            } catch (e: Exception) {
                copy.recycle()
                cancelTouch()
                Log.w(TAG, "Touch forwarding failed", e)
                return@setOnTouchListener false
            }
            lastTouch?.recycle()
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                lastTouch = null
                copy.recycle()
                repairDownTime = Long.MIN_VALUE
            } else {
                lastTouch = copy
            }
            true
        }
    }

    private fun registerControlReceivers() {
        if (isControlReceiverRegistered) return
        ContextCompat.registerReceiver(this@AaMainFragment.requireContext(), broadcastReceiver, IntentFilter().apply {
            addAction(AABroadcastConst.ACTION_SCREEN_CONTROL)
        }, ContextCompat.RECEIVER_EXPORTED)
        isControlReceiverRegistered = true
    }
}

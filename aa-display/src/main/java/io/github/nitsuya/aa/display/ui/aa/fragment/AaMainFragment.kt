package io.github.nitsuya.aa.display.ui.aa.fragment

import android.annotation.SuppressLint
import io.github.nitsuya.aa.display.BuildConfig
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
import androidx.core.view.doOnLayout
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
                    ).exec()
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
                                KeyEvent.KEYCODE_BACK -> CoreApi.pressKey(action)
                                KeyEvent.KEYCODE_HOME -> CoreApi.startLauncher()
                                KeyEvent.KEYCODE_APP_SWITCH -> runMain {
                                    AaDisplayActivityKt.showRecentTask(this@AaMainFragment.parentFragmentManager)
                                }
                            }
                        }
                    }
                }
                AABroadcastConst.ACTION_STEERING_WHEEL_CONTROL -> {
                    val action = intent.getIntExtra(AABroadcastConst.EXTRA_ACTION, 0)
                    when (intent.getIntExtra(AABroadcastConst.EXTRA_TYPE, 0)) {
                        0 -> {
                            when(action){
                                KeyEvent.KEYCODE_SEARCH                /* 84*/ -> startVoiceAssist()
                                KeyEvent.KEYCODE_MEDIA_NEXT            /* 87*/,
                                KeyEvent.KEYCODE_MEDIA_PREVIOUS        /* 88*/,
                                KeyEvent.KEYCODE_HEADSETHOOK           /* 79*/,
                                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE      /* 85*/,
                                KeyEvent.KEYCODE_MEDIA_STOP            /* 86*/,
                                KeyEvent.KEYCODE_MEDIA_REWIND          /* 89*/,
                                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD    /* 90*/,
                                KeyEvent.KEYCODE_MUTE                  /* 91*/,
                                KeyEvent.KEYCODE_MEDIA_PLAY            /*126*/,
                                KeyEvent.KEYCODE_MEDIA_PAUSE           /*127*/,
                                KeyEvent.KEYCODE_MEDIA_RECORD          /*130*/-> CoreApi.pressKey(action)
                                else -> CoreApi.toast("方控[$action]未设置")
                            }
                        }
                        1 -> {
                            when(action){
                                KeyEvent.KEYCODE_SEARCH              /* 84*/ -> startVoiceAssist()
                                KeyEvent.KEYCODE_MEDIA_REWIND         /* 89*/ -> CoreApi.startLauncher()
                                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD   /* 90*/ -> CoreApi.moveSecondTaskToFront()
                                else -> CoreApi.toast("方控长按[$action]未设置")
                            }
                        }
                        2 -> {
                            CoreApi.toast("方控双击[$action]未设置")
                        }
                    }
                }
            }
        }
    }

    override fun initViews() {
        config = SharedPreferencesAccess.openForHooks(this.requireContext(), AADisplayConfig.ConfigName)
        Log.i(TAG, "initViews")
        owner = SystemClock.elapsedRealtimeNanos()
        retries = 0
        fallback = false
        baseBinding.tvDisplay.surfaceTextureListener = this
        baseBinding.tvDisplay.doOnLayout { scheduleDisplay() }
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
        super.onPause()
        isForeground = false
    }

    override fun onDestroyView() {
        val previous = owner
        owner = 0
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
        if (revision != 0L) runCatching { CoreApi.detachDisplay(owner, revision) }
        clearSurface()
        return true
    }

    private fun clearSurface() {
        baseBinding.tvDisplay.removeCallbacks(submit)
        displaySurface?.release()
        displaySurface = null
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
        val view = baseBinding.tvDisplay
        val texture = view.surfaceTexture ?: return
        if (owner == 0L || !view.isAvailable || view.width <= 0 || view.height <= 0) return
        val metrics = android.util.DisplayMetrics()
        requireContext().getSystemService(android.hardware.display.DisplayManager::class.java)
            ?.getDisplay(Display.DEFAULT_DISPLAY)?.getRealMetrics(metrics)
        val size = RenderSize.choose(view.width, view.height,
            AADisplayConfig.VirtualDisplayDpi.get(config), minOf(metrics.widthPixels, metrics.heightPixels),
            !fallback && AADisplayConfig.EnhancePreview.get(config))

        // TextureView resets the default buffer to the view size on a layout change.
        // The producer renders in source pixels. TextureView presents that buffer at car size.
        texture.setDefaultBufferSize(size.width, size.height)
        if (requested == size && displaySurface?.isValid == true) return
        active = null
        requested = size
        val target = displaySurface?.takeIf { it.isValid } ?: Surface(texture).also { displaySurface = it }
        val seq = SystemClock.elapsedRealtimeNanos()
        revision = seq
        Log.i(TAG, "requestDisplay car=${view.width}x${view.height} source=$size revision=$seq")
        val callback = object : IVirtualDisplayCreatedListener.Stub() {
            override fun onAvailableDisplay(id: Int, create: Boolean) {
                view.post {
                    if (owner == 0L || revision != seq || !view.isAvailable) return@post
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

    @SuppressLint("ClickableViewAccessibility")
    private fun setupTouchForwarding() {
        baseBinding.tvDisplay.setOnTouchListener { view, event ->
            val source = active ?: return@setOnTouchListener false
            if (view.width == 0 || view.height == 0) return@setOnTouchListener false
            val now = SystemClock.uptimeMillis()
            if (event.actionMasked == MotionEvent.ACTION_DOWN) repairDownTime = now
            if (repairDownTime == Long.MIN_VALUE) return@setOnTouchListener false
            val copy = remapTouch(event, view.width, view.height, source, repairDownTime, now)
            try {
                copy.source = InputDeviceCompat.SOURCE_TOUCHSCREEN
                CoreApi.touch(revision, copy)
            } finally {
                copy.recycle()
            }
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                repairDownTime = Long.MIN_VALUE
            }
            true
        }
    }

    private fun registerControlReceivers() {
        if (isControlReceiverRegistered) return
        ContextCompat.registerReceiver(this@AaMainFragment.requireContext(), broadcastReceiver, IntentFilter().apply {
            addAction(AABroadcastConst.ACTION_SCREEN_CONTROL)
            addAction(AABroadcastConst.ACTION_STEERING_WHEEL_CONTROL)
        }, ContextCompat.RECEIVER_EXPORTED)
        isControlReceiverRegistered = true
    }
}

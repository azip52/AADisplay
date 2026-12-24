package io.github.nitsuya.aa.display.ui.window

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.graphics.Insets
import android.graphics.PixelFormat
import android.graphics.PointF
import android.os.CountDownTimer
import android.os.PowerManager
import android.provider.Settings
import android.view.*
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import androidx.core.view.allViews
import androidx.core.view.updateLayoutParams
import androidx.recyclerview.widget.LinearLayoutManager
import com.github.kyuubiran.ezxhelper.utils.tryOrNull
import io.github.nitsuya.aa.display.BuildConfig
import io.github.nitsuya.aa.display.R
import io.github.nitsuya.aa.display.databinding.WindowControllerBinding
import io.github.nitsuya.aa.display.databinding.WindowMirrorBinding
import io.github.nitsuya.aa.display.ui.aa.AaVirtualDisplayAdapter
import io.github.nitsuya.aa.display.util.AADisplayConfig
import io.github.nitsuya.aa.display.xposed.CoreManagerService
import io.github.nitsuya.aa.display.xposed.TipUtil
import io.github.nitsuya.aa.display.xposed.hook.AndroidHook
import io.github.nitsuya.aa.display.xposed.log
import io.github.nitsuya.aa.display.xposed.util.Instances
import io.github.nitsuya.aa.display.xposed.util.RomUtil
import io.github.nitsuya.template.bases.runIO
import io.github.nitsuya.template.bases.runMain
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sqrt


class DisplayWindow(
      private val mContext: Context
    , private val displayAdapter: AaVirtualDisplayAdapter
    , private var mDisplayWidth: Int
    , private var mDisplayHeight: Int
    , private var mDensityDpi: Int
): View.OnTouchListener {
    companion object {
        private const val TAG = "AADisplay_DisplayWindow"
        private const val DEFAULT_MIRROR_ZOOM = 90
        private const val MIN_MIRROR_ZOOM = 45
        private const val MAX_MIRROR_ZOOM = 150
        private const val MIRROR_ZOOM_STEP = 15
        private const val NO_ACTIVE_POINTER = -1
    }

    private var mControllerBinding: WindowControllerBinding? = null
    private lateinit var mControllerLayoutParams: WindowManager.LayoutParams

    private var mMirrorBinding: WindowMirrorBinding? = null
    private lateinit var mMirrorLayoutParams: WindowManager.LayoutParams

    private var mControllerStatus = false
    private var mMirrorStatus = false
    private var mControllerCollapsed = true
    private var mControllerDockRight = true
    private val mControllerPeekPx by lazy { (mContext.resources.displayMetrics.density * 14f).toInt() }

    private var mMirrorZoom = DEFAULT_MIRROR_ZOOM
    private var mMirrorPositionWasDragged = false
    private val mMirrorPosition = PointF()
    private var mMirrorToolbarWidth = 0
    private var mMinimumMirrorControlsWidth = 0
    private var mDisplayPower = true

    private var mDestroyJob: Job? = null
    private var mChangeAlphaCountDownTimer = object : CountDownTimer(5000,5000){
        override fun onFinish() {
            mControllerBinding?.apply {
                ViewCompat.animate(root).setDuration(500).alpha(0.5F).start()
            }
        }
        override fun onTick(millisUntilFinished: Long) {}
    }

    private var mScreenOffReplaceLockScreen = AADisplayConfig.ScreenOffReplaceLockScreen.get(CoreManagerService.config)
    private val mDelayDestroyTime = AADisplayConfig.DelayDestroyTime.get(CoreManagerService.config).let { value ->
        if (value < 0) 0 else value
    }

    private val isSupportInteractive = RomUtil.isMiui()
    private var interactiveMonitor = object: BroadcastReceiver(){
        val monitor by lazy {
            Instances.powerManagerHidden.newWakeLock(
                        PowerManager.SCREEN_BRIGHT_WAKE_LOCK
                , "${BuildConfig.APPLICATION_ID}:Monitor", displayAdapter.mVirtualDisplay.display.displayId).apply {
                    setReferenceCounted(false)
            }
        }
        fun addAction(intentFilter: IntentFilter): IntentFilter {
            return intentFilter.apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
            }
        }
        override fun onReceive(context: Context, intent: Intent) {
            intent.action?.let { action ->
                onReceive(context, action)
            }
        }
        fun onReceive(context: Context, action: String){
            if(!isSupportInteractive) return
            try {
                when(action){
                    Intent.ACTION_SCREEN_ON -> Settings.Secure.putInt(context.contentResolver, "synergy_mode", 0)
                    Intent.ACTION_SCREEN_OFF -> Settings.Secure.putInt(context.contentResolver, "synergy_mode", 1)
                    //miui
                    //Settings.Global.putInt(contentResolver, "ucar_casting_state", 1);
                    //Settings.Secure.putInt(contentResolver, "screen_project_in_screening", 1);
                    //Settings.Secure.putInt(context.contentResolver, "synergy_mode", 1);
                }
            } catch (e : Throwable){}
        }
        fun init(){
            if(mScreenOffReplaceLockScreen){
                AndroidHook.Power.hook()
            } else if(isSupportInteractive){
                mContext.registerReceiver(this, addAction(IntentFilter()))
                onReceive(mContext, if(Instances.powerManager.isInteractive) Intent.ACTION_SCREEN_ON else Intent.ACTION_SCREEN_OFF)
            } else {
                if (!monitor.isHeld) {
                    monitor.acquire()
                }
            }
            AndroidHook.FuckAppUseApplicationContext.hook()
        }
        fun release(){
            if(mScreenOffReplaceLockScreen){
                AndroidHook.Power.unHook()
            } else if(isSupportInteractive){
                mContext.unregisterReceiver(this)
                onReceive(mContext, Intent.ACTION_SCREEN_ON)
            } else {
                monitor.release()
            }
            AndroidHook.FuckAppUseApplicationContext.unHook()
        }
    }



    init {
        runCatching {
            with(ContextThemeWrapper(mContext, R.style.Theme_AADisplay_Window)){
                mControllerBinding = WindowControllerBinding.inflate(LayoutInflater.from(this))
                mMirrorBinding = WindowMirrorBinding.inflate(LayoutInflater.from(this)).apply {
                    mMirrorToolbarWidth = listOf(ibMirrorZoomIn, ibMirrorZoomOut, ibMirrorMove)
                        .sumOf { it.layoutParams.width }
                    mMinimumMirrorControlsWidth = listOf(ibBack, ibHome, ibRecentTask).sumOf { button ->
                        val params = button.layoutParams as ViewGroup.MarginLayoutParams
                        params.width + params.marginStart + params.marginEnd
                    }
                }
            }
        }.onFailure {
            log(TAG, "init: new window failed may you forget reboot", it)
            TipUtil.showToast("new window failed\nmay you forget reboot")
        }.onSuccess {
            doInit()
        }
        interactiveMonitor.init()
    }

    fun doInit() {
        initLayoutParams()
        mControllerBinding?.apply {
            root.allViews.forEach {
                it.setOnTouchListener(this@DisplayWindow)
            }
            ibHandle.setOnClickListener {
                expandController()
            }
            ibHideController.setOnClickListener {
                collapseController()
            }
            if(mScreenOffReplaceLockScreen){
                ibExtinguish.visibility = View.VISIBLE
                ibExtinguish.setOnClickListener {
                    toggleDisplayPower(false)
                }
            }
            ibMirrorDisplay.setOnClickListener {
                hideController()
                showMirror()
            }
            ibMirrorDisplay.setOnLongClickListener {
                collapseController()
                true
            }
            ibExpand.setOnClickListener {
                expandController()
            }
        }
        mMirrorBinding?.apply {
            vMirrorBackdrop.setOnClickListener {
                hideMirror()
                showController()
            }
            ibMirrorZoomIn.setOnClickListener { changeMirrorZoom(MIRROR_ZOOM_STEP) }
            ibMirrorZoomOut.setOnClickListener { changeMirrorZoom(-MIRROR_ZOOM_STEP) }
            bindMirrorDrag(ibMirrorMove)
            ibBack.setOnClickListener {
                displayAdapter.onPressKey(KeyEvent.KEYCODE_BACK)
            }
            ibHome.setOnClickListener {
                displayAdapter.startLauncher()
            }
            ibRecentTask.setOnClickListener { v ->
                val tapCount = v.getTag(R.id.tap_count) as? Int ?: 0
                v.setTag(R.id.tap_count,   tapCount + 1)
                if(tapCount > 0) return@setOnClickListener
                runIO {
                    delay(300)
                    runMain {
                        when(v.getTag(R.id.tap_count) as? Int ?: 0){
                            1 -> toggleRecentTask()
                            2 -> displayAdapter.moveSecondTaskToFront()
                        }
                        v.setTag(R.id.tap_count,  0)
                    }
                }
            }
            tvVirtualDisplayInfo.text = "$mDisplayWidth*$mDisplayHeight,$mDensityDpi"
            rvRecentTaskLeft.apply {
                layoutManager = LinearLayoutManager(context)
                adapter = DisplayRecyclerViewAdapter(this) {
                    hideRecentTask()
                }
            }
            rvRecentTaskRight.apply {
                layoutManager = LinearLayoutManager(context)
                adapter = DisplayRecyclerViewAdapter(this){
                    hideRecentTask()
                }.apply {
                    otherAdapter = (rvRecentTaskLeft.adapter as DisplayRecyclerViewAdapter).also {
                        it.otherAdapter = this@apply
                    }
                }
            }
            arrayOf(rvRecentTaskLeft, rvRecentTaskRight).forEach {
                it.setOnTouchListener { v, event ->
                    when(event.action) {
                        MotionEvent.ACTION_DOWN -> {
                            v.setTag(R.id.drag_last_x, event.x)
                            v.setTag(R.id.drag_last_y, event.y)
                        }
                        MotionEvent.ACTION_UP -> {
                            if (v.id != 0
                                && abs((v.getTag(R.id.drag_last_x) as? Float ?: 0f) - event.x) <= 5
                                && abs((v.getTag(R.id.drag_last_y) as? Float ?: 0f) - event.y) <= 5) {
                                hideRecentTask()
                            }
                        }
                    }
                    return@setOnTouchListener false
                }
            }
        }
        updateMirrorDisplay()
        mMirrorBinding?.apply {
            root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                layoutMirrorPreview()
            }
            root.setOnApplyWindowInsetsListener { _, insets ->
                layoutMirrorPreview(insets)
                insets
            }
            svMirror.setOnTouchListener { view, event ->
                if (view.width == 0 || view.height == 0) return@setOnTouchListener false
                val scaleX = mDisplayWidth.toFloat() / view.width
                val scaleY = mDisplayHeight.toFloat() / view.height
                val pointerCoords: Array<MotionEvent.PointerCoords?> = arrayOfNulls(event.pointerCount)
                val pointerProperties: Array<MotionEvent.PointerProperties?> = arrayOfNulls(event.pointerCount)
                val oldCoords = MotionEvent.PointerCoords()
                for (i in 0 until event.pointerCount) {
                    val pointerProperty = MotionEvent.PointerProperties()
                    event.getPointerCoords(i, oldCoords)
                    event.getPointerProperties(i, pointerProperty)
                    pointerCoords[i] = MotionEvent.PointerCoords()
                    pointerCoords[i]!!.apply {
                        x = oldCoords.x * scaleX
                        y = oldCoords.y * scaleY
                    }
                    pointerProperties[i] = pointerProperty
                }
                val newEvent = MotionEvent.obtain(event.downTime, event.eventTime, event.action, event.pointerCount, pointerProperties, pointerCoords, event.metaState, event.buttonState, event.xPrecision, event.yPrecision, event.deviceId, event.edgeFlags, event.source, event.flags)
                displayAdapter.onTouch(newEvent)
                newEvent.recycle()
                true
            }
            svMirror.holder.addCallback(object: SurfaceHolder.Callback {
                override fun surfaceCreated(holder: SurfaceHolder) {
                    displayAdapter.addMirror(svMirror.surfaceControl)
                }
                override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}
                override fun surfaceDestroyed(holder: SurfaceHolder) {
                    displayAdapter.removeMirror(svMirror.surfaceControl)
                }
            })
        }
        showController()
    }

    private fun initLayoutParams() {
        mControllerLayoutParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
             WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                or WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM
                or (if(mScreenOffReplaceLockScreen) WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON else 0),
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.START or Gravity.TOP
            x = 0
            y = 0
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }

        mMirrorLayoutParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                or WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM
                or (if(mScreenOffReplaceLockScreen) WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON else 0)
                or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
                or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
            ,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.START or Gravity.TOP
            setFitInsetsTypes(0)
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
            screenOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
    }

    private fun updateMirrorDisplay() {
        mControllerBinding?.ibMirrorDisplay?.visibility = View.VISIBLE
        mMirrorBinding?.svMirror?.holder?.setFixedSize(mDisplayWidth, mDisplayHeight)
        layoutMirrorPreview()
    }

    private fun layoutMirrorPreview(insets: WindowInsets? = mMirrorBinding?.root?.rootWindowInsets) {
        val binding = mMirrorBinding ?: return
        if (binding.root.width <= 0 || binding.root.height <= 0 || mDisplayWidth <= 0 || mDisplayHeight <= 0) return

        val safeInsets = insets?.getInsetsIgnoringVisibility(
            WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
        ) ?: Insets.NONE
        val safeLeft = safeInsets.left
        val safeTop = safeInsets.top
        val safeRight = (binding.root.width - safeInsets.right).coerceAtLeast(safeLeft + 1)
        val safeBottom = (binding.root.height - safeInsets.bottom).coerceAtLeast(safeTop + 1)
        val safeWidth = safeRight - safeLeft
        val safeHeight = safeBottom - safeTop
        val toolbarHeight = binding.llMirrorToolbar.layoutParams.height
        val controlsHeight = maxOf(binding.rlMirrorControls.height, binding.ibHome.layoutParams.height)
        val fitScale = minOf(
            safeWidth.toFloat() / mDisplayWidth,
            (safeHeight - toolbarHeight - controlsHeight).coerceAtLeast(1).toFloat() / mDisplayHeight
        )
        val scale = fitScale * mMirrorZoom / 100f
        val previewWidth = (mDisplayWidth * scale).toInt().coerceAtLeast(1)
        val previewHeight = (mDisplayHeight * scale).toInt().coerceAtLeast(1)
        val cardWidth = maxOf(previewWidth, mMirrorToolbarWidth, mMinimumMirrorControlsWidth)
        if (!mMirrorPositionWasDragged) {
            val defaultHeight = mDisplayHeight * fitScale * DEFAULT_MIRROR_ZOOM / 100f +
                toolbarHeight + controlsHeight
            mMirrorPosition.set(safeLeft + safeWidth / 2f, safeTop + safeHeight * 0.4f - defaultHeight / 2f)
        }

        // Clamp the toolbar, allowing the mirrored content to extend past a screen edge.
        val halfToolbarWidth = minOf(mMirrorToolbarWidth, safeWidth) / 2f
        mMirrorPosition.x = mMirrorPosition.x.coerceIn(safeLeft + halfToolbarWidth, safeRight - halfToolbarWidth)
        mMirrorPosition.y = mMirrorPosition.y.coerceIn(
            safeTop.toFloat(), (safeBottom - toolbarHeight).coerceAtLeast(safeTop).toFloat()
        )
        binding.cvApp.translationX = mMirrorPosition.x - cardWidth / 2f
        binding.cvApp.translationY = mMirrorPosition.y
        val cardHeight = toolbarHeight + previewHeight + controlsHeight
        val cardParams = binding.cvApp.layoutParams
        if (cardParams.width != cardWidth || cardParams.height != cardHeight) {
            binding.cvApp.updateLayoutParams {
                width = cardWidth
                height = cardHeight
            }
        }
        val previewParams = binding.svMirror.layoutParams
        if (previewParams.width != previewWidth || previewParams.height != previewHeight) {
            binding.svMirror.updateLayoutParams {
                width = previewWidth
                height = previewHeight
            }
        }
        if (binding.llRecentTask.visibility == View.VISIBLE) {
            val cardTop = mMirrorPosition.y.toInt()
            val cardBottom = cardTop + cardHeight
            val above = cardTop - safeTop
            val below = (safeBottom - cardBottom).coerceAtLeast(0)
            val minimumPanelHeight = controlsHeight * 2
            val panelTop: Int
            val panelBottom: Int
            when {
                above >= minimumPanelHeight -> {
                    panelTop = safeTop
                    panelBottom = cardTop
                }
                below >= minimumPanelHeight -> {
                    panelTop = cardBottom
                    panelBottom = safeBottom
                }
                else -> {
                    panelTop = minOf(cardTop + toolbarHeight, safeBottom - 1)
                    panelBottom = minOf(cardTop + toolbarHeight + previewHeight, safeBottom)
                }
            }
            val panelHeight = (panelBottom - panelTop).coerceAtLeast(1)
            val panelParams = binding.llRecentTask.layoutParams as FrameLayout.LayoutParams
            if (panelParams.topMargin != panelTop || panelParams.height != panelHeight) {
                binding.llRecentTask.updateLayoutParams<FrameLayout.LayoutParams> {
                    topMargin = panelTop
                    height = panelHeight
                }
            }
        }
    }

    private fun changeMirrorZoom(delta: Int) {
        mMirrorZoom = (mMirrorZoom + delta).coerceIn(MIN_MIRROR_ZOOM, MAX_MIRROR_ZOOM)
        updateMirrorZoomButtons()
        layoutMirrorPreview()
    }

    private fun updateMirrorZoomButtons() {
        mMirrorBinding?.apply {
            ibMirrorZoomIn.isEnabled = mMirrorZoom < MAX_MIRROR_ZOOM
            ibMirrorZoomOut.isEnabled = mMirrorZoom > MIN_MIRROR_ZOOM
            ibMirrorZoomIn.alpha = if (ibMirrorZoomIn.isEnabled) 1f else 0.4f
            ibMirrorZoomOut.alpha = if (ibMirrorZoomOut.isEnabled) 1f else 0.4f
        }
    }

    private fun bindMirrorDrag(handle: View) {
        val touchSlop = ViewConfiguration.get(handle.context).scaledTouchSlop
        val pointerStart = PointF()
        val positionStart = PointF()
        var activePointer = NO_ACTIVE_POINTER
        var dragging = false
        handle.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    pointerStart.set(event.rawX, event.rawY)
                    positionStart.set(mMirrorPosition)
                    activePointer = event.getPointerId(0)
                    dragging = false
                    view.isPressed = true
                }
                MotionEvent.ACTION_MOVE -> {
                    val index = event.findPointerIndex(activePointer)
                    if (index >= 0) {
                        val dx = event.getRawX(index) - pointerStart.x
                        val dy = event.getRawY(index) - pointerStart.y
                        if (dragging || abs(dx) > touchSlop || abs(dy) > touchSlop) {
                            dragging = true
                            mMirrorPositionWasDragged = true
                            mMirrorPosition.set(positionStart.x + dx, positionStart.y + dy)
                            layoutMirrorPreview()
                        }
                    }
                }
                MotionEvent.ACTION_POINTER_UP -> {
                    if (event.getPointerId(event.actionIndex) == activePointer) {
                        activePointer = NO_ACTIVE_POINTER
                        view.isPressed = false
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    activePointer = NO_ACTIVE_POINTER
                    view.isPressed = false
                }
            }
            true
        }
    }

    suspend fun onResume(width: Int, height: Int){
        mDisplayWidth = width
        mDisplayHeight = height
        mMirrorBinding?.tvVirtualDisplayInfo?.text = "$mDisplayWidth*$mDisplayHeight,$mDensityDpi"
        interactiveMonitor.init()
        mDestroyJob?.cancelAndJoin()
        updateMirrorDisplay()
        mControllerBinding?.apply {
            tvDestroyTime.visibility = View.GONE
            ibMirrorDisplay.visibility = View.VISIBLE
        }
        showController()
    }

    suspend fun onDestroyPromptly() {
        interactiveMonitor.release()
        toggleDisplayPower(true)
        mDestroyJob?.cancelAndJoin()
        close()
    }
    suspend fun onDestroy(onDestroySucceed: () -> Unit) {
        interactiveMonitor.release()
        toggleDisplayPower(true)
        mDestroyJob?.cancelAndJoin()

        if(mDelayDestroyTime == 0){
            close()
            onDestroySucceed()
            return
        }
        mControllerBinding?.apply {
            ibMirrorDisplay.visibility = View.GONE
            tvDestroyTime.setOnClickListener {
                mDestroyJob?.cancel()
                close()
                onDestroySucceed()
            }
            mDestroyJob = flow {
                for (i in mDelayDestroyTime downTo 0) {
                    emit(i)
                    delay(1000)
                }
            }.onStart {
                tvDestroyTime.visibility = View.VISIBLE
            }.onEach {
                if(mControllerStatus){
                    tvDestroyTime.text = "${it}S"
                }
            }.onCompletion {
                if(it == null){
                    close()
                    onDestroySucceed()
                }
            }.launchIn(CoroutineScope(Dispatchers.Main))
        }
    }

    fun toggleDisplayPower(displayPower: Boolean = !mDisplayPower){
        try {
            if(mScreenOffReplaceLockScreen){
                mDisplayPower = displayPower
                if(mDisplayPower){
                    SurfaceControlHidden.setDisplayPowerMode(SurfaceControlHidden.getInternalDisplayToken(), SurfaceControlHidden.POWER_MODE_NORMAL)
                } else {
                    SurfaceControlHidden.setDisplayPowerMode(SurfaceControlHidden.getInternalDisplayToken(), SurfaceControlHidden.POWER_MODE_OFF)
                }
            } else {
                Instances.powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "${BuildConfig.APPLICATION_ID}:wakeup").apply {
                    acquire()
                    release()
                }
            }
        } catch (e : Throwable){
            log(TAG, "", e)
        }
    }

    private fun showController(){
        if(mMirrorStatus){
            hideMirror()
        }
        if(mControllerStatus) return
        mControllerBinding?.apply {
            tryOrNull { Instances.windowManager.addView(root, mControllerLayoutParams) }
            applyControllerCollapsedState()
            root.post {
                applyControllerDockPosition()
            }
            mChangeAlphaCountDownTimer.start()
            mControllerStatus = true
        }
    }
    private fun hideController(){
        if(!mControllerStatus) return
        mControllerBinding?.apply {
            tryOrNull { Instances.windowManager.removeView(root) }
            mControllerStatus = false
        }
    }

    private fun showMirror(){
        if(mMirrorStatus) return
        hideRecentTask()
        mMirrorZoom = DEFAULT_MIRROR_ZOOM
        mMirrorPositionWasDragged = false
        updateMirrorZoomButtons()
        layoutMirrorPreview()
        mMirrorBinding?.apply {
            tryOrNull { Instances.windowManager.addView(root, mMirrorLayoutParams) }
            root.requestApplyInsets()
            mMirrorStatus = true
        }
    }
    private fun hideMirror(){
        if(!mMirrorStatus) return
        mMirrorBinding?.apply {
            tryOrNull { Instances.windowManager.removeView(root) }
            mMirrorStatus = false
        }
    }

    private fun toggleRecentTask(){
        mMirrorBinding?.apply {
            if(llRecentTask.visibility == View.VISIBLE){
                hideRecentTask()
                return
            }
            llRecentTask.visibility = View.VISIBLE
            layoutMirrorPreview()
            runIO {
                displayAdapter.getRecentTask().also {recentTask ->
                    runMain {
                        (rvRecentTaskLeft.adapter as DisplayRecyclerViewAdapter)?.setItems(recentTask.virtualDisplay)
                        (rvRecentTaskRight.adapter as DisplayRecyclerViewAdapter)?.setItems(recentTask.mainDisplay)
                    }
                }
            }
        }
    }
    private fun hideRecentTask(){
        mMirrorBinding?.apply {
            llRecentTask.visibility = View.GONE
            (rvRecentTaskLeft.adapter as DisplayRecyclerViewAdapter)?.clearItem()
            (rvRecentTaskRight.adapter as DisplayRecyclerViewAdapter)?.clearItem()
        }
    }

    private fun expandController(){
        setControllerCollapsed(false)
    }
    private fun collapseController(){
        setControllerCollapsed(true)
    }

    private fun setControllerCollapsed(collapsed: Boolean) {
        mControllerCollapsed = collapsed
        applyControllerCollapsedState()
        mControllerBinding?.root?.post {
            applyControllerDockPosition()
        }
    }

    private fun applyControllerCollapsedState() {
        mControllerBinding?.apply {
            cvPanel.visibility = if (mControllerCollapsed) View.GONE else View.VISIBLE
            cvHandle.visibility = if (mControllerCollapsed) View.VISIBLE else View.GONE
            llPanel.visibility = if (mControllerCollapsed) View.GONE else View.VISIBLE
            ibExpand.visibility = View.GONE
        }
    }

    private fun applyControllerDockPosition() {
        val binding = mControllerBinding ?: return
        val displayMetrics = mContext.resources.displayMetrics
        val visibleWidth = getControllerVisibleWidth(binding)
        val visibleHeight = getControllerVisibleHeight(binding)
        if (visibleWidth <= 0 || visibleHeight <= 0) return

        mControllerLayoutParams.x = if (mControllerCollapsed) {
            if (mControllerDockRight) {
                displayMetrics.widthPixels - mControllerPeekPx
            } else {
                -(visibleWidth - mControllerPeekPx)
            }
        } else {
            if (mControllerDockRight) {
                displayMetrics.widthPixels - visibleWidth
            } else {
                0
            }
        }
        mControllerLayoutParams.y = mControllerLayoutParams.y.coerceIn(
            0,
            (displayMetrics.heightPixels - visibleHeight).coerceAtLeast(0)
        )
        tryOrNull { Instances.windowManager.updateViewLayout(binding.root, mControllerLayoutParams) }
    }

    private fun getControllerVisibleWidth(binding: WindowControllerBinding): Int {
        return if (mControllerCollapsed) {
            binding.cvHandle.width.takeIf { it > 0 } ?: binding.cvHandle.measuredWidth
        } else {
            binding.cvPanel.width.takeIf { it > 0 } ?: binding.cvPanel.measuredWidth
        }
    }

    private fun getControllerVisibleHeight(binding: WindowControllerBinding): Int {
        return if (mControllerCollapsed) {
            binding.cvHandle.height.takeIf { it > 0 } ?: binding.cvHandle.measuredHeight
        } else {
            binding.cvPanel.height.takeIf { it > 0 } ?: binding.cvPanel.measuredHeight
        }
    }

    private fun close() {
        mChangeAlphaCountDownTimer.cancel()
        hideMirror()
        hideController()
    }

    override fun onTouch(v: View, event: MotionEvent): Boolean {
        return mControllerBinding?.run {
            var isDrag = false
            when(event.action) {
                MotionEvent.ACTION_DOWN -> {
                    v.apply {
                        setTag(R.id.is_drag, false)
                        setTag(R.id.drag_last_x, event.rawX)
                        setTag(R.id.drag_last_y, event.rawY)
                        setTag(R.id.drag_distance, 0f)
                    }
                    mChangeAlphaCountDownTimer.cancel()
                    ViewCompat.animate(root).setDuration(200).alpha(0.9f).start()
                }
                MotionEvent.ACTION_MOVE -> {
                    isDrag = v.getTag(R.id.is_drag) as Boolean
                    val dragMoveX = event.rawX
                    val dragMoveY = event.rawY
                    val dragLastX = (v.getTag(R.id.drag_last_x) as? Float ?: 0f)
                    val dragLastY = (v.getTag(R.id.drag_last_y) as? Float ?: 0f)
                    if(!isDrag){
                        val dragSumDistance = abs(sqrt((dragMoveX - dragLastX).pow(2) + (dragMoveY - dragLastY).pow(2))) + (v.getTag(R.id.drag_distance) as? Float ?: 0f)
                        if(dragSumDistance > 5f){
                            isDrag = true
                            v.apply {
                                setTag(R.id.is_drag, true)
                                onTouchEvent(MotionEvent.obtain(event).apply {
                                    action = MotionEvent.ACTION_CANCEL
                                })
                            }
                        } else {
                            v.setTag(R.id.drag_distance, dragSumDistance)
                        }
                    }
                    Instances.windowManager.updateViewLayout(root, mControllerLayoutParams.apply {
                        x = (dragMoveX - dragLastX + x).toInt()
                        y = (dragMoveY - dragLastY + y).toInt()
                    })
                    v.apply {
                        setTag(R.id.drag_last_x, dragMoveX)
                        setTag(R.id.drag_last_y, dragMoveY)
                    }
                }
                MotionEvent.ACTION_UP -> {
                    isDrag = v.getTag(R.id.is_drag) as Boolean
                    val displayMetrics = mContext.resources.displayMetrics
                    mControllerDockRight = event.rawX > (displayMetrics.widthPixels / 2f)
                    applyControllerDockPosition()
                    mChangeAlphaCountDownTimer.start()
                }
            }
            return if(isDrag) true else v.onTouchEvent(event)
        } ?: false
    }



}

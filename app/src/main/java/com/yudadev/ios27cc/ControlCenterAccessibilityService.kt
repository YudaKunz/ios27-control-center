package com.yudadev.ios27cc

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.animation.PathInterpolator
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.Toast
import androidx.appcompat.view.ContextThemeWrapper
import androidx.core.content.ContextCompat
import kotlin.math.abs

class ControlCenterAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: ControlCenterAccessibilityService? = null
            private set

        private val IOS_EASE_OUT = PathInterpolator(0.18f, 0.90f, 0.22f, 1.0f)
        private val IOS_EASE_IN = PathInterpolator(0.32f, 0.0f, 0.67f, 0.0f)
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null

    private var triggerHandle: View? = null
    private var overlayContainer: FrameLayout? = null
    private var overlayParams: WindowManager.LayoutParams? = null
    private var scrimView: View? = null
    private var contentWrapper: FrameLayout? = null
    private var overlayWebView: WebView? = null
    private var bottomDismissHandle: View? = null

    private var activeAnimator: ValueAnimator? = null
    private var velocityTracker: VelocityTracker? = null

    private var screenW = 1080
    private var screenH = 2340
    private var isOpen = false
    private var isDragging = false
    private var isAnimating = false
    private var currentProgress = 0f

    private val pauseWebViewRunnable = Runnable {
        if (!isOpen && !isDragging && !isAnimating) {
            overlayWebView?.onPause()
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        updateScreenDimensions()
        prepareOverlayHost()
        reloadTriggerFromPrefs()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        updateScreenDimensions()
        contentWrapper?.layoutParams = FrameLayout.LayoutParams(screenW, screenH)
        overlayWebView?.let { wv ->
            WebViewFactory.applyInsetsAndMode(
                view = wv,
                isOverlay = true,
                topInsetDp = getSystemBarHeightDp("status_bar_height", 28),
                bottomInsetDp = getSystemBarHeightDp("navigation_bar_height", 16)
            )
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Kosong agar konsumsi RAM & CPU tetap minimal di Redmi Note 8
    }

    override fun onInterrupt() {
        hideOverlayImmediate()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        teardownAll()
        instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        teardownAll()
        instance = null
        super.onDestroy()
    }

    fun reloadTriggerFromPrefs() {
        removeTriggerHandle()
        if (ControlCenterPrefs.isEdgeTriggerEnabled(this)) {
            addTriggerHandle()
        }
    }

    private fun updateScreenDimensions() {
        val wm = windowManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.maximumWindowMetrics.bounds
            screenW = bounds.width().coerceAtLeast(1)
            screenH = bounds.height().coerceAtLeast(1)
        } else {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(dm)
            screenW = dm.widthPixels.coerceAtLeast(1)
            screenH = dm.heightPixels.coerceAtLeast(1)
        }
    }

    private fun getSystemBarHeightDp(resourceName: String, fallbackDp: Int): Int {
        val resId = resources.getIdentifier(resourceName, "dimen", "android")
        if (resId <= 0) return fallbackDp
        val px = resources.getDimensionPixelSize(resId)
        val density = resources.displayMetrics.density.coerceAtLeast(1f)
        val dpVal = (px / density).toInt()
        return if (dpVal > 0) dpVal else fallbackDp
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun prepareOverlayHost() {
        if (overlayContainer != null) return
        val wm = windowManager ?: return
        val themedContext = ContextThemeWrapper(this, R.style.Theme_IOS27CC)

        val container = object : FrameLayout(themedContext) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                    if (isOpen || isDragging) {
                        hideOverlay()
                        return true
                    }
                }
                return super.dispatchKeyEvent(event)
            }
        }.apply {
            visibility = View.GONE
            setBackgroundColor(Color.TRANSPARENT)
        }

        val scrim = View(themedContext).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(
                    Color.parseColor("#CC060A15"),
                    Color.parseColor("#BA0D162A"),
                    Color.parseColor("#CC070B14")
                )
            )
            alpha = 0f
        }
        container.addView(
            scrim,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        val wrapper = FrameLayout(themedContext).apply {
            setBackgroundColor(Color.TRANSPARENT)
            pivotX = screenW / 2f
            pivotY = 0f
            translationY = -screenH * 0.85f
            alpha = 0f
            scaleX = 0.94f
            scaleY = 0.94f
        }
        container.addView(wrapper, FrameLayout.LayoutParams(screenW, screenH))

        val topDp = getSystemBarHeightDp("status_bar_height", 28)
        val botDp = getSystemBarHeightDp("navigation_bar_height", 16)

        val wv = try {
            WebViewFactory.createWebView(
                context = themedContext,
                transparentBackground = true,
                isOverlay = true,
                topInsetDp = topDp,
                bottomInsetDp = botDp,
                windowProvider = null,
                onDismissRequest = { hideOverlay() },
                onOpenSettings = {
                    animateClosedThen {
                        val intent = Intent(this, SettingsActivity::class.java).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        startActivity(intent)
                    }
                },
                onCameraPermissionRequest = { req ->
                    val granted = ContextCompat.checkSelfPermission(
                        this,
                        Manifest.permission.CAMERA
                    ) == PackageManager.PERMISSION_GRANTED
                    if (granted) req.grant(req.resources) else req.deny()
                },
                onFirstReady = {
                    mainHandler.removeCallbacks(pauseWebViewRunnable)
                    mainHandler.postDelayed(pauseWebViewRunnable, 900L)
                }
            )
        } catch (e: Exception) {
            Toast.makeText(
                this,
                "Gagal pre-warm WebView: ${e.message}",
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        wrapper.addView(
            wv,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        // Area tarik ke atas di garis home indicator bawah untuk menutup halus
        val bottomBar = View(themedContext).apply {
            setBackgroundColor(Color.TRANSPARENT)
        }
        var closeStartY = 0f
        var closeVelocity: VelocityTracker? = null
        bottomBar.setOnTouchListener { _, event ->
            if (!isOpen && !isAnimating) return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    activeAnimator?.cancel()
                    isAnimating = false
                    isDragging = true
                    closeStartY = event.rawY
                    closeVelocity?.recycle()
                    closeVelocity = VelocityTracker.obtain().apply { addMovement(event) }
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    closeVelocity?.addMovement(event)
                    val dyUp = (closeStartY - event.rawY).coerceAtLeast(0f)
                    val p = (1f - dyUp / (screenH * 0.42f)).coerceIn(0f, 1f)
                    applyProgress(p, 0f)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    closeVelocity?.addMovement(event)
                    closeVelocity?.computeCurrentVelocity(1000)
                    val vy = closeVelocity?.yVelocity ?: 0f
                    closeVelocity?.recycle()
                    closeVelocity = null
                    isDragging = false
                    if (currentProgress < 0.80f || vy < -650f) {
                        animateToClosed(vy)
                    } else {
                        animateToOpen(vy)
                    }
                    true
                }
                else -> false
            }
        }
        wrapper.addView(
            bottomBar,
            FrameLayout.LayoutParams(dp(180), dp(34)).apply {
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(2)
            }
        )

        val params = createFullscreenOverlayParams(interactive = false, collapsed = true)
        try {
            wm.addView(container, params)
            overlayContainer = container
            overlayParams = params
            scrimView = scrim
            contentWrapper = wrapper
            overlayWebView = wv
            bottomDismissHandle = bottomBar
        } catch (e: Exception) {
            wv.destroy()
            Toast.makeText(
                this,
                "Gagal pasang overlay (cek izin pop-up latar belakang MIUI): ${e.message}",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun createFullscreenOverlayParams(
        interactive: Boolean,
        collapsed: Boolean
    ): WindowManager.LayoutParams {
        var flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS or
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        if (!interactive) {
            flags = flags or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }

        val lp = WindowManager.LayoutParams(
            if (collapsed) 0 else WindowManager.LayoutParams.MATCH_PARENT,
            if (collapsed) 0 else WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            lp.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            lp.setFitInsetsTypes(0)
        }
        return lp
    }

    private fun updateOverlayWindow(interactive: Boolean, collapsed: Boolean) {
        val wm = windowManager ?: return
        val container = overlayContainer ?: return
        val params = overlayParams ?: return
        val fresh = createFullscreenOverlayParams(interactive, collapsed)
        params.width = fresh.width
        params.height = fresh.height
        params.flags = fresh.flags
        try {
            wm.updateViewLayout(container, params)
        } catch (_: Exception) {
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun addTriggerHandle() {
        val wm = windowManager ?: return
        val widthPx = dp(ControlCenterPrefs.getTriggerWidthDp(this))
        val heightPx = dp(26)
        val showHint = ControlCenterPrefs.isTriggerHintVisible(this)

        val handle = FrameLayout(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            if (showHint) {
                val pill = View(context).apply {
                    background = GradientDrawable().apply {
                        cornerRadius = dp(4).toFloat()
                        setColor(Color.parseColor("#8838BDF8"))
                    }
                }
                addView(
                    pill,
                    FrameLayout.LayoutParams(dp(44), dp(3)).apply {
                        gravity = Gravity.TOP or Gravity.END
                        topMargin = dp(5)
                        marginEnd = dp(18)
                    }
                )
            }
        }

        var startY = 0f
        var startedOpen = false
        val slopPx = dp(6).toFloat()

        handle.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startY = event.rawY
                    startedOpen = false
                    velocityTracker?.recycle()
                    velocityTracker = VelocityTracker.obtain().apply { addMovement(event) }
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    velocityTracker?.addMovement(event)
                    val dy = event.rawY - startY
                    if (!startedOpen && dy > slopPx) {
                        startedOpen = true
                        beginDragOpen()
                    }
                    if (startedOpen) {
                        val travel = (screenH * 0.48f).coerceAtLeast(1f)
                        val rawP = dy / travel
                        if (rawP <= 1f) {
                            applyProgress(rawP.coerceAtLeast(0f), 0f)
                        } else {
                            // Efek rubber-band tipis saat ditarik melewati batas
                            val extra = ((rawP - 1f) * dp(26)).coerceAtMost(dp(20).toFloat())
                            applyProgress(1f, extra)
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    velocityTracker?.addMovement(event)
                    velocityTracker?.computeCurrentVelocity(1000)
                    val vy = velocityTracker?.yVelocity ?: 0f
                    velocityTracker?.recycle()
                    velocityTracker = null

                    if (startedOpen) {
                        isDragging = false
                        if (currentProgress > 0.24f || vy > 650f) {
                            animateToOpen(vy)
                        } else {
                            animateToClosed(vy)
                        }
                    }
                    startedOpen = false
                    true
                }
                else -> false
            }
        }

        val params = WindowManager.LayoutParams(
            widthPx,
            heightPx,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                setFitInsetsTypes(0)
            }
        }

        try {
            wm.addView(handle, params)
            triggerHandle = handle
        } catch (e: Exception) {
            Toast.makeText(
                this,
                "Area geser gagal dipasang: ${e.message}",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun removeTriggerHandle() {
        val view = triggerHandle ?: return
        try {
            windowManager?.removeView(view)
        } catch (_: Exception) {
        }
        triggerHandle = null
    }

    private fun beginDragOpen() {
        if (overlayContainer == null) prepareOverlayHost()
        val container = overlayContainer ?: return
        updateScreenDimensions()
        contentWrapper?.let { w ->
            w.pivotX = screenW / 2f
            w.pivotY = 0f
            if (w.layoutParams.width != screenW || w.layoutParams.height != screenH) {
                w.layoutParams = FrameLayout.LayoutParams(screenW, screenH)
            }
        }
        activeAnimator?.cancel()
        isAnimating = false
        isDragging = true
        mainHandler.removeCallbacks(pauseWebViewRunnable)
        overlayWebView?.let { wv ->
            wv.onResume()
            WebViewFactory.syncDeviceState(wv)
        }
        // Saat drag, biarkan touch stream tetap di triggerHandle (FLAG_NOT_FOCUSABLE aktif)
        updateOverlayWindow(interactive = false, collapsed = false)
        container.visibility = View.VISIBLE
        applyProgress(0f, 0f)
    }

    private fun applyProgress(progress: Float, overshootPx: Float) {
        val p = progress.coerceIn(0f, 1f)
        currentProgress = p
        val startOffset = -screenH * 0.85f
        val y = startOffset * (1f - p) + overshootPx
        val scale = 0.94f + (0.06f * p)
        val panelAlpha = (0.20f + p * 1.45f).coerceIn(0f, 1f)

        scrimView?.alpha = p
        contentWrapper?.apply {
            translationY = y
            scaleX = scale
            scaleY = scale
            alpha = panelAlpha
        }
    }

    fun showOverlay() {
        if (overlayContainer == null) prepareOverlayHost()
        val container = overlayContainer ?: return
        updateScreenDimensions()
        contentWrapper?.let { w ->
            w.pivotX = screenW / 2f
            w.pivotY = 0f
            if (w.layoutParams.width != screenW || w.layoutParams.height != screenH) {
                w.layoutParams = FrameLayout.LayoutParams(screenW, screenH)
            }
        }
        activeAnimator?.cancel()
        mainHandler.removeCallbacks(pauseWebViewRunnable)
        overlayWebView?.let { wv ->
            wv.onResume()
            WebViewFactory.syncDeviceState(wv)
        }
        updateOverlayWindow(interactive = true, collapsed = false)
        container.visibility = View.VISIBLE
        if (!isOpen) applyProgress(0f, 0f)
        animateToOpen(0f)
    }

    fun hideOverlay() {
        if (overlayContainer?.visibility != View.VISIBLE) return
        animateToClosed(0f)
    }

    private fun animateClosedThen(after: () -> Unit) {
        if (overlayContainer?.visibility != View.VISIBLE) {
            after()
            return
        }
        animateToClosed(0f, after)
    }

    private fun animateToOpen(velocityY: Float) {
        activeAnimator?.cancel()
        isAnimating = true
        val start = currentProgress
        val remaining = (1f - start).coerceAtLeast(0.01f)
        val speedBoost = if (velocityY > 400f) 0.72f else 1f
        val duration = (290f * remaining * speedBoost).toLong().coerceIn(140L, 300L)

        activeAnimator = ValueAnimator.ofFloat(start, 1f).apply {
            this.duration = duration
            interpolator = IOS_EASE_OUT
            addUpdateListener { va ->
                applyProgress(va.animatedValue as Float, 0f)
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    isAnimating = false
                    isOpen = true
                    triggerHandle?.visibility = View.GONE
                    // Aktifkan focus penuh agar tombol Back & semua kontrol menerima sentuhan
                    updateOverlayWindow(interactive = true, collapsed = false)
                    overlayContainer?.requestFocus()
                }
            })
            start()
        }
    }

    private fun animateToClosed(velocityY: Float, onDone: (() -> Unit)? = null) {
        activeAnimator?.cancel()
        isAnimating = true
        val start = currentProgress
        val speedBoost = if (abs(velocityY) > 400f) 0.75f else 1f
        val duration = (250f * start.coerceAtLeast(0.1f) * speedBoost).toLong().coerceIn(120L, 260L)

        activeAnimator = ValueAnimator.ofFloat(start, 0f).apply {
            this.duration = duration
            interpolator = IOS_EASE_IN
            addUpdateListener { va ->
                applyProgress(va.animatedValue as Float, 0f)
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    isAnimating = false
                    isOpen = false
                    overlayContainer?.visibility = View.GONE
                    updateOverlayWindow(interactive = false, collapsed = true)
                    triggerHandle?.visibility = View.VISIBLE
                    mainHandler.removeCallbacks(pauseWebViewRunnable)
                    mainHandler.postDelayed(pauseWebViewRunnable, 200L)
                    onDone?.invoke()
                }
            })
            start()
        }
    }

    private fun hideOverlayImmediate() {
        activeAnimator?.cancel()
        isAnimating = false
        isDragging = false
        isOpen = false
        currentProgress = 0f
        overlayContainer?.visibility = View.GONE
        updateOverlayWindow(interactive = false, collapsed = true)
        triggerHandle?.visibility = View.VISIBLE
        overlayWebView?.onPause()
    }

    private fun teardownAll() {
        mainHandler.removeCallbacksAndMessages(null)
        activeAnimator?.cancel()
        removeTriggerHandle()
        val wv = overlayWebView
        val container = overlayContainer
        overlayWebView = null
        overlayContainer = null
        overlayParams = null
        scrimView = null
        contentWrapper = null
        bottomDismissHandle = null
        try {
            wv?.stopLoading()
            (wv?.parent as? ViewGroup)?.removeView(wv)
            wv?.destroy()
        } catch (_: Exception) {
        }
        try {
            if (container != null) {
                windowManager?.removeView(container)
            }
        } catch (_: Exception) {
        }
    }

    fun performPowerDialog() {
        hideOverlay()
        performGlobalAction(GLOBAL_ACTION_POWER_DIALOG)
    }

    fun performLockScreen() {
        hideOverlay()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
        } else {
            Toast.makeText(this, "Kunci layar butuh Android 9+", Toast.LENGTH_SHORT).show()
        }
    }

    fun performNotifications() {
        performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
    }

    fun performQuickSettings() {
        performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
}

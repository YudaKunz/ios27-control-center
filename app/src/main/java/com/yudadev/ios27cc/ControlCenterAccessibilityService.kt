package com.yudadev.ios27cc

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.wifi.WifiManager
import android.nfc.NfcAdapter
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
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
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

        @Volatile
        var touchLockedBySlider: Boolean = false

        @Volatile
        var webScrollAtTop: Boolean = true

        @Volatile
        var webScrollAtBottom: Boolean = false

        private val IOS_EASE_OUT = PathInterpolator(0.18f, 0.90f, 0.22f, 1.0f)
        private val IOS_EASE_IN = PathInterpolator(0.32f, 0.0f, 0.67f, 0.0f)

        private const val DRAG_NONE = 0
        private const val DRAG_VERTICAL_UP = 1
        private const val DRAG_HORIZONTAL = 2
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null

    private var triggerHandle: View? = null
    private var overlayContainer: FrameLayout? = null
    private var overlayParams: WindowManager.LayoutParams? = null
    private var scrimView: View? = null
    private var contentWrapper: SwipeDismissLayout? = null
    private var overlayWebView: WebView? = null

    private var activeAnimator: ValueAnimator? = null
    private var velocityTracker: VelocityTracker? = null

    private var screenW = 1080
    private var screenH = 2340
    private var isOpen = false
    private var isDragging = false
    private var isAnimating = false
    private var currentProgress = 0f

    private var stateReceiverRegistered = false
    private var qsBusy = false
    private var qsAttemptRunnable: Runnable? = null

    private val pauseWebViewRunnable = Runnable {
        if (!isOpen && !isDragging && !isAnimating) {
            overlayWebView?.onPause()
        }
    }

    private val systemStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            mainHandler.post { pushConnectivityState() }
        }
    }

    private inner class SwipeDismissLayout(context: Context) : FrameLayout(context) {
        private val slop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
        private var downX = 0f
        private var downY = 0f
        private var dragMode = DRAG_NONE
        private var vt: VelocityTracker? = null
        private var activeDx = 0f
        private var activeDy = 0f

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            if (!isOpen || isAnimating || qsBusy) return false
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dragMode = DRAG_NONE
                    activeDx = 0f
                    activeDy = 0f
                    downX = ev.rawX
                    downY = ev.rawY
                    vt?.recycle()
                    vt = VelocityTracker.obtain().apply { addMovement(ev) }
                    return false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (touchLockedBySlider) return false
                    vt?.addMovement(ev)
                    val dx = ev.rawX - downX
                    val dy = ev.rawY - downY
                    val adx = abs(dx)
                    val ady = abs(dy)

                    // Geser kiri atau kanan di mana saja (di luar slider) langsung menutup
                    if (adx > slop * 1.15f && adx > ady * 1.25f) {
                        dragMode = DRAG_HORIZONTAL
                        activeAnimator?.cancel()
                        isDragging = true
                        return true
                    }

                    // Geser ke atas dari area header atas (130dp), area bawah (100dp), atau saat di ujung halaman terakhir
                    val topZone = dp(130).toFloat()
                    val bottomZone = screenH - dp(100).toFloat()
                    val inDismissZone = downY <= topZone || downY >= bottomZone || webScrollAtBottom
                    if (inDismissZone && dy < -slop && ady > adx * 1.15f) {
                        dragMode = DRAG_VERTICAL_UP
                        activeAnimator?.cancel()
                        isDragging = true
                        return true
                    }
                    return false
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    touchLockedBySlider = false
                    vt?.recycle()
                    vt = null
                    dragMode = DRAG_NONE
                    return false
                }
            }
            return false
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(ev: MotionEvent): Boolean {
            if (dragMode == DRAG_NONE) return super.onTouchEvent(ev)
            when (ev.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    vt?.addMovement(ev)
                    activeDx = ev.rawX - downX
                    activeDy = ev.rawY - downY
                    if (dragMode == DRAG_VERTICAL_UP) {
                        val travel = (screenH * 0.42f).coerceAtLeast(1f)
                        val p = (1f + activeDy.coerceAtMost(0f) / travel).coerceIn(0f, 1f)
                        applyProgress(p, 0f)
                    } else if (dragMode == DRAG_HORIZONTAL) {
                        val travel = (screenW * 0.62f).coerceAtLeast(1f)
                        val p = (1f - abs(activeDx) / travel).coerceIn(0.05f, 1f)
                        translationX = activeDx
                        translationY = 0f
                        scaleX = 0.94f + 0.06f * p
                        scaleY = 0.94f + 0.06f * p
                        alpha = (0.25f + 0.75f * p).coerceIn(0f, 1f)
                        scrimView?.alpha = p
                    }
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    vt?.addMovement(ev)
                    vt?.computeCurrentVelocity(1000)
                    val vx = vt?.xVelocity ?: 0f
                    val vy = vt?.yVelocity ?: 0f
                    vt?.recycle()
                    vt = null
                    val finishedMode = dragMode
                    dragMode = DRAG_NONE
                    isDragging = false
                    touchLockedBySlider = false

                    if (finishedMode == DRAG_VERTICAL_UP) {
                        if (activeDy < -screenH * 0.14f || vy < -520f) {
                            animateToClosed(vy)
                        } else {
                            animateToOpen(vy)
                        }
                    } else if (finishedMode == DRAG_HORIZONTAL) {
                        if (abs(activeDx) > screenW * 0.22f || abs(vx) > 600f) {
                            val dir = if (activeDx >= 0f) 1f else -1f
                            animateHorizontalClose(dir, vx)
                        } else {
                            animateHorizontalSnapBack()
                        }
                    }
                    return true
                }
            }
            return super.onTouchEvent(ev)
        }

        override fun onDetachedFromWindow() {
            vt?.recycle()
            vt = null
            super.onDetachedFromWindow()
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        updateScreenDimensions()
        registerSystemReceivers()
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
        // Hemat CPU & RAM di Redmi Note 8
    }

    override fun onInterrupt() {
        hideOverlayImmediate()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        unregisterSystemReceivers()
        teardownAll()
        instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        unregisterSystemReceivers()
        teardownAll()
        instance = null
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    private fun registerSystemReceivers() {
        if (stateReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(WifiManager.WIFI_STATE_CHANGED_ACTION)
            addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(ConnectivityManager.CONNECTIVITY_ACTION)
            addAction(LocationManager.PROVIDERS_CHANGED_ACTION)
            addAction(NfcAdapter.ACTION_ADAPTER_STATE_CHANGED)
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(systemStateReceiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                registerReceiver(systemStateReceiver, filter)
            }
            stateReceiverRegistered = true
        } catch (_: Exception) {
        }
    }

    private fun unregisterSystemReceivers() {
        if (!stateReceiverRegistered) return
        try {
            unregisterReceiver(systemStateReceiver)
        } catch (_: Exception) {
        }
        stateReceiverRegistered = false
    }

    fun pushConnectivityState() {
        overlayWebView?.let { wv ->
            if (isOpen || isDragging || isAnimating) {
                WebViewFactory.syncConnectivityState(wv)
            }
        }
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
                    Color.parseColor("#BE0D162A"),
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

        val wrapper = SwipeDismissLayout(themedContext).apply {
            setBackgroundColor(Color.TRANSPARENT)
            pivotX = screenW / 2f
            pivotY = 0f
            translationX = 0f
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

        val params = createFullscreenOverlayParams(focusable = false, touchable = false, collapsed = true)
        try {
            wm.addView(container, params)
            overlayContainer = container
            overlayParams = params
            scrimView = scrim
            contentWrapper = wrapper
            overlayWebView = wv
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
        focusable: Boolean,
        touchable: Boolean,
        collapsed: Boolean
    ): WindowManager.LayoutParams {
        var flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS or
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        if (!focusable) {
            flags = flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        }
        if (!touchable) {
            flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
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

    private fun updateOverlayWindow(focusable: Boolean, touchable: Boolean, collapsed: Boolean) {
        val wm = windowManager ?: return
        val container = overlayContainer ?: return
        val params = overlayParams ?: return
        val fresh = createFullscreenOverlayParams(focusable, touchable, collapsed)
        params.width = fresh.width
        params.height = fresh.height
        params.flags = fresh.flags
        try {
            wm.updateViewLayout(container, params)
        } catch (_: Exception) {
        }
    }

    // ==================== QUICK SETTINGS AUTO-CLICK (TANPA PANEL SISTEM) ====================

    fun toggleViaQuickSettings(key: String, targetOn: Boolean) {
        if (qsBusy) return
        qsBusy = true
        val overlayWasOpen = isOpen

        if (overlayWasOpen) {
            // Lepas focus agar GLOBAL_ACTION_BACK menutup shade MIUI, tetapi touch tetap tertahan di overlay
            updateOverlayWindow(focusable = false, touchable = true, collapsed = false)
        }

        val opened = performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
        if (!opened) {
            finishQsCycle(overlayWasOpen)
            Toast.makeText(this, "Sistem gagal memicu toggle $key", Toast.LENGTH_SHORT).show()
            return
        }

        val startTime = System.currentTimeMillis()
        var scrolledOnce = false

        val scanner = object : Runnable {
            override fun run() {
                val elapsed = System.currentTimeMillis() - startTime
                val clicked = findAndClickSystemTile(key)
                if (clicked) {
                    mainHandler.postDelayed({
                        collapseSystemShadeAndFinish(overlayWasOpen, attemptsLeft = 2)
                    }, 160L)
                    return
                }
                if (!scrolledOnce && elapsed > 420L) {
                    scrolledOnce = true
                    scrollSystemQsForward()
                }
                if (elapsed > 1400L) {
                    collapseSystemShadeAndFinish(overlayWasOpen, attemptsLeft = 2)
                    return
                }
                mainHandler.postDelayed(this, 85L)
            }
        }
        qsAttemptRunnable = scanner
        mainHandler.postDelayed(scanner, 160L)
    }

    private fun collapseSystemShadeAndFinish(overlayWasOpen: Boolean, attemptsLeft: Int) {
        if (attemptsLeft > 0 && isSystemShadeExpanded()) {
            performGlobalAction(GLOBAL_ACTION_BACK)
            mainHandler.postDelayed({
                collapseSystemShadeAndFinish(overlayWasOpen, attemptsLeft - 1)
            }, 220L)
            return
        }
        finishQsCycle(overlayWasOpen)
    }

    private fun finishQsCycle(overlayWasOpen: Boolean) {
        qsAttemptRunnable?.let { mainHandler.removeCallbacks(it) }
        qsAttemptRunnable = null
        qsBusy = false
        if (overlayWasOpen && isOpen) {
            updateOverlayWindow(focusable = true, touchable = true, collapsed = false)
            overlayContainer?.requestFocus()
        }
        mainHandler.postDelayed({ pushConnectivityState() }, 120L)
        mainHandler.postDelayed({ pushConnectivityState() }, 480L)
        mainHandler.postDelayed({ pushConnectivityState() }, 1050L)
    }

    private fun isSystemShadeExpanded(): Boolean {
        return try {
            val rect = Rect()
            val list = windows ?: return false
            for (w in list) {
                val root = w.root ?: continue
                if (root.packageName?.toString() != "com.android.systemui") continue
                root.getBoundsInScreen(rect)
                if (rect.height() > screenH * 0.35f) return true
            }
            false
        } catch (_: Exception) {
            false
        }
    }

    private fun scrollSystemQsForward() {
        val roots = collectSystemUiRoots()
        for (root in roots) {
            val queue = ArrayDeque<AccessibilityNodeInfo>()
            queue.add(root)
            var visited = 0
            while (queue.isNotEmpty() && visited < 220) {
                val n = queue.removeFirst()
                visited++
                if (n.isScrollable) {
                    val ok = n.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                    if (ok) return
                }
                for (i in 0 until n.childCount) {
                    n.getChild(i)?.let { queue.add(it) }
                }
            }
        }
        // Fallback geser kiri di area tengah atas panel MIUI
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val path = Path().apply {
                moveTo(screenW * 0.80f, screenH * 0.34f)
                lineTo(screenW * 0.20f, screenH * 0.34f)
            }
            val gesture = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0, 180))
                .build()
            dispatchGesture(gesture, null, null)
        }
    }

    private fun collectSystemUiRoots(): List<AccessibilityNodeInfo> {
        val out = mutableListOf<AccessibilityNodeInfo>()
        try {
            val list = windows
            if (list != null) {
                for (w in list) {
                    if (w.type != AccessibilityWindowInfo.TYPE_SYSTEM) continue
                    val root = w.root ?: continue
                    if (root.packageName?.toString() == "com.android.systemui") {
                        out.add(root)
                    }
                }
            }
        } catch (_: Exception) {
        }
        if (out.isEmpty()) {
            try {
                val active = rootInActiveWindow
                if (active != null && active.packageName?.toString() == "com.android.systemui") {
                    out.add(active)
                }
            } catch (_: Exception) {
            }
        }
        return out
    }

    private fun findAndClickSystemTile(key: String): Boolean {
        val (includes, excludes) = tileKeywords(key)
        if (includes.isEmpty()) return false
        val roots = collectSystemUiRoots()
        if (roots.isEmpty()) return false

        val exactCandidates = mutableListOf<AccessibilityNodeInfo>()
        val softCandidates = mutableListOf<AccessibilityNodeInfo>()

        for (root in roots) {
            val queue = ArrayDeque<AccessibilityNodeInfo>()
            queue.add(root)
            var visited = 0
            while (queue.isNotEmpty() && visited < 420) {
                val n = queue.removeFirst()
                visited++
                val text = n.text?.toString()?.trim()?.lowercase().orEmpty()
                val desc = n.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
                val combined = "$text | $desc"

                if (combined != " | " && excludes.none { combined.contains(it) }) {
                    val primaryText = desc.substringBefore(",").trim()
                    val primaryLabel = text.substringBefore(",").trim()
                    val isExact = includes.any { kw ->
                        primaryText == kw || primaryLabel == kw ||
                            primaryText.startsWith("$kw ") || primaryLabel.startsWith("$kw ")
                    }
                    val isSoft = includes.any { kw -> combined.contains(kw) }
                    if (isExact) exactCandidates.add(n)
                    else if (isSoft) softCandidates.add(n)
                }
                for (i in 0 until n.childCount) {
                    n.getChild(i)?.let { queue.add(it) }
                }
            }
        }

        val ordered = exactCandidates + softCandidates
        for (node in ordered) {
            if (clickClickableAncestor(node)) return true
        }
        return false
    }

    private fun clickClickableAncestor(node: AccessibilityNodeInfo): Boolean {
        var cur: AccessibilityNodeInfo? = node
        var depth = 0
        while (cur != null && depth <= 5) {
            if (cur.isClickable && cur.isEnabled) {
                if (cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return true
                }
            }
            cur = cur.parent
            depth++
        }
        return false
    }

    private fun tileKeywords(key: String): Pair<List<String>, List<String>> {
        return when (key) {
            "wifi" -> listOf("wi-fi", "wifi", "wlan") to listOf("calling", "panggilan", "hotspot", "berbagi", "tether")
            "airplane" -> listOf("mode pesawat", "pesawat", "airplane mode", "airplane", "flight mode") to emptyList()
            "data" -> listOf("data seluler", "mobile data", "data selular", "cellular data") to listOf("hemat", "saver", "limit", "batas", "roaming", "hotspot")
            "bluetooth" -> listOf("bluetooth") to emptyList()
            "hotspot" -> listOf("hotspot pribadi", "personal hotspot", "hotspot seluler", "hotspot", "penambatan", "tethering") to emptyList()
            "location" -> listOf("lokasi", "location", "gps") to listOf("riwayat", "history", "izin", "permission")
            "vpn" -> listOf("vpn") to emptyList()
            "nfc" -> listOf("nfc") to emptyList()
            "airdrop" -> listOf("mi share", "berbagi langsung", "quick share", "nearby share") to emptyList()
            "battery_saver" -> listOf("penghemat baterai", "battery saver", "hemat baterai", "hemat daya") to emptyList()
            "dark_mode" -> listOf("mode gelap", "dark mode") to emptyList()
            else -> emptyList<String>() to emptyList()
        }
    }

    // ==================== TRIGGER & ANIMASI SLIDE ====================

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
            Toast.makeText(this, "Area geser gagal dipasang: ${e.message}", Toast.LENGTH_SHORT).show()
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
        touchLockedBySlider = false
        contentWrapper?.let { w ->
            w.pivotX = screenW / 2f
            w.pivotY = 0f
            w.translationX = 0f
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
        updateOverlayWindow(focusable = false, touchable = false, collapsed = false)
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
            translationX = 0f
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
        touchLockedBySlider = false
        contentWrapper?.let { w ->
            w.pivotX = screenW / 2f
            w.pivotY = 0f
            w.translationX = 0f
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
        updateOverlayWindow(focusable = true, touchable = true, collapsed = false)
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
        val duration = (280f * remaining * speedBoost).toLong().coerceIn(130L, 290L)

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
                    updateOverlayWindow(focusable = true, touchable = true, collapsed = false)
                    overlayContainer?.requestFocus()
                    pushConnectivityState()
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
        val duration = (240f * start.coerceAtLeast(0.1f) * speedBoost).toLong().coerceIn(110L, 250L)

        activeAnimator = ValueAnimator.ofFloat(start, 0f).apply {
            this.duration = duration
            interpolator = IOS_EASE_IN
            addUpdateListener { va ->
                applyProgress(va.animatedValue as Float, 0f)
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    completeHideState()
                    onDone?.invoke()
                }
            })
            start()
        }
    }

    private fun animateHorizontalClose(direction: Float, velocityX: Float) {
        val wrapper = contentWrapper ?: return
        activeAnimator?.cancel()
        isAnimating = true
        val startX = wrapper.translationX
        val targetX = direction * screenW * 1.05f
        val startAlpha = wrapper.alpha
        val startScrim = scrimView?.alpha ?: 1f
        val duration = if (abs(velocityX) > 900f) 150L else 210L

        activeAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            this.duration = duration
            interpolator = IOS_EASE_IN
            addUpdateListener { va ->
                val f = va.animatedValue as Float
                wrapper.translationX = startX + (targetX - startX) * f
                wrapper.alpha = startAlpha * (1f - f)
                scrimView?.alpha = startScrim * (1f - f)
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    completeHideState()
                }
            })
            start()
        }
    }

    private fun animateHorizontalSnapBack() {
        val wrapper = contentWrapper ?: return
        activeAnimator?.cancel()
        isAnimating = true
        val startX = wrapper.translationX
        val startAlpha = wrapper.alpha
        val startScale = wrapper.scaleX
        val startScrim = scrimView?.alpha ?: 1f

        activeAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 180L
            interpolator = IOS_EASE_OUT
            addUpdateListener { va ->
                val f = va.animatedValue as Float
                wrapper.translationX = startX * (1f - f)
                wrapper.alpha = startAlpha + (1f - startAlpha) * f
                val s = startScale + (1f - startScale) * f
                wrapper.scaleX = s
                wrapper.scaleY = s
                scrimView?.alpha = startScrim + (1f - startScrim) * f
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    isAnimating = false
                    isOpen = true
                    currentProgress = 1f
                }
            })
            start()
        }
    }

    private fun completeHideState() {
        isAnimating = false
        isDragging = false
        isOpen = false
        currentProgress = 0f
        touchLockedBySlider = false
        overlayContainer?.visibility = View.GONE
        contentWrapper?.apply {
            translationX = 0f
            translationY = -screenH * 0.85f
            scaleX = 0.94f
            scaleY = 0.94f
            alpha = 0f
        }
        scrimView?.alpha = 0f
        updateOverlayWindow(focusable = false, touchable = false, collapsed = true)
        triggerHandle?.visibility = View.VISIBLE
        mainHandler.removeCallbacks(pauseWebViewRunnable)
        mainHandler.postDelayed(pauseWebViewRunnable, 200L)
    }

    private fun hideOverlayImmediate() {
        activeAnimator?.cancel()
        completeHideState()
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

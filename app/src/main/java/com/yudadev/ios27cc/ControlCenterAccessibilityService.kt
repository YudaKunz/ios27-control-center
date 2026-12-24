package com.yudadev.ios27cc

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.view.ContextThemeWrapper
import androidx.core.content.ContextCompat

class ControlCenterAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: ControlCenterAccessibilityService? = null
            private set
    }

    private var windowManager: WindowManager? = null
    private var triggerHandle: View? = null
    private var overlayContainer: FrameLayout? = null
    private var overlayWebView: WebView? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        reloadTriggerFromPrefs()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Sengaja ringan agar hemat RAM & CPU di Redmi Note 8
    }

    override fun onInterrupt() {
        hideOverlay()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        hideOverlay()
        removeTriggerHandle()
        instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        hideOverlay()
        removeTriggerHandle()
        instance = null
        super.onDestroy()
    }

    fun reloadTriggerFromPrefs() {
        removeTriggerHandle()
        if (ControlCenterPrefs.isEdgeTriggerEnabled(this)) {
            addTriggerHandle()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun addTriggerHandle() {
        val wm = windowManager ?: return
        val widthPx = dp(ControlCenterPrefs.getTriggerWidthDp(this))
        val heightPx = dp(28)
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
                    FrameLayout.LayoutParams(dp(44), dp(4)).apply {
                        gravity = Gravity.TOP or Gravity.END
                        topMargin = dp(6)
                        marginEnd = dp(16)
                    }
                )
            }
        }

        val thresholdPx = dp(28).toFloat()
        var startY = 0f
        var triggered = false

        handle.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startY = event.rawY
                    triggered = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!triggered && (event.rawY - startY) > thresholdPx) {
                        triggered = true
                        showOverlay()
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    triggered = false
                    true
                }
                else -> false
            }
        }

        val params = WindowManager.LayoutParams(
            widthPx,
            heightPx,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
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

    fun showOverlay() {
        val wm = windowManager ?: return
        if (overlayContainer != null) return

        val themedContext = ContextThemeWrapper(this, R.style.Theme_IOS27CC)

        val container = object : FrameLayout(themedContext) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                    hideOverlay()
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }.apply {
            setBackgroundColor(Color.parseColor("#66000000"))
        }

        val webView = try {
            WebViewFactory.createWebView(
                context = themedContext,
                transparentBackground = true,
                windowProvider = null,
                onDismissRequest = { hideOverlay() },
                onOpenSettings = {
                    hideOverlay()
                    val intent = Intent(this, SettingsActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    startActivity(intent)
                },
                onCameraPermissionRequest = { req ->
                    val granted = ContextCompat.checkSelfPermission(
                        this,
                        Manifest.permission.CAMERA
                    ) == PackageManager.PERMISSION_GRANTED
                    if (granted) req.grant(req.resources) else req.deny()
                }
            )
        } catch (e: Exception) {
            Toast.makeText(
                this,
                "WebView overlay diblokir MIUI: ${e.message}",
                Toast.LENGTH_SHORT
            ).show()
            val fallback = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(fallback)
            return
        }

        container.addView(
            webView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        // Tombol ringkas di bawah agar tidak mengganggu tombol atas iOS 27 CC
        val settingsBtn = makePillButton(themedContext, "⚙") {
            hideOverlay()
            val intent = Intent(this, SettingsActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
        }
        container.addView(
            settingsBtn,
            FrameLayout.LayoutParams(dp(40), dp(40)).apply {
                gravity = Gravity.BOTTOM or Gravity.START
                leftMargin = dp(18)
                bottomMargin = dp(28)
            }
        )

        val closeBtn = makePillButton(themedContext, "✕") {
            hideOverlay()
        }
        container.addView(
            closeBtn,
            FrameLayout.LayoutParams(dp(40), dp(40)).apply {
                gravity = Gravity.BOTTOM or Gravity.END
                rightMargin = dp(18)
                bottomMargin = dp(28)
            }
        )

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )

        try {
            wm.addView(container, params)
            overlayContainer = container
            overlayWebView = webView
        } catch (e: Exception) {
            webView.destroy()
            Toast.makeText(
                this,
                "Gagal tampilkan overlay (cek izin pop-up latar belakang MIUI): ${e.message}",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    fun hideOverlay() {
        val wv = overlayWebView
        val container = overlayContainer
        overlayWebView = null
        overlayContainer = null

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
        performGlobalAction(GLOBAL_ACTION_POWER_DIALOG)
    }

    fun performLockScreen() {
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

    private fun makePillButton(context: Context, label: String, onClick: () -> Unit): TextView {
        return TextView(context).apply {
            text = label
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#B31E293B"))
                setStroke(dp(1), Color.parseColor("#55FFFFFF"))
            }
            setOnClickListener { onClick() }
        }
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
}

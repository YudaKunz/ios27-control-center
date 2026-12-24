package com.yudadev.ios27cc

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.PermissionRequest
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private var pendingWebPermission: PermissionRequest? = null

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        pendingWebPermission?.let { req ->
            if (granted) req.grant(req.resources) else req.deny()
            pendingWebPermission = null
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val lp = window.attributes
            lp.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            window.attributes = lp
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#0D162A"))
        }

        val topFallback = getSystemBarHeightDp("status_bar_height", 28)
        val botFallback = getSystemBarHeightDp("navigation_bar_height", 16)

        webView = WebViewFactory.createWebView(
            context = this,
            transparentBackground = false,
            isOverlay = false,
            topInsetDp = topFallback,
            bottomInsetDp = botFallback,
            windowProvider = { window },
            onDismissRequest = { moveTaskToBack(true) },
            onOpenSettings = { startActivity(Intent(this, SettingsActivity::class.java)) },
            onCameraPermissionRequest = { request ->
                runOnUiThread {
                    val needsCamera = request.resources.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE)
                    if (needsCamera && ContextCompat.checkSelfPermission(
                            this@MainActivity,
                            Manifest.permission.CAMERA
                        ) != PackageManager.PERMISSION_GRANTED
                    ) {
                        pendingWebPermission = request
                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                    } else {
                        request.grant(request.resources)
                    }
                }
            }
        )

        root.addView(
            webView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val density = resources.displayMetrics.density.coerceAtLeast(1f)
            val topDp = (bars.top / density).toInt().coerceAtLeast(topFallback)
            val botDp = (bars.bottom / density).toInt().coerceAtLeast(12)
            WebViewFactory.applyInsetsAndMode(webView, false, topDp, botDp)
            insets
        }

        setContentView(root)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) {
                    webView.goBack()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
    }

    private fun getSystemBarHeightDp(resourceName: String, fallbackDp: Int): Int {
        val resId = resources.getIdentifier(resourceName, "dimen", "android")
        if (resId <= 0) return fallbackDp
        val px = resources.getDimensionPixelSize(resId)
        val density = resources.displayMetrics.density.coerceAtLeast(1f)
        val dpVal = (px / density).toInt()
        return if (dpVal > 0) dpVal else fallbackDp
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
        WebViewFactory.syncDeviceState(webView)
    }

    override fun onPause() {
        webView.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        webView.stopLoading()
        (webView.parent as? ViewGroup)?.removeView(webView)
        webView.destroy()
        super.onDestroy()
    }
}

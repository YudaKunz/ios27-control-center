package com.yudadev.ios27cc

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.os.Build
import android.util.Log
import android.view.View
import android.view.Window
import android.webkit.ConsoleMessage
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewAssetLoader

object WebViewFactory {

    private const val TAG = "iOS27CC"
    private const val BASE_URL = "https://appassets.androidplatform.net/assets/index.html"

    @SuppressLint("SetJavaScriptEnabled")
    fun createWebView(
        context: Context,
        transparentBackground: Boolean,
        isOverlay: Boolean = false,
        topInsetDp: Int = 28,
        bottomInsetDp: Int = 16,
        windowProvider: (() -> Window?)? = null,
        onDismissRequest: (() -> Unit)? = null,
        onOpenSettings: (() -> Unit)? = null,
        onCameraPermissionRequest: ((PermissionRequest) -> Unit)? = null,
        onFirstReady: (() -> Unit)? = null
    ): WebView {
        CcDiagnostics.clearErrors()
        checkIndexAsset(context)

        val assetLoader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
            .build()

        val webView = WebView(context).apply {
            setBackgroundColor(if (transparentBackground) Color.TRANSPARENT else Color.parseColor("#0D162A"))
            overScrollMode = View.OVER_SCROLL_NEVER
            setLayerType(View.LAYER_TYPE_NONE, null)
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
        }

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = true
            allowContentAccess = true
            loadWithOverviewMode = true
            useWideViewPort = true
            mediaPlaybackRequiresUserGesture = false
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            textZoom = 100
            cacheMode = WebSettings.LOAD_DEFAULT
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        }

        webView.addJavascriptInterface(
            ControlCenterBridge(
                context = context,
                windowProvider = windowProvider,
                onDismissRequest = onDismissRequest,
                onOpenSettings = onOpenSettings
            ),
            "AndroidBridge"
        )

        webView.addJavascriptInterface(
            ConnectivityBridge(
                context = context,
                onDismissRequest = onDismissRequest,
                onStateSyncRequest = {
                    if (webView.isAttachedToWindow) {
                        syncConnectivityState(webView)
                    }
                }
            ),
            "ConnectivityBridge"
        )

        var readyFired = false
        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest
            ): WebResourceResponse? = assetLoader.shouldInterceptRequest(request.url)

            override fun onPageFinished(view: WebView, url: String?) {
                super.onPageFinished(view, url)
                if (url == null || !url.startsWith("https://appassets.androidplatform.net/")) {
                    return
                }
                applyInsetsAndMode(view, isOverlay, topInsetDp, bottomInsetDp)
                syncDeviceState(view)
                CcDiagnostics.lastStatus = if (isOverlay) "Overlay pre-warm OK" else "Render OK"
                if (!readyFired) {
                    readyFired = true
                    onFirstReady?.invoke()
                }
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError
            ) {
                super.onReceivedError(view, request, error)
                if (request.isForMainFrame) {
                    val msg = "Error muat halaman (${error.errorCode}): ${error.description}"
                    CcDiagnostics.appendError(msg)
                    Log.e(TAG, msg)
                    showErrorPage(view, msg)
                }
            }

            override fun onRenderProcessGone(
                view: WebView,
                detail: RenderProcessGoneDetail
            ): Boolean {
                val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && detail.didCrash()) {
                    "Renderer WebView crash"
                } else {
                    "Renderer WebView dihentikan sistem"
                }
                CcDiagnostics.appendError(info)
                Log.e(TAG, info)
                return true
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(consoleMessage: ConsoleMessage): Boolean {
                if (consoleMessage.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                    val msg = "JS ERROR baris ${consoleMessage.lineNumber()}: ${consoleMessage.message()}"
                    CcDiagnostics.appendError(msg)
                    Log.e(TAG, msg)
                }
                return super.onConsoleMessage(consoleMessage)
            }

            override fun onPermissionRequest(request: PermissionRequest) {
                if (onCameraPermissionRequest != null) {
                    onCameraPermissionRequest.invoke(request)
                } else {
                    request.deny()
                }
            }
        }

        if (!CcDiagnostics.indexFound) {
            showErrorPage(
                webView,
                "File app/src/main/assets/index.html tidak ditemukan atau berukuran 0 byte."
            )
        } else {
            val modeParam = if (isOverlay) "overlay" else "app"
            webView.loadUrl("$BASE_URL?mode=$modeParam")
        }

        return webView
    }

    fun applyInsetsAndMode(view: WebView, isOverlay: Boolean, topInsetDp: Int, bottomInsetDp: Int) {
        val js = """
            (function(){
              var root = document.documentElement;
              root.style.setProperty("--safe-top", "${topInsetDp}px");
              root.style.setProperty("--safe-bottom", "${bottomInsetDp}px");
              if (typeof window.setOverlayMode === "function") {
                window.setOverlayMode($isOverlay);
              }
            })();
        """.trimIndent()
        view.evaluateJavascript(js, null)
    }

    fun syncDeviceState(view: WebView) {
        val js = """
            if (typeof window.onAndroidStateReady === "function" && window.AndroidBridge) {
              try {
                window.onAndroidStateReady(JSON.parse(window.AndroidBridge.getState()));
              } catch (e) {}
            }
        """.trimIndent()
        view.evaluateJavascript(js, null)
        syncConnectivityState(view)
    }

    fun syncConnectivityState(view: WebView) {
        val js = """
            if (typeof window.onConnectivityStateReady === "function" && window.ConnectivityBridge) {
              try {
                window.onConnectivityStateReady(JSON.parse(window.ConnectivityBridge.getStateJson()));
              } catch (e) {}
            }
        """.trimIndent()
        view.evaluateJavascript(js, null)
    }

    private fun checkIndexAsset(context: Context) {
        try {
            context.assets.open("index.html").use { stream ->
                var total = 0L
                val buf = ByteArray(4096)
                while (true) {
                    val read = stream.read(buf)
                    if (read <= 0) break
                    total += read
                }
                CcDiagnostics.assetSizeBytes = total
                CcDiagnostics.indexFound = total > 0L
            }
        } catch (e: Exception) {
            CcDiagnostics.assetSizeBytes = 0L
            CcDiagnostics.indexFound = false
            CcDiagnostics.appendError("Gagal baca assets/index.html: ${e.message}")
        }
    }

    private fun showErrorPage(view: WebView, summary: String) {
        val safeSummary = summary.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        val safeDetail = CcDiagnostics.lastError.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        val html = """
            <!doctype html>
            <html>
            <head>
              <meta name="viewport" content="width=device-width,initial-scale=1">
              <style>
                body { margin:0; padding:24px; background:#0e172a; color:#f8fafc; font-family:sans-serif; }
                .card { background:#1e293b; border:1px solid #334155; border-radius:18px; padding:18px; }
                h2 { margin:0 0 8px 0; font-size:18px; color:#38bdf8; }
                pre { background:#0f172a; padding:12px; border-radius:10px; white-space:pre-wrap; font-size:12px; color:#fca5a5; }
                button { margin-top:12px; padding:12px 16px; border:0; border-radius:12px; background:#0a84ff; color:#fff; font-weight:bold; width:100%; font-size:14px; }
              </style>
            </head>
            <body>
              <div class="card">
                <h2>Diagnostik iOS 27 CC</h2>
                <p style="font-size:13px;line-height:1.5">$safeSummary</p>
                <pre>$safeDetail</pre>
                <button onclick="if(window.AndroidBridge)window.AndroidBridge.callBridge(&quot;open_settings&quot;,&quot;&quot;)">Buka Pengaturan &amp; Aksesibilitas</button>
              </div>
            </body>
            </html>
        """.trimIndent()
        view.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
    }
}

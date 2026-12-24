package com.yudadev.ios27cc

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface

class ConnectivityBridge(
    private val context: Context,
    private val onDismissRequest: (() -> Unit)? = null,
    private val onStateSyncRequest: (() -> Unit)? = null
) {
    private val mainHandler = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun toggle(key: String) {
        mainHandler.post {
            ConnectivityController.toggle(context, key) {
                onStateSyncRequest?.invoke()
            }
        }
    }

    @JavascriptInterface
    fun getStateJson(): String = ConnectivityController.getStateJson(context)

    @JavascriptInterface
    fun setTouchLock(locked: Boolean) {
        ControlCenterAccessibilityService.touchLockedBySlider = locked
    }

    @JavascriptInterface
    fun setScrollEdges(atTop: Boolean, atBottom: Boolean) {
        ControlCenterAccessibilityService.webScrollAtTop = atTop
        ControlCenterAccessibilityService.webScrollAtBottom = atBottom
    }

    @JavascriptInterface
    fun requestDismiss() {
        mainHandler.post {
            onDismissRequest?.invoke()
        }
    }
}

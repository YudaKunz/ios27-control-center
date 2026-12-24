package com.yudadev.ios27cc

import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import rikka.shizuku.Shizuku

object ShizukuHelper {

    private const val REQ_CODE = 2701
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var listenerRegistered = false

    @Volatile
    private var pendingCallback: ((Boolean) -> Unit)? = null

    private val permissionListener =
        Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
            if (requestCode == REQ_CODE) {
                val granted = grantResult == PackageManager.PERMISSION_GRANTED
                val cb = pendingCallback
                pendingCallback = null
                unregisterListenerSafely()
                mainHandler.post { cb?.invoke(granted) }
            }
        }

    fun isAvailable(): Boolean {
        return try {
            Shizuku.pingBinder()
        } catch (_: Throwable) {
            false
        }
    }

    fun hasPermission(): Boolean {
        return try {
            if (!Shizuku.pingBinder() || Shizuku.isPreV11()) {
                false
            } else {
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
            }
        } catch (_: Throwable) {
            false
        }
    }

    fun requestPermission(onResult: ((Boolean) -> Unit)? = null) {
        if (!isAvailable()) {
            onResult?.invoke(false)
            return
        }
        if (hasPermission()) {
            onResult?.invoke(true)
            return
        }
        try {
            pendingCallback = onResult
            if (!listenerRegistered) {
                Shizuku.addRequestPermissionResultListener(permissionListener)
                listenerRegistered = true
            }
            Shizuku.requestPermission(REQ_CODE)
        } catch (_: Throwable) {
            pendingCallback = null
            unregisterListenerSafely()
            onResult?.invoke(false)
        }
    }

    private fun unregisterListenerSafely() {
        if (!listenerRegistered) return
        try {
            Shizuku.removeRequestPermissionResultListener(permissionListener)
        } catch (_: Throwable) {
        }
        listenerRegistered = false
    }

    fun runCommand(command: String): Boolean {
        if (!hasPermission()) return false
        var proc: Process? = null
        return try {
            val method = Shizuku::class.java.getDeclaredMethod(
                "newProcess",
                Array<String>::class.java,
                Array<String>::class.java,
                String::class.java
            )
            method.isAccessible = true
            proc = method.invoke(null, arrayOf("sh", "-c", command), null, null) as? Process
                ?: return false
            try {
                proc.inputStream.use { it.readBytes() }
            } catch (_: Exception) {
            }
            try {
                proc.errorStream.use { it.readBytes() }
            } catch (_: Exception) {
            }
            proc.waitFor() == 0
        } catch (_: Throwable) {
            false
        } finally {
            try {
                proc?.destroy()
            } catch (_: Throwable) {
            }
        }
    }
}

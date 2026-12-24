package com.yudadev.ios27cc

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.Window
import android.webkit.JavascriptInterface
import android.widget.Toast
import org.json.JSONObject

class ControlCenterBridge(
    private val context: Context,
    private val windowProvider: (() -> Window?)? = null,
    private val onDismissRequest: (() -> Unit)? = null,
    private val onOpenSettings: (() -> Unit)? = null
) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private var torchEnabled = false
    private val backCameraId: String? by lazy {
        try {
            cameraManager.cameraIdList.firstOrNull { id ->
                val chars = cameraManager.getCameraCharacteristics(id)
                chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                    chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
            }
        } catch (_: Exception) {
            null
        }
    }

    @JavascriptInterface
    fun callBridge(action: String, value: String = "") {
        // CONN_ROUTE_V3
        val __connKey = ConnectivityController.normalizeKey(action)
        if (__connKey.isNotEmpty()) {
            ConnectivityController.toggle(context, __connKey)
            return
        }

        val normalizedAction = action.trim().lowercase()
        val normalizedValue = value.trim()

        mainHandler.post {
            when (normalizedAction) {
                "haptic", "vibrate" -> triggerHaptic()
                "flashlight", "torch" -> setFlashlight(normalizedValue)
                "brightness" -> setBrightness(normalizedValue)
                "volume" -> setVolume(normalizedValue)
                "rotation", "rotation_lock" -> toggleRotationLock(normalizedValue)
                "wifi" -> openWifiPanel()
                "bluetooth" -> safeStartActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                "airplane" -> safeStartActivity(Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS))
                "cellular", "data", "mobile_data" -> openInternetPanel()
                "dnd", "focus", "silent" -> toggleDndOrFocus(normalizedValue)
                "mirroring", "screen_mirroring", "cast" -> safeStartActivity(Intent(Settings.ACTION_CAST_SETTINGS))
                "camera" -> safeStartActivity(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
                "timer", "clock" -> safeStartActivity(Intent(AlarmClock.ACTION_SHOW_TIMERS))
                "calculator" -> openCalculator()
                "open_settings", "settings" -> {
                    if (onOpenSettings != null) {
                        onOpenSettings.invoke()
                    } else {
                        safeStartActivity(Intent(context, SettingsActivity::class.java))
                    }
                }
                "close", "dismiss" -> onDismissRequest?.invoke()
                "lock", "lock_screen" -> {
                    val svc = ControlCenterAccessibilityService.instance
                    if (svc != null) {
                        svc.performLockScreen()
                    } else {
                        toast("Aktifkan Aksesibilitas iOS 27 CC untuk kunci layar")
                        safeStartActivity(Intent(context, SettingsActivity::class.java))
                    }
                }
                "power" -> {
                    val svc = ControlCenterAccessibilityService.instance
                    if (svc != null) {
                        svc.performPowerDialog()
                    } else {
                        toast("Aktifkan Aksesibilitas untuk menu daya, membuka Setelan")
                        safeStartActivity(Intent(Settings.ACTION_SETTINGS))
                    }
                }
                "notifications" -> ControlCenterAccessibilityService.instance?.performNotifications()
                "quick_settings" -> ControlCenterAccessibilityService.instance?.performQuickSettings()
                "open_write_settings" -> openWriteSettingsPermission()
                else -> Unit
            }
        }
    }

    @JavascriptInterface
    fun postMessage(action: String, value: String = "") {
        callBridge(action, value)
    }

    @JavascriptInterface
    fun getState(): String {
        val json = JSONObject()
        try {
            val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            json.put("battery", bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY))
            json.put("torch", torchEnabled)
            val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            json.put("volume", (curVol * 100) / maxVol)
            val sysBright = try {
                Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
            } catch (_: Exception) {
                128
            }
            json.put("brightness", (sysBright * 100) / 255)
            val autoRotate = try {
                Settings.System.getInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION)
            } catch (_: Exception) {
                1
            }
            json.put("rotationLocked", autoRotate == 0)
            json.put("canWriteSettings", Settings.System.canWrite(context))
            json.put("accessibilityActive", ControlCenterAccessibilityService.instance != null)
        } catch (_: Exception) {
        }
        return json.toString()
    }

    private fun triggerHaptic() {
        val view = windowProvider?.invoke()?.decorView
        if (view != null) {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            return
        }
        try {
            @Suppress("DEPRECATION")
            val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createOneShot(18L, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(18L)
            }
        } catch (_: Exception) {
        }
    }

    private fun setFlashlight(value: String) {
        val id = backCameraId ?: run {
            toast("Flashlight tidak tersedia di perangkat ini")
            return
        }
        val enable = when (value.lowercase()) {
            "true", "1", "on", "yes" -> true
            "false", "0", "off", "no" -> false
            else -> !torchEnabled
        }
        try {
            cameraManager.setTorchMode(id, enable)
            torchEnabled = enable
            triggerHaptic()
        } catch (e: Exception) {
            toast("Gagal akses senter: ${e.localizedMessage}")
        }
    }

    private fun setBrightness(value: String) {
        val raw = value.toFloatOrNull() ?: return
        val normalized = (if (value.contains(".") && raw <= 1f) raw else raw / 100f)
            .coerceIn(0.02f, 1f)

        windowProvider?.invoke()?.let { w ->
            val lp = w.attributes
            lp.screenBrightness = normalized
            w.attributes = lp
        }

        if (Settings.System.canWrite(context)) {
            try {
                val sysVal = (normalized * 255).toInt().coerceIn(1, 255)
                Settings.System.putInt(
                    context.contentResolver,
                    Settings.System.SCREEN_BRIGHTNESS_MODE,
                    Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
                )
                Settings.System.putInt(
                    context.contentResolver,
                    Settings.System.SCREEN_BRIGHTNESS,
                    sysVal
                )
            } catch (_: Exception) {
            }
        }
    }

    private fun setVolume(value: String) {
        val raw = value.toFloatOrNull() ?: return
        val normalized = (if (value.contains(".") && raw <= 1f) raw else raw / 100f)
            .coerceIn(0f, 1f)
        try {
            val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val target = (normalized * max).toInt().coerceIn(0, max)
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
        } catch (_: Exception) {
        }
    }

    private fun toggleRotationLock(value: String) {
        if (!Settings.System.canWrite(context)) {
            toast("Izinkan Ubah setelan sistem untuk kunci rotasi otomatis")
            openWriteSettingsPermission()
            return
        }
        try {
            val lock = when (value.lowercase()) {
                "true", "1", "on", "locked" -> true
                "false", "0", "off", "unlocked" -> false
                else -> Settings.System.getInt(
                    context.contentResolver,
                    Settings.System.ACCELEROMETER_ROTATION,
                    1
                ) == 1
            }
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.ACCELEROMETER_ROTATION,
                if (lock) 0 else 1
            )
            triggerHaptic()
        } catch (_: Exception) {
            safeStartActivity(Intent(Settings.ACTION_DISPLAY_SETTINGS))
        }
    }

    private fun openWifiPanel() {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Intent(Settings.Panel.ACTION_WIFI)
        } else {
            Intent(Settings.ACTION_WIFI_SETTINGS)
        }
        safeStartActivity(intent)
    }

    private fun openInternetPanel() {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
        } else {
            Intent(Settings.ACTION_DATA_ROAMING_SETTINGS)
        }
        safeStartActivity(intent)
    }

    private fun toggleDndOrFocus(value: String) {
        if (!notificationManager.isNotificationPolicyAccessGranted) {
            toast("Izinkan akses Jangan Ganggu untuk kontrol Focus")
            safeStartActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            return
        }
        try {
            val active = value.lowercase() in listOf("true", "1", "on", "dnd", "sleep", "work", "personal")
            notificationManager.setInterruptionFilter(
                if (active) NotificationManager.INTERRUPTION_FILTER_PRIORITY
                else NotificationManager.INTERRUPTION_FILTER_ALL
            )
            triggerHaptic()
        } catch (_: Exception) {
        }
    }

    private fun openCalculator() {
        val intent = Intent.makeMainSelectorActivity(
            Intent.ACTION_MAIN,
            Intent.CATEGORY_APP_CALCULATOR
        )
        safeStartActivity(intent)
    }

    private fun openWriteSettingsPermission() {
        val intent = Intent(
            Settings.ACTION_MANAGE_WRITE_SETTINGS,
            Uri.parse("package:${context.packageName}")
        )
        safeStartActivity(intent)
    }

    private fun safeStartActivity(intent: Intent) {
        try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (_: Exception) {
            toast("Menu sistem tidak tersedia di perangkat ini")
        }
    }

    private fun toast(msg: String) {
        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
    }
}

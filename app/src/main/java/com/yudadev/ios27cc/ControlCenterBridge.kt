package com.yudadev.ios27cc

import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.webkit.JavascriptInterface
import android.widget.Toast
import org.json.JSONObject

class ControlCenterBridge(private val activity: Activity) {

    private val cameraManager = activity.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val audioManager = activity.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val notificationManager = activity.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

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
        val normalizedAction = action.trim().lowercase()
        val normalizedValue = value.trim()

        activity.runOnUiThread {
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
                "timer", "clock" -> openTimer()
                "calculator" -> openCalculator()
                "power", "settings" -> {
                    toast("Membuka Setelan (Android membatasi shutdown langsung tanpa root)")
                    safeStartActivity(Intent(Settings.ACTION_SETTINGS))
                }
                "open_write_settings" -> openWriteSettingsPermission()
                else -> Unit
            }
        }
    }

    // Alias jika JS memanggil window.AndroidBridge.postMessage(action, value)
    @JavascriptInterface
    fun postMessage(action: String, value: String = "") {
        callBridge(action, value)
    }

    @JavascriptInterface
    fun getState(): String {
        val json = JSONObject()
        try {
            val bm = activity.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            json.put("battery", bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY))
            json.put("torch", torchEnabled)
            val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            json.put("volume", (curVol * 100) / maxVol)
            val sysBright = try {
                Settings.System.getInt(activity.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
            } catch (_: Exception) {
                128
            }
            json.put("brightness", (sysBright * 100) / 255)
            val autoRotate = try {
                Settings.System.getInt(activity.contentResolver, Settings.System.ACCELEROMETER_ROTATION)
            } catch (_: Exception) {
                1
            }
            json.put("rotationLocked", autoRotate == 0)
            json.put("canWriteSettings", Settings.System.canWrite(activity))
        } catch (_: Exception) {
            // Kembalikan state parsial agar JS tidak crash
        }
        return json.toString()
    }

    private fun triggerHaptic() {
        activity.window.decorView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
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
        val normalized = (if (value.contains('.') && raw <= 1f) raw else raw / 100f)
            .coerceIn(0.02f, 1f)

        // Selalu update kecerahan jendela aplikasi langsung (tanpa perlu izin khusus)
        val lp = activity.window.attributes
        lp.screenBrightness = normalized
        activity.window.attributes = lp

        // Jika izin "Ubah setelan sistem" aktif, terapkan ke seluruh sistem MIUI
        if (Settings.System.canWrite(activity)) {
            try {
                val sysVal = (normalized * 255).toInt().coerceIn(1, 255)
                Settings.System.putInt(
                    activity.contentResolver,
                    Settings.System.SCREEN_BRIGHTNESS_MODE,
                    Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
                )
                Settings.System.putInt(
                    activity.contentResolver,
                    Settings.System.SCREEN_BRIGHTNESS,
                    sysVal
                )
            } catch (_: Exception) {
            }
        }
    }

    private fun setVolume(value: String) {
        val raw = value.toFloatOrNull() ?: return
        val normalized = (if (value.contains('.') && raw <= 1f) raw else raw / 100f)
            .coerceIn(0f, 1f)
        try {
            val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val target = (normalized * max).toInt().coerceIn(0, max)
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
        } catch (_: Exception) {
        }
    }

    private fun toggleRotationLock(value: String) {
        if (!Settings.System.canWrite(activity)) {
            toast("Izinkan 'Ubah setelan sistem' untuk kunci rotasi otomatis")
            openWriteSettingsPermission()
            return
        }
        try {
            val lock = when (value.lowercase()) {
                "true", "1", "on", "locked" -> true
                "false", "0", "off", "unlocked" -> false
                else -> Settings.System.getInt(
                    activity.contentResolver,
                    Settings.System.ACCELEROMETER_ROTATION,
                    1
                ) == 1
            }
            Settings.System.putInt(
                activity.contentResolver,
                Settings.System.ACCELEROMETER_ROTATION,
                if (lock) 0 else 1
            )
            triggerHaptic()
        } catch (_: Exception) {
            safeStartActivity(Intent(Settings.ACTION_DISPLAY_SETTINGS))
        }
    }

    private fun openWifiPanel() {
        // Android 10+ (MIUI 12) membatasi toggle Wi-Fi langsung; Settings.Panel menampilkan sheet mengambang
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

    private fun openTimer() {
        val intent = Intent(AlarmClock.ACTION_SHOW_TIMERS)
        safeStartActivity(intent)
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
            Uri.parse("package:${activity.packageName}")
        )
        safeStartActivity(intent)
    }

    private fun safeStartActivity(intent: Intent) {
        try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            activity.startActivity(intent)
        } catch (_: Exception) {
            toast("Menu sistem tidak tersedia di perangkat ini")
        }
    }

    private fun toast(msg: String) {
        Toast.makeText(activity, msg, Toast.LENGTH_SHORT).show()
    }
}

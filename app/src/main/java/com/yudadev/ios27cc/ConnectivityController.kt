package com.yudadev.ios27cc

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.ContentResolver
import android.content.Context
import android.content.res.Configuration
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.nfc.NfcAdapter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.telephony.TelephonyManager
import android.widget.Toast
import org.json.JSONObject
import java.io.File

object ConnectivityController {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var activeToast: Toast? = null
    private val suPaths = arrayOf(
        "/system/bin/su",
        "/system/xbin/su",
        "/sbin/su",
        "/vendor/bin/su",
        "/product/bin/su"
    )

    @Volatile
    private var rootChecked = false

    @Volatile
    private var rootAvailable = false

    fun normalizeKey(raw: String): String {
        val k = raw.trim().lowercase()
        return when {
            k.contains("airplane") || k.contains("pesawat") || k.contains("flight") -> "airplane"
            k.contains("hotspot") || k.contains("tether") || k.contains("penambatan") -> "hotspot"
            k.contains("wifi") || k.contains("wi-fi") || k.contains("wlan") -> "wifi"
            k.contains("bluetooth") || k == "bt" -> "bluetooth"
            k.contains("cellular") || k.contains("mobile") || k.contains("seluler") || k.contains("selular") || k.contains("data") -> "data"
            k.contains("location") || k.contains("lokasi") || k.contains("gps") -> "location"
            k.contains("vpn") -> "vpn"
            k.contains("nfc") -> "nfc"
            k.contains("airdrop") || k.contains("nearby") || k.contains("quickshare") || k.contains("mishare") -> "airdrop"
            k.contains("dark") || k.contains("gelap") -> "dark_mode"
            k.contains("saver") || k.contains("hemat") -> "battery_saver"
            k.contains("sync") || k.contains("sinkron") -> "sync"
            else -> ""
        }
    }

    @Suppress("DEPRECATION")
    fun getStateJson(context: Context): String {
        val appCtx = context.applicationContext
        val cr = appCtx.contentResolver
        val obj = JSONObject()

        obj.put("wifi", isWifiOn(appCtx))
        obj.put("airplane", isAirplaneOn(cr))
        obj.put("data", isMobileDataOn(appCtx, cr))
        obj.put("bluetooth", isBluetoothOn(appCtx))
        obj.put("hotspot", isHotspotOn(appCtx))
        obj.put("location", isLocationOn(appCtx, cr))
        obj.put("vpn", isVpnOn(appCtx))
        obj.put("nfc", isNfcOn(appCtx))
        obj.put("sync", ContentResolver.getMasterSyncAutomatically())
        obj.put("battery_saver", isBatterySaverOn(cr))
        obj.put("dark_mode", isDarkModeOn(appCtx))
        obj.put("airdrop", false)
        obj.put("accessibility_ready", ControlCenterAccessibilityService.instance != null)
        return obj.toString()
    }

    fun getFeatureState(context: Context, key: String): Boolean {
        val appCtx = context.applicationContext
        val cr = appCtx.contentResolver
        return when (key) {
            "wifi" -> isWifiOn(appCtx)
            "airplane" -> isAirplaneOn(cr)
            "data" -> isMobileDataOn(appCtx, cr)
            "bluetooth" -> isBluetoothOn(appCtx)
            "hotspot" -> isHotspotOn(appCtx)
            "location" -> isLocationOn(appCtx, cr)
            "vpn" -> isVpnOn(appCtx)
            "nfc" -> isNfcOn(appCtx)
            "sync" -> ContentResolver.getMasterSyncAutomatically()
            "battery_saver" -> isBatterySaverOn(cr)
            "dark_mode" -> isDarkModeOn(appCtx)
            else -> false
        }
    }

    fun toggle(context: Context, rawKey: String, onStateSync: (() -> Unit)? = null) {
        val key = normalizeKey(rawKey)
        if (key.isEmpty()) return
        val appCtx = context.applicationContext
        val currentOn = getFeatureState(appCtx, key)
        val targetOn = !currentOn

        // 1. API Native langsung (0ms, tanpa menggerakkan UI sistem)
        if (tryDirectNativeToggle(appCtx, key, targetOn)) {
            scheduleBroadcastSync(onStateSync)
            return
        }

        // 2. Root shell bila perangkat di-root (0ms, senyap)
        if (hasSuBinary()) {
            val cmd = buildRootCommand(key, targetOn)
            if (cmd != null) {
                Thread {
                    val ok = execSu(cmd)
                    if (ok) {
                        scheduleBroadcastSync(onStateSync)
                    } else {
                        mainHandler.post { notifyBlockedSilentToggle(appCtx, key, onStateSync) }
                    }
                }.start()
                return
            }
        }

        // 3. WRITE_SECURE_SETTINGS bila izin diberikan sekali via ADB (0ms, senyap)
        if (trySecureSettingsToggle(appCtx, key, targetOn)) {
            scheduleBroadcastSync(onStateSync)
            return
        }

        // 4. Tidak pernah membuka Quick Settings / panel sistem otomatis
        notifyBlockedSilentToggle(appCtx, key, onStateSync)
    }

    private fun notifyBlockedSilentToggle(
        context: Context,
        key: String,
        onStateSync: (() -> Unit)?
    ) {
        val msg = when (key) {
            "location" -> "Lokasi butuh izin ADB WRITE_SECURE_SETTINGS agar bisa diubah diam-diam"
            "battery_saver" -> "Hemat Daya butuh izin ADB WRITE_SECURE_SETTINGS agar bisa diubah diam-diam"
            "dark_mode" -> "Mode Gelap butuh izin ADB WRITE_SECURE_SETTINGS agar bisa diubah diam-diam"
            "bluetooth" -> "Bluetooth di Android 13+ diblokir tanpa Root atau Shizuku"
            else -> "${featureLabel(key)} diblokir Android 10+ untuk diubah diam-diam tanpa Root atau Shizuku"
        }
        activeToast?.cancel()
        activeToast = Toast.makeText(context, msg, Toast.LENGTH_SHORT).also { it.show() }
        onStateSync?.invoke()
        ControlCenterAccessibilityService.instance?.pushConnectivityState()
    }

    private fun featureLabel(key: String): String = when (key) {
        "wifi" -> "Wi-Fi"
        "airplane" -> "Mode Pesawat"
        "data" -> "Data Seluler"
        "hotspot" -> "Hotspot"
        "vpn" -> "VPN"
        "nfc" -> "NFC"
        "airdrop" -> "Berbagi Cepat"
        else -> key
    }

    private fun scheduleBroadcastSync(onStateSync: (() -> Unit)?) {
        val push = {
            onStateSync?.invoke()
            ControlCenterAccessibilityService.instance?.pushConnectivityState()
        }
        mainHandler.postDelayed({ push() }, 160L)
        mainHandler.postDelayed({ push() }, 500L)
        mainHandler.postDelayed({ push() }, 1050L)
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun tryDirectNativeToggle(context: Context, key: String, targetOn: Boolean): Boolean {
        return try {
            when (key) {
                "sync" -> {
                    ContentResolver.setMasterSyncAutomatically(targetOn)
                    true
                }
                "bluetooth" -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        false
                    } else {
                        val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
                        val adapter = bm?.adapter ?: BluetoothAdapter.getDefaultAdapter() ?: return false
                        if (targetOn) adapter.enable() else adapter.disable()
                    }
                }
                "wifi" -> {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                        val wm = context.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return false
                        wm.setWifiEnabled(targetOn)
                    } else {
                        false
                    }
                }
                else -> false
            }
        } catch (_: SecurityException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    @Suppress("DEPRECATION")
    private fun trySecureSettingsToggle(context: Context, key: String, targetOn: Boolean): Boolean {
        return try {
            val cr = context.contentResolver
            when (key) {
                "location" -> {
                    val mode = if (targetOn) Settings.Secure.LOCATION_MODE_HIGH_ACCURACY else Settings.Secure.LOCATION_MODE_OFF
                    Settings.Secure.putInt(cr, Settings.Secure.LOCATION_MODE, mode)
                }
                "battery_saver" -> {
                    Settings.Global.putInt(cr, "low_power", if (targetOn) 1 else 0)
                }
                "dark_mode" -> {
                    Settings.Secure.putInt(cr, "ui_night_mode", if (targetOn) 2 else 1)
                }
                else -> false
            }
        } catch (_: SecurityException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    private fun buildRootCommand(key: String, targetOn: Boolean): String? {
        val stateWord = if (targetOn) "enable" else "disable"
        val flagInt = if (targetOn) "1" else "0"
        val boolWord = if (targetOn) "true" else "false"
        return when (key) {
            "wifi" -> "svc wifi $stateWord"
            "data" -> "svc data $stateWord"
            "bluetooth" -> "svc bluetooth $stateWord"
            "nfc" -> "svc nfc $stateWord"
            "location" -> if (targetOn) {
                "settings put secure location_mode 3"
            } else {
                "settings put secure location_mode 0"
            }
            "airplane" -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    "cmd connectivity airplane-mode $stateWord"
                } else {
                    "settings put global airplane_mode_on $flagInt && am broadcast -a android.intent.action.AIRPLANE_MODE --ez state $boolWord"
                }
            }
            "battery_saver" -> "settings put global low_power $flagInt"
            "dark_mode" -> "settings put secure ui_night_mode ${if (targetOn) 2 else 1}"
            else -> null
        }
    }

    private fun hasSuBinary(): Boolean {
        if (rootChecked) return rootAvailable
        rootChecked = true
        rootAvailable = suPaths.any { path ->
            try {
                val f = File(path)
                f.exists() && f.canExecute()
            } catch (_: Exception) {
                false
            }
        }
        return rootAvailable
    }

    private fun execSu(command: String): Boolean {
        return try {
            val proc = Runtime.getRuntime().exec(arrayOf("su", "-c", command))
            proc.waitFor() == 0
        } catch (_: Exception) {
            false
        }
    }

    private fun isWifiOn(context: Context): Boolean {
        return try {
            val wm = context.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            wm?.isWifiEnabled == true
        } catch (_: Exception) {
            false
        }
    }

    private fun isAirplaneOn(cr: ContentResolver): Boolean {
        return try {
            Settings.Global.getInt(cr, Settings.Global.AIRPLANE_MODE_ON, 0) != 0
        } catch (_: Exception) {
            false
        }
    }

    @SuppressLint("MissingPermission")
    private fun isMobileDataOn(context: Context, cr: ContentResolver): Boolean {
        if (isAirplaneOn(cr)) return false
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
                if (tm != null) {
                    return tm.isDataEnabled
                }
            }
        } catch (_: SecurityException) {
        } catch (_: Exception) {
        }
        return try {
            Settings.Global.getInt(cr, "mobile_data", 0) != 0
        } catch (_: Exception) {
            false
        }
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun isBluetoothOn(context: Context): Boolean {
        return try {
            val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val adapter = bm?.adapter ?: BluetoothAdapter.getDefaultAdapter()
            adapter?.isEnabled == true
        } catch (_: SecurityException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    private fun isHotspotOn(context: Context): Boolean {
        return try {
            val wm = context.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return false
            val m = wm.javaClass.getDeclaredMethod("getWifiApState")
            m.isAccessible = true
            val state = m.invoke(wm) as? Int ?: return false
            state == 13 || state == 12
        } catch (_: Exception) {
            false
        }
    }

    @Suppress("DEPRECATION")
    private fun isLocationOn(context: Context, cr: ContentResolver): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
                lm?.isLocationEnabled == true
            } else {
                Settings.Secure.getInt(cr, Settings.Secure.LOCATION_MODE, 0) != 0
            }
        } catch (_: Exception) {
            false
        }
    }

    @Suppress("DEPRECATION")
    private fun isVpnOn(context: Context): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val active = cm.activeNetwork
                if (active != null && cm.getNetworkCapabilities(active)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true) {
                    return true
                }
            }
            cm.allNetworks.any { net ->
                cm.getNetworkCapabilities(net)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun isNfcOn(context: Context): Boolean {
        return try {
            NfcAdapter.getDefaultAdapter(context)?.isEnabled == true
        } catch (_: Exception) {
            false
        }
    }

    private fun isBatterySaverOn(cr: ContentResolver): Boolean {
        return try {
            Settings.Global.getInt(cr, "low_power", 0) != 0
        } catch (_: Exception) {
            false
        }
    }

    private fun isDarkModeOn(context: Context): Boolean {
        val uiMode = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return uiMode == Configuration.UI_MODE_NIGHT_YES
    }
}

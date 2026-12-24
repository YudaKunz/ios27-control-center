package com.yudadev.ios27cc

import android.content.Context

object ControlCenterPrefs {
    private const val PREF_NAME = "ios27cc_prefs"
    private const val KEY_EDGE_TRIGGER = "edge_trigger_enabled"
    private const val KEY_TRIGGER_WIDTH_DP = "trigger_width_dp"
    private const val KEY_SHOW_TRIGGER_HINT = "show_trigger_hint"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun isEdgeTriggerEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_EDGE_TRIGGER, true)

    fun setEdgeTriggerEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_EDGE_TRIGGER, enabled).apply()
    }

    fun getTriggerWidthDp(context: Context): Int =
        prefs(context).getInt(KEY_TRIGGER_WIDTH_DP, 110)

    fun setTriggerWidthDp(context: Context, widthDp: Int) {
        prefs(context).edit().putInt(KEY_TRIGGER_WIDTH_DP, widthDp.coerceIn(60, 180)).apply()
    }

    fun isTriggerHintVisible(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SHOW_TRIGGER_HINT, true)

    fun setTriggerHintVisible(context: Context, visible: Boolean) {
        prefs(context).edit().putBoolean(KEY_SHOW_TRIGGER_HINT, visible).apply()
    }
}

object CcDiagnostics {
    @Volatile var indexFound: Boolean = false
    @Volatile var assetSizeBytes: Long = 0L
    @Volatile var lastStatus: String = "Belum dimuat"
    @Volatile var lastError: String = "Tidak ada error"

    fun appendError(msg: String) {
        lastError = if (lastError == "Tidak ada error") {
            msg
        } else {
            val combined = "$msg\n$lastError"
            combined.take(1200)
        }
        lastStatus = "Error terdeteksi"
    }

    fun clearErrors() {
        lastError = "Tidak ada error"
    }
}

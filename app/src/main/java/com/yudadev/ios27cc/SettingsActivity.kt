package com.yudadev.ios27cc

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

class SettingsActivity : AppCompatActivity() {

    private lateinit var accBadge: TextView
    private lateinit var overlayBadge: TextView
    private lateinit var writeBadge: TextView
    private lateinit var dndBadge: TextView
    private lateinit var batteryBadge: TextView
    private lateinit var diagText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }

        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#0B1020"))
            isFillViewport = true
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(22), dp(18), dp(36))
        }
        scroll.addView(root)

        ViewCompat.setOnApplyWindowInsetsListener(scroll) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        // Header
        root.addView(TextView(this).apply {
            text = "Pengaturan iOS 27 CC"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
            typeface = Typeface.DEFAULT_BOLD
        })
        root.addView(TextView(this).apply {
            text = "Aktifkan Aksesibilitas & izin latar belakang MIUI 12 agar pusat kontrol siap digeser dari pojok kanan atas."
            setTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(0, dp(6), 0, dp(18))
        })

        // Section 1: Aksesibilitas & Latar Belakang
        root.addView(sectionHeader("LAYANAN LATAR BELAKANG"))

        val accCard = makeCard()
        accBadge = addStatusRow(
            accCard,
            "Layanan Aksesibilitas",
            "Wajib agar bisa berjalan di latar belakang & menangkap geseran kanan atas."
        )
        accCard.addView(makeActionButton("Buka Pengaturan Aksesibilitas", "#0A84FF") {
            safeStart(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        root.addView(accCard)

        val triggerCard = makeCard()
        val edgeSwitch = SwitchCompat(this).apply {
            text = "Aktifkan geser pojok kanan atas"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            isChecked = ControlCenterPrefs.isEdgeTriggerEnabled(this@SettingsActivity)
            setOnCheckedChangeListener { _, checked ->
                ControlCenterPrefs.setEdgeTriggerEnabled(this@SettingsActivity, checked)
                ControlCenterAccessibilityService.instance?.reloadTriggerFromPrefs()
            }
        }
        triggerCard.addView(edgeSwitch)

        val hintSwitch = SwitchCompat(this).apply {
            text = "Tampilkan garis bantu biru tipis di kanan atas"
            setTextColor(Color.parseColor("#CBD5E1"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(0, dp(8), 0, dp(8))
            isChecked = ControlCenterPrefs.isTriggerHintVisible(this@SettingsActivity)
            setOnCheckedChangeListener { _, checked ->
                ControlCenterPrefs.setTriggerHintVisible(this@SettingsActivity, checked)
                ControlCenterAccessibilityService.instance?.reloadTriggerFromPrefs()
            }
        }
        triggerCard.addView(hintSwitch)

        val widthRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4), 0, dp(8))
        }
        val widths = listOf("Kecil (72dp)" to 72, "Sedang (110dp)" to 110, "Lebar (150dp)" to 150)
        for ((label, widthVal) in widths) {
            widthRow.addView(
                makeSmallButton(label) {
                    ControlCenterPrefs.setTriggerWidthDp(this, widthVal)
                    ControlCenterAccessibilityService.instance?.reloadTriggerFromPrefs()
                    toast("Lebar area geser: ${widthVal}dp")
                },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(6)
                }
            )
        }
        triggerCard.addView(widthRow)

        triggerCard.addView(makeActionButton("Uji Pusat Kontrol (Overlay)", "#22C55E") {
            val svc = ControlCenterAccessibilityService.instance
            if (svc != null) {
                svc.showOverlay()
            } else {
                toast("Aktifkan Layanan Aksesibilitas iOS 27 CC terlebih dahulu")
            }
        })
        root.addView(triggerCard)

        // Section 2: Izin MIUI 12
        root.addView(sectionHeader("IZIN SISTEM & MIUI 12 (REDMI NOTE 8)"))

        val permCard = makeCard()
        overlayBadge = addStatusRow(
            permCard,
            "Tampilkan di Atas Aplikasi Lain",
            "Fallback izin overlay sistem."
        )
        permCard.addView(makeActionButton("Atur Izin Overlay", "#334155") {
            safeStart(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        })

        writeBadge = addStatusRow(
            permCard,
            "Ubah Setelan Sistem",
            "Agar slider Brightness & Kunci Rotasi bekerja global."
        )
        permCard.addView(makeActionButton("Atur Ubah Setelan Sistem", "#334155") {
            safeStart(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")))
        })

        dndBadge = addStatusRow(
            permCard,
            "Akses Jangan Ganggu (Focus)",
            "Agar mode Focus dapat mengatur DND Android."
        )
        permCard.addView(makeActionButton("Atur Akses DND", "#334155") {
            safeStart(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
        })

        batteryBadge = addStatusRow(
            permCard,
            "Bebas Pembatasan Baterai",
            "Mencegah MIUI mematikan layanan aksesibilitas saat idle."
        )
        permCard.addView(makeActionButton("Matikan Penghemat Baterai", "#334155") {
            requestIgnoreBattery()
        })

        permCard.addView(makeActionButton("Buka Perizinan Lainnya MIUI (Autostart & Pop-up)", "#7C3AED") {
            openMiuiPermissions()
        })
        root.addView(permCard)

        // Section 3: Diagnostik WebView / Black Screen
        root.addView(sectionHeader("DIAGNOSTIK LAYAR HITAM & WEBVIEW"))

        val diagCard = makeCard()
        diagText = TextView(this).apply {
            setTextColor(Color.parseColor("#E2E8F0"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setLineSpacing(dp(2).toFloat(), 1f)
            setPadding(0, 0, 0, dp(10))
        }
        diagCard.addView(diagText)

        diagCard.addView(makeActionButton("Buka Tampilan Layar Penuh", "#0A84FF") {
            startActivity(Intent(this, MainActivity::class.java))
        })
        diagCard.addView(makeActionButton("Salin Log Diagnostik", "#475569") {
            val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cb.setPrimaryClip(ClipData.newPlainText("iOS27CC Diagnostik", diagText.text))
            toast("Log disalin ke clipboard")
        })
        root.addView(diagCard)

        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        refreshStatuses()
    }

    private fun refreshStatuses() {
        val accActive = isAccessibilityEnabled()
        updateBadge(accBadge, accActive, if (accActive) "AKTIF" else "NONAKTIF")

        val overlayOk = Settings.canDrawOverlays(this)
        updateBadge(overlayBadge, overlayOk, if (overlayOk) "DIIZINKAN" else "BELUM")

        val writeOk = Settings.System.canWrite(this)
        updateBadge(writeBadge, writeOk, if (writeOk) "DIIZINKAN" else "BELUM")

        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val dndOk = nm.isNotificationPolicyAccessGranted
        updateBadge(dndBadge, dndOk, if (dndOk) "DIIZINKAN" else "BELUM")

        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        val batOk = pm.isIgnoringBatteryOptimizations(packageName)
        updateBadge(batteryBadge, batOk, if (batOk) "BEBAS" else "DIBATASI")

        diagText.text = buildString {
            appendLine("Service Instance: ${if (ControlCenterAccessibilityService.instance != null) "Berjalan" else "Belum terhubung"}")
            appendLine("index.html ditemukan: ${if (CcDiagnostics.indexFound) "YA" else "TIDAK"} (${CcDiagnostics.assetSizeBytes} byte)")
            appendLine("Status render: ${CcDiagnostics.lastStatus}")
            append("Log error terakhir:\n${CcDiagnostics.lastError}")
        }
    }

    private fun isAccessibilityEnabled(): Boolean {
        if (ControlCenterAccessibilityService.instance != null) return true
        val enabled = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val targetShort = "$packageName/.ControlCenterAccessibilityService"
        val targetFull = "$packageName/${ControlCenterAccessibilityService::class.java.name}"
        return enabled.split(":").any {
            it.equals(targetShort, ignoreCase = true) || it.equals(targetFull, ignoreCase = true)
        }
    }

    @SuppressLint("BatteryLife")
    private fun requestIgnoreBattery() {
        val intent = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:$packageName")
        )
        try {
            startActivity(intent)
        } catch (_: Exception) {
            safeStart(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    private fun openMiuiPermissions() {
        val miuiIntent = Intent("miui.intent.action.APP_PERM_EDITOR").apply {
            setClassName(
                "com.miui.securitycenter",
                "com.miui.permcenter.permissions.PermissionsEditorActivity"
            )
            putExtra("extra_pkgname", packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            startActivity(miuiIntent)
        } catch (_: Exception) {
            safeStart(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:$packageName")
                )
            )
        }
    }

    private fun sectionHeader(title: String): TextView = TextView(this).apply {
        text = title
        setTextColor(Color.parseColor("#38BDF8"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        typeface = Typeface.DEFAULT_BOLD
        setPadding(dp(4), dp(10), 0, dp(8))
    }

    private fun makeCard(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(14), dp(16), dp(14))
        background = GradientDrawable().apply {
            cornerRadius = dp(18).toFloat()
            setColor(Color.parseColor("#162036"))
            setStroke(dp(1), Color.parseColor("#2A3B5C"))
        }
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            bottomMargin = dp(14)
        }
    }

    private fun addStatusRow(parent: LinearLayout, title: String, subtitle: String): TextView {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, dp(6))
        }
        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        textCol.addView(TextView(this).apply {
            text = title
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
        })
        textCol.addView(TextView(this).apply {
            text = subtitle
            setTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        })
        row.addView(textCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val badge = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(10), dp(4), dp(10), dp(4))
        }
        row.addView(badge, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = dp(8) })
        parent.addView(row)
        return badge
    }

    private fun updateBadge(badge: TextView, ok: Boolean, textLabel: String) {
        badge.text = textLabel
        badge.setTextColor(Color.WHITE)
        badge.background = GradientDrawable().apply {
            cornerRadius = dp(10).toFloat()
            setColor(Color.parseColor(if (ok) "#16A34A" else "#DC2626"))
        }
    }

    private fun makeActionButton(label: String, hexColor: String, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(11), dp(12), dp(11))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(Color.parseColor(hexColor))
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(6)
                bottomMargin = dp(4)
            }
            setOnClickListener { onClick() }
        }

    private fun makeSmallButton(label: String, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            gravity = Gravity.CENTER
            setPadding(dp(6), dp(8), dp(6), dp(8))
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(Color.parseColor("#243452"))
            }
            setOnClickListener { onClick() }
        }

    private fun safeStart(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: Exception) {
            toast("Menu pengaturan tidak tersedia di perangkat ini")
        }
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
}

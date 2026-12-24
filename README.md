# iOS 27 Control Center for Android

[![Build & Release APK](https://github.com/YudaKunz/ios27-control-center/actions/workflows/build-apk.yml/badge.svg)](https://github.com/YudaKunz/ios27-control-center/actions/workflows/build-apk.yml)
[![Latest Release](https://img.shields.io/github/v/release/YudaKunz/ios27-control-center?label=release&color=0a84ff)](https://github.com/YudaKunz/ios27-control-center/releases/latest)
![Android 7.0+](https://img.shields.io/badge/Android-7.0%2B-30d158)
![MIUI 12](https://img.shields.io/badge/Tested%20on-Redmi%20Note%208%20%2F%20MIUI%2012-ff9f0a)

Pusat kontrol bergaya **iOS 27 Liquid Glass** untuk Android yang menggabungkan antarmuka HTML/CSS/JS ringan (`100% offline`) dengan **Kotlin Accessibility Service** native. Dirancang dan diuji agar ringan berjalan 60fps di **Redmi Note 8 (Snapdragon 665 / Adreno 610, MIUI 12)**.

---

## Fitur Utama

- **Tata Letak 3 Halaman + Jump Rail Kanan**
  - **Favorit:** Kartu konektivitas 2×2 (Mode Pesawat, AirDrop, Wi-Fi, klaster mini), kartu Now Playing, Kunci Rotasi, Mode Hening, pill Focus, slider Kecerahan & Volume vertikal, Senter, Timer, Kalkulator, Kamera, Pencerminan Layar, dan Pindai QR.
  - **Media & Audio:** Kontrol pemutaran diperluas, slider progres, pemilihan output audio, dan daftar uji pemutaran.
  - **Konektivitas:** Daftar toggle lengkap (Pesawat, Data Seluler, Wi-Fi, Bluetooth, AirDrop, Hotspot, VPN) serta pintasan Kunci Layar dan Setelan.
- **Layanan Latar Belakang (`AccessibilityService`)**
  - Pre-warm WebView satu kali agar langsung tampil tanpa jeda *cold-start* setiap kali digeser.
  - Overlay **full-screen edge-to-edge** menembus area notch dan navigation bar.
  - **Animasi slide mengikuti jari** dari area tepi kanan atas dengan kurva deselerasi halus, efek *rubber-band* ringan, dan tarik ke atas di garis *home indicator* untuk menutup.
- **Optimasi Performa 60fps**
  - Menghapus tumpukan `backdrop-filter` GPU berlapis agar lancar di GPU kelas menengah (Adreno 610).
  - Seluruh aset dan ikon menggunakan SVG inline (tanpa CDN atau dependensi internet).
- **Bridge Hardware Native (`ControlCenterBridge.kt`)**
  - Sinkronisasi baterai, kecerahan sistem, volume media, senter (`CameraManager`), kunci rotasi, mode Focus/DND, kamera, timer, kalkulator, panel Wi-Fi/Data (`Settings.Panel`), kunci layar, dan dialog daya Android.
- **Menu Pengaturan & Diagnostik (`SettingsActivity.kt`)**
  - Status izin langsung (Aksesibilitas, Overlay, Ubah Setelan Sistem, DND, Penghemat Baterai).
  - Pengaturan area geser kanan atas (lebar `72dp` / `110dp` / `150dp` dan garis bantu biru).
  - Panel diagnostik WebView + salin log untuk mempermudah pelacakan error.

---

## Unduh & Instalasi (Redmi Note 8 / MIUI 12)

1. Unduh **`iOS27-ControlCenter-v<versi>-release.apk`** dari halaman [Releases terbaru](https://github.com/YudaKunz/ios27-control-center/releases/latest).
   *(Gunakan varian `-debug.apk` hanya jika ingin debugging via `chrome://inspect`.)*
2. Instal APK lalu buka aplikasi **iOS 27 CC**.
3. Ketuk ikon roda gigi di kiri atas (sebelah tombol `+`) untuk membuka **Pengaturan iOS 27 CC**, lalu aktifkan:
   - **Layanan Aksesibilitas:** *Pengaturan Aksesibilitas* → *Layanan yang diunduh* → **iOS 27 Control Center** → aktifkan.
   - **Bebas Pembatasan Baterai:** pilih *Tanpa pembatasan*.
   - **Perizinan Lainnya MIUI:** aktifkan **Mulai otomatis (Autostart)** dan **Tampilkan jendela pop-up saat berjalan di latar belakang**.
   - **Ubah Setelan Sistem:** izinkan agar slider kecerahan global & kunci rotasi aktif.
   - **Akses Jangan Ganggu & Kamera:** izinkan saat pertama kali menekan tombol Focus atau Kamera/QR.
4. Setelah memperbarui APK dari versi lama, matikan lalu aktifkan kembali saklar **Aksesibilitas** agar layanan memuat instance pre-warm terbaru.

---

## Cara Menggunakan

- **Buka Control Center:** geser ke bawah dari tepi **pojok kanan atas** (area garis biru tipis).
- **Pindah Halaman:** geser vertikal di layar utama atau ketuk ikon di **jump rail** sisi kanan (`♥`, `♫`, `((•))`).
- **Tutup:** geser ke atas dari garis *home indicator* di bagian bawah layar atau tekan tombol **Back**.
- **Mode Edit:** ketuk tombol **`+`** di kiri atas untuk menambah/mengatur slot pintasan tambahan.

---

## Keterbatasan Sistem (Non-Root)

Pada Android 10+ / MIUI 12 tanpa root, aplikasi pihak ketiga dibatasi sehingga:
- **Wi-Fi & Data Seluler** membuka panel sistem mengambang (`Settings.Panel`) alih-alih mematikan radio secara senyap.
- **Kunci Layar & Menu Daya** dijalankan melalui `AccessibilityService` (`GLOBAL_ACTION_LOCK_SCREEN` dan `GLOBAL_ACTION_POWER_DIALOG`).

---

## Struktur Proyek

```text
ios27-control-center/
├── .github/workflows/build-apk.yml       # Build & upload APK otomatis ke Releases sesuai versionName
├── app/
│   ├── build.gradle.kts                  # Sumber versi tunggal (versionCode & versionName)
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── assets/index.html             # UI iOS 27 Liquid Glass (100% offline, ES5)
│       ├── java/com/yudadev/ios27cc/
│       │   ├── MainActivity.kt
│       │   ├── SettingsActivity.kt
│       │   ├── ControlCenterAccessibilityService.kt
│       │   ├── ControlCenterBridge.kt
│       │   ├── ControlCenterPrefs.kt
│       │   └── WebViewFactory.kt
│       └── res/
│           ├── drawable/ic_launcher.xml
│           ├── values/{strings,themes}.xml
│           └── xml/accessibility_service_config.xml
└── push-github.fish                      # Skrip push & rilis otomatis (fish shell)
```

---

## Build & Rilis Otomatis

Build APK dijalankan di cloud melalui **GitHub Actions** (`ubuntu-latest`, JDK 17, Gradle 8.9) — tidak memerlukan Android Studio lokal.

Untuk merilis versi baru:
1. Naikkan `versionCode` dan `versionName` di `app/build.gradle.kts`.
2. Jalankan:
   ```fish
   ./push-github.fish "release: deskripsi perubahan"
   ```
3. GitHub Actions otomatis membuat APK bernama `iOS27-ControlCenter-v<versionName>-release.apk` & `-debug.apk` lalu memublikasikannya ke tag `v<versionName>` di GitHub Releases.

---

## Riwayat Versi

- **`v1.1.0`** *(versionCode 2)*
  - Pre-warm WebView di `ControlCenterAccessibilityService` untuk menghilangkan jeda buka pertama.
  - Optimasi render 60fps untuk Snapdragon 665 / Adreno 610 (tanpa tumpukan `backdrop-filter`).
  - Overlay full-screen edge-to-edge dengan animasi slide mengikuti jari dan gesture tutup dari bawah.
  - Integrasi tombol pengaturan ke top-bar kaca dan modal Daya.
  - Workflow GitHub Actions otomatis membaca `versionName` & `versionCode` dan mengunggah APK berversi.
- **`v1.0.0-alpha`** *(versionCode 1)*
  - Rilis awal antarmuka iOS 27 Control Center WebView, perbaikan `index.html` 0-byte, dan penambahan layanan Aksesibilitas beserta menu pengaturan MIUI 12.

---

## Pengembang & Lisensi

Dikembangkan oleh **Yuda Dev Software** ([`@YudaKunz`](https://github.com/YudaKunz)).  
Didistribusikan di bawah lisensi **MIT** *(catatan: tambahkan file `LICENSE` di root repo jika belum ada)*.

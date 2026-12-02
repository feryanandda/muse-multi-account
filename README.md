# Muse Multi-Account

Satu aplikasi Android untuk membuka banyak akun Muse (muse.ai) sekaligus. Tiap akun login sendiri-sendiri dan loginnya tidak saling menimpa.

## Fitur

- **Banyak akun, login terpisah.** Tiap akun jalan di proses dan folder data WebView sendiri, jadi cookie tidak saling timpa.
- **Sampai 10 akun.** Menu utama mulai kosong, semua akun ditambah sendiri.
- **Nama akun bebas.** Tahan lama kartu akun untuk ganti nama.
- **Pindah akun tanpa balik ke menu.** Tombol nama akun di dalam sesi; tahan lalu seret untuk memindahkannya. Posisi tersimpan, juga saat HP diputar.
- **Hapus akun.** Tombol × di kartu akun. Sesi login ikut terhapus dan tidak bisa dibatalkan.
- **Enter = baris baru** (bisa dimatikan di Pengaturan). Pesan dikirim lewat tombol kirim di layar.
- **Notifikasi saat Muse selesai menjawab**, per akun (judul = nama akun, isi = cuplikan jawaban, ketuk untuk membuka akun itu).
- **Upload file** lewat tombol + di chat.
- **Download file apa saja**, termasuk lampiran blob:/data:, ke folder Downloads.
- **Layar penuh (edge-to-edge)** yang aman untuk notch, navigation bar, dan keyboard.
- **Halaman error + tombol "Coba lagi"** kalau koneksi putus.

## Cara pakai

1. Menu utama: ketuk **+ Tambah akun Muse**, isi nama, ketuk **Tambah & buka**, lalu login seperti biasa.
2. Pindah akun: ketuk tombol nama akun di layar, pilih akun lain.
3. Agar notifikasi tetap jalan, keluar dari akun dengan tombol **Home**, bukan **Back**. Back di halaman awal menutup sesi akun itu.

## Build

Build otomatis jalan di GitHub Actions (`Build Muse Multi-Account APK`) setiap push ke `main`. Push tag `v*` untuk menerbitkan APK ke Releases.

Tanpa secrets, APK ditandatangani debug key. Untuk update tanpa uninstall, isi Secrets repo:
`ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`.

Build lokal: Android Studio, atau `gradle assembleRelease` (Java 17 + Android SDK 35).

## Struktur

| File | Isinya |
| --- | --- |
| `AndroidManifest.xml` | Launcher + 10 activity akun (satu proses per akun) |
| `MuseApplication.kt` | Atur folder data WebView per proses, sebelum WebView dibuat |
| `AccountRegistry.kt` | Daftar 10 slot, alamat awal Muse (`START_URL`) |
| `Slots.kt` | `Acc0`..`Acc9`, satu subclass per slot |
| `Store.kt` | Daftar akun, pengaturan, penghapusan data akun (file JSON, aman lintas proses) |
| `MainActivity.kt` | Menu utama |
| `MuseActivity.kt` | Layar akun: WebView, tombol pindah akun, notifikasi, unduhan, upload |
| `Notifier.kt` / `Downloads.kt` | Notifikasi dan penyimpanan file ke Downloads |

## Batasan

- **Maksimal 10 akun.** Android tidak bisa menambah proses baru saat jalan. Untuk lebih, tambah slot di `AccountRegistry.kt`, `Slots.kt`, dan manifest.
- **Android 9 ke atas.** Di Android 9, unduhan blob:/data: disimpan ke `Android/data/<paket>/files/Download`.
- **Deteksi "selesai menjawab" menebak** dari tombol Stop di halaman muse.ai (lihat `POLL_JS` di `MuseActivity.kt`). Kalau tampilan Muse berubah, selector di situ perlu disesuaikan.
- **Notifikasi hanya jalan selama proses akun hidup.** Android bisa mematikan proses di latar belakang untuk menghemat baterai/RAM.
- **Makan RAM.** Sekitar 80–150 MB per akun yang terbuka.
- **Bukan aplikasi resmi Muse.** Kalau Muse mengubah sistem login, sesi bisa ter-logout.

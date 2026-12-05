# Portal Belajar & Ujian — SMK Negeri 1 Gondang (Android Exam Browser APK)

Proyek siap pakai untuk membangun **APK Android** secara otomatis lewat **GitHub Actions** tanpa perlu menginstal Android Studio atau Node.js di komputer lokal.

## Fitur Utama APK
- **HTTPS Origin Lokal (`WebViewAssetLoader`)**: `index.html` dijalankan pada origin aman `https://appassets.androidplatform.net/assets/index.html`, sehingga kamera depan proctoring (`getUserMedia`), `IndexedDB`, `localStorage`, dan sinkronisasi Google Apps Script berjalan normal.
- **Native Exam Browser Lockdown (`AndroidExamBridge`)**:
  - `FLAG_SECURE` (blokir screenshot & screen recording saat ujian aktif)
  - Immersive Fullscreen + Screen Pinning (`startLockTask`)
  - Anti-Split-Screen (`resizeableActivity="false"`) & blokir tombol Back saat ujian
  - Deteksi keluar aplikasi (`Home` / `Recent Apps` / Multi-Window) langsung terhubung ke `window.__onNativeExamViolation(...)`
- **Kamera & Upload File Lengkap**: Izin kamera runtime otomatis untuk proctoring kamera depan serta kamera belakang (`capture="environment"`) & pemilih file CSV/DOCX/gambar.
- **Unduh File & Cetak PDF Native**: Ekspor CSV, XLSX, DOCX, HTML otomatis tersimpan ke folder **Download** Android, dan cetak Daftar Nilai langsung membuka dialog **Print / Save as PDF** bawaan Android.
- **Signed Release APK Otomatis**: Workflow GitHub Actions menandatangani APK Release secara otomatis sehingga langsung bisa diinstal di HP Android tanpa error *"Aplikasi tidak terinstal"*.

## Cara Build APK di GitHub (3 Langkah)

1. **Ekstrak file ZIP ini** di komputer Anda.
2. **Buat repository baru di GitHub** (Public atau Private), lalu upload **seluruh isi folder** hasil ekstrak (termasuk folder tersembunyi `.github/workflows/build-apk.yml`) ke branch `main`.
   > **Penting:** Jika mengunggah lewat web GitHub (*Add file -> Upload files*), pastikan folder `.github/workflows/build-apk.yml` ikut terunggah. Cara tercepat: drag-and-drop semua file & folder di dalam hasil ekstrak sekaligus, atau gunakan `git push`.
3. Buka tab **Actions** di repository GitHub Anda -> klik workflow **Build APK Portal SMKN 1 Gondang** -> tunggu sekitar 2–3 menit hingga centang hijau -> unduh **`Portal-SMKN1Gondang-Release-APK`** di bagian **Artifacts**.

## Cara Update `index.html` di Masa Depan
Cukup ganti file `app/src/main/assets/index.html` dengan versi terbaru lalu commit/push ke branch `main`. GitHub Actions otomatis membangun APK versi terbaru.

## Opsional: Keystore Permanen (Agar Update APK Tidak Perlu Uninstall)
Secara default, workflow membuat keystore sementara agar APK langsung siap instal. Jika Anda ingin tanda tangan APK selalu sama untuk setiap update di masa depan, tambahkan 4 **Repository Secrets** di GitHub (`Settings -> Secrets and variables -> Actions`):
- `ANDROID_KEYSTORE_BASE64` (isi file `.jks` yang di-encode Base64)
- `KEYSTORE_PASSWORD`
- `KEY_ALIAS`
- `KEY_PASSWORD`

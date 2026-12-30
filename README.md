# Rotation Lock Bubble Rust

<img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" alt="Logo Rotation Lock Bubble Rust" width="88">

Kontrol orientasi layar untuk Android 8.0 atau lebih baru. Aplikasi menggunakan logika sudut dan sensitivitas dalam Rust, serta layanan dan tampilan Android bawaan.

Diambil dari gagasan [RotationLockBubble karya Charles Annic](https://github.com/charlesannic/RotationLockBubble) dengan implementasi dan desain sendiri.

## Menggunakan aplikasi

1. Pasang APK yang sesuai dari [GitHub Releases](../../releases) atau dari build lokal. APK universal mendukung arm64-v8a, armeabi-v7a, dan x86_64.
2. Aktifkan **Layanan rotasi**, izinkan tampil di atas aplikasi, lalu beri izin **Ubah setelan sistem** untuk menyimpan preferensi rotasi. Pada Android 13 ke atas, notifikasi bisa diizinkan agar pintasan **Hentikan** tersedia.
3. Saat **Putar otomatis** mati, miringkan perangkat dan ketuk tombol rotasi jika muncul. Jika **Putar otomatis** aktif, Android menangani rotasi dan layanan menjeda sensor.
4. Pilih tema **Solid** atau **Kaca**, lalu atur warna tombol, warna dan bentuk ikon, ukuran, posisi, durasi, serta sensitivitas. Ketuk atau tahan panel pratinjau untuk melihat hasilnya.
5. Mode potret otomatis, potret sesudah kunci, getaran, posisi di belakang keyboard, dan mulai setelah reboot bisa diaktifkan sesuai kebutuhan.

## Aturan per aplikasi

Aktifkan **Gunakan aturan per aplikasi**, lalu beri **Akses penggunaan** untuk Rotation Lock Bubble Rust di Setelan Android. Game yang dikenali dari metadata Android memakai mode **Jeda** secara bawaan. Pilih **Saran rotasi** untuk mengaktifkan bubble pada game tertentu, atau **Bawaan** untuk mengembalikan aturan otomatis. Mode lainnya mencakup Otomatis, Potret, dan Lanskap. Selama Putar otomatis mati, aturan mengatur preferensi orientasi dasar dan aplikasi tetap bisa memilih orientasi fullscreen.

Layanan membaca nama paket dari peristiwa aplikasi tampil saat layar terbuka, kontrol rotasi aktif, dan aturan per aplikasi diaktifkan. Hasilnya dipakai di memori untuk memilih mode rotasi. Perubahan mode dapat tertunda sekitar dua detik. Kontrol rotasi umum tetap tersedia tanpa akses penggunaan.

## Kompatibilitas dan penggunaan latar belakang

Pilihan tombol disimpan sebagai preferensi rotasi Android. Jika layar belum merespons setelah ketukan, layanan mencoba satu permintaan orientasi jendela yang singkat. Permintaan itu dilepas dalam sekitar satu detik sehingga kontrol fullscreen aplikasi kembali menentukan orientasi. Aplikasi yang mengunci orientasi bisa mengembalikan layar ke posisi pilihannya. Layanan melepas sensor ketika layar mati, perangkat terkunci, Putar otomatis aktif, atau mode aplikasi tidak membutuhkan sensor.

Android dapat memulihkan layanan yang dihentikan sistem ketika sakelar layanan masih aktif. Gunakan **Tampilkan pemantauan rotasi** di bagian Layanan untuk membuka pengaturan kanal notifikasi Android. Saat kanal disembunyikan, Android masih dapat menampilkan layanan di pengelola aplikasi aktif.

Penggunaan RAM dan baterai perlu diukur di perangkat fisik. Gunakan `adb shell dumpsys meminfo io.github.likehimmel.rotationbubble` untuk mencatat PSS dan `adb shell dumpsys sensorservice` untuk memeriksa apakah listener aktif pada kondisi yang diharapkan.

## Build

Gunakan JDK 17, Android SDK Platform 35, Build Tools 35.0.0, dan Rust stabil melalui rustup. Pastikan Cargo dan rustc ada di PATH dan ANDROID_HOME mengarah ke SDK. Gradle Wrapper menggunakan Gradle 8.11.1. Modul Rust menggunakan no_std dan linker bawaan Rust.

```sh
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android
cargo test --locked --manifest-path rust/Cargo.toml
./gradlew :app:assembleDebug :app:lintDebug
```

Pada Windows, gunakan gradlew.bat. Untuk APK rilis, gunakan :app:assembleRelease dan tandatangani APK dengan kunci rilis yang sudah terdaftar agar bisa memasang pembaruan.

## RTK untuk Codex

Proyek ini memakai [RTK](https://github.com/rtk-ai/rtk) untuk meringkas output terminal. Jika perlu inisialisasi di salinan baru, jalankan rtk init --codex dari direktori proyek.

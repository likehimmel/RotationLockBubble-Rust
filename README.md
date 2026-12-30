# Rotation Lock Bubble Rust

<img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" alt="Logo Rotation Lock Bubble Rust" width="88">

Kontrol orientasi layar untuk Android 8.0 atau lebih baru. Aplikasi menggunakan logika sudut dan sensitivitas dalam Rust, serta layanan dan tampilan Android bawaan.

Diambil dari gagasan [RotationLockBubble karya Charles Annic](https://github.com/charlesannic/RotationLockBubble) dengan implementasi dan desain sendiri.

## Menggunakan aplikasi

1. Pasang APK yang sesuai dari [GitHub Releases](../../releases) atau dari build lokal. APK universal mendukung arm64-v8a, armeabi-v7a, dan x86_64.
2. Aktifkan **Layanan rotasi** dan beri izin tampil di atas aplikasi. Pada Android 13 ke atas, notifikasi bisa diizinkan agar pintasan **Hentikan** tersedia.
3. Saat **Putar otomatis** mati, miringkan perangkat dan ketuk tombol rotasi jika muncul. Saat **Putar otomatis** aktif, layanan bisa langsung meminta orientasi baru.
4. Atur warna tombol, warna dan bentuk ikon, ukuran, posisi, durasi, serta sensitivitas. Ketuk atau tahan panel pratinjau untuk melihat tombol di posisi pilihan.
5. Mode potret otomatis, potret sesudah kunci, getaran, posisi di belakang keyboard, dan mulai setelah reboot bisa diaktifkan sesuai kebutuhan.

## Aturan per aplikasi

Aktifkan **Gunakan aturan per aplikasi**, lalu beri **Akses penggunaan** untuk Rotation Lock Bubble Rust di Setelan Android. Pilih sebuah aplikasi dan tetapkan Saran rotasi, Otomatis, Potret, Lanskap, atau Jeda. Aturan bisa disiapkan sebelum memberi izin. Kontrol rotasi umum tetap tersedia tanpa akses penggunaan.

Layanan membaca nama paket dari peristiwa aplikasi tampil saat layar terbuka, kontrol rotasi aktif, dan ada aturan tersimpan. Hasilnya dipakai di memori untuk memilih mode rotasi. Perubahan mode dapat tertunda sekitar dua detik. Build ini mengganti layanan Aksesibilitas dengan izin Akses penggunaan opsional.

## Kompatibilitas dan penggunaan latar belakang

Permintaan orientasi dikirim melalui jendela overlay. Hasilnya mengikuti kebijakan Android, firmware, layar, serta batasan aplikasi di depan. Layanan melepas sensor ketika layar mati, perangkat terkunci, atau mode aplikasi tidak membutuhkan sensor. Overlay yang memegang orientasi menjadi jendela transparan berukuran satu piksel ketika tanpa tombol. Aplikasi tidak meminta akses internet.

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

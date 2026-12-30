# Rotation Lock Bubble Rust

Saat rotasi otomatis dimatikan, aplikasi ini menawarkan tombol **Putar** ketika posisi perangkat berubah. Tombol muncul di atas aplikasi lain selama lima detik. Ketuk untuk memilih orientasi sistem.

Implementasi ini terinspirasi oleh [RotationLockBubble karya Charles Annic](https://github.com/charlesannic/RotationLockBubble). Kode, ikon, dan antarmukanya dibuat baru.

## Pemasangan dan penggunaan

1. Unduh APK dari [GitHub Releases](../../releases/latest) dan pasang pada Android 8.0 atau lebih baru. ABI yang didukung ialah `arm64-v8a`, `armeabi-v7a`, dan `x86_64`.
2. Buka aplikasi, lalu beri akses **Tampil di atas aplikasi** dan **Ubah setelan sistem**. Notifikasi menyediakan pintasan untuk menghentikan layanan.
3. Matikan **Putar otomatis** di setelan cepat Android. Ketuk **Aktifkan layanan**, lalu putar perangkat dan ketuk **Putar** saat tombol muncul.
4. Ketuk **Hentikan layanan** di aplikasi atau notifikasi untuk mematikan pemantauan.

Android menggunakan orientasi yang dipilih sebagai preferensi sistem. Aplikasi yang menetapkan orientasi sendiri dan kebijakan perangkat dapat mengesampingkan pilihan tersebut. Layanan dimulai secara manual setelah reboot. Versi awal menyediakan pemilihan orientasi dan penghentian layanan.

## RAM dan aktivitas latar belakang

- Antarmuka, notifikasi, dan sensor memakai API bawaan Android. Rust menangani pengenalan orientasi dan menstabilkan perubahan sudut tanpa dependensi tambahan.
- Layanan melepas listener sensor saat layar mati, layar terkunci, atau rotasi otomatis aktif. Layanan tanpa restart otomatis, polling, wakelock, atau izin internet.
- Layanan membuat overlay hanya untuk saran yang stabil dan membuang view setelah digunakan, waktu tayang berakhir, atau posisi berubah.

Penghematan penggunaan RAM dan baterai belum diukur di perangkat fisik. Untuk membandingkan, ambil sampel `adb shell dumpsys meminfo io.github.likehimmel.rotationbubble` pada kondisi yang sama, lalu ulangi pengujian layar menyala dan mati. Gunakan `adb shell dumpsys sensorservice` untuk memastikan registrasi accelerometer dilepas pada kondisi jeda. Lakukan pengukuran baterai dalam interval dan kondisi perangkat yang sama.

## Build

Gunakan JDK 17, Android SDK Platform 35, Build Tools 35.0.0, dan Rust stabil melalui rustup. Pastikan `cargo` dan `rustc` ada di `PATH` dan `ANDROID_HOME` mengarah ke SDK. Gradle Wrapper mengunduh Gradle 8.11.1. Modul Rust menggunakan `no_std` serta linker bawaan Rust.

```sh
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android
cargo test --locked --manifest-path rust/Cargo.toml
./gradlew :app:assembleDebug :app:lintDebug
```

Pada Windows, gunakan `gradlew.bat` sebagai pengganti `./gradlew`. APK debug berada di `app/build/outputs/apk/debug/`. `:app:assembleRelease` menghasilkan APK unsigned. Gunakan `apksigner` dengan kunci rilis yang sama untuk setiap pemutakhiran.

## RTK untuk Codex

Proyek ini memakai [RTK](https://github.com/rtk-ai/rtk) untuk meringkas output terminal pada sesi Codex. Jika belum diinisialisasi di salinan lokal Anda, jalankan `rtk init --codex` dari direktori proyek. Instalasi proyek menggunakan `AGENTS.md`, `RTK.md`, dan `.codex/hooks.json`.

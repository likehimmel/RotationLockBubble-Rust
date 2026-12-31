# Rotation Lock Bubble Rust

<img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" alt="Logo Rotation Lock Bubble Rust" width="88">

Kontrol orientasi layar untuk Android 8.0 atau lebih baru. Aplikasi menggunakan logika sudut dan sensitivitas dalam Rust, serta layanan dan tampilan Android bawaan.

Diambil dari gagasan [RotationLockBubble karya Charles Annic](https://github.com/charlesannic/RotationLockBubble) dengan implementasi dan desain sendiri.

## Menggunakan aplikasi

1. Pasang APK yang sesuai dari [GitHub Releases](../../releases) atau dari build lokal. APK universal mendukung arm64-v8a, armeabi-v7a, dan x86_64.
2. Aktifkan **Layanan rotasi**, izinkan tampil di atas aplikasi, lalu beri izin **Ubah setelan sistem** untuk menyimpan preferensi rotasi. Pada Android 13 ke atas, notifikasi bisa diizinkan agar pintasan **Hentikan** tersedia.
3. Saat **Putar otomatis** mati, miringkan perangkat dan ketuk tombol rotasi jika muncul. Jika **Putar otomatis** aktif, Android menangani rotasi dan layanan menjeda sensor.
4. Pilih tema **Solid** atau **Kaca**, lalu atur warna, bentuk ikon, ukuran, posisi, durasi, dan sensitivitas. Buka **Glass effects / Efek Kaca** untuk melihat pratinjau dan mengatur blur, opasitas, serta kedalaman permukaan. Geser kedalaman ke kiri untuk tampilan cekung, ke tengah untuk datar, atau ke kanan untuk cembung. Pencahayaan ini digambar langsung pada permukaan tombol. Blur lintas jendela tersedia pada perangkat Android 12 atau lebih baru yang mendukungnya.
5. **Bawaan adaptif** menentukan pojok dari orientasi layar dan arah perangkat dimiringkan. Jaraknya 12 dp dari batas aman layar. Buka **Tampilan tombol → Sudut adaptif → Perpindahan orientasi** untuk mengubah masing-masing dari 12 perpindahan. Pilih **Bawaan** untuk memakai preset atau **Ikuti sudut tujuan** untuk memakai pengaturan orientasi tujuan. Sudut yang Anda setel berlaku lebih dulu daripada preset.
6. Mode potret otomatis, potret sesudah kunci, getaran, posisi di belakang keyboard, dan mulai setelah reboot bisa diaktifkan sesuai kebutuhan.

Ketuk **Pratinjau tombol** untuk menampilkan bubble sementara di layar pengaturan. Pratinjau memakai pengaturan tampilan yang sama dengan bubble rotasi, termasuk blur Kaca bila didukung perangkat.

Di **Tampilan tombol**, pilih **Statis** atau **Berputar** untuk **Animasi ikon**, serta **Statis**, **Denyut**, atau **Geser masuk** untuk **Animasi masuk tombol**. Nyalakan **Geser keluar** untuk menganimasikan bubble saat ditutup. Keduanya memakai **Preferensi sisi geser**. Secara otomatis, bubble masuk dari atau keluar menuju sisi terdekat. Di sudut adaptif, sisi pilihan dipakai jika berbatasan dengan pojok bubble. Misalnya, sudut A memakai kiri atau atas. Pratinjau mengikuti pilihan ini dan pengaturan animasi Android.

Preset bawaan berlaku untuk setelan baru. A berarti kiri atas, B kanan atas, C kanan bawah, dan D kiri bawah.

| Orientasi layar | Potret normal | Miring kiri | Potret terbalik | Miring kanan |
| --- | --- | --- | --- | --- |
| Potret normal | — | A | B | C |
| Miring kiri | C | — | A | B |
| Potret terbalik | B | C | — | A |
| Miring kanan | A | B | C | — |

Di **Perilaku rotasi**, matikan **Munculkan lagi saat pindah aplikasi** untuk mencegah saran berulang saat HP tetap miring dan Anda membuka aplikasi lain. Saran tetap dapat dipicu dengan memiringkan HP. Opsi ini aktif secara bawaan.

Di **Perilaku rotasi → Cakupan rotasi bubble**, pilih **Hanya aplikasi aktif** dan izinkan **Akses penggunaan** untuk memulihkan preferensi rotasi sebelumnya saat Anda meninggalkan aplikasi yang diputar. Pemulihan berjalan setelah perpindahan terdeteksi. Pilihan bawaan **Pertahankan saat pindah aplikasi** meneruskan hasil rotasi ke aplikasi lain.

Bahasa awal aplikasi adalah **English**. Buka **App appearance → Language** untuk beralih ke Bahasa Indonesia. Pada layar yang sama, **App theme** menyediakan pilihan **System default**, **Light**, dan **Dark**. Tema ini mengatur layar aplikasi dan dialog. Pilihan visual untuk bubble berada di bagian **Bubble appearance**.

## Aturan per aplikasi

Aktifkan **Gunakan aturan per aplikasi**, lalu beri **Akses penggunaan** untuk Rotation Lock Bubble Rust di Setelan Android. Game yang dikenali dari metadata Android memakai mode **Jeda** secara bawaan. Pilih **Saran rotasi** untuk mengaktifkan bubble pada game tertentu, atau **Bawaan** untuk mengembalikan aturan otomatis. Mode lainnya mencakup Otomatis, Potret, dan Lanskap. Selama Putar otomatis mati, aturan mengatur preferensi orientasi dasar dan aplikasi tetap bisa memilih orientasi fullscreen.

Layanan memakai nama paket dari peristiwa aplikasi tampil untuk menerapkan aturan per aplikasi, melepaskan gembok rotasi, atau memulihkan rotasi pada mode **Hanya aplikasi aktif**. Untuk cakupan satu aplikasi, pemantauan yang lebih sering berjalan selama rotasi sementara aktif dan layar terbuka. Perubahan aturan per aplikasi dapat tertunda sekitar dua detik. Kontrol rotasi umum tetap tersedia tanpa akses penggunaan.

## Kompatibilitas dan penggunaan latar belakang

Pilihan tombol disimpan sebagai preferensi rotasi Android. Tombol fullscreen tetap dikontrol oleh aplikasi yang memutar video. Bila aplikasi menolak rotasi, gunakan kontrol fullscreen di aplikasi tersebut. Pilihan **Tahan orientasi jika ditolak** bisa diaktifkan di **Perilaku rotasi** untuk memakai gembok pada kasus ini. Ketuk gembok untuk mengembalikan kontrol ke aplikasi. Orientasi juga dilepas saat layar mati, layanan berhenti, atau perpindahan aplikasi diketahui lewat Akses penggunaan. Jika aplikasi aktif belum bisa dikenali, tahan orientasi dibatasi satu menit.

Android dapat memulihkan layanan yang dihentikan sistem ketika sakelar layanan masih aktif. Gunakan **Tampilkan pemantauan rotasi** di bagian Layanan untuk membuka pengaturan kanal notifikasi Android. Saat kanal disembunyikan, Android masih dapat menampilkan layanan di pengelola aplikasi aktif.

Untuk memulai setelah reboot, aktifkan **Layanan rotasi** dan **Layanan → Mulai setelah restart**. Setelah perangkat pertama kali dibuka, Android meminta layanan berjalan kembali. Jika izin belum terbaca saat startup, aplikasi memberi waktu singkat untuk memulihkannya sebelum berhenti. Sensor tetap dijeda ketika layar mati atau terkunci.

Pada POCO dengan HyperOS, izinkan **Mulai otomatis di latar belakang** di **Setelan → Aplikasi → Perizinan**. Jika sistem membatasi aktivitas latar belakang, pilih **Tanpa batasan** pada setelan baterai aplikasi. Untuk **Hapus semua**, buka **Keamanan → Setelan → Tingkatkan kecepatan → Kunci aplikasi** dan pilih Rotation Lock Bubble Rust. Ringkasan dan pintasan ke Info aplikasi tersedia di **Layanan → Berjalan di latar belakang**. Android dapat menghentikan aplikasi ketika pengguna memilih **Paksa berhenti**. [Mulai otomatis Xiaomi](https://www.mi.com/global/support/faq/details/KA-507611/) · [Dukungan kunci latar belakang POCO X6 Pro](https://www.mi.com/pk/support/faq/details/KA-90062/) · [Menu kunci aplikasi POCO](https://www.mi.com/global/support/faq/details/KA-524441/)

## Pembaruan

Menu **Cek update** memeriksa rilis publik terbaru di GitHub. Saat aplikasi dibuka, pemeriksaan opsional dapat menampilkan versi dan catatan rilis. Pilih **Update sekarang** untuk mengunduh APK rilis di dalam aplikasi atau **Nanti** untuk menunda. Pilihan **Jangan tampilkan pemberitahuan otomatis lagi** bisa dibalik dari **Cek update** kapan saja.

Pasang APK di atas instalasi yang ada agar Android mempertahankan data aplikasi. Setelah paket diganti, layanan yang sebelumnya diaktifkan mencoba berjalan lagi. Jika perangkat menunda startup, aplikasi mencoba lagi saat dibuka. Bila sistem mencabut izin overlay atau ubah setelan sistem, aplikasi menampilkan izin yang perlu dikembalikan lewat setelan Android. Play Protect dapat menyarankan pemindaian untuk setiap versi APK dari luar Google Play. [Panduan Play Protect untuk pengembang](https://developers.google.com/android/play-protect/warning-dev-guidance)

Aplikasi menghubungi GitHub saat layar pengaturan dibuka atau saat Anda menekan **Cek sekarang**. Pengunduhan dimulai atas pilihan pengguna dan memverifikasi ukuran, SHA-256, nama paket, versi, serta sertifikat APK sebelum menyerahkan update ke installer Android. Berikan izin memasang dari aplikasi ini saat pertama kali diminta, lalu setujui konfirmasi pemasangan Android. Pemeriksaan Play Protect tetap berlaku. [Cara kerja Play Protect](https://support.google.com/android/answer/2812853)

Penggunaan RAM dan baterai perlu diukur di perangkat fisik. Gunakan `adb shell dumpsys meminfo io.github.likehimmel.rotationbubble` untuk mencatat PSS dan `adb shell dumpsys sensorservice` untuk memeriksa apakah listener aktif pada kondisi yang diharapkan.

## Cadangan setelan

Buka **Cadangan setelan → Ekspor setelan** dan simpan berkas JSON lewat pemilih berkas Android. Untuk memulihkan, pilih **Impor setelan**, buka berkas cadangan, lalu konfirmasi. Impor mengganti setelan aplikasi saat ini, termasuk aturan per aplikasi. Pilihan yang belum pernah disetel kembali ke nilai bawaan.

Cadangan mencakup tampilan, animasi, efek Kaca, posisi dan sudut per perpindahan, perilaku rotasi, status layanan, aturan per aplikasi, bahasa, tema, dan preferensi pembaruan. Setelan Android seperti izin aplikasi, kanal notifikasi, dan pengelolaan baterai tetap diatur di perangkat tempat aplikasi dipasang.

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

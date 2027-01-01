# Rotation Lock Bubble Rust

<img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" alt="Rotation Lock Bubble Rust logo" width="88">

Screen orientation control for Android 8.0 and later. Rust handles orientation detection and sensitivity, while native Android components handle the service and interface.

Inspired by [Charles Annic’s RotationLockBubble](https://github.com/charlesannic/RotationLockBubble), with an independent implementation and design.

## Getting started

1. Install the universal APK from [GitHub Releases](../../releases) or build it locally. It supports arm64-v8a, armeabi-v7a, and x86_64.
2. Turn on **Rotation service**, allow it to display over other apps, and grant **Allow modifying system settings** to save rotation preferences. On Android 13 and later, you can allow notifications to use the **Stop** shortcut.
3. With Android **Auto-rotate** off, tilt the device and tap the rotation bubble when it appears. When **Auto-rotate** is on, Android manages rotation and the service pauses its sensor listener.
4. Choose **Solid** or **Glass** and adjust the colors, icon shape, size, position, duration, and sensitivity. Open **Glass effects** for a live preview and controls for blur, opacity, and surface depth. Move surface depth left for a concave look, leave it centered for a flat surface, or move it right for a convex look. Shading is drawn on the button itself. Cross-window blur is available on supported devices running Android 12 or later.
5. **Adaptive default** chooses a corner based on the current screen orientation and the direction you tilt the device. The bubble sits 12 dp inside the screen’s safe area. Open **Bubble appearance → Adaptive corners → Orientation transitions** to customize each of the 12 transitions. Choose **Default** for the preset or **Use destination corner** to follow the destination orientation’s setting. Your explicitly selected corners take precedence.
6. You can enable automatic portrait, portrait after locking, tap vibration, placement behind the keyboard, and start after reboot.

Tap **Bubble preview** to show a temporary bubble in the corner of the settings screen. It uses the same appearance settings as the rotation bubble, including Glass blur on supported devices.

In **Bubble appearance**, choose **Static** or **Rotate** for **Icon animation**, and **Static**, **Pulse**, or **Slide in** for **Bubble entrance animation**. Turn on **Slide out** to animate the bubble when it closes. Both slide animations use **Preferred slide edge**. The automatic setting uses the nearest edge. For adaptive corners, the preferred edge applies when it borders the selected corner. For example, corner A uses the left or top edge. The preview follows these choices and Android’s animation settings.

The default preset applies to new settings. A is top left, B is top right, C is bottom right, and D is bottom left.

| Current screen orientation | Upright portrait | Tilt left | Upside-down portrait | Tilt right |
| --- | --- | --- | --- | --- |
| Upright portrait | — | A | B | C |
| Tilt left | C | — | A | B |
| Upside-down portrait | B | C | — | A |
| Tilt right | A | B | C | — |

In **Rotation behavior**, turn off **Suggest again when switching apps** to avoid repeat suggestions when you open another app while holding the device at the same angle. Tilting the device can still trigger suggestions. This option is on by default.

In **Rotation behavior → Bubble rotation scope**, choose **Current app only** and grant **Usage access** to restore the previous rotation preference when you leave the app you rotated. Restoration happens after the app switch is detected. The default **Keep when switching apps** carries the new orientation into other apps.

## Language and theme

English is the default for new installations. Open **App appearance → Language** to choose English, Indonesian, German, Simplified Chinese, Japanese, Malay (Malaysia), Arabic, or Russian. Your selection applies to settings, dialogs, and service notifications. Arabic uses a right-to-left interface.

On the same screen, **App theme** offers **System default**, **Light**, and **Dark** for app screens and dialogs. Customize the bubble in **Bubble appearance**.

## Per-app rules

Turn on **Use per-app rules** and grant **Usage access** for Rotation Lock Bubble Rust in Android Settings. Games identified by Android metadata use **Pause** by default. Select **Rotation suggestions** to enable the bubble for a particular game or **Default** to restore the automatic rule. Other modes include Auto-rotate, Portrait, and Landscape. When system Auto-rotate is off, these rules set the base orientation preference. Apps can still choose their own fullscreen orientation.

The service reads the package name from foreground app events to apply rules, release a held orientation, or restore rotation in **Current app only** mode. With that mode on, the service checks more often while a temporary rotation is active and the screen is unlocked. Per-app rules can take about two seconds to apply. General rotation control remains available without Usage access.

## Compatibility and background operation

Tapping the bubble saves an Android rotation preference. Video apps control their own fullscreen buttons. If an app overrides the rotation preference, use its fullscreen controls or enable **Hold orientation when blocked** under **Rotation behavior** to show a lock. Tap the lock to return control to the app. The service also releases the lock when the screen turns off, the service stops, or Usage access detects an app switch. If the current app cannot be identified, holding the orientation is limited to one minute.

Android can restore the service after stopping its process if the service toggle remains on. Use **Show rotation monitoring** under **Service** to open Android’s notification channel settings. Android may still show the service in its active apps list when the channel is hidden.

To start after reboot, turn on **Rotation service** and **Service → Start after reboot**. Android requests startup after the first unlock. If permissions are temporarily unavailable, the service waits briefly for them to return. The sensor remains paused while the screen is off or locked.

On Xiaomi, Redmi, and POCO devices, open **Service → Background operation → Open background autostart**. Select Rotation Lock Bubble Rust in the MIUI or HyperOS app list and turn on autostart. If the shortcut is unavailable, open **Settings → Apps → Background autostart**. Some versions put this option under **Permissions**. [Xiaomi autostart instructions](https://www.mi.com/global/support/faq/details/KA-507611/)

If the system restricts background activity, use the separate **App info** shortcut and set the app’s battery mode to **No restrictions**. For **Clear all**, open **Security → Settings → Boost speed → Lock apps** and select Rotation Lock Bubble Rust. Android can stop the app when you choose **Force stop**. [POCO X6 Pro background app lock](https://www.mi.com/pk/support/faq/details/KA-90062/) · [POCO app lock settings](https://www.mi.com/global/support/faq/details/KA-524441/)

## Updates

Open **Check for updates** to look for the latest public GitHub release. The app can also check on launch and show the version and release notes. Choose **Update now** to download the APK within the app or **Later** to postpone. You can re-enable automatic prompts in **Check for updates** at any time.

Release notes open in English. When the app uses another language, tap **Translate** to load the translation for that release, then tap **Show original** to return to English. **Check now** also shows the latest notes when the app is up to date.

Install the APK over the existing app so Android keeps its data. After an update, the rotation service tries to resume if it was enabled. If Android delays startup, the app tries again when opened. If Android revokes display-over-apps or system-settings permission, the app shows which permission to restore in Android Settings. Play Protect may recommend a scan for each version installed outside Google Play. [Play Protect guidance for developers](https://developers.google.com/android/play-protect/warning-dev-guidance)

The app contacts GitHub when settings open with update prompts enabled or when you tap **Check now**. Downloads begin when you select **Update now**. The updater verifies the APK size, SHA-256 digest, package name, version, and signing certificate before handing the update to Android’s installer. Allow installation from this app when prompted for the first time, then confirm the installation in Android. Play Protect checks still apply. [How Play Protect works](https://support.google.com/android/answer/2812853)

Measure memory and battery use on a physical device. Use `adb shell dumpsys meminfo io.github.likehimmel.rotationbubble` to record PSS and `adb shell dumpsys sensorservice` to check when the sensor listener is active.

## Settings backup

Open **Settings backup → Export settings** and save the JSON file with the Android file picker. To restore settings, choose **Import settings**, open the backup, and confirm. Import replaces current app settings, including per-app rules. Preferences absent from the backup return to their defaults.

Backups include appearance, animation, Glass effects, placement and transition corners, rotation behavior, service state, per-app rules, language, theme, and update preferences. Android permissions, notification channels, and battery management are set on each device.

## Build

Use JDK 17, Android SDK Platform 35, Build Tools 35.0.0, and stable Rust through rustup. Put Cargo and rustc on PATH and point ANDROID_HOME to the SDK. The Gradle wrapper uses Gradle 8.11.1. The Rust module uses `no_std` and Rust’s bundled linker.

```sh
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android
cargo test --locked --manifest-path rust/Cargo.toml
./gradlew :app:assembleDebug :app:lintDebug
```

On Windows, use `gradlew.bat`. For a release APK, run `:app:assembleRelease` and sign it with the existing release key to support in-place updates.

Before tagging a release, update `release-notes.json` with the English GitHub release body in `en` and its translations under `id`, `de`, `zh-CN`, `ja`, `ms`, `ar`, and `ru`. The updater reads this file from the matching tag when the user taps **Translate**. If a translation is missing or its English source differs from the GitHub release body, the updater keeps displaying the original notes.

## RTK for Codex

This project uses [RTK](https://github.com/rtk-ai/rtk) to summarize terminal output. To initialize it in a new checkout, run `rtk init --codex` from the project directory.

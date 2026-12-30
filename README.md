# Files

A file manager built for the Shomer ROM on the TCL Flip 2 (keypad, D-pad,
240x320 screen, no touch). It is a modified version of
[Material Files](https://github.com/zhanghai/MaterialFiles) by Hai Zhang.

Package name: `com.shomer.files` (the Kotlin source package stays
`me.zhanghai.android.files`).

## What it does

Upstream Material Files features that remain: browsing with a breadcrumb path
bar, file operations (copy, move, rename, delete, properties), archives (view,
extract, create), FTP, SFTP, SMB and WebDAV servers, a built-in FTP server,
text editor and image viewer, themes.

Changes for the Shomer ROM:

- Keypad use: the left soft key opens one menu with all actions (new folder,
  new file, file actions, select, paste, open drawer); the right soft key is
  Back; OK opens, long-press OK selects. No floating action button.
- Image viewer: `#` / `*` zoom, D-pad or 2/4/6/8 pan when zoomed, left/right
  for the previous/next image.
- Compact layout on small screens.
- Local files are limited to the user storage volumes (internal shared storage
  and SD/USB volumes); `/` and other system paths cannot be browsed.
- Removed: root access (libsu, Shizuku), installing APKs, Firebase Analytics
  and Crashlytics, the Google Play services check.

## Privacy and network safety

See [Privacy](PRIVACY.md) for what this Shomer build stores and shares, and
[Security](SECURITY.md) for safe remote access and legacy FTP precautions.

## ROM requirements (TCL Flip 2)

- Android 6.0+ (API 23+) and normal Android storage, activity and foreground-service support. Basic local browsing needs neither a platform key nor `privapp-permissions` XML, root, Shizuku, a default file-manager role, or JoySystemUI integration.
- On Android 11, the APK requests **Allow access to manage all files** through Android's app-specific Settings screen for shared storage. This is special app access, not a privapp XML entry. Older devices use the ordinary storage permission; external document trees depend on Android's picker/provider and user-granted access. Storage remains limited to supported user volumes.
- File transfers and optional server features use ordinary network, wake-lock and foreground-service support; newer Android versions can ask for notification permission. The optional FTP tile's `BIND_QUICK_SETTINGS_TILE` protects the service from callers other than Android SystemUI; it is not an extra application grant. Existing legacy FTP configuration and behavior are unchanged.
- Package: `com.shomer.files`. Content URI authorities are `com.shomer.files.app_provider` and `com.shomer.files.file_provider`; preserve Android's normal per-URI sharing behavior. Match the installed signing identity for private APK upgrades.

## Android end-to-end checks

Run **Material Files Android E2E** in Actions. It uses the Gradle wrapper and the pinned Android 37.2 SDK, Build Tools 37.0.0 and NDK 30.0.16248370. It runs debug unit checks, then installs a debug APK signed with an ephemeral key on a disposable Android 11 emulator. The smoke grants only this app's storage access in that emulator, browses to a synthetic Downloads file, renames it through the UI and checks that the original bytes survived. Wi-Fi and mobile data are disabled for the smoke; it does not start FTP or connect to any server. Nothing is published. Physical keypad, SD-card and remote-storage behavior still need separate testing.

## Build

JDK 21 and the Android SDK (`compileSdk` 37, `compileSdkMinor` 2, build-tools
37.0.0, and the NDK version set in `app/build.gradle`).

```sh
./gradlew assembleDebug      # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease    # needs signing.properties (see signing.properties.example)
```

## Credits

Material Files, Copyright (C) 2018 Hai Zhang,
<https://github.com/zhanghai/MaterialFiles>. The libraries it uses and their
licenses are listed in the app (About > Licenses,
`app/src/main/res/raw/licenses.xml`). See [NOTICE](NOTICE).

## License

GNU General Public License v3.0 or later, see [LICENSE](LICENSE).

### Shomer compact card style (0.1.7)

The compact Files surface follows the released Phone 0.1.16 and Contacts 0.1.10
visual language: inset rounded 6 dp cards, 4 dp outside edges, 2 dp vertical
spacing, 15 sp medium file names, the same opaque light/dark card and focus
colors, and a crisp 2 dp focus stroke rather than an animated translucent
wash. File list and grid, locations sidebar, settings rows, popup menus,
properties and the editor share the card geometry. The physical softkey
labels stay on their actual left/right sides even in RTL. File operations,
selection, permission boundaries, catalog caching and thumbnail policy are
unchanged. Wide touchscreen file rows keep their original geometry.

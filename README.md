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

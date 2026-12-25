# yaasp

Yet another Android Sendspin player: a full-featured Sendspin client (roles `player`, display, colour and visualizer) for old Android devices
(`minSdk 19`). It is meant for Android 4.4 up to 8.0, the devices that are too old for [YAACC](https://github.com/tobexyz/yaacc-code) (Android 8.1 and newer) but still good
for audio streaming; newer devices use YAACC.

Status: first version in the making (the app builds; not yet run on a device). The plan is in `.claude/specs/2026-12-08-old-android-player/` (requirements, design, decisions, tasks,
the dependency measurement and the design of the own mDNS).

## Modules

- `mdns` — mDNS / DNS-SD in pure Java 8 (browse and advertise `_sendspin._tcp` and `_sendspin-server._tcp`), because `NsdManager` cannot handle TXT records
  before Android 5. JVM tests: `./gradlew :mdns:check` (this also checks that no API is used that Android 4.4 does not have).

- `app` — the player: a foreground service that listens on port 8928 and announces the device as `_sendspin._tcp`, one settings screen (name, formats, roles,
  pairing by token or code), the display screen (cover, title, colours, visualizer), the log (the app's own entries of the system log, like the log of YAACC:
  pause, clear, level, copy, share) and the about dialog; both are in the menu of the settings screen. Plain framework `Activity`, no AndroidX.
- `libs/yaacc-libs` — a git submodule: the shared library (`multiroom` and `sendspin`: protocol, crypto, pairing, audio engine, codecs including a software
  FLAC decoder). Clone with `git clone --recurse-submodules`, or run `git submodule update --init`.

## Build

```
git submodule update --init
export ANDROID_HOME=...   # the Android SDK (platform 35)
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

The APK is in `app/build/outputs/apk/debug/`. `minSdk 19`, Java 8 source level with core library desugaring.

## Store listing

`fastlane/metadata/android/<locale>/` holds the texts, the changelogs (named after the `versionCode`) and the images for F-Droid. The icon and the feature graphic are drawn by
`python3 tools/store-images.py`; the phone screenshots are screenshots of the app (see `fdroid/README.md`). `FastlaneMetadataTest` checks the limits of the store and that
the draft of the recipe in `fdroid/` names the version of `app/build.gradle`.

Licensed under the GNU General Public License v3.

## Third-party code

- `com.google.zxing:core` (Apache License 2.0, <https://github.com/zxing/zxing>) draws the QR code of the pairing token.
- `androidx.multidex:multidex` (Apache License 2.0) loads the second dex file on Android 4.4.
- BouncyCastle (`bcprov`, MIT licence) comes with the shared library (cryptography of the pairing).

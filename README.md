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
  FLAC decoder). A plain `git clone` is enough: the first Gradle build (or the sync of the IDE) runs `git submodule update --init` itself when the folder is empty
  (`settings.gradle`). If the checkout is not at the commit this version names, the build says so and leaves it alone.

## Build

```
export ANDROID_HOME=...   # the Android SDK (platform 35)
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

The APK is in `app/build/outputs/apk/debug/`. `minSdk 19`, Java 8 source level with core library desugaring.

## Release

The version code follows the schema of YAACC: `versionCode = major * 10000 + minor * 100 + patch` (1.0.0 is 10000, 1.2.3 is 10203); `FastlaneMetadataTest` checks it.
To release: raise `versionName` and `versionCode` in `app/build.gradle`, add `fastlane/metadata/android/<locale>/changelogs/<versionCode>.txt` and change the versions in
`fdroid/de.yaacc.yaasp.yml` (the test checks all of this), then tag `v<versionName>` and publish a release on GitHub. The workflow `release.yml` runs the tests, builds the release
APK, signs it with the key of YAACC and attaches `yaasp-v<versionName>.apk` and its checksum to the release. The key is not in the repository: the four repository secrets
`SIGNING_KEYSTORE_BASE64`, `SIGNING_KEYSTORE_PASSWORD`, `SIGNING_KEY_ALIAS` and `SIGNING_KEY_PASSWORD` must have the same values as in `yaacc-code`.
`tools/sign-release.sh` does the signing and refuses an APK without the v1 and v2 signature (Android 4.4 needs v1).
F-Droid builds and signs the app itself; the APK of the GitHub release is for installing by hand.

## Store listing

`fastlane/metadata/android/<locale>/` holds the texts, the changelogs (named after the `versionCode`) and the images for F-Droid. The icon and the feature graphic are drawn by
`python3 tools/store-images.py`; the phone screenshots are screenshots of the app (see `fdroid/README.md`). `FastlaneMetadataTest` checks the limits of the store and that
the draft of the recipe in `fdroid/` names the version of `app/build.gradle`.

Licensed under the GNU General Public License v3.

## Third-party code

- `com.google.zxing:core` (Apache License 2.0, <https://github.com/zxing/zxing>) draws the QR code of the pairing token.
- `androidx.multidex:multidex` (Apache License 2.0) loads the second dex file on Android 4.4.
- BouncyCastle (`bcprov`, MIT licence) comes with the shared library (cryptography of the pairing).

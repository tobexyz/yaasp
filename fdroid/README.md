# F-Droid

`de.yaacc.yaasp.yml` is a draft of the recipe for the F-Droid data repository (`fdroiddata`, file `metadata/de.yaacc.yaasp.yml`). It is **not submitted**: the owner decides
when (an issue or a merge request in `fdroiddata`).

## What F-Droid reads from this repository

- `fastlane/metadata/android/<locale>/` (`en-US`, `de-DE`): `title.txt` (at most 30 characters), `short_description.txt` (80), `full_description.txt` (4000),
  `changelogs/<versionCode>.txt` (500 bytes; the file of the version in `app/build.gradle` must exist) and `images/`: `icon.png` (512x512), `featureGraphic.png` (1024x500),
  `phoneScreenshots/1.png ...`. `FastlaneMetadataTest` (`./gradlew :app:testDebugUnitTest`) checks all of this, and that the recipe names the same `versionName` and
  `versionCode` as `app/build.gradle`.
- The source: the library is a git submodule (`libs/yaacc-libs`), so the recipe has `submodules: true`; F-Droid builds everything from source (D4). `subdir: app`,
  `gradle: yes`. The only binary dependencies are `zxing core`, `androidx.multidex` and `desugar_jdk_libs` (all Apache 2.0, from Maven Central and Google Maven).
- No tracking and no ads; the app opens no HTTP connection (`grep` for `HttpURLConnection`, `openConnection`, `URL(` in `app` and `sendspin` finds nothing: the cover comes over the Sendspin connection), the permission `INTERNET` is for the local sockets; no proprietary dependency. So no anti-feature seems to apply; check again before the submission.

## Making the images

- Icon and feature graphic: `python3 tools/store-images.py` (needs Pillow and DejaVu Sans). If the launcher icon changes, change the shapes in `icon()` there too.
- Phone screenshots (1080x1920, `phoneScreenshots/1.png` to `3.png` per locale): the debug build on the Android 4.4 emulator image, once per language (the emulator language is
  set with `adb shell setprop persist.sys.language de; setprop persist.sys.country DE; stop; start`): the settings screen, its lower half (formats, roles, pairing), the about
  dialog. The pairing token is not shown (it is a secret of that installation). Screenshots of a running player with a cover and the visualizer are still missing: they need a
  Sendspin server and a device that plays; add them as `4.png`, `5.png` when they exist.

## Before the recipe is submitted

- an initial version exists and has run on a device (task 7 of the spec);
- the release tag `v1.0.0` exists (the owner pushes tags; the recipe builds the commit `v1.0.0`); version code 10000 follows the schema of YAACC (see the README);
- a build of the unsigned release APK from a clean clone with `git submodule update --init` works (the CI job `app` does it);
- run `fdroid lint` and `fdroid build` of the F-Droid server tools on the recipe (not possible in the sandbox this was written in: the F-Droid server tools were not available).

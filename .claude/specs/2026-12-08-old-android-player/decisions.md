# Decisions and open points

- **D1 One APK for 4.4 and 6** (`minSdk 19`), version gates for what is newer; no separate builds per Android version (owner, 2026-12-08).
- **D2 A shared library in a new repository; only the new player references it at first.** YAACC is not touched for a spike. After the player works
  stably the YAACC repository migrates to the library (owner, 2026-12-08). While the code exists twice: extract it **with its git history**
  (`git subtree split` or `git filter-repo`), **freeze** the Sendspin and `multiroom` packages in `yaacc-code` during the spike and make fixes in the
  library first, then port them; the migration is then mostly deleting the old packages.
- **D3 Sendspin first, Snapcast later, in the same library** as another module (owner, 2026-12-08, recommended). `multiroom` (engine, codecs, feed,
  discovery) is already shared by both protocols and goes first. The layout (modules `multiroom`, `sendspin`, later `snapcast`) makes the second step an
  addition, not a restructuring. The Snapcast client should work on old devices too (plain TCP, no handshake maths); it needs the server to send PCM,
  Vorbis or (on 6) Opus.
- **D4 F-Droid:** the library is taken **as source**: a **git submodule** in the player repository (F-Droid metadata `submodules: yes`), or an F-Droid
  **srclib**. No publishing to Maven Central (not needed, signing and release process not wanted). The existing JitPack use (PhotoView) shows that the
  build already accepts external repositories, but our own library is built from source. YAACC needs `submodules: yes` in its metadata once it migrates.
  Each app release must point at a pushed, tagged library commit. Expect one round of fixes at the first F-Droid build, as for the YAACC merge request.
- **D5 Names (decided, owner, 2026-12-23):** the library is `yaacc-libs`, the player is `yaasp` (yet another Android Sendspin player). Both repositories exist
  (`github.com/tobexyz/yaacc-libs`, `github.com/tobexyz/yaasp`) and are empty. The player name does not mention old Android, so the app stays general if
  `minSdk` is raised later; it holds the Sendspin app for really old devices.
- **D6 UPnP and Cling are not part of this.** Design rule only: discovery and network code stay behind small interfaces in the library so that a UPnP module
  could be added; decide after the library has proven itself in the player and in YAACC.
- **D7 A spike inside the YAACC repository as a module was considered and rejected** (owner, 2026-12-08): too much influence on YAACC for an experiment.

- **D8 A software FLAC decoder in the library** (owner, 2026-12-23: "we implemented it on the ESP, can we add it as a software codec"). It is added to the task
  list as its own task, after the extraction and before the player is tried on the old devices. **Pure Java** (recommended): no NDK, no ABI matrix, JVM
  tests, F-Droid builds from source without a native toolchain. Alternative, not chosen: bind the C++ decoder of the ESP core through the NDK (one code
  base for the format, but native builds for every ABI of old devices, `armeabi-v7a` and possibly `x86`/`mips`). The decision is reversible: the decoder
  sits behind `FrameDecoder`.

- **D9 The shared library is conditional on language-level cost** (owner, 2026-12-23): if making the code compatible with the old Java/Android level needs too
  much change, **no `yaacc-libs` is filled**; `yaacc-code` and `yaasp` then keep their own copies, each at its own language level. The measurement
  (`dependencies.md`) says the cost is small (four Java 9 calls, two Android fallbacks, a logger interface), so the plan stays on the library, but the
  decision is taken on evidence: **gate G1** after task 4 (lint at `minSdk 19` clean on the extracted set): if the changes in the shared code are more than
  local replacements, stop the extraction and copy instead. Until G1 the repository `yaacc-libs` stays empty. New code that is written for `yaasp` first
  (the mDNS module, D10) is pure Java 8 and has no dependency on either repository, so it can live in either.
- **D10 Own mDNS for Android 4.4** (owner, 2026-12-23: "if 4.4 needs an own implementation of mDNS then implement it"). Task 1b is implemented, in a
  pure Java 8 module `mdns` of `yaasp` (no Android class; the `MulticastLock` and the choice of the network interface are in the app). Design: `mdns.md`.
- **D11 License (owner, 2026-12-23): GPL 3 for `yaasp` and for the optional `yaacc-libs`.** BouncyCastle (MIT) and the platform classes are compatible; no
  other third-party code is planned. `yaasp` has the GPL 3 text since the first commit; `yaacc-libs` gets it when it is filled (G1).
- **D12 Gate G1 passed: the library stays shared** (decided on evidence, 2026-12-23, under the owner's instruction to move on; the owner can still reverse it).
  The extraction (task 3, 195 files with history) builds and tests alone at `minSdk 19`, Java 8: 106 + 498 JVM tests green (3 rig tests skip without Docker), Android lint
  clean (`NewApi` is an error). What the old level cost in the shared code, all of it local and without a change of behaviour on a modern device:
  `AudioTrackSink` (Builder from API 23, old constructor below, a write limited to the free room because `WRITE_NON_BLOCKING` needs API 23; the limit is the pure,
  mutation-checked `WriteLimit`), `MediaCodecDecoder` (the by-type decoder and the buffer arrays below API 21), a library log `LibLog` instead of 3 uses of the app's logger,
  and one constant moved. **Not found:** the four Java 9 collection calls of the measurement (they were in the app side, which stays out). Cost: about 300 lines, no
  restructuring. `yaacc-libs` is therefore filled (branch `feat/extract-player-core`, `main` has README, GPL 3 text, `.gitignore`); `yaacc-code` freezes the moved packages
  (task 9) until it uses the library.

## Open points

- **O1 Dependencies of the candidate packages on app classes** (the logger, `Yaacc`, preferences, `R`): not measured yet. It decides whether the extraction
  is a few interfaces or a larger refactor. First task.
- **O2 FLAC from the platform** is believed to start at API 27; check on the devices (no longer blocking: D8 gives FLAC everywhere). **Opus on API 21 and 22** likewise.
- **O3 mDNS on 4.4:** system `NsdManager` or a bundled library. **Result of the measurement (2026-12-23): `NsdManager` cannot set or read TXT attributes before API 21, so 4.4 needs its own mDNS** (task 1b).
- **O4 QR scanner** on API 19 (`zxing-android-embedded`) or paste only.
- **O5 Handshake time and CPU load** of the Java crypto on a slow device.
- **O7 Speed of the software FLAC decoder** on the slowest device (4.4, Dalvik without JIT): does it keep up at 44.1 kHz stereo and at 48 kHz? Measure on the device; the fallback is PCM. **JVM measurement done (see design.md, Cost); the device run is part of task 7.**
- **O6 Which devices** (models, CPU, RAM) and whether they have working Wi-Fi power management.

## D13 The rule between `yaacc-code` and the library until YAACC uses the library (2026-12-23)

- **One direction of truth per package.** The packages `de.yaacc.multiroom.{engine,codec}` and `de.yaacc.sendspin.{secure,session,client,player,pairing,control}` exist twice: in `yaacc-code` (what ships) and in
  `yaacc-libs` (what `yaasp` ships). A change to one of them in `yaacc-code` is ported to the library **in the same sitting**, as its own commit there ("ported from yaacc-code <sha>"), and the other way round
  for a fix found in the library. The tests move with the change.
- **Files that were copied** into the library without history (`InboundServer`, `SendspinSelf`, `SendspinServiceType`, `AddressFilter`; 2026-12-23, source `feat/sendspin-group-manager` acee2fd3) follow the same rule.
- **Differences that stay on purpose:** the logger (`LibLog` in the library, `YaaccLogger` in YAACC), the old-Android fallbacks in `AudioTrackSink` and `MediaCodecDecoder`, the software FLAC decoder with
  `DefaultDecoderFactory`, and the public setters of `SendspinPlayerRuntime`. A port keeps them.
- **The end of the rule** is the migration: YAACC gets the library as a module (submodule or composite build), its own copies of the packages are deleted, `YaaccLogger` is plugged into `LibLog`, and
  the tests of YAACC that need the app stay where they are. Not before the player has run stably on the devices (task 7).

## D14 The audience of yaasp: Android 4.4 up to 8.0 (2026-12-24)

- **yaasp fills the gap below YAACC.** YAACC needs Android 8.1 (`minSdkVersion 27`); yaasp is for the devices from Android 4.4 (API 19) up to Android 8.0 (API 26) that are too old for YAACC but still
  good enough for audio streaming. Newer devices use YAACC directly.
- **Consequences:** work, tests and device runs aim at API 19 to 26. Behaviour that only matters from Android 8.1 up (limits of foreground services at boot, newer permission rules) is not handled here;
  the app is still installable on newer versions (no `maxSdk`), but nothing is added for them. Decided by the owner 2026-12-24 (the start of the player at boot without the Android 15 fallback).
- **Test devices:** the 4.4 emulator image (API 19), and the real devices with Android 4.4 and 6 (task 7); an Android 7 or 8.0 run would complete the range.

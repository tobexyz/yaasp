# Tasks (all open; the spec is an idea, owner, 2026-12-08)

- [x] 1. Measure the dependencies of `sendspin/*` (player side) and `multiroom/*` on app classes (O1); list the interfaces needed. Read-only. Done 2026-12-23: see `dependencies.md` (92 files, three app classes outside the set).
- [~] 1b. Own mDNS (D10, `mdns.md`): module `mdns` of `yaasp`, pure Java 8, tests first. **Done:** codec, service cache, browser, advertiser (probing, rename, tie-break, announce, answer, goodbye), `Mdns` facade, `UdpTransport`, `ThreadScheduler`; 233 JVM tests, mutation-checked; interoperability with python-zeroconf both ways over real multicast (`mdns/interop/run.sh`, CI job). **App glue done 2026-12-23** (`MdnsAdvert`: MulticastLock, interface and address choice, restart when the address changes). **Open:** the test on a real 4.4 device (O6: port 5353 beside `mdnsd`).
- [x] 2. (License decided: GPL 3 for both, D11.) README, GPL 3 and CI exist in both (`yaasp`: mdns job; `yaacc-libs`: JVM tests and lint at `minSdk 19`, workflow written 2026-12-23; first run when pushed).
- [x] 3. `yaacc-libs`: extract `multiroom` and `sendspin` with history; the interfaces of task 1; the tests move along; JVM tests green. Done 2026-12-23 (127 + 65 files, history kept; tests that need the app, the hub or Snapcast classes stay in `yaacc-code`; logger: `LibLog`).
- [x] 4. `AudioTrackSink`: fallback for the old `AudioTrack` constructor below API 23 / 26; lint `NewApi` clean at `minSdk 19`. **Gate G1 (D9):** then decide library or copies. Done 2026-12-23: lint clean, G1 passed (D12).
- [~] 5. **Software FLAC decoder** (D8, R6) in `yaacc-libs` `multiroom/codec`, as a `FrameDecoder` behind `DecoderFactory`. **Done 2026-12-23:** `SoftwareFlacDecoder` (pure
  Java 8; fixed, LPC, constant, verbatim; both Rice methods; all stereo modes; wasted bits; 16/24 bit, 1 to 8 channels; CRC-8 and CRC-16; resync after a bad frame with a work
  budget), tested against 62 fixtures made by ffmpeg's encoder (each checked against the STREAMINFO MD5 and against ffmpeg's own decode), the hub's `FlacEncoder`
  and an independent frame writer, with every single-bit flip and every truncation of frames refused, and fuzz; 81 + 9 mutants of the decoder and the factory rule
  killed. `DefaultDecoderFactory`: platform decoder if there is one, else the software decoder (`softwareFlacFirst` forces it); `SendspinCodecs.order` already offers
  FLAC by default, so every device offers it. **Open:** the measurement on the slowest device (O7). On the build machine (JVM, `SoftwareFlacBenchmark`): 520 times real
  time (16 bit, 44.1 kHz) and 210 times (24 bit, 96 kHz) with the JIT; with the JIT off (`-Xint`, a worse case than any Dalvik with a JIT) 25 and 10 times real time,
  that is 4 and 10 % of one desktop core.
- [x] 6. `yaasp`: service with version gates, settings (name, codecs, unpaired switch), pairing by token, display screen; submodule of the library. Done 2026-12-23 (first version, not yet run on a device):
  module `app` (`de.yaacc.yaasp`, `minSdk 19`, `targetSdk 35`, plain framework `Activity`s, Holo/Material by version): `PlayerService` (foreground service, channel from API 26, service type
  from API 29, wake and Wi-Fi lock only while a stream plays, listener on port 8928 or any free port), `MdnsAdvert` (own mDNS, `MulticastLock`, interface and address by the Wi-Fi address,
  address checked every 10 s), `MainActivity` (player switch, name, PCM/FLAC/Opus (Opus from API 21), the four display roles, unpaired switch, token with copy and withdraw, code pairing
  with the fixed code, paired servers with forget, status), `DisplayActivity` (cover, text, colours, visualizer; moved from YAACC without AndroidX), launcher icon, strings in en and de.
  The library is the submodule `libs/yaacc-libs` (branch `feat/extract-player-core`); `InboundServer`, `SendspinSelf`, `SendspinServiceType`, `AddressFilter` were copied into it for this.
  `./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease` is green (lint: no issues; the release APK with R8 is 276 KB); the CI job `app` builds the
  same and uploads the debug APK. The pure parts (`Advert`, `AddressChoice`, `DeviceCodecs`) have 16 JVM tests, mutation-checked (all mutants killed).
- [~] 7. Run on a modern phone first, then on the Android 6 and 4.4 devices (O2, O3, O5); write down the results.
  **Emulator smoke test 2026-12-24** (Android 4.4 x86 image, software emulation, no KVM; not a substitute for the devices): the debug and the R8 release build install and start; the
  foreground service runs; port 8928 answers the WebSocket upgrade with 101; the mDNS advertisement starts (`announced`); the reference server of the Sendspin rig (`HubRigTest`) played a
  10 s and a 15 s tone to the app, FLAC only: the platform has no FLAC decoder on this image (`Unable to instantiate a decoder for type 'audio/flac'`), the software decoder took over, no
  crash. **Found and fixed by it:** Dalvik loads only `classes.dex`; core library desugaring forces `multiDexEnabled true`, AGP splits even the 280 KB release APK in two dex files, and the
  app died with `NoClassDefFoundError` at the first start. Fix: `androidx.multidex:multidex` and `YaaspApplication extends MultiDexApplication` (needs `android.useAndroidX=true`).
  **2026-12-24, after the first real device run:** FLAC gave no sound and a QR code for pairing was missing. FLAC is now always decoded by our own decoder (`DefaultDecoderFactory(platform, true)`; the platform decoder was a "guess that needs a device", cause on the device not yet confirmed); the token dialog shows the token as a QR code (zxing core, drawn here, scanned by the server) and the code dialog shows live what a server that pairs asks for (digits or QR) and the fixed code. The QR of the screenshot from the 4.4 emulator was read back with the zxing reader.
  **Start with the device (2026-12-24):** setting `yaasp_start_on_boot`, off by default; `BootReceiver` is declared disabled and `BootStart.apply` enables it only while the setting is on (with it off the device's start does not start the app at all). Tested on the 4.4 emulator with a real reboot: off, nothing runs; on, the service runs as a foreground service without an activity.
  Lesson: every release gets this smoke test on a 4.4 image before it is tagged. **Still open (the devices):** sound quality and sync on real hardware, mDNS beside `mdnsd` (O6),
  decode speed on the slowest device (O7), Android 6 (Doze), the screens on real displays.
- [~] 8. F-Droid metadata for the player (D4). Done 2026-12-23: `fastlane/metadata/android` (en-US, de-DE, changelog 1), draft recipe `fdroid/de.yaacc.yaasp.yml` with `submodules: true`, notes in `fdroid/README.md`. **Open:** screenshots from a device, the tag, the submission to `fdroiddata` (owner).
- [~] 9. Freeze rule and porting of fixes between `yaacc-code` and the library (D2); then the migration of YAACC to the library. Rule written 2026-12-23 (D13). **Open:** the migration (after the player runs stably on the devices).
- [ ] 10. Snapcast module (D3).

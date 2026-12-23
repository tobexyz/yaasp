# Tasks (all open; the spec is an idea, owner, 2026-12-08)

- [x] 1. Measure the dependencies of `sendspin/*` (player side) and `multiroom/*` on app classes (O1); list the interfaces needed. Read-only. Done 2026-12-23: see `dependencies.md` (92 files, three app classes outside the set).
- [~] 1b. Own mDNS (D10, `mdns.md`): module `mdns` of `yaasp`, pure Java 8, tests first. **Done:** codec, service cache, browser, advertiser (probing, rename, tie-break, announce, answer, goodbye), `Mdns` facade, `UdpTransport`, `ThreadScheduler`; 233 JVM tests, mutation-checked; interoperability with python-zeroconf both ways over real multicast (`mdns/interop/run.sh`, CI job). **Open:** the app glue (MulticastLock, interface and address choice, restart on a change of the address) when the app module exists; the test on a real 4.4 device (O6: port 5353 beside `mdnsd`).
- [x] 2. (License decided: GPL 3 for both, D11.) README, GPL 3 and CI exist in both (`yaasp`: mdns job; `yaacc-libs`: JVM tests and lint at `minSdk 19`, workflow written 2026-12-23; first run when pushed).
- [x] 3. `yaacc-libs`: extract `multiroom` and `sendspin` with history; the interfaces of task 1; the tests move along; JVM tests green. Done 2026-12-23 (127 + 65 files, history kept; tests that need the app, the hub or Snapcast classes stay in `yaacc-code`; logger: `LibLog`).
- [x] 4. `AudioTrackSink`: fallback for the old `AudioTrack` constructor below API 23 / 26; lint `NewApi` clean at `minSdk 19`. **Gate G1 (D9):** then decide library or copies. Done 2026-12-23: lint clean, G1 passed (D12).
- [ ] 5. **Software FLAC decoder** (D8, R6) in `yaacc-libs` `multiroom/codec`, as a `FrameDecoder` behind `DecoderFactory`. Tests first: round trip with the Java
  `FlacEncoder`, fixtures from the C++ encoder of the ESP core (and libFLAC if reachable), corrupt/truncated/random input (bounded fuzz), mutation checks on the Rice,
  LPC and stereo paths. Then the factory rule (platform decoder if there is one, else the software decoder), `SendspinCodecs.order` offers FLAC on every device,
  and the measurement on the slowest device (O7) with PCM as the fallback.
- [ ] 6. `yaasp`: service with version gates, settings (name, codecs, unpaired switch), pairing by token, display screen; submodule of the library.
- [ ] 7. Run on a modern phone first, then on the Android 6 and 4.4 devices (O2, O3, O5); write down the results.
- [ ] 8. F-Droid metadata for the player (D4).
- [ ] 9. Freeze rule and porting of fixes between `yaacc-code` and the library (D2); then the migration of YAACC to the library.
- [ ] 10. Snapcast module (D3).

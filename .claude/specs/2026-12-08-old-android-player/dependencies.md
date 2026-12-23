# Dependency measurement (task 1, O1) — 2026-12-23

Read-only. Source state: `yaacc-code` branch `feat/sendspin-group-manager` at `acee2fd3`. Method: every `import` and every same-package reference of the candidate
packages (163 files) was followed to its target (a transitive closure from the player side), and every `android.*`/`java.*` class and method that appears was
looked up in the SDK's `api-versions.xml` (platform 35) for its `since` level. Methods are matched by name, so the method list below over-reports; lint at
`minSdk 19` is still the real check (task 4). Nothing was run on a device.

**Target (owner, 2026-12-23): a full-featured Sendspin client on the old devices with the roles `player` (audio), display (artwork/metadata), colour and visualizer.**

## Result in one paragraph

The player side is clean. Starting from `sendspin/player` and `client/PlayerSession` the closure is **92 files, about 17,000 lines**, and it reaches only **three
classes outside the candidate packages**: `util.YaaccLogger`, `sendspin.SendspinClientPairings` and `sendspin.StringSetStore` (the last two are already
Android-free: the pairings sit behind the `StringSetStore` interface, the settings behind `BooleanSource`/`IntSource`). The coupling to the app is in the
**Android service and the screens**, which are app code anyway and are written again in `yaasp`: `SendspinPlayerService`, `SendspinDisplayActivity`,
`SendspinVisualizerSection` and the settings screens. So O1 is the "few interfaces" case, not a larger refactor.

## The player-side closure (what goes to `yaacc-libs`)

| package | files | lines | note |
|---|---|---|---|
| `sendspin/secure` | 12 | 1541 | pure Java, BouncyCastle lightweight API only |
| `sendspin/session` | 13 | 3865 | pure; one `android.os.Looper` use in `CommandThread` (API 1: fine); `org.json` is the platform's |
| `sendspin/client` | 11 | 2499 | pure except `YaaccLogger` (and `org.json`); holds `PlayerSession`, `ArtworkStream`, `VisualizerStream`, `DisplayRoles` |
| `sendspin/pairing` | 3 | 413 | pure |
| `sendspin/player` | 12 | 1809 | everything except the service: `SendspinPlayerHost`, the audio engine glue, `DisplayLook`, `DisplaySnapshot`, `PeakHold`, `SpectrogramHistory`, `VisualizerPalette`, `VisualizerStyle`, `PlayerArbiter` |
| `multiroom/engine` | 21 | 4413 | `AudioTrackSink` is the Android part (`AudioTrack`, `AudioAttributes`, `AudioTimestamp`) |
| `multiroom/codec` | 12 | 1569 | `MediaCodecDecoder` is the Android part; the rest (Ogg, PCM, headers, FLAC header) is pure |
| `sendspin/hub` | 3 of 11 | 218 | only `Connector`, `Endpoint`, `HubClock`: they are the client side's link and clock and move to `client/` |
| `sendspin/control` | 2 of 10 | 444 | only `ColorAnalyzer` and `ColorTuning` (used by `VisualizerPalette` and by the canvas view): move to a neutral `color` package |
| `sendspin` (top level) | 2 | 253 | `SendspinClientPairings`, `StringSetStore` |
| `util` | 1 | 151 | `YaaccLogger` |

Not needed by the player and **not** part of the first extraction: `sendspin/hub` (the rest: `HubConnection`, `PcmStreamer`, `SourceIngress`, ... are the
server/source side), `sendspin/control` (the rest: the controller host and logic, `ArtworkFeed`, `VisualizerAnalyzer`/`VisualizerFeed`/`VisualizerSession` are the
server's), `multiroom/feed` (the ExoPlayer tap: `androidx.media3`, used by the app's source players and by `PcmStreamer`; the library must not depend on Media3),
`sendspin/SendspinHub` (1451 lines: the app's hub, singleton, server and settings).

## App couplings that must be cut (the interfaces)

1. **Logger.** `YaaccLogger` (static, uses `Context`, preferences, `android.util.Log`): used by 14 files in the set. A small `Log` interface in the library (a static
   holder with a no-op default and an `android.util.Log` implementation in the app) keeps the call sites as they are.
2. **`SendspinPlayerService` → `SendspinHub`.** The service uses three things of the hub: `clientKeys()` (the identity), `clientPairings()`, `clientCodePairing()`.
   `yaasp` has no hub: it builds these three itself (identity and pairing store behind `StringSetStore`, kept in `SharedPreferences`).
3. **Settings.** `SendspinSettings` (410 lines, no Android import) and `SendspinCodecs` are already pure: move them as they are; the player needs only the player
   and display-role keys.
4. **Names and addresses.** `SendspinAddress`, `SendspinRowText` (pure helpers, no Android import) are used by the discovery report and the service: move.
5. **`multiroom/discovery`** references `snapcast.discovery.ServerKey` (`ServerEndpoint.toKey()`): a Snapcast concept in a shared package; not on the player
   path, fix when the Snapcast module comes (D3).
6. **UI.** `R`, `Yaacc` (notification channel and group constants), `NotificationId` and AppCompat are used only by the service and the screens.

## The four roles

| role | library part | screen part |
|---|---|---|
| audio (`player`) | `PlayerSession`, `multiroom/engine`, `multiroom/codec`, `AudioTrackSink`, `MediaCodecDecoder` | none |
| display (artwork, metadata) | `client/ArtworkStream`, `client/DisplayRoles`, `session/ArtworkWire`, `ArtworkLayout`, `player/DisplayLook`, `DisplaySnapshot` | `SendspinDisplayActivity` (298 lines: `AppCompatActivity`, `R`, framework views and bitmaps) |
| colour | `player/VisualizerPalette` + `control/ColorAnalyzer`, `ColorTuning` | part of the display screen ("light") |
| visualizer | `client/VisualizerStream`, `session/VisualizerMessages`, `player/PeakHold`, `SpectrogramHistory`, `VisualizerPalette`, `VisualizerStyle` | `VisualizerCanvasView` (212 lines: a plain `View` with `Canvas` and `Paint`, no AndroidX), `SendspinVisualizerSection` (103 lines: preferences, `R`) |

(Role assignment by names, imports and the sizes; the code of the screens was read only as far as the imports.) The screens use only framework widgets apart
from `AppCompatActivity` and `AlertDialog`: they are rewritten for `yaasp` on a framework `Activity` (AppCompat needs API 21), with the same layouts where the
framework allows.

## Platform API findings (against `minSdk 19`)

The player-side set has **very few** calls above API 19:

| API | where | what to do |
|---|---|---|
| `AudioAttributes` (21), `AudioTrack.Builder` (23), `setPerformanceMode` (26), `AudioTrack.setVolume` (21), `getBufferSizeInFrames` (23), `getBufferCapacityInFrames`/`getUnderrunCount` (24), `get/setStartThresholdInFrames` (31) | `AudioTrackSink` | the old `AudioTrack` constructor and `setStereoVolume` below 21; the diagnostics getters behind version checks |
| `MediaCodec.getInputBuffer/getOutputBuffer` (21), `MediaCodecList.findDecoderForFormat` (21) | `MediaCodecDecoder` | the array API `getInputBuffers()` below 21; `MediaCodecList(ALL_CODECS)` lookup |
| `NsdServiceInfo.setAttribute` / `getAttributes` (**21**) | `SendspinServerAdvert`, `SendspinNsd` | **on 4.4 `NsdManager` cannot set or read TXT records.** The Sendspin announcement and the server list depend on them (`path`, ids). 4.4 needs its own mDNS (bundled small library or our own responder) or dialing in to a server by address: this makes O3 a **must**, not an option |
| `java.util.function.*`, `List.sort`/`replaceAll` (24), `java.util.Base64` (26) | 13 files | covered by core library desugaring (as the spec already says) |
| `List.of`, `Set.of` (Java 9), `List.copyOf`, `Arrays.compare` (Java 9) | `SendspinPlayerHost`, `ControllerMessages` (server side, not in the closure), `OggPacketReader`, `ClockOffsetFilter` | not covered by desugaring: replace by `Arrays.asList`/`Collections.unmodifiable*` and a small compare |
| `Context.startForegroundService` (26), `ServiceInfo.FOREGROUND_SERVICE_TYPE_*` (29), `NotificationChannel` (26) | `SendspinPlayerService` | version gates (the service is rewritten in `yaasp` anyway) |

No TLS, no `java.time`, no streams, no `Optional` in the candidate packages (checked by imports). Third-party: `org.bouncycastle` (lightweight API only) and
the platform's `org.json`.

## What this changes in the spec

- **O1 is answered:** a handful of interfaces (logger, three hub getters) and moving about 5 classes between packages (`Connector`, `Endpoint`, `HubClock`,
  `ColorAnalyzer`, `ColorTuning`). Task 3 is the "few interfaces" case.
- **O3 becomes a requirement** (mDNS without `NsdServiceInfo` attributes on 4.4) and is entered as its own task.
- The player library excludes `multiroom/feed` and the server side of `sendspin/hub` and `sendspin/control`; Media3 must not enter the library.
- The screens (display, colour, visualizer) are written again for the framework `Activity`; their logic (`DisplayLook`, `VisualizerPalette`, ...) is in the library.

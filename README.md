# yaasp

Yet another Android Sendspin player: a full-featured Sendspin client (roles `player`, display, colour and visualizer) for old Android devices
(Android 4.4 and newer, `minSdk 19`).

Status: in the planning and first-building phase. The plan is in `.claude/specs/2026-12-08-old-android-player/` (requirements, design, decisions, tasks,
the dependency measurement and the design of the own mDNS).

## Modules

- `mdns` — mDNS / DNS-SD in pure Java 8 (browse and advertise `_sendspin._tcp` and `_sendspin-server._tcp`), because `NsdManager` cannot handle TXT records
  before Android 5. JVM tests: `./gradlew :mdns:check` (this also checks that no API is used that Android 4.4 does not have).

Licensed under the GNU General Public License v3.

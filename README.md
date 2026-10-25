# MadPlus Telemetry

MadPlus is an Android telemetry companion and realtime lobby platform for
Madcar Racing. The Android client observes game traffic through a scoped
`VpnService`, extracts supported race telemetry, renders HUD and timing views,
and synchronizes private-lobby state with the server module.

## What is included

- Android client in Kotlin and Jetpack Compose
- Scoped UDP telemetry capture and parsing
- HUD, lap timing, radar, leaderboard, account, and lobby features
- Optional tap-to-toggle boost overlay and automatic short-shift gearbox
- Server-authoritative private lobbies and flag state
- Offline telemetry and track reconstruction tools
- Unit tests for core account, networking, lobby, and timing logic

The project does not include game binaries, captured network traffic, generated
decompilation output, or external media archives.

## Requirements

- JDK 17 or newer
- Android SDK with a configured `ANDROID_HOME`
- Android SDK Platform and Build Tools versions required by
  `app/build.gradle.kts`
- Python 3.10 or newer for offline tools

The Gradle wrapper is included, so a system Gradle installation is not needed.

## Build

```bash
./gradlew assembleDebug
```

The debug APK is written to
`app/build/outputs/apk/debug/app-debug.apk`.

## Test

```bash
./gradlew test
```

Run the server checks with:

```bash
./gradlew :server:test
```

## Run the lobby server

Configure the required token secret before starting the service:

```bash
export MADPLUS_TOKEN_SECRET="$(openssl rand -base64 32)"
./gradlew :server:run
```

See [`server/README.md`](server/README.md) for the complete configuration and
deployment contract.

## Offline tools

The scripts in `tools/` process previously recorded JSONL telemetry outside the
Android VPN path. They require the dependencies listed in
[`tools/requirements.txt`](tools/requirements.txt).

```bash
python3 -m pip install -r tools/requirements.txt
python3 tools/reconstruct_track.py session.jsonl --output reconstructed
python3 tools/plot_track.py reconstructed/fused_map.csv \
  --output reconstructed/track_map.png
```

See [`tools/README.md`](tools/README.md) for supported inputs and output
formats.

## Repository layout

| Path | Purpose |
| --- | --- |
| `app/` | Android client, assets, schemas, and tests |
| `server/` | Realtime lobby service |
| `tools/` | Offline telemetry and track-analysis utilities |
| `gradle/` | Gradle wrapper support files |

## Development notes

Telemetry parsing depends on the current game network format and may require
updates when the game changes. The VPN is intentionally scoped to the game
package so unrelated device traffic is not routed through the service.
The optional boost feature rewrites the local vehicle's outgoing velocity state:
it ramps exponentially to 10 times the speed at activation over 1.5 seconds
(it never reduces native speed), and only applies while moving forward with at
least 75% throttle and no significant braking. The automatic gearbox hook is
temporarily disabled so the game handles gearing normally. When enabled, its
automatic shifts use
redline-relative thresholds (86% up at full throttle, 82% at partial throttle,
and 92% as an RPM-limit fallback; downshifts begin at 68% under braking.
Upshifts wait 350 ms and downshifts 250 ms after shift acknowledgment. Boost is
intended for solo hot-lapping, not shared races.
The Developer Settings telemetry recorder can also be started from Settings
under Gameplay as a boost-test log. It writes JSONL samples with velocity,
throttle, brake, gear, RPM, and the boost armed state to the selected telemetry
folder; outbound samples are captured after the boost packet rewrite and include
the pre-boost speed and whether that packet's velocity was changed.

Do not commit credentials, captured user traffic, generated APKs, build
directories, or private deployment configuration.

## License

See [`LICENSE`](LICENSE).

## Contributors

| # | Contributor | Commits | Additions | Deletions |
| --- | --- | ---: | ---: | ---: |
| 1 | [@Gofretfkintank](https://github.com/Gofretfkintank) | 651 | +26,804 | -7,789 |
| 2 | [@claude](https://github.com/claude) | 249 | +13,192 | -1,894 |
| 3 | Other (email not linked to a GitHub account) | 139 | +28,734 | -6,103,961 |
| 4 | [@Kali25466](https://github.com/Kali25466) | 12 | +16,124 | -1,269,599 |

All-time numbers from GitHub's contributors statistics, updated 2026-10-14.

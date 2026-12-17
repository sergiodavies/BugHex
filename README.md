# BugHex

**An Android port of [Mzinga](https://github.com/jonthysell/Mzinga)**, Jon Thysell's engine and
computer player for the board game Hive. Mzinga's rules engine and AI are translated to Kotlin and
checked move by move against the original, and wrapped in a touch-first Android app with games
against the computer, on one phone, or between two phones over Wi-Fi or Bluetooth.

Free and open source software (GPL-3.0-or-later). No ads, no purchases, no accounts, no
tracking. Two-phone games connect the phones directly: there is no server.

[![CI](https://github.com/sergiodavies/BugHex/actions/workflows/ci.yml/badge.svg)](https://github.com/sergiodavies/BugHex/actions/workflows/ci.yml)
[![Licence: GPL v3 or later](https://img.shields.io/badge/licence-GPL--3.0--or--later-blue)](LICENSE)

<p>
  <img src="docs/screenshots/game-moves.png" width="240" alt="A game in progress: a selected Spider and the cells it can reach">
  <img src="docs/screenshots/stacks.png" width="240" alt="A position with all expansion pieces and a stacked Mosquito">
  <img src="docs/screenshots/dark.png" width="240" alt="The same position in dark mode">
</p>

*BugHex is not affiliated with or endorsed by Gen42 Games, the publisher of Hive, nor by
Jon Thysell or the Mzinga project.*

## Features

- **Rules**: the base game plus the Mosquito, Ladybug and Pillbug expansions, in any combination.
- **Against the computer**: Mzinga's AI with its trained weights, at four levels: looking one or
  two moves ahead, or thinking for about 2 or 8 seconds a move. It runs in the background on
  several cores, like Mzinga's own engine.
- **Same phone**: two players take turns.
- **Two phones over Wi-Fi**: the hosting phone advertises the game on the local network and the
  other phone picks it from a list, or types the host's address and port (this also works over a
  VPN). No internet connection is needed.
- **Two phones over Bluetooth**: works anywhere, without a network.
- Pinch to zoom, drag to pan, tap a piece to see where it can go. Stacks show their height, and a
  long press lists the pieces in a stack.
- Undo (local games), hint, resign, rematch, reconnection after a dropped connection, and
  automatic saving of games on one phone.
- Light and dark themes, portrait and landscape.

## Install

Download the APK from the [latest release](https://github.com/sergiodavies/BugHex/releases/latest)
and open it on your phone. Android will ask you to allow installing apps from your browser or
file manager. Android 8.0 or later is required.

To update, open the new APK the same way: it installs over the old version and keeps your saved
game. **If the update seems to hang**, Google Play Protect is probably scanning the new version,
which it does for every new release of an app it doesn't know yet, and some phones don't show
this while updating. Wait a few minutes, or open the Play Store, tap your profile picture, then
*Play Protect*, and act on the notice about BugHex there.

## How the port was checked

The port follows Mzinga commit
[`d57e5e9`](https://github.com/jonthysell/Mzinga/commit/d57e5e903f5ca0e0eb6d7f08b25abea95f49bf2a)
(May 2025) closely enough to reproduce its behaviour exactly, including which move the AI picks
among moves with equal scores. That depends on .NET details, which are ported too:
`List.Sort`'s unstable introsort, `List.BinarySearch` and `double.CompareTo`.

- **Mzinga's own test suite**, translated and run on Mzinga's unchanged test files: Perft counts
  (the number of possible games a set number of moves deep) for all 8 game types to depth 6,
  including 192,353,904 positions for the game with all expansions; the valid-move, invalid-move
  and real-game cases; and the AI puzzles. Perft to depth 5 runs in CI; depth 6 with `-Pslow`.
- **Side by side with Mzinga's engine**: [`tools/compare_engines.py`](tools/compare_engines.py)
  plays the same games on both engines through the Universal Hive Protocol and requires identical
  output: every list of legal moves (same moves, same order), every game string, undo, and the AI's
  chosen move. The latest run ([logs](docs/verification/)) compared 187,640 legal moves and
  2,171 AI decisions over 56 games in all 8 game types, 33 of them played
  to the end: all identical. The *Verify against Mzinga* workflow repeats this on every pull
  request that touches the engine.
- **App tests** (Robolectric): a whole game against the computer through the app's screen logic,
  and two copies of the app playing each other over a real TCP connection (moves, resign, rematch,
  disconnection). The tests also render the screens to images, like the ones above.

The port differs from Mzinga only in ways that don't change its behaviour:

- Positions and moves are packed into integers. Generating moves is about 2.5 times faster than in
  Mzinga on the same machine, so the timed AI levels search deeper.
- Mzinga builds a 33 MB table of random numbers for position hashing. The port computes each value
  on demand from the same generator, which gives identical numbers without the memory.
- Mzinga's `EngineConfig.GetMetricWeights` overwrites the base game's AI weights after an expansion
  game in the same engine session. The port copies the weights instead.

## Project layout

| Path | What it is |
|---|---|
| `engine/` | The Kotlin port of Mzinga's rules engine (`Board`), AI (`GameAI`) and UHP engine. Plain Kotlin, no Android code, usable on its own. |
| `cli/` | A UHP command-line engine built on the port, for comparing it with Mzinga. |
| `app/` | The Android app (Jetpack Compose). |
| `tools/compare_engines.py` | The side-by-side comparison with Mzinga. |
| `docs/` | Screenshots and verification logs. |
| `fastlane/` | App store metadata (description, screenshots, icon), as read by F-Droid. |

### Two-phone protocol

Both connections carry the same line-based protocol (see `app/.../net/Protocol.kt`). Moves travel
in UHP notation, and each phone checks every move it receives with its own copy of the rules, so
the two boards can't silently drift apart. The host chooses the pieces and colours and, after a
dropped connection, sends its game again when the other phone reconnects.

## Building

Requirements: JDK 17 or later and the Android SDK with platform 36 (set `ANDROID_HOME`, or
`sdk.dir` in `local.properties`).

```sh
./gradlew :app:assembleDebug          # app/build/outputs/apk/debug/app-debug.apk
./gradlew :engine:test                # engine tests; add -Pslow for Perft depth 6
./gradlew :app:testDebugUnitTest      # app tests; screenshots in app/build/screenshots
```

To compare with Mzinga locally (needs the .NET 8 SDK):

```sh
git clone https://github.com/jonthysell/Mzinga && git -C Mzinga checkout d57e5e9
dotnet build Mzinga/src/Mzinga.Engine/Mzinga.Engine.csproj -c Release
./gradlew :cli:installDist
python3 tools/compare_engines.py "dotnet Mzinga/src/Mzinga.Engine/bin/Release/net8.0/MzingaEngine.dll" \
    cli/build/install/cli/bin/cli --games 4 --plies 150 --depth 3 --every 1 --ai-play 0.85
```

### Release builds

Release APKs are signed with a key that is never committed. For a local signed build, copy
`keystore.properties.example` to `keystore.properties` and fill it in. On GitHub, pushing a tag
such as `v0.1.0` runs the *Release* workflow, which tests, builds and signs the APK with the key
stored in the repository's secrets and publishes it as a release (see
`.github/workflows/release.yml` for the secrets it needs). Without a key, release builds fall
back to the debug key, which is only suitable for testing.

The store description, screenshots and icon that F-Droid uses are in `fastlane/metadata/android/`.

## Known limitations

- Two-phone play (over Wi-Fi or Bluetooth) has not yet been tested on real phones. The connection
  logic has been tested only between two copies of the app on one computer.
- The UI has so far been checked in renderings from the tests, not on a physical phone.
- Undo is not available in two-phone games.

Reports from real devices are very welcome: see [CONTRIBUTING.md](CONTRIBUTING.md).

## Licence

BugHex is Copyright (c) 2026 Sergio Davies and is free software: you can redistribute it and/or
modify it under the terms of the [GNU General Public License](LICENSE) as published by the Free
Software Foundation, either version 3 of the License, or (at your option) any later version.

In short: anyone may use, study, change and share BugHex, but anyone who distributes it or a
modified version must release it under the same licence with its complete source code, so every
derivative stays open source.

BugHex is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even
the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU General
Public License for more details.

As an additional permission under section 7 of the GPL, BugHex may also be distributed through the
Apple App Store and similar app stores, whose terms would otherwise conflict with the GPL, as long
as the full source code stays available under the GPL. See
[LICENSE-APP-STORE-EXCEPTION.md](LICENSE-APP-STORE-EXCEPTION.md). This only adds rights: BugHex
remains free and open source software.

The parts that come from Mzinga (the translated engine, its trained AI weights and its test
cases) and from the .NET runtime were released under the MIT licence, which is compatible with
the GPL; their copyright and licence notices are kept. See
[NOTICE.md](NOTICE.md), [LICENSE-Mzinga.md](LICENSE-Mzinga.md) and
[LICENSE-dotnet-runtime.txt](LICENSE-dotnet-runtime.txt).

## Credits

- [Mzinga](https://github.com/jonthysell/Mzinga) by Jon Thysell: the rules engine, the computer
  player and its trained weights, the test cases, and the Universal Hive Protocol.
- Hive was designed by John Yianni and is published by Gen42 Games.

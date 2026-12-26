# BugHex

**A port of [Mzinga](https://github.com/jonthysell/Mzinga) for Android, Windows and Linux**:
Jon Thysell's engine and computer player for the board game Hive. Mzinga's rules engine and AI are
translated to Kotlin and checked move by move against the original, and wrapped in a touch-first
Android app and a desktop app, with games against the computer, on one device, or between two
devices: phones over Wi-Fi or Bluetooth, and phones and computers on the same network, in any mix.

Free and open source software (GPL-3.0-or-later). No ads, no purchases, no accounts, no
tracking. Games between two devices connect them directly: there is no server.

[![CI](https://github.com/sergiodavies/BugHex/actions/workflows/ci.yml/badge.svg)](https://github.com/sergiodavies/BugHex/actions/workflows/ci.yml)
[![Licence: GPL v3 or later](https://img.shields.io/badge/licence-GPL--3.0--or--later-blue)](LICENSE)

<p>
  <img src="docs/screenshots/game-moves.png" width="240" alt="A game in progress: a selected Spider and the cells it can reach">
  <img src="docs/screenshots/stacks.png" width="240" alt="A position with all expansion pieces and a stacked Mosquito">
  <img src="docs/screenshots/dark.png" width="240" alt="The same position in dark mode">
</p>
<p>
  <img src="docs/screenshots/desktop.png" width="600" alt="The desktop app: a position with stacks, and the cells a Spider from the hand can reach">
</p>

*BugHex is not affiliated with or endorsed by Gen42 Games, the publisher of Hive, nor by
Jon Thysell or the Mzinga project.*

## Features

- **Rules**: the base game plus the Mosquito, Ladybug and Pillbug expansions, in any combination.
- **Against the computer**: Mzinga's AI with its trained weights, at six levels: looking one or
  two moves ahead, thinking for about 2 or 8 seconds a move, *Master*, and *Extreme*, thinking for
  as long as you choose (1 second to an hour a move), with *Move now* to make it play the best move
  found so far. *Master* and *Extreme* use BugHex's own search (`StrongAI`), with the same rules
  and evaluation as Mzinga's: it orders moves better (killer and history heuristics), reduces late
  quiet moves, and doesn't skip the quiescence search around the queens the way Mzinga's zero-width
  windows do. At the same time a move it beat Mzinga's search 37–2 (1 draw) at 0.3 s and 20–0 at
  2 s (`StrengthMatchTest`, run with `BUGHEX_MATCH=games,ms,gametype`). Hints use it too.
- **Same device**: two players take turns.
- **Confirm before the turn passes**: in games between two players, on one device or two, a move
  stays on the board with *Confirm* and *Take back*, so a move that looks wrong once the piece is
  there can still be changed. Nothing reaches the other device until it is confirmed.
- **Two devices over Wi-Fi**: the host advertises the game on the local network and the other
  device picks it from a list, or types the host's address and port (this also works over a
  VPN). No internet connection is needed.
- **Two phones over Bluetooth**: works anywhere, without a network.
- **Computers too**: the Windows and Linux app plays the same network games, against another
  computer or against a phone, and finds games hosted by either (it has no Bluetooth).
- Pinch (or the mouse wheel) to zoom, drag to pan, tap or click a piece to see where it can go.
  Stacks show their height, and a long press (or a right click) lists the pieces in a stack.
- Undo, hint, resign, rematch, and reconnection after a dropped connection. In network games,
  undo asks the other player, who can allow it or not, for your last move while they haven't
  replied to it.
- **Chat** between the two players of a network game, kept with the saved game.
- **Hints and an advantage bar**: the bar shows the engine's estimate of who is ahead (a short
  search after each move), and says so when it finds a win that can't be stopped. It is an
  estimate from Mzinga's scoring, not a probability. In network games, hints and the bar are off
  until both players agree to allow them.
- **How bugs move**: a summary of each bug's moves, from the menu or by long-pressing a piece
  in hand.
- **Your record**: games won, lost and drawn against each computer level and each player (told
  apart by their installation id, so a renamed device stays the same player). Only games ended on
  the board count: not resigned or abandoned games, nor games on one device. A game undone after it
  ended and finished again counts with its final result.
- Every game is saved after each move, against the computer, on one device or over the network,
  and listed under *Saved games* to resume later. A network game is saved on both devices: the
  device that hosted it hosts it again, the other rejoins, and they continue from the more
  advanced copy, so a move made just before the connection dropped isn't lost.
- Light and dark themes, portrait and landscape.

## Install

### Android

Download the APK from the [latest release](https://github.com/sergiodavies/BugHex/releases/latest)
and open it on your phone. Android will ask you to allow installing apps from your browser or
file manager. Android 8.0 or later is required.

To update, open the new APK the same way: it installs over the old version and keeps your saved
game.

**If the update seems to take forever** (the installation window stays open and never
completes, with no message), Google Play Protect's scan of the new version has got stuck. This
is a known issue: BugHex is installed from outside the Play Store, so Play Protect doesn't know
it. To get past it:

1. Open the Play Store, tap your profile picture, then *Play Protect* and the settings icon.
2. Turn off *Scan apps with Play Protect*.
3. Install the new APK again: it now completes, and your saved games are kept.
4. **Turn *Scan apps with Play Protect* back on**, so other apps are still checked.

Alternatively, install the update from a computer with `adb install -r BugHex-x.y.z.apk`
(USB debugging on), which also keeps your saved games.

### Windows and Linux

The [releases](https://github.com/sergiodavies/BugHex/releases/latest) have, from version 0.2.0:

| File | For |
|---|---|
| `BugHex-<version>.msi` | Windows 10 and 11 (64-bit): installs for the current user, no administrator rights needed |
| `BugHex-<version>-windows-x64.zip` | Windows, without installing: unzip and run `BugHex.exe` |
| `bughex_<version>-1_amd64.deb` | Debian, Ubuntu, Linux Mint and similar: `sudo apt install ./bughex_<version>-1_amd64.deb` |
| `bughex-<version>-1.x86_64.rpm` | Fedora, openSUSE and similar: `sudo dnf install ./bughex-<version>-1.x86_64.rpm` |
| `BugHex-<version>-linux-x64.tar.gz` | Any 64-bit Linux, without installing: unpack and run `BugHex/bin/BugHex` |

On Arch Linux, PKGBUILDs are in [`packaging/arch/`](packaging/arch/): `bughex` builds from
source and runs on the system's Java, `bughex-bin` installs the release archive. Releases also
include `BugHex-<version>-arch-pkgbuilds.tar.gz`: both PKGBUILDs for that version, checksums
filled in.

Each includes its own Java runtime; nothing else needs installing. The installers are not
signed, so Windows SmartScreen will warn about an unknown publisher the first time: choose
*More info*, then *Run anyway*. On Linux, BugHex appears in the Games menu.

The desktop app keeps its preferences (the device name) and its data (installation id, and the
saved games, one small file each in `games`) where each system expects them:

| | Linux | Windows |
|---|---|---|
| Preferences | `~/.config/bughex/settings.properties` (or `$XDG_CONFIG_HOME/bughex`) | `%APPDATA%\BugHex\settings.properties` |
| Data | `~/.local/share/bughex/` (or `$XDG_DATA_HOME/bughex`): `data.properties` and `games/` | `%LOCALAPPDATA%\BugHex\`: `data.properties` and `games\` |

On Windows the data is in the local AppData, which doesn't roam between computers, so each
computer keeps its own installation id. For debugging, `BugHex --profile NAME` uses separate
preferences and data (in `profiles/NAME` in both folders), so two copies can play each other on
one computer.

To find games on the network, the desktop app uses mDNS (UDP port 5353) like the phones, and a
host listens on TCP port 47474. The first time you host, Windows asks whether to allow BugHex
through its firewall: allow it on private networks. If a game isn't found, joining by address
still works, and `BugHex --check-network` (from a terminal, in the folder with the program)
reports whether discovery works on this network.

Over a VPN such as ZeroTier or WireGuard, phones can't find games by themselves: Android and iOS
give VPN apps no multicast, which discovery needs. Join by address instead; the join screen keeps
*Your hosts* (set up once, joined with a tap) and the *Recent* ones.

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
- **Desktop tests**: two desktop copies playing over TCP, the wire format as a phone sends it,
  finding a hosted game by mDNS, and the screens rendered off screen, on Linux and Windows in CI.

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
| `shared/` | Everything the Android and desktop apps have in common (Kotlin Multiplatform with Compose Multiplatform): the game logic, the network protocol and TCP connections, and all the screens. |
| `app/` | The Android app: Android's service discovery, Bluetooth, permissions and storage around `shared/`. |
| `desktop/` | The Windows and Linux app: a window, mDNS discovery (JmDNS) and a settings file around `shared/`, plus the installers. |
| `tools/compare_engines.py` | The side-by-side comparison with Mzinga. |
| `docs/` | Screenshots and verification logs. |
| `fastlane/` | App store metadata (description, screenshots, icon), as read by F-Droid. |

### Network protocol

Every connection (TCP between phones and computers, Bluetooth between phones) carries the same
line-based protocol (see `shared/.../net/Protocol.kt`). Moves travel in UHP notation, and each
device checks every move it receives with its own copy of the rules, so the two boards can't
silently drift apart. The host chooses the pieces and colours and gives each game an id, which
both devices save it under. When the other device reconnects, even after either app was restarted,
the host sends its copy again; if the other device has the same game with more moves (the host
missed its last move), it sends that back (`SYNC`) and the host takes it. If the copies don't
agree, the host's is used. When devices connect they send their installation id (random, made on
first launch) and the name their player chose. The id is also in the DNS-SD TXT record (`id`, with
`game` for the hosted game's id), so a guest can find a host again after its address changed.
Protocol version 3 (BugHex 0.4) adds undo requests (`ASK UNDO`/`ANSWER UNDO`), chat (`CHAT`) and
agreeing on hints (`ASK ASSIST`/`ANSWER ASSIST`, and `ASSIST` from the host with the game). It
can't play with version 2 (0.3), which refuses any other version: the newer app says to update the
older one. From version 3 on, unknown lines are ignored, so later versions can add messages and
still play with 0.4. Hosts advertise themselves as DNS-SD
service `_bughex._tcp` and listen on TCP port 47474 (or any free port if that one is taken). The
service's TXT record lists all the host's IPv4 addresses (`addrs`, main address first) and an `id`;
the joining device tries the addresses in its own subnets first, so a host with addresses on
several networks can still be joined from any of them.

## Building

Requirements: JDK 17 or later and the Android SDK with platform 36 (set `ANDROID_HOME`, or
`sdk.dir` in `local.properties`). The same Gradle build, on Linux or Windows, builds both apps.

```sh
./gradlew :app:assembleDebug          # app/build/outputs/apk/debug/app-debug.apk
./gradlew :engine:test                # engine tests; add -Pslow for Perft depth 6
./gradlew :app:testDebugUnitTest      # app tests; screenshots in app/build/screenshots
./gradlew :desktop:run                # run the desktop app
./gradlew :desktop:test               # desktop tests; screenshots in desktop/build/screenshots
./gradlew :desktop:packageForThisOs   # installers and portable archive for this system, in
                                      # desktop/build/compose/binaries/main/
```

Installers can only be built on the system they are for: the `.msi` and `.zip` on Windows (the
WiX toolset is downloaded automatically), the `.deb`, `.rpm` and `.tar.gz` on Linux (the `.rpm`
needs `rpmbuild`, from the `rpm` package). The CI and release workflows build both.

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
such as `v0.2.0` runs the *Release* workflow, which tests, builds and signs the APK with the key
stored in the repository's secrets, builds the Windows and Linux packages, and publishes them all
as one release with a `SHA256SUMS.txt` file (see `.github/workflows/release.yml` for the secrets it
needs). The version comes from `versionName` in `app/build.gradle.kts`, for every platform. Without a key, release builds fall
back to the debug key, which is only suitable for testing.

The store description, screenshots and icon that F-Droid uses are in `fastlane/metadata/android/`.

## Known limitations

- Network games have been played on real devices by one user (between two Android phones, and
  between an Android phone and a Linux computer on a home network), but not yet widely tested.
- The Windows installer and app have been built and tested only by the CI workflow, not tried on
  a Windows computer by a person. On Linux the app has been run on a desktop (Arch Linux, KDE
  Plasma on Wayland), and the `.deb` installed on Ubuntu; the `.rpm` has not been installed yet.
- The desktop installers are not code-signed.
- The desktop app has no Bluetooth: computers play over the network.
- On Android, updating can hang until Google Play Protect is turned off for the duration of the
  update (see [Install](#android)).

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
[LICENSE-dotnet-runtime.txt](LICENSE-dotnet-runtime.txt). The desktop packages also include
libraries under the Apache License 2.0 (Compose Multiplatform, Skiko, Kotlin, JmDNS) and the MIT
licence (SLF4J), and a Java runtime under the GPL version 2 with the Classpath Exception; see
[NOTICE.md](NOTICE.md).

## Credits

- [Mzinga](https://github.com/jonthysell/Mzinga) by Jon Thysell: the rules engine, the computer
  player and its trained weights, the test cases, and the Universal Hive Protocol.
- Hive was designed by John Yianni and is published by Gen42 Games.

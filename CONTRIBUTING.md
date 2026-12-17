# Contributing to BugHex

Bug reports, ideas and pull requests are welcome.

## Reporting a bug

Please use the issue templates. For anything about the rules or the computer player, include the
**game string** of the position. It describes the whole game in
[UHP notation](https://github.com/jonthysell/Mzinga/wiki/UniversalHiveProtocol), for example
`Base+MLP;InProgress;White[3];wS1;bG1 -wS1;wQ wS1/;bQ /bG1`, so the position can be replayed exactly.

For games between two devices, please say which connection (Wi-Fi or Bluetooth), the devices
(phone models and Android versions, or Windows or Linux versions). If a computer doesn't find
games, include the output of `BugHex --check-network`.

## The engine is a faithful port: keep it that way

The `engine` module reproduces Mzinga exactly, including which move the AI picks among moves
with equal scores. Changes to the engine must keep the output identical to Mzinga's:

1. `./gradlew :engine:test` must pass (add `-Pslow` to run the depth-6 Perft counts).
2. `tools/compare_engines.py` must report `ALL IDENTICAL` against Mzinga at the pinned commit.
   The *Verify against Mzinga* workflow runs it on every pull request that touches the engine;
   the README explains how to run it locally.

If Mzinga itself behaves wrongly, please report it upstream to
[Mzinga](https://github.com/jonthysell/Mzinga/issues) first, so the two stay in step.
Performance changes that keep the output identical are welcome.

## Pull requests

- Run `./gradlew :engine:test :app:testDebugUnitTest :desktop:test` before opening the pull request.
- Game logic and screens live in `shared/` and serve both apps: put platform-specific code in
  `app/` (Android) or `desktop/` (Windows and Linux) behind the interfaces in
  `shared/.../game/Platform.kt`, so the two keep behaving the same.
- For UI changes, add or update a test in `app/src/test` or `desktop/src/test`. The tests save
  screenshots in `app/build/screenshots` and `desktop/build/screenshots`; including before and
  after images in the pull request helps.
- Don't change the network protocol in a way older versions can't detect: phones and computers
  running different versions may meet. Raise `Message.PROTOCOL_VERSION` for incompatible changes.
- Keep the apps free of ads, trackers, analytics, accounts and network services. Games between two
  devices must keep working with no internet connection.

## Licence of contributions

BugHex is licensed under the [GNU General Public License, version 3 or later](LICENSE). By
submitting a contribution you agree that it is licensed under the same terms, including the
additional permission for app stores in
[LICENSE-APP-STORE-EXCEPTION.md](LICENSE-APP-STORE-EXCEPTION.md), and that you have the right to
submit it. New source files should start with the same header as the existing ones,
ending in `SPDX-License-Identifier: GPL-3.0-or-later`. Code translated from Mzinga or other MIT-licensed projects must keep their copyright
notices; list any new third-party material in [NOTICE.md](NOTICE.md).

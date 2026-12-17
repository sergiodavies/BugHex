# Changelog

All notable changes to BugHex are listed here. Versions follow [semantic versioning](https://semver.org).

## [0.1.1] - 2026-12-17

- Fixed: after selecting a piece, tapping a highlighted cell could place or move the piece on a
  neighbouring cell instead, or do nothing.
- Build and CI maintenance (no other changes to the app).

Not yet tested on real phones: two-phone play (over Wi-Fi or Bluetooth).

## [0.1.0] - 2026-12-17

First public version, released under the GNU GPL version 3 or later.

- Kotlin port of Mzinga's rules engine and AI (Mzinga commit `d57e5e9`), checked against the
  original: Mzinga's own test suite, and identical UHP output in side-by-side games.
- Base game plus Mosquito, Ladybug and Pillbug, in any combination.
- Play against the computer at four levels, or with two players on one phone.
- Two-phone games over Wi-Fi (found automatically, or joined by address) and over Bluetooth.
- Undo, hint, resign, rematch, reconnection, and automatic saving of local games.
- Light and dark themes, portrait and landscape layouts.

Not yet tested on real phones: two-phone play (over Wi-Fi or Bluetooth). The connection logic has
been tested only between two copies of the app on one computer.

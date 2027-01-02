# Changelog

All notable changes to BugHex are listed here. Versions follow [semantic versioning](https://semver.org).

## [0.5.2] - 2027-01-02

- Fixed: device names and chat messages with characters outside ASCII (accents, symbols, emoji,
  other scripts) arrived garbled on the other device. Lines are now decoded as UTF-8. Both devices
  need the fix for names and messages to show correctly in both directions.

## [0.5.1] - 2026-12-26

- *Your record*: a game undone after it ended and finished again now counts with its final
  result (a loss turned into a win counts as a win). Games counted before keep their result.

## [0.5.0] - 2026-12-26

- New: *Master* level, BugHex's own search: the same rules and evaluation as Mzinga's, but better
  move ordering, late move reductions, and a full quiescence search around the queens. Thinking
  for the same time, it beat Mzinga's search 37–2 with 1 draw at 0.3 s a move, and 20–0 at 2 s.
  It thinks about 8 seconds a move, like Expert.
- *Extreme* and hints use the stronger search too.

## [0.4.1] - 2026-12-23

- Building from source (and the Arch `bughex` package) no longer fails its tests when run from a
  desktop session whose display refuses the connection: the desktop tests always run headless.

## [0.4.0] - 2026-12-23

- New: *Extreme* level against the computer, thinking for as long as you choose (from 1 second to
  an hour a move). The time is kept with the saved game and offered again for the next game.
  At the timed levels (Hard, Expert, Extreme), *Move now* makes the computer play the best move it
  has found so far.
- The computer levels are chips that wrap, so all five fit across a phone.
- New: in games between two players (one device or two), a move waits for *Confirm* or *Take
  back* before the turn passes; in network games it is sent only once confirmed. A move left
  unconfirmed when the app closes is taken back.
- New: undo in network games, as a request the other player allows or declines, for your last
  move while they haven't replied to it.
- New: chat in network games, saved with the game.
- New: advantage bar (menu, off by default): the engine's estimate of who is ahead, or that a
  player can force a win. Hints and the bar work in network games once both players agree.
- New: *How bugs move*, from the menu or by long-pressing a piece in hand.
- New: *Your record* on the home screen: games won, lost and drawn by computer level and by
  player. Only games ended on the board count; each game counts once.
- Network protocol version 3: both devices need BugHex 0.4 to play together.

## [0.3.2] - 2026-12-18

- New: *Your hosts* can be put in any order: *Reorder* on the join screen shows arrows to move each
  host up or down (tapping a host doesn't join it while reordering).

## [0.3.1] - 2026-12-18

- New: *Your hosts* and *Recent* on the join screen. Add, edit and remove the hosts you join by
  address (name, address or host name, port), and join them with one tap; the last 8 hosts joined
  are listed too, with a button to keep one. Useful where games aren't found automatically, such
  as a phone on a VPN like ZeroTier: Android and iOS give VPN apps no multicast, so mDNS can't work
  there. A host that moved is looked for by its installation id.

## [0.3.0] - 2026-12-18

- New: every game is saved after each move (against the computer, on one device, and network
  games on both devices), and a *Saved games* screen lists them to resume or delete. *Continue*
  on the home screen resumes the most recent one. The one game saved by earlier versions is kept.
  Each game is a small file of its own (in the app's private storage on Android, in the data
  folder on computers), so saving a move touches only that game and there is no limit on how many
  are kept: a game stays until it ends or is deleted.
- New: network games can be resumed after the connection dropped or either app was closed. The
  device that hosted the game hosts it again from *Saved games*, the other rejoins, and they
  continue from the more advanced copy (or the host's, if the copies disagree).
- Each player chooses the name other devices see (*Two devices* tab, *Change*); by default the
  phone's model or the computer's name. Saved network games are listed by that name.
- Each installation has a random id, made on first launch (not a hardware id). A guest resuming a
  game first tries the host's last address; if the host has moved to another address, it finds the
  host by its id on the network. The join list marks a host offering one of your saved games.
- Desktop: on computers with many network interfaces (VPNs, virtual machine bridges), hosting and
  looking for games no longer wait for each interface in turn. Stopping network discovery takes
  about 4 s per interface, and that delayed the next host or search by as much; it now happens on
  every interface at once and never holds up anything else.
- For debugging, the installation id can be seen, changed or replaced with a new random one under
  *Change* > *Advanced* on the *Two devices* tab.
- Desktop: preferences stay in `~/.config/bughex` (Windows: `%APPDATA%\BugHex`), while the
  installation id and saved games move to `~/.local/share/bughex` (Windows: `%LOCALAPPDATA%\BugHex`),
  as each system expects; the data of earlier versions moves there by itself.
- Desktop: `--profile NAME` runs with separate preferences, id and saved games, e.g. to play two
  copies against each other on one computer.
- The network protocol is now version 2: version 0.3 can't play network games with 0.2 or earlier
  (the newer one says so; the older one just sees the connection close). Update both devices.
- Branches `pkgbuild-bughex` and `pkgbuild-bughex-bin` hold just the PKGBUILD of the latest release,
  for `git clone`, then `git pull && makepkg -si`, as with the AUR.
- The *AUR* workflow publishes `bughex` and `bughex-bin` to the AUR at each release, once an AUR
  SSH key is set up (see `packaging/arch/README.md`).

## [0.2.1] - 2026-12-18

Packaging and documentation only: the apps are unchanged from 0.2.0.

- PKGBUILDs for Arch Linux in `packaging/arch/`: `bughex` (built from source, runs on the system's
  Java) and `bughex-bin` (the release's Linux archive).
- Releases include `BugHex-<version>-arch-pkgbuilds.tar.gz`, the Arch Linux PKGBUILDs for that
  version with their checksums filled in.
- README: the `.deb` file is named `bughex_<version>-1_amd64.deb`.

## [0.2.0] - 2026-12-18

- New: BugHex for Windows and Linux, built from the same code as the Android app. It plays against
  the computer, two players on one computer, and network games against another computer or a phone
  (games are found automatically, or joined by address). No Bluetooth on computers.
  Packages: Windows installer (`.msi`) and portable `.zip`; Linux `.deb`, `.rpm` and portable
  `.tar.gz`, each with its own Java runtime.
- New: the mouse wheel zooms the board, and a right click shows a stack, on any device with a mouse.
- Network games on hosts with addresses in several subnets (for example a second subnet on the
  same network, a VPN or a virtual machine bridge): the host now announces all its addresses, and
  the joining device tries those in its own subnet first, then the others. Before, a phone could
  pick an address it couldn't reach. The host screen lists its main address first. When a game
  has several addresses, the joining screen lists them all, marking the recommended one and those
  on the same network: tapping the game tries them in that order, tapping an address uses that one.
- The game logic and screens moved into a module shared by both apps. The Android app looks and
  behaves as before (its tests' screenshots are unchanged apart from the wording below), and keeps
  saved games.
- Wording: the network game option is now called "Two devices" (it was "Two phones" on Android and
  "Network" on computers), since the other device may be a phone or a computer; the screens speak of
  "the other device" accordingly.
- Releases now include a `SHA256SUMS.txt` file for all packages, instead of one checksum file per
  APK.

Tested on real devices: a network game between an Android phone and a Linux computer. Not yet
tried on a real Windows computer (built and tested only by CI).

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

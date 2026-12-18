# Arch Linux packages

Two PKGBUILDs, both tested with `makepkg`:

| Package | What it installs |
|---|---|
| `bughex/` | Built from the release's source code; runs on the system's Java (`java-runtime>=17`). About 40 MB. |
| `bughex-bin/` | The release's Linux archive as it is, with its own Java runtime, in `/opt/bughex`. No build needed. Its checksums are filled in for 0.2.0. |

Both install a `bughex` command, a menu entry (Games) and the licences. They conflict, so
install one or the other.

## Just git pull and makepkg

Each release also puts its PKGBUILDs on their own branches, with only the package's files, like
an AUR repository:

```sh
git clone -b pkgbuild-bughex --single-branch https://github.com/sergiodavies/BugHex.git ~/build-repos/bughex
cd ~/build-repos/bughex
makepkg -si                  # after a new release: git pull && makepkg -si
```

Use `pkgbuild-bughex-bin` for the prebuilt package. The branches are rewritten by the *Release*
workflow (or by hand with the *PKGBUILD branches* workflow), so don't edit them: change the files
here, on `main`.

## From a release

From version 0.2.1 the release workflow attaches `BugHex-<version>-arch-pkgbuilds.tar.gz` to each
release: both PKGBUILDs with that version and all checksums filled in, made by
`tools/arch_pkgbuilds.py`.

```sh
tar xzf BugHex-<version>-arch-pkgbuilds.tar.gz
cd BugHex-<version>-arch-pkgbuilds/bughex     # or bughex-bin
makepkg -si
```

## Building locally

```sh
cd packaging/arch/bughex        # or bughex-bin
updpkgsums                      # from pacman-contrib: fills in the checksums
makepkg -si
```

The source package builds with JDK 21 (`jdk21-openjdk`, a build dependency) whatever your
default Java is, because Gradle 8.14 can't run on a JDK newer than 24. The game itself then runs
on your default Java. The build downloads Gradle and the libraries it needs into the build
folder, and doesn't need the Android SDK.

## Publishing on the AUR

For each package (`bughex`, `bughex-bin`), after the GitHub release exists:

```sh
git clone ssh://aur@aur.archlinux.org/bughex.git aur-bughex     # empty the first time
cp packaging/arch/bughex/{PKGBUILD,bughex.sh,bughex.desktop} aur-bughex/
cd aur-bughex
updpkgsums
makepkg --printsrcinfo > .SRCINFO
makepkg -si                     # check it builds and runs
git add PKGBUILD .SRCINFO bughex.sh bughex.desktop
git commit -m "bughex 0.2.0"
git push
```

For a new version, copy the PKGBUILDs from that release's `-arch-pkgbuilds.tar.gz` (or change
`pkgver`, set `pkgrel=1` and run `updpkgsums`), then regenerate `.SRCINFO`, commit and push.

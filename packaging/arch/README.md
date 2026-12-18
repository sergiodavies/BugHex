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

The *AUR* workflow publishes `bughex` and `bughex-bin` to the AUR: the Release workflow runs it
after each release, and it can be run by hand for an existing one (Actions > AUR > Run workflow,
or `gh workflow run aur.yml -f version=0.2.1`). It generates `.SRCINFO` with `makepkg` in an Arch
Linux container and pushes with an SSH key. It does nothing until it is set up:

1. Make an account on <https://aur.archlinux.org> and an SSH key just for this:
   `ssh-keygen -t ed25519 -N '' -C bughex-aur -f ~/.ssh/aur_bughex`
2. Put the public key (`~/.ssh/aur_bughex.pub`) in the AUR account: *My Account > SSH Public Key*.
3. In the GitHub repository, *Settings > Secrets and variables > Actions*: the secret
   `AUR_SSH_PRIVATE_KEY` with the contents of `~/.ssh/aur_bughex`, and the variables
   `AUR_AUTHOR_NAME` and `AUR_AUTHOR_EMAIL` for the AUR commits.

The first push creates the packages on the AUR (if the names are still free), with your account
as maintainer. Then install with any AUR helper, or by hand:

```sh
git clone https://aur.archlinux.org/bughex.git
cd bughex && makepkg -si           # later: git pull && makepkg -si
```

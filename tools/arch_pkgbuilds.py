#!/usr/bin/env python3
# Copyright (c) 2026 Sergio Davies
# SPDX-License-Identifier: GPL-3.0-or-later
"""
Writes the Arch Linux PKGBUILDs (packaging/arch/) for one release, with pkgver and every checksum
filled in, and packs them into BugHex-<version>-arch-pkgbuilds.tar.gz. The release workflow attaches
that archive to the GitHub release.

    python3 tools/arch_pkgbuilds.py --version 0.2.0 \
        --linux-archive dist/BugHex-0.2.0-linux-x64.tar.gz --out dist

The source PKGBUILD (bughex) checks GitHub's archive of the tag, which is downloaded unless
--source-archive gives a copy. The binary one (bughex-bin) checks the Linux archive built by the
release, and the LICENSE and NOTICE.md files as they are in the repository at the tag.
"""
import argparse
import hashlib
import re
import shutil
import tarfile
import tempfile
import urllib.request
from pathlib import Path

REPO = "sergiodavies/BugHex"
ROOT = Path(__file__).resolve().parent.parent
ARCH = ROOT / "packaging" / "arch"


def sha256(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def fill(pkgbuild: Path, version: str, sums: list[str]) -> None:
    text = pkgbuild.read_text()
    # One checksum per source entry, in the same order
    sources = re.search(r"^source=\((.*?)\)", text, re.S | re.M)
    if not sources:
        raise SystemExit(f"{pkgbuild}: no source array")
    count = len(re.findall(r'"[^"]*"', sources.group(1)))
    if count != len(sums):
        raise SystemExit(f"{pkgbuild}: {count} sources but {len(sums)} checksums")
    text = re.sub(r"^pkgver=.*$", f"pkgver={version}", text, count=1, flags=re.M)
    text = re.sub(r"^pkgrel=.*$", "pkgrel=1", text, count=1, flags=re.M)
    block = "sha256sums=(" + "\n            ".join(f"'{s}'" for s in sums) + ")"
    text, n = re.subn(r"^sha256sums=\(.*?\)", block, text, count=1, flags=re.S | re.M)
    if n != 1:
        raise SystemExit(f"{pkgbuild}: no sha256sums array")
    pkgbuild.write_text(text)


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--version", required=True, help="release version, without the v")
    ap.add_argument("--linux-archive", required=True, type=Path, help="BugHex-<version>-linux-x64.tar.gz")
    ap.add_argument("--source-archive", type=Path, help="GitHub's v<version>.tar.gz (downloaded if not given)")
    ap.add_argument("--out", required=True, type=Path, help="folder for the .tar.gz of PKGBUILDs")
    args = ap.parse_args()
    v = args.version

    with tempfile.TemporaryDirectory() as tmp:
        tmp = Path(tmp)
        source_archive = args.source_archive
        if source_archive is None:
            source_archive = tmp / f"v{v}.tar.gz"
            url = f"https://github.com/{REPO}/archive/refs/tags/v{v}.tar.gz"
            with urllib.request.urlopen(url, timeout=60) as r, source_archive.open("wb") as f:
                shutil.copyfileobj(r, f)

        top = tmp / f"BugHex-{v}-arch-pkgbuilds"
        shutil.copytree(ARCH, top, ignore=shutil.ignore_patterns("src", "pkg", "*.tar.*", "LICENSE-*", "NOTICE-*"))

        fill(top / "bughex" / "PKGBUILD", v, [
            sha256(source_archive),
            sha256(top / "bughex" / "bughex.sh"),
            sha256(top / "bughex" / "bughex.desktop"),
        ])
        fill(top / "bughex-bin" / "PKGBUILD", v, [
            sha256(args.linux_archive),
            sha256(ROOT / "LICENSE"),
            sha256(ROOT / "NOTICE.md"),
            sha256(top / "bughex-bin" / "bughex.desktop"),
        ])

        args.out.mkdir(parents=True, exist_ok=True)
        result = args.out / f"BugHex-{v}-arch-pkgbuilds.tar.gz"
        with tarfile.open(result, "w:gz") as t:
            t.add(top, arcname=top.name)
        print(result)


if __name__ == "__main__":
    main()

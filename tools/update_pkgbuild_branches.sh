#!/usr/bin/env bash
# Copyright (c) 2026 Sergio Davies
# SPDX-License-Identifier: GPL-3.0-or-later
#
# Puts the Arch Linux PKGBUILDs of a release on their own branches, pkgbuild-bughex and
# pkgbuild-bughex-bin, with only the package's files at the top level, like an AUR repository:
#
#     git clone -b pkgbuild-bughex --single-branch https://github.com/sergiodavies/BugHex.git bughex
#     cd bughex && git pull && makepkg -si
#
# Usage: tools/update_pkgbuild_branches.sh <version> <BugHex-<version>-arch-pkgbuilds.tar.gz>
# Needs GH_TOKEN (allowed to push) and GITHUB_REPOSITORY (owner/name), as in GitHub Actions.
set -euo pipefail

version="$1"
archive="$2"
: "${GITHUB_REPOSITORY:?GITHUB_REPOSITORY must be set}"
# PKGBUILD_REMOTE lets a test push to a local repository instead
remote="${PKGBUILD_REMOTE:-https://x-access-token:${GH_TOKEN:?GH_TOKEN must be set}@github.com/${GITHUB_REPOSITORY}.git}"

unpacked=$(mktemp -d)
tar xzf "$archive" -C "$unpacked"
src="$unpacked/BugHex-${version}-arch-pkgbuilds"

for pkg in bughex bughex-bin; do
  branch="pkgbuild-$pkg"
  work=$(mktemp -d)
  if git ls-remote --exit-code --heads "$remote" "$branch" > /dev/null; then
    git clone -q --depth 1 --branch "$branch" "$remote" "$work"
  else
    # First time: a branch with no history shared with main
    git init -q -b "$branch" "$work"
    git -C "$work" remote add origin "$remote"
  fi

  # Replace the files with this version's, keeping only what makepkg needs
  find "$work" -mindepth 1 -maxdepth 1 ! -name .git -exec rm -rf {} +
  cp -a "$src/$pkg/." "$work/"
  cat > "$work/.gitignore" <<'EOF'
# Files made by makepkg
src/
pkg/
*.tar.*
LICENSE-*
NOTICE-*.md
EOF
  cat > "$work/README.md" <<EOF
# $pkg $version

The Arch Linux package of [BugHex](https://github.com/${GITHUB_REPOSITORY}), updated by each release.

\`\`\`sh
git clone -b $branch --single-branch https://github.com/${GITHUB_REPOSITORY}.git $pkg
cd $pkg
makepkg -si          # later: git pull && makepkg -si
\`\`\`

Don't edit this branch: it is rewritten from \`packaging/arch/$pkg\` on \`main\` at every release.
EOF

  git -C "$work" add -A
  if git -C "$work" diff --cached --quiet; then
    echo "$branch: already at $version"
  else
    git -C "$work" -c user.name="github-actions[bot]" \
      -c user.email="41898282+github-actions[bot]@users.noreply.github.com" \
      commit -q -m "$pkg $version"
    git -C "$work" push -q origin "HEAD:refs/heads/$branch"
    echo "$branch: updated to $version"
  fi
  rm -rf "$work"
done
rm -rf "$unpacked"

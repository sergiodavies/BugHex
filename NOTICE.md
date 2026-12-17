# Notices

BugHex is Copyright (c) 2026 Sergio Davies and is free software, licensed under the
[GNU General Public License, version 3 or (at your option) any later version](LICENSE).
Anyone may use, study, change and share it, including commercially, but every copy and every
modified version that is distributed must be released under the same licence with its complete
source code.

An additional permission under section 7 of the GPL allows distribution through the Apple App Store
and similar app stores, provided the complete source code remains available under the GPL: see
[LICENSE-APP-STORE-EXCEPTION.md](LICENSE-APP-STORE-EXCEPTION.md).

BugHex contains material from the third-party projects below, released under the MIT licence.
The MIT licence is compatible with the GPL: that material is part of BugHex under the GPL, and its
original copyright and licence notices must be kept in every copy.

## Mzinga

- Project: <https://github.com/jonthysell/Mzinga>, commit
  [`d57e5e9`](https://github.com/jonthysell/Mzinga/commit/d57e5e903f5ca0e0eb6d7f08b25abea95f49bf2a)
- Licence: MIT, Copyright (c) 2015-2025 Jon Thysell. Full text: [LICENSE-Mzinga.md](LICENSE-Mzinga.md)
- Used in BugHex:
  - `engine/src/main/kotlin/**`: a Kotlin translation of Mzinga's rules engine, AI and UHP engine
    (`Mzinga/Core`, `Mzinga/Core/AI`, `Mzinga/Engine`). Each translated file says so in its header.
  - `engine/src/main/resources/.../DefaultEngineConfig.xml`: Mzinga's trained AI weights, unchanged.
  - `engine/src/test/resources/*.csv`: Mzinga's test cases, unchanged.

## .NET runtime

- Project: <https://github.com/dotnet/runtime>, tag `v8.0.0`
- Licence: MIT, Copyright (c) .NET Foundation and Contributors. Full text:
  [LICENSE-dotnet-runtime.txt](LICENSE-dotnet-runtime.txt)
- Used in BugHex: `engine/src/main/kotlin/.../ai/DotNetCompat.kt` translates the introsort and
  binary search of `ArraySortHelper.cs` and the comparison of `Double.CompareTo`, so that the AI
  orders moves exactly as Mzinga does.

## Libraries in the desktop packages

The Windows and Linux packages bundle these libraries, unchanged, and a Java runtime. They are
separate works under their own licences, which allow them to be distributed with GPL software:

| Component | Licence | Source |
|---|---|---|
| Compose Multiplatform, Skiko, Kotlin standard library, kotlinx.coroutines, AndroidX libraries | Apache License 2.0 | <https://github.com/JetBrains/compose-multiplatform>, <https://github.com/JetBrains/skiko>, <https://github.com/JetBrains/kotlin>, <https://github.com/Kotlin/kotlinx.coroutines>, <https://android.googlesource.com/platform/frameworks/support> |
| JmDNS 3.6.5 (finding games on the network) | Apache License 2.0 | <https://github.com/jmdns/jmdns> |
| SLF4J 2.0.17 (API and no-operation logger used by JmDNS) | MIT | <https://github.com/qos-ch/slf4j> |
| Java runtime (a reduced OpenJDK, made with jlink) | GPL version 2 with the Classpath Exception | <https://openjdk.org> |

The Android app uses the Android versions of the same AndroidX and Kotlin libraries (Apache
License 2.0). The text of the Apache License 2.0 is at <https://www.apache.org/licenses/LICENSE-2.0>.

## Trademarks

Hive is a trademark of Gen42 Games. BugHex is not affiliated with, sponsored or endorsed by
Gen42 Games, nor by Jon Thysell or the Mzinga project. The bug drawings and the app icon are
original and do not use Gen42's artwork.

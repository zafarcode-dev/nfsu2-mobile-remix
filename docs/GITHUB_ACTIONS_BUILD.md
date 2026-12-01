# GitHub Actions Android build

This project uses a two-job GitHub Actions pipeline:

1. **Lift** — verifies the game executable, prepares the analysis copy, scans
   vtable/RTTI seeds, and generates C source under `src/recomp/gen/`.
2. **Build** — downloads that generated source, prepares pcrecomp and DXVK
   Native, then runs Gradle. Gradle invokes the Android CMake build using the
   versions declared by the project.

## Important: repository privacy

The workflow expects `game/SPEED2.EXE` and checks this exact SHA-256:

`f9dd86c054878ce6276beb07c1fd61874f7a1e4bf1f241b084c65b73e24168a7`

The executable is not included in this prepared ZIP. Place your own matching
copy at `game/SPEED2.EXE` in a **private repository** before running the
workflow. Do not commit the game executable to a public repository.

The workflow intentionally stops if the file is missing or its hash differs.
A different executable build needs matching hook configuration and a deliberate
update to the hash check; do not simply remove the check.

## Run it

1. Push the project to a private GitHub repository with the matching
   `game/SPEED2.EXE` at the required path.
2. Open the repository's **Actions** tab.
3. Select **Build Android APK**.
4. Choose **Run workflow** and run it on `main`, or push a tag beginning with
   `v` (for example `v0.15.0`).
5. Open the completed workflow run and download the artifact named
   `NFSU2-arm64-v8a-debug`.

The workflow uploads an artifact to the Actions run; it does not publish a
GitHub Release.

## Toolchain versions checked in the project

| Component | Version |
|---|---:|
| Java | 17 |
| Android Gradle Plugin | 8.7.3 |
| Gradle wrapper | 8.9 |
| Android compile SDK | 35 |
| Android Build Tools | 35.0.0 |
| Android NDK | 28.2.13676358 |
| CMake | 3.30.5 |
| Python | 3.11 |
| pcrecomp revision | `35548b8` |
| DXVK Native revision | `c8dc91fabd00cac11d697ccf07426e798393cd40` |
| Unicorn Engine | 2.1.4 (fetched by CMake FetchContent) |

`libadrenotools` is cloned from its default branch because the supplied project
snapshot does not declare a pinned revision. For fully reproducible builds,
pin it to a reviewed commit after confirming compatibility with this CMake
integration.

## What a successful build proves

A successful workflow proves that the generated game C source and Android
native libraries compile and that Gradle packages a Debug APK. It does **not**
prove every ASI plugin works, that Unlimiter is compatible, or that the game has
been tested on the Samsung A05s. Those require runtime/device tests.

## Troubleshooting

- **Missing `SPEED2.EXE`** — add the matching executable to the private
  repository at `game/SPEED2.EXE`.
- **SHA-256 mismatch** — the executable is not the exact build expected by
  this source snapshot.
- **`git am` fails** — the pinned pcrecomp revision and patch series do not
  match; inspect the failing patch before changing the pin.
- **Lift fails** — inspect the Lift job log, especially normalization, scanner,
  catalog, and lift steps.
- **CMake cannot find generated C** — check that the `lifted-game-c` artifact
  was uploaded/downloaded and `recomp_*.c` exists in `src/recomp/gen/`.
- **DXVK prepare reports an unexpected revision** — keep the DXVK checkout at
  the commit pinned in `ports/dxvk_android/prepare.py`.
- **APK is not uploaded** — inspect the Gradle failure above the upload step.

## ASI compatibility status

The ASI backend in this source snapshot is an early x86 execution foundation,
not a complete Windows compatibility layer. A successful APK build does not
mean DirectInput, Direct3D, Win32 file/registry/thread APIs, game hooks, or
Unlimiter are supported. See [ASI plugin support](ASI_PLUGIN_SUPPORT.md).

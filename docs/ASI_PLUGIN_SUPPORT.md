# ASI plugin support (Android ARM64)

## Current implementation

The Android runtime now contains a first x86 execution stage backed by Unicorn Engine 2.1.4. At CMake configure time, the Android build fetches the upstream Unicorn source and builds only its x86 guest core for the selected Android ABI. The runtime validates PE32 x86 DLLs, maps PE headers and sections into a 32-bit guest address space, applies HIGHLOW base relocations when needed, binds imported symbols to guest API thunks, and invokes `DllMain(DLL_PROCESS_ATTACH)`.

The loader scans `game/scripts` recursively and attempts initialization of valid `.asi` files. A plugin is reported as initialized only when its entry point returns successfully.

## Important compatibility limits

This is an execution foundation, **not yet a complete Universal ASI Loader compatibility layer**. The initial API bridge currently implements only a small set of imports: `GetTickCount`, `GetCurrentProcessId`, `GetCurrentThreadId`, `IsDebuggerPresent`, `GetLastError`, `SetLastError`, `Sleep`, and `OutputDebugStringA`. Calling any other imported Windows API stops that plugin with an explicit unsupported-import error. In particular, DirectInput, Direct3D, file/registry APIs, threading, synchronization, and NFSU2-specific hooks are not bridged yet. Plugins requiring those APIs (including many popular ASIs and Unlimiter) will not work until their required API surface and game hooks are implemented.

Each plugin currently receives an isolated Unicorn machine. Cross-plugin module sharing, `LoadLibrary`/`GetProcAddress`, thread attach/detach notifications, plugin unload, and the Android manager's enabled preference are not implemented in this stage.

The engine executes x86 instructions; it does not provide Windows itself. Do not treat PE validation or a successful `DllMain` as proof that all plugin functionality works in-game.

## Build dependency and license

Unicorn Engine 2.1.4 is fetched from the upstream `unicorn-engine/unicorn` GitHub release tag during CMake configuration. The upstream project identifies itself as GPL-2.0. The Android build therefore requires network access to GitHub unless the source is already available in the CMake FetchContent cache. See https://github.com/unicorn-engine/unicorn and https://github.com/unicorn-engine/unicorn/blob/2.1.4/LICENSE for the upstream license.

The pre-existing project code remains identified as MIT in its own notice. Distribution of an application binary that incorporates the GPL Unicorn component must satisfy the applicable GPLv2 terms, including providing the corresponding source and notices. Review the licensing arrangement before distributing APKs.

## Validation status

Source integration has been added, but no Android APK build or in-game ASI execution test has been run in this environment. A successful Android Studio build and device log review are still required.

# ASI Plugin Manager (Android)

The launcher includes an ASI Plugin Manager for importing and inspecting legacy Windows `.asi` files.

## Current capabilities

- Imports `.asi` files through Android's system file picker.
- Stores imported plugins in the app-private `files/asi/plugins` directory.
- Checks the DOS/PE signatures, PE32 optional-header type, x86 machine type, section table bounds, and import-library names.
- Lists imported plugins and stores an enabled/disabled preference for each file.
- Allows inspection and deletion of imported files.

## Important compatibility limitation

This is a file manager and read-only PE inspector. The enabled flag is organizational only: **this build does not load, inject, or execute Windows ASI plugins**. NFSU2 is running as statically recompiled native Android code, not as a Windows process. Executing arbitrary PC plugins would require an x86 execution engine, a Windows DLL loader and API compatibility layer, and a game-specific bridge for the original NFSU2 hooks. A valid PE32 x86 header only confirms the file format and architecture; it does not prove that a plugin is compatible or executable on Android.

The manager currently accepts 32-bit x86 PE32 files because the original NFSU2 executable is 32-bit. PE32+ / x86-64 plugins and non-PE files are rejected.

#pragma once
#include <filesystem>

// Executes a PE32/x86 ASI DLL in an isolated x86 guest address space.
// Returns true only when the DLL's DllMain(DLL_PROCESS_ATTACH) succeeds.
bool executeAsiPlugin(const std::filesystem::path& pluginPath);

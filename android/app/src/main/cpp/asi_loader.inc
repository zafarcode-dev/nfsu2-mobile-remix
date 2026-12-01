#pragma once
#include "asi_x86_runtime.h"

#include <cstdint>
#include <fstream>
#include <vector>
#include <string>
#include <filesystem>
#include <algorithm>
#include <cctype>
#include <system_error>

namespace {

struct AsiPeInfo {
    bool valid = false;
    bool isDll = false;
    bool x86 = false;
    bool pe32 = false;
    bool hasDirectInput = false;
    bool hasInitializeASI = false;
    uint32_t imageBase = 0;
    uint32_t imageSize = 0;
    std::string error;
};

uint16_t asiRead16(const std::vector<unsigned char>& b, size_t p) {
    if (p > b.size() || b.size() - p < 2) return 0;
    return uint16_t(b[p]) | (uint16_t(b[p + 1]) << 8);
}

uint32_t asiRead32(const std::vector<unsigned char>& b, size_t p) {
    if (p > b.size() || b.size() - p < 4) return 0;
    return uint32_t(b[p]) |
           (uint32_t(b[p + 1]) << 8) |
           (uint32_t(b[p + 2]) << 16) |
           (uint32_t(b[p + 3]) << 24);
}

AsiPeInfo inspectAsiPe(const std::filesystem::path& path) {
    AsiPeInfo info;

    std::error_code ec;
    uintmax_t size = std::filesystem::file_size(path, ec);

    if (ec || size < 256 || size > 128ull * 1024 * 1024) {
        info.error = "Invalid file size";
        return info;
    }

    std::ifstream input(path, std::ios::binary);
    if (!input) {
        info.error = "Cannot open file";
        return info;
    }

    std::vector<unsigned char> bytes(
        std::istreambuf_iterator<char>(input), {}
    );

    if (bytes.size() < 256 || asiRead16(bytes, 0) != 0x5A4D) {
        info.error = "Invalid DOS header";
        return info;
    }

    uint32_t peOffset = asiRead32(bytes, 0x3C);

    if (peOffset > bytes.size() ||
        bytes.size() - peOffset < 24) {
        info.error = "Invalid PE offset";
        return info;
    }

    if (asiRead32(bytes, peOffset) != 0x00004550) {
        info.error = "Invalid PE signature";
        return info;
    }

    uint16_t machine = asiRead16(bytes, peOffset + 4);
    uint16_t characteristics = asiRead16(bytes, peOffset + 22);
    uint16_t optionalMagic = asiRead16(bytes, peOffset + 24);

    info.x86 = machine == 0x014C;
    info.pe32 = optionalMagic == 0x010B;
    info.isDll = (characteristics & 0x2000) != 0;

    if (info.pe32 &&
        bytes.size() >= peOffset + 24 + 60) {
        info.imageBase = asiRead32(bytes, peOffset + 24 + 28);
        info.imageSize = asiRead32(bytes, peOffset + 24 + 56);
    }

    const std::string content(
        bytes.begin(), bytes.end()
    );

    info.hasDirectInput =
        content.find("DirectInput8Create") != std::string::npos;

    info.hasInitializeASI =
        content.find("InitializeASI") != std::string::npos;

    info.valid = info.x86 && info.pe32 && info.isDll;

    if (!info.valid) {
        info.error = "Expected Windows PE32 x86 DLL";
    }

    return info;
}

void inspectAsiLoaderFile(
        const std::filesystem::path& gameRoot) {

    const auto loader = gameRoot / "dinput8.dll";

    std::error_code ec;

    if (!std::filesystem::is_regular_file(loader, ec)) {
        NFS_RUNTIME_LOG(
            ANDROID_LOG_WARN,
            "NFSU2_ASI",
            "dinput8.dll not found in game root"
        );
        return;
    }

    AsiPeInfo info = inspectAsiPe(loader);

    NFS_RUNTIME_LOG(
        info.valid ? ANDROID_LOG_INFO : ANDROID_LOG_ERROR,
        "NFSU2_ASI",
        "dinput8.dll: valid=%d x86=%d PE32=%d DLL=%d "
        "DirectInput8Create=%d InitializeASI=%d "
        "ImageBase=%08x ImageSize=%08x error=%s",
        info.valid,
        info.x86,
        info.pe32,
        info.isDll,
        info.hasDirectInput,
        info.hasInitializeASI,
        info.imageBase,
        info.imageSize,
        info.error.c_str()
    );
}

void scanAsiPluginDirectory(
        const std::filesystem::path& gameRoot) {

    const auto scripts = gameRoot / "scripts";

    std::error_code ec;

    if (!std::filesystem::is_directory(scripts, ec)) {
        NFS_RUNTIME_LOG(
            ANDROID_LOG_WARN,
            "NFSU2_ASI",
            "scripts directory not found"
        );
        return;
    }

    unsigned total = 0;
    unsigned valid = 0;
    unsigned invalid = 0;

    std::filesystem::recursive_directory_iterator it(
        scripts,
        std::filesystem::directory_options::skip_permission_denied,
        ec
    );

    std::filesystem::recursive_directory_iterator end;

    while (!ec && it != end && total < 1024) {
        const auto entry = *it;

        if (entry.is_symlink(ec)) {
            if (entry.is_directory(ec)) {
                it.disable_recursion_pending();
            }
        } else if (entry.is_regular_file(ec)) {

            std::string extension =
                entry.path().extension().string();

            std::transform(
                extension.begin(),
                extension.end(),
                extension.begin(),
                [](unsigned char c) {
                    return static_cast<char>(std::tolower(c));
                }
            );

            if (extension == ".asi") {
                ++total;

                AsiPeInfo info = inspectAsiPe(entry.path());

                if (info.valid) {
                    ++valid;

                    NFS_RUNTIME_LOG(
                        ANDROID_LOG_INFO,
                        "NFSU2_ASI",
                        "Plugin accepted: %s | PE32 x86 | ImageBase=%08x ImageSize=%08x",
                        entry.path().filename().string().c_str(),
                        info.imageBase,
                        info.imageSize
                    );
                    const bool started = executeAsiPlugin(entry.path());
                    NFS_RUNTIME_LOG(
                        started ? ANDROID_LOG_INFO : ANDROID_LOG_WARN,
                        "NFSU2_ASI",
                        "Plugin initialization %s: %s",
                        started ? "succeeded" : "failed or requires unsupported Windows APIs",
                        entry.path().filename().string().c_str()
                    );
                } else {
                    ++invalid;

                    NFS_RUNTIME_LOG(
                        ANDROID_LOG_WARN,
                        "NFSU2_ASI",
                        "Unsupported plugin: %s | %s",
                        entry.path().filename().string().c_str(),
                        info.error.c_str()
                    );
                }
            }
        }

        it.increment(ec);
    }

    NFS_RUNTIME_LOG(
        ANDROID_LOG_INFO,
        "NFSU2_ASI",
        "ASI scan complete: total=%u valid=%u invalid=%u",
        total,
        valid,
        invalid
    );

    if (total >= 1024) {
        NFS_RUNTIME_LOG(
            ANDROID_LOG_WARN,
            "NFSU2_ASI",
            "Plugin scan limit reached"
        );
    }
}

} // namespace

static void initializeNativeAsiDiscovery() {
    if (hostGameRoot.empty()) {
        NFS_RUNTIME_LOG(
            ANDROID_LOG_WARN,
            "NFSU2_ASI",
            "Game root is empty"
        );
        return;
    }

    const std::filesystem::path root(hostGameRoot);

    NFS_RUNTIME_LOG(
        ANDROID_LOG_INFO,
        "NFSU2_ASI",
        "Initializing x86 ASI execution backend: %s",
        hostGameRoot.c_str()
    );

    inspectAsiLoaderFile(root);
    scanAsiPluginDirectory(root);
}
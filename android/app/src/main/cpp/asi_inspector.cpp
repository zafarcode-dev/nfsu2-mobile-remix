
#include <jni.h>
#include <cstdint>
#include <cstring>
#include <string>
#include <vector>
#include <sstream>
#include <algorithm>

namespace {

struct Section {
    uint32_t virtualAddress;
    uint32_t virtualSize;
    uint32_t rawOffset;
    uint32_t rawSize;
};

uint16_t u16(const std::vector<uint8_t>& b, size_t p) {
    if (p > b.size() || b.size() - p < 2) return 0;
    return uint16_t(b[p]) | (uint16_t(b[p + 1]) << 8);
}

uint32_t u32(const std::vector<uint8_t>& b, size_t p) {
    if (p > b.size() || b.size() - p < 4) return 0;

    return uint32_t(b[p])
        | (uint32_t(b[p + 1]) << 8)
        | (uint32_t(b[p + 2]) << 16)
        | (uint32_t(b[p + 3]) << 24);
}

bool rangeOK(
    const std::vector<uint8_t>& b,
    size_t p,
    size_t n
) {
    return p <= b.size() && n <= b.size() - p;
}

std::string readString(
    const std::vector<uint8_t>& b,
    size_t offset,
    size_t limit = 260
) {
    std::string result;

    while (offset < b.size() &&
           result.size() < limit &&
           b[offset] != 0) {

        unsigned char c = b[offset++];

        if (c >= 32 && c <= 126) {
            result.push_back(static_cast<char>(c));
        } else {
            result.push_back('?');
        }
    }

    return result;
}

bool mapRva(
    uint32_t rva,
    const std::vector<Section>& sections,
    uint32_t headersSize,
    size_t fileSize,
    size_t& offset
) {
    if (rva < headersSize && rva < fileSize) {
        offset = rva;
        return true;
    }

    for (const Section& s : sections) {
        uint32_t span = std::max(
            s.virtualSize,
            s.rawSize
        );

        if (rva < s.virtualAddress) continue;

        uint32_t delta = rva - s.virtualAddress;

        if (delta >= span || delta >= s.rawSize) {
            continue;
        }

        uint64_t raw = uint64_t(s.rawOffset) + delta;

        if (raw >= fileSize) return false;

        offset = static_cast<size_t>(raw);
        return true;
    }

    return false;
}

std::string inspect(const std::vector<uint8_t>& b) {

    bool valid = false;
    std::string reason = "Invalid PE file";
    std::string architecture = "Unknown";

    uint16_t machine = 0;
    uint16_t sectionCount = 0;
    uint16_t optionalMagic = 0;

    std::vector<std::string> imports;

    if (b.size() < 64 || b.size() > 32 * 1024 * 1024) {
        reason = "Invalid file size";
    } else if (u16(b, 0) != 0x5A4D) {
        reason = "Missing MZ signature";
    } else {

        uint32_t peOffset = u32(b, 0x3C);

        if (!rangeOK(b, peOffset, 24)) {
            reason = "Invalid PE header offset";
        } else if (u32(b, peOffset) != 0x00004550) {
            reason = "Missing PE signature";
        } else {

            size_t coff = size_t(peOffset) + 4;

            machine = u16(b, coff);
            sectionCount = u16(b, coff + 2);

            uint16_t optionalSize = u16(b, coff + 16);
            size_t optional = coff + 20;

            if (sectionCount == 0 ||
                sectionCount > 96 ||
                !rangeOK(b, optional, optionalSize)) {

                reason = "Invalid section table";

            } else {

                optionalMagic = u16(b, optional);

                if (optionalMagic != 0x10B) {
                    reason = "Only PE32 is supported";
                } else if (machine != 0x014C) {
                    reason = "Not an x86 Windows binary";
                    architecture = "Not x86";
                } else {

                    architecture = "Windows x86 PE32";

                    uint32_t headersSize =
                        u32(b, optional + 60);

                    uint32_t directoryCount =
                        u32(b, optional + 92);

                    size_t sectionTable =
                        optional + optionalSize;

                    if (!rangeOK(
                        b,
                        sectionTable,
                        size_t(sectionCount) * 40
                    )) {
                        reason = "Invalid section headers";
                    } else {

                        std::vector<Section> sections;

                        for (uint16_t i = 0;
                             i < sectionCount; ++i) {

                            size_t p =
                                sectionTable + size_t(i) * 40;

                            Section s {
                                u32(b, p + 12),
                                u32(b, p + 8),
                                u32(b, p + 20),
                                u32(b, p + 16)
                            };

                            if (s.rawSize &&
                                !rangeOK(b, s.rawOffset, s.rawSize)) {
                                reason = "Section outside file";
                                sections.clear();
                                break;
                            }

                            sections.push_back(s);
                        }

                        if (sections.size() == sectionCount) {

                            valid = true;
                            reason = "Valid PE32 x86 structure";

                            // PE32 import directory:
                            // OptionalHeader + 104 = RVA.
                            if (directoryCount > 1 &&
                                optionalSize >= 112) {

                                uint32_t importRva =
                                    u32(b, optional + 104);

                                size_t importOffset = 0;

                                if (importRva &&
                                    mapRva(
                                        importRva,
                                        sections,
                                        headersSize,
                                        b.size(),
                                        importOffset
                                    )) {

                                    for (size_t i = 0;
                                         i < 128; ++i) {

                                        size_t p =
                                            importOffset + i * 20;

                                        if (!rangeOK(b, p, 20)) break;

                                        uint32_t originalThunk =
                                            u32(b, p);

                                        uint32_t nameRva =
                                            u32(b, p + 12);

                                        uint32_t firstThunk =
                                            u32(b, p + 16);

                                        if (!originalThunk &&
                                            !nameRva &&
                                            !firstThunk) break;

                                        size_t nameOffset = 0;

                                        if (nameRva &&
                                            mapRva(
                                                nameRva,
                                                sections,
                                                headersSize,
                                                b.size(),
                                                nameOffset
                                            )) {

                                            std::string name =
                                                readString(b, nameOffset);

                                            if (!name.empty()) {
                                                imports.push_back(name);
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    std::ostringstream out;

    out << "{";
    out << "\"valid\":" << (valid ? "true" : "false");
    out << ",\"architecture\":\"" << architecture << "\"";
    out << ",\"machine\":" << machine;
    out << ",\"sections\":" << sectionCount;
    out << ",\"imports\":[";

    for (size_t i = 0; i < imports.size(); ++i) {
        if (i) out << ",";

        out << "\"";

        for (char c : imports[i]) {
            if (c == '"' || c == '\\') out << '\\';
            out << c;
        }

        out << "\"";
    }

    out << "]";
    out << ",\"reason\":\"" << reason << "\"";
    out << "}";

    return out.str();
}

} // namespace

extern "C"
JNIEXPORT jstring JNICALL
Java_com_nfsu2_androidevolved_AsiInspector_nativeInspect(
    JNIEnv* env,
    jclass,
    jbyteArray input
) {
    if (!input) {
        return env->NewStringUTF(
            "{\"valid\":false,\"reason\":\"Null input\"}"
        );
    }

    jsize size = env->GetArrayLength(input);

    if (size < 64 || size > 32 * 1024 * 1024) {
        return env->NewStringUTF(
            "{\"valid\":false,\"reason\":\"Invalid file size\"}"
        );
    }

    std::vector<uint8_t> bytes(size);

    env->GetByteArrayRegion(
        input,
        0,
        size,
        reinterpret_cast<jbyte*>(bytes.data())
    );

    if (env->ExceptionCheck()) {
        env->ExceptionClear();

        return env->NewStringUTF(
            "{\"valid\":false,\"reason\":\"Read failed\"}"
        );
    }

    std::string result = inspect(bytes);

    return env->NewStringUTF(result.c_str());
}

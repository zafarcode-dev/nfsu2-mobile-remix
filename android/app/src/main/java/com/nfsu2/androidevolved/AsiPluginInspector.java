package com.nfsu2.androidevolved;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.List;

/** Read-only PE32 inspection for legacy 32-bit Windows ASI plugins. */
public final class AsiPluginInspector {
    public static final class Report {
        public final boolean validPe32X86;
        final String summary;
        final List<String> imports;
        Report(boolean valid, String summary, List<String> imports) {
            this.validPe32X86 = valid; this.summary = summary; this.imports = imports;
        }
        public String details() {
            StringBuilder out = new StringBuilder(summary);
            if (!imports.isEmpty()) {
                out.append("\n\nImported Windows libraries:");
                for (String name : imports) out.append("\n• ").append(name);
            }
            return out.toString();
        }
    }

    private static final class Section {
        long virtualAddress, virtualSize, rawOffset, rawSize;
    }

    private AsiPluginInspector() {}

    public static Report inspect(File file) throws IOException {
        try (RandomAccessFile in = new RandomAccessFile(file, "r")) {
            long length = in.length();
            if (length < 64) return invalid("File is too small to contain a DOS header.");
            if (u16(in, 0) != 0x5A4D) return invalid("Missing MZ signature. This is not a Windows PE executable.");
            long pe = u32(in, 0x3c);
            if (pe < 64 || pe > length - 24) return invalid("Invalid PE header offset.");
            if (u32(in, pe) != 0x00004550L) return invalid("Missing PE signature.");
            int machine = u16(in, pe + 4);
            int sectionCount = u16(in, pe + 6);
            int characteristics = u16(in, pe + 22);
            int optionalSize = u16(in, pe + 20);
            long optional = pe + 24;
            if (optionalSize < 96 || optional + optionalSize > length) return invalid("Invalid optional header.");
            int magic = u16(in, optional);
            if (machine != 0x14c) {
                String arch = machine == 0x8664 ? "x86-64" : String.format("unknown (0x%04X)", machine);
                return invalid("Windows PE architecture: " + arch + ". NFSU2 ASI plugins must be 32-bit x86.");
            }
            if (magic != 0x10b) return invalid("The file is not PE32 (32-bit). PE32+ plugins are not supported by this game.");
            if ((characteristics & 0x2000) == 0) return invalid("The PE file is not marked as a Windows DLL.");
            if (sectionCount < 1 || sectionCount > 96) return invalid("Invalid PE section count.");
            long sectionTable = optional + optionalSize;
            if (sectionTable + sectionCount * 40L > length) return invalid("Section table is truncated.");
            Section[] sections = new Section[sectionCount];
            for (int i = 0; i < sectionCount; i++) {
                long at = sectionTable + i * 40L;
                Section s = new Section();
                s.virtualSize = u32(in, at + 8);
                s.virtualAddress = u32(in, at + 12);
                s.rawSize = u32(in, at + 16);
                s.rawOffset = u32(in, at + 20);
                if (s.rawSize > 0 && (s.rawOffset > length || s.rawSize > length - s.rawOffset))
                    return invalid("A PE section points outside the file.");
                sections[i] = s;
            }
            List<String> imports = new ArrayList<>();
            // IMAGE_DIRECTORY_ENTRY_IMPORT is data-directory index 1 in a PE32 optional header.
            if (optionalSize >= 112) {
                long importRva = u32(in, optional + 104);
                long importSize = u32(in, optional + 108);
                long importOffset = rvaToOffset(importRva, sections, length);
                if (importRva != 0 && importOffset >= 0 && importSize >= 20) {
                    long max = Math.min(importSize / 20, 256);
                    for (int i = 0; i < max; i++) {
                        long descriptor = importOffset + i * 20L;
                        if (descriptor + 20 > length) break;
                        long nameRva = u32(in, descriptor + 12);
                        long firstThunk = u32(in, descriptor + 16);
                        long originalThunk = u32(in, descriptor);
                        if (nameRva == 0 && firstThunk == 0 && originalThunk == 0) break;
                        long nameOffset = rvaToOffset(nameRva, sections, length);
                        if (nameOffset >= 0) {
                            String name = readCString(in, nameOffset, Math.min(length, nameOffset + 260));
                            if (!name.isEmpty() && !imports.contains(name)) imports.add(name);
                        }
                    }
                }
            }
            String summary = "Valid Windows PE32 DLL (x86).\nFile size: " + length + " bytes\nSections: " + sectionCount
                    + "\nArchitecture matches the original 32-bit NFSU2 game.\n\nExperimental x86 execution backend: initialization is attempted at game startup, but Windows API compatibility is limited.";
            return new Report(true, summary, imports);
        }
    }

    private static Report invalid(String message) { return new Report(false, message, new ArrayList<>()); }
    private static int u16(RandomAccessFile in, long at) throws IOException {
        in.seek(at); return in.readUnsignedByte() | (in.readUnsignedByte() << 8);
    }
    private static long u32(RandomAccessFile in, long at) throws IOException {
        in.seek(at);
        return (in.readUnsignedByte() & 255L) | ((in.readUnsignedByte() & 255L) << 8)
                | ((in.readUnsignedByte() & 255L) << 16) | ((in.readUnsignedByte() & 255L) << 24);
    }
    private static long rvaToOffset(long rva, Section[] sections, long fileLength) {
        if (rva == 0) return -1;
        for (Section s : sections) {
            long span = Math.max(s.virtualSize, s.rawSize);
            if (rva >= s.virtualAddress && rva - s.virtualAddress < span) {
                long delta = rva - s.virtualAddress;
                if (delta >= s.rawSize) return -1;
                long offset = s.rawOffset + delta;
                return offset < fileLength ? offset : -1;
            }
        }
        return rva < fileLength ? rva : -1;
    }
    private static String readCString(RandomAccessFile in, long start, long end) throws IOException {
        StringBuilder value = new StringBuilder();
        in.seek(start);
        for (long at = start; at < end && value.length() < 255; at++) {
            int b = in.read();
            if (b <= 0) break;
            if (b < 32 || b > 126) return "";
            value.append((char)b);
        }
        return value.toString();
    }
}

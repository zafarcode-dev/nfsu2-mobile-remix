
package com.nfsu2.androidevolved;

import android.content.Context;
import android.net.Uri;

import androidx.documentfile.provider.DocumentFile;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class GameModScanner {

    private static final Set<String> SUPPORTED = new HashSet<>(
        Arrays.asList(
            "asi", "ini", "dll",
            "bin", "lzc", "dds",
            "tga", "viv", "dat"
        )
    );

    public static class FileReport {
        public String name;
        public String extension;
        public String path;
        public long size;
        public String status;
        public String message;

        public FileReport(
            String name, String extension, String path,
            long size, String status, String message
        ) {
            this.name = name;
            this.extension = extension;
            this.path = path;
            this.size = size;
            this.status = status;
            this.message = message;
        }
    }

    public static List<FileReport> scanGameFolder(
        Context context, Uri gameFolderUri
    ) throws IOException {

        DocumentFile root =
            DocumentFile.fromTreeUri(context, gameFolderUri);

        if (root == null || !root.isDirectory()) {
            throw new IOException("Invalid game directory");
        }

        List<FileReport> results = new ArrayList<>();
        scanDirectory(context, root, root, "", results, 0);

        return results;
    }

    private static void scanDirectory(
        Context context,
        DocumentFile root,
        DocumentFile directory,
        String parentPath,
        List<FileReport> results,
        int depth
    ) throws IOException {

        if (depth > 30) return;

        DocumentFile[] children = directory.listFiles();

        for (DocumentFile file : children) {

            String name = file.getName();
            if (name == null) continue;

            String relativePath = parentPath.isEmpty()
                ? name
                : parentPath + "/" + name;

            if (file.isDirectory()) {
                scanDirectory(
                    context, root, file,
                    relativePath, results, depth + 1
                );
                continue;
            }

            String extension = getExtension(name);

            if (!SUPPORTED.contains(extension)) continue;

            results.add(inspectFile(
                context, file, extension, relativePath
            ));
        }
    }

    private static FileReport inspectFile(
        Context context,
        DocumentFile file,
        String extension,
        String path
    ) {

        long size = file.length();

        if (size <= 0) {
            return report(file, extension, path, size,
                "Invalid", "Empty file");
        }

        try (InputStream input =
                 context.getContentResolver()
                     .openInputStream(file.getUri())) {

            if (input == null) {
                return report(file, extension, path, size,
                    "Unknown", "Cannot open file");
            }

            byte[] data = readSample(input, 8192);

            if (data.length == 0) {
                return report(file, extension, path, size,
                    "Invalid", "Cannot read file");
            }

            switch (extension) {

                case "asi":
                case "dll":
                    return inspectPE(file, extension, path, size, data);

                case "dds":
                    if (data.length >= 4 &&
                        data[0] == 'D' && data[1] == 'D' &&
                        data[2] == 'S' && data[3] == ' ') {
                        return report(file, extension, path, size,
                            "Valid", "DDS header detected");
                    }
                    return report(file, extension, path, size,
                        "Invalid", "Invalid DDS header");

                case "tga":
                    if (data.length >= 18) {
                        int width = u16(data, 12);
                        int height = u16(data, 14);
                        int depth = data[16] & 0xff;
                        int type = data[2] & 0xff;

                        boolean validType =
                            type == 1 || type == 2 ||
                            type == 3 || type == 9 ||
                            type == 10 || type == 11;

                        boolean validDepth =
                            depth == 8 || depth == 16 ||
                            depth == 24 || depth == 32;

                        if (width > 0 && height > 0 &&
                            validType && validDepth) {
                            return report(file, extension, path, size,
                                "Valid", "TGA header detected");
                        }
                    }

                    return report(file, extension, path, size,
                        "Invalid", "Invalid TGA header");

                case "ini":
                    return inspectIni(file, extension, path, size, data);

                case "bin":
                case "lzc":
                case "viv":
                case "dat":
                    return report(file, extension, path, size,
                        "Unknown",
                        "Readable file; format structure not verified");

                default:
                    return report(file, extension, path, size,
                        "Unknown", "Unsupported inspection");
            }

        } catch (Exception e) {
            return report(file, extension, path, size,
                "Unknown", "Read error: " + e.getMessage());
        }
    }

    private static FileReport inspectPE(
        DocumentFile file, String ext, String path,
        long size, byte[] data
    ) {
        if (data.length < 64 ||
            data[0] != 'M' || data[1] != 'Z') {
            return report(file, ext, path, size,
                "Invalid", "Missing Windows PE signature");
        }

        int peOffset =
            (data[0x3c] & 0xff) |
            ((data[0x3d] & 0xff) << 8) |
            ((data[0x3e] & 0xff) << 16) |
            ((data[0x3f] & 0xff) << 24);

        if (peOffset < 0 || peOffset + 6 > data.length) {
            return report(file, ext, path, size,
                "Unknown", "PE header not fully available");
        }

        if (data[peOffset] != 'P' ||
            data[peOffset + 1] != 'E' ||
            data[peOffset + 2] != 0 ||
            data[peOffset + 3] != 0) {
            return report(file, ext, path, size,
                "Invalid", "Invalid PE signature");
        }

        int machine =
            (data[peOffset + 4] & 0xff) |
            ((data[peOffset + 5] & 0xff) << 8);

        String architecture;

        if (machine == 0x14c) {
            architecture = "x86 (32-bit)";
        } else if (machine == 0x8664) {
            architecture = "x64 (64-bit)";
        } else {
            architecture = "Other architecture";
        }

        return report(file, ext, path, size,
            "Valid", "PE file detected: " + architecture);
    }

    private static FileReport inspectIni(
        DocumentFile file, String ext, String path,
        long size, byte[] data
    ) {
        String content = new String(data);
        String[] lines = content.split("\\r?\\n");

        for (String line : lines) {
            String value = line.trim();

            if (value.isEmpty() || value.startsWith(";") ||
                value.startsWith("#")) {
                continue;
            }

            if (value.startsWith("[") &&
                !value.endsWith("]")) {
                return report(file, ext, path, size,
                    "Invalid", "Malformed INI section");
            }
        }

        return report(file, ext, path, size,
            "Valid", "INI text is readable");
    }

    private static byte[] readSample(
        InputStream input, int max
    ) throws IOException {

        ByteArrayOutputStream output =
            new ByteArrayOutputStream();

        byte[] buffer = new byte[1024];
        int total = 0;
        int count;

        while (total < max &&
            (count = input.read(
                buffer, 0, Math.min(buffer.length, max - total)
            )) != -1) {

            output.write(buffer, 0, count);
            total += count;
        }

        return output.toByteArray();
    }

    private static int u16(byte[] data, int offset) {
        return (data[offset] & 0xff) |
            ((data[offset + 1] & 0xff) << 8);
    }

    private static String getExtension(String name) {
        int dot = name.lastIndexOf('.');
        if (dot < 0) return "";
        return name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private static FileReport report(
        DocumentFile file, String ext, String path,
        long size, String status, String message
    ) {
        return new FileReport(
            file.getName(), ext, path, size, status, message
        );
    }
}

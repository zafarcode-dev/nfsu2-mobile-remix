
package com.nfsu2.androidevolved;

import android.content.Context;
import android.net.Uri;

import androidx.documentfile.provider.DocumentFile;

import java.io.InputStream;
import java.io.OutputStream;
import java.io.IOException;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public final class ModInstaller {

    private static final int MAX_ENTRIES = 10000;
    private static final long MAX_TOTAL_SIZE =
            1024L * 1024L * 1024L; // 1 GB

    private ModInstaller() {}

    public static int installZip(
            Context context,
            Uri zipUri,
            Uri gameFolderUri,
            boolean overwrite
    ) throws IOException {

        DocumentFile gameRoot =
                DocumentFile.fromTreeUri(
                        context, gameFolderUri);

        if (gameRoot == null || !gameRoot.isDirectory()) {
            throw new IOException("Invalid game folder");
        }

        int installed = 0;
        int entries = 0;
        long totalSize = 0;

        try (InputStream input =
                     context.getContentResolver()
                             .openInputStream(zipUri);
             ZipInputStream zip =
                     new ZipInputStream(input)) {

            if (input == null) {
                throw new IOException("Cannot open ZIP");
            }

            ZipEntry entry;

            while ((entry = zip.getNextEntry()) != null) {

                entries++;

                if (entries > MAX_ENTRIES) {
                    throw new IOException(
                            "ZIP contains too many files");
                }

                String path = sanitize(entry.getName());

                if (path == null) {
                    throw new IOException(
                            "Unsafe ZIP path: " + entry.getName());
                }

                if (path.isEmpty()) {
                    zip.closeEntry();
                    continue;
                }

                if (entry.isDirectory()) {
                    ensureDirectory(gameRoot, path);
                    zip.closeEntry();
                    continue;
                }

                DocumentFile target =
                        createTarget(gameRoot, path, overwrite);

                if (target == null) {
                    throw new IOException(
                            "Cannot create file: " + path);
                }

                try (OutputStream output =
                             context.getContentResolver()
                                     .openOutputStream(
                                             target.getUri(), "w")) {

                    if (output == null) {
                        throw new IOException(
                                "Cannot write: " + path);
                    }

                    byte[] buffer = new byte[8192];
                    int count;

                    while ((count = zip.read(buffer)) != -1) {

                        totalSize += count;

                        if (totalSize > MAX_TOTAL_SIZE) {
                            throw new IOException(
                                    "ZIP exceeds 1 GB limit");
                        }

                        output.write(buffer, 0, count);
                    }
                }

                installed++;
                zip.closeEntry();
            }
        }

        return installed;
    }

    private static String sanitize(String raw) {

        if (raw == null || raw.contains("\\")) {
            return null;
        }

        if (raw.startsWith("/") ||
                raw.matches("^[A-Za-z]:.*")) {
            return null;
        }

        String[] parts = raw.split("/");
        StringBuilder result = new StringBuilder();

        for (String part : parts) {

            if (part.isEmpty() || part.equals(".")) {
                continue;
            }

            if (part.equals("..")) {
                return null;
            }

            if (result.length() > 0) {
                result.append("/");
            }

            result.append(part);
        }

        return result.toString();
    }

    private static DocumentFile ensureDirectory(
            DocumentFile root,
            String relativePath) throws IOException {

        DocumentFile current = root;

        for (String part : relativePath.split("/")) {

            DocumentFile next = current.findFile(part);

            if (next == null) {
                next = current.createDirectory(part);
            }

            if (next == null || !next.isDirectory()) {
                throw new IOException(
                        "Cannot create directory: " + part);
            }

            current = next;
        }

        return current;
    }

    private static DocumentFile createTarget(
            DocumentFile root,
            String relativePath,
            boolean overwrite) throws IOException {

        String[] parts = relativePath.split("/");
        DocumentFile current = root;

        for (int i = 0; i < parts.length - 1; i++) {

            DocumentFile next =
                    current.findFile(parts[i]);

            if (next == null) {
                next = current.createDirectory(parts[i]);
            }

            if (next == null || !next.isDirectory()) {
                throw new IOException(
                        "Invalid directory: " + parts[i]);
            }

            current = next;
        }

        String fileName = parts[parts.length - 1];

        DocumentFile existing = current.findFile(fileName);

        if (existing != null) {

            if (!overwrite) {
                throw new IOException(
                        "File already exists: " + fileName);
            }

            if (!existing.delete()) {
                throw new IOException(
                        "Cannot replace: " + fileName);
            }
        }

        DocumentFile created =
                current.createFile(
                        "application/octet-stream",
                        fileName);

        if (created == null) {
            throw new IOException(
                    "Cannot create: " + fileName);
        }

        return created;
    }
}

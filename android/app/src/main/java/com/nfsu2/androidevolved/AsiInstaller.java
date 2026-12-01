package com.nfsu2.androidevolved;

import android.content.Context;
import android.net.Uri;
import android.os.Environment;
import android.os.Build;
import android.Manifest;
import android.content.pm.PackageManager;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Installs ASI files into the same game/scripts directory scanned by native runtime.
 * Android 11+ requires the app's "All files access" special permission for this
 * legacy fixed game-folder layout.
 */
public final class AsiInstaller {
    private static final String GAME_FOLDER = "nfsu2";

    private AsiInstaller() {}

    public static File getGameDirectory() {
        return new File(Environment.getExternalStorageDirectory(), GAME_FOLDER);
    }

    public static File getPluginDirectory(Context context) throws IOException {
        if (!hasStorageAccess(context)) {
            throw new IOException("Grant All files access before installing into Internal storage/nfsu2.");
        }
        File directory = new File(getGameDirectory(), "scripts");
        if (!directory.isDirectory() && !directory.mkdirs()) {
            throw new IOException("Cannot create game/scripts folder: " + directory);
        }
        return directory;
    }

    public static boolean hasStorageAccess(Context context) {
        if (Build.VERSION.SDK_INT >= 30) return Environment.isExternalStorageManager();
        return context.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
                && context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    public static File install(Context context, Uri uri) throws IOException {
        if (uri == null) throw new IOException("No file selected");
        File directory = getPluginDirectory(context);

        String name = queryDisplayName(context, uri);
        if (name == null || !name.toLowerCase(java.util.Locale.ROOT).endsWith(".asi")) {
            throw new IOException("Selected file must have the .asi extension");
        }

        // Remove any path components and reject names that cannot safely be stored.
        name = new File(name).getName().replaceAll("[^A-Za-z0-9._ -]", "_");
        if (name.isEmpty() || name.equals(".asi")) throw new IOException("Invalid plugin filename");

        File destination = new File(directory, name);
        File temporary = new File(directory, name + ".installing");
        try {
            try (InputStream input = context.getContentResolver().openInputStream(uri);
                 OutputStream output = new FileOutputStream(temporary)) {
                if (input == null) throw new IOException("Cannot read selected file");
                byte[] buffer = new byte[16 * 1024];
                int count;
                long total = 0;
                while ((count = input.read(buffer)) != -1) {
                    total += count;
                    if (total > 32L * 1024 * 1024) {
                        throw new IOException("ASI file exceeds 32 MB safety limit");
                    }
                    output.write(buffer, 0, count);
                }
                output.flush();
            }

            AsiPluginInspector.Report report = AsiPluginInspector.inspect(temporary);
            if (!report.validPe32X86) {
                throw new IOException("Not a supported 32-bit Windows ASI DLL:\n" + report.details());
            }

            if (destination.exists() && !destination.delete()) {
                throw new IOException("Cannot replace existing plugin: " + name);
            }
            if (!temporary.renameTo(destination)) {
                throw new IOException("Cannot move installed plugin into game/scripts");
            }
            return destination;
        } finally {
            if (temporary.exists()) temporary.delete();
        }
    }

    private static String queryDisplayName(Context context, Uri uri) {
        try (android.database.Cursor cursor = context.getContentResolver().query(
                uri, new String[]{android.provider.OpenableColumns.DISPLAY_NAME},
                null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                if (index >= 0) return cursor.getString(index);
            }
        } catch (Exception ignored) {
            // Fall back to the last URI segment below.
        }
        String segment = uri.getLastPathSegment();
        return segment == null ? null : segment;
    }
}

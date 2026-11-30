package com.nfsu2.androidevolved;

import android.content.Context;
import android.net.Uri;

import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.FileOutputStream;
import java.io.IOException;

public final class AsiInstaller {

    private AsiInstaller() {}

    public static File getPluginDirectory(Context context) {
        File directory = new File(
            context.getFilesDir(),
            "plugins/asi/installed"
        );

        if (!directory.exists()) {
            directory.mkdirs();
        }

        return directory;
    }

    public static File install(
            Context context,
            Uri uri
    ) throws IOException {

        String name = "plugin.asi";

        String displayName = context.getContentResolver()
                .getType(uri);

        // Gunakan nama file dari URI bila tersedia.
        try (android.database.Cursor cursor =
                context.getContentResolver().query(
                    uri,
                    new String[] {
                        android.provider.OpenableColumns.DISPLAY_NAME
                    },
                    null, null, null)) {

            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(
                    android.provider.OpenableColumns.DISPLAY_NAME
                );

                if (index >= 0) {
                    name = cursor.getString(index);
                }
            }
        }

        if (name == null ||
                !name.toLowerCase().endsWith(".asi")) {
            throw new IOException("File harus berekstensi .asi");
        }

        name = new File(name).getName();

        File destination = new File(
            getPluginDirectory(context),
            name
        );

        try (
            InputStream input =
                context.getContentResolver().openInputStream(uri);

            OutputStream output =
                new FileOutputStream(destination)
        ) {
            if (input == null) {
                throw new IOException("Tidak bisa membaca file");
            }

            byte[] buffer = new byte[8192];
            int count;

            while ((count = input.read(buffer)) != -1) {
                output.write(buffer, 0, count);
            }

            output.flush();
        }

        return destination;
    }
}
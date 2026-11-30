package com.nfsu2.androidevolved;

import java.io.File;
import java.io.FileInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import org.json.JSONObject;

public final class AsiInspector {

    static {
        System.loadLibrary("nfsu2_asi");
    }

    private AsiInspector() {}

    private static native String nativeInspect(byte[] data);

    public static JSONObject inspect(File file)
            throws Exception {

        if (file == null || !file.isFile()) {
            throw new IOException("Plugin tidak ditemukan");
        }

        if (file.length() < 64 ||
            file.length() > 32L * 1024 * 1024) {

            throw new IOException("Ukuran plugin tidak valid");
        }

        ByteArrayOutputStream output =
            new ByteArrayOutputStream();

        try (FileInputStream input =
                 new FileInputStream(file)) {

            byte[] buffer = new byte[8192];
            int count;

            while ((count = input.read(buffer)) != -1) {
                output.write(buffer, 0, count);
            }
        }

        return new JSONObject(
            nativeInspect(output.toByteArray())
        );
    }
}
package com.nfsu2.androidevolved;

import android.content.Context;

import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

public final class AsiScanner {

    private AsiScanner() {}

    public static List<AsiPlugin> scan(Context context) {

        List<AsiPlugin> plugins = new ArrayList<>();

        File directory =
            AsiInstaller.getPluginDirectory(context);

        File[] files = directory.listFiles();

        if (files == null) return plugins;

        for (File file : files) {

            if (!file.isFile()) continue;

            if (!file.getName()
                    .toLowerCase()
                    .endsWith(".asi")) {
                continue;
            }

            String status;

            try {
                JSONObject result =
                    AsiInspector.inspect(file);

                boolean valid =
                    result.optBoolean("valid", false);

                String architecture =
                    result.optString("architecture", "Unknown");

                String reason =
                    result.optString("reason", "Unknown");

                if (valid) {
                    status = architecture +
                        " | Struktur valid | Belum dimuat";
                } else {
                    status = "Tidak kompatibel: " + reason;
                }

            } catch (Exception error) {
                status = "Gagal diperiksa: " +
                    error.getMessage();
            }

            plugins.add(new AsiPlugin(
                file.getName(),
                file.getAbsolutePath(),
                true,
                status
            ));
        }

        return plugins;
    }
}
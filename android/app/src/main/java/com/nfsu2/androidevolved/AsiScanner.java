
package com.nfsu2.androidevolved;

import android.content.Context;

import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class AsiScanner {

    private AsiScanner() {}

    // Scan folder plugin bawaan aplikasi
    public static List<AsiPlugin> scan(Context context) {
        List<AsiPlugin> plugins = new ArrayList<>();

        File directory =
            AsiInstaller.getPluginDirectory(context);

        scanDirectory(directory, plugins, new HashSet<>());

        return plugins;
    }

    // Scan folder SCRIPT milik game
    public static List<AsiPlugin> scanGameFolder(
            File gameDirectory) {
    
        List<AsiPlugin> plugins = new ArrayList<>();
    
        File scriptDirectory = null;
    
        File[] folders = gameDirectory.listFiles();
    
        if (folders != null) {
            for (File folder : folders) {
                if (folder.isDirectory() &&
                    (folder.getName().equalsIgnoreCase("scripts")
                    || folder.getName().equalsIgnoreCase("script"))) {
    
                    scriptDirectory = folder;
                    break;
                }
            }
        }
    
        if (scriptDirectory != null) {
            scanDirectory(
                scriptDirectory,
                plugins,
                new HashSet<>()
            );
        }
    
        return plugins;
    }

    // Scan folder dan subfolder
    private static void scanDirectory(
            File directory,
            List<AsiPlugin> plugins,
            Set<String> scanned) {

        if (directory == null ||
            !directory.exists() ||
            !directory.isDirectory()) {
            return;
        }

        File[] files = directory.listFiles();

        if (files == null) return;

        for (File file : files) {

            if (file.isDirectory()) {
                scanDirectory(file, plugins, scanned);
                continue;
            }

            if (!file.isFile()) continue;

            String name =
                file.getName().toLowerCase();

            if (!name.endsWith(".asi")) continue;

            String path = file.getAbsolutePath();

            if (!scanned.add(path)) continue;

            String status;

            try {
                JSONObject result =
                    AsiInspector.inspect(file);

                boolean valid =
                    result.optBoolean("valid", false);

                String architecture =
                    result.optString(
                        "architecture", "Unknown");

                String reason =
                    result.optString(
                        "reason", "Unknown");

                if (valid) {
                    status = architecture +
                        " | Valid PE structure | Not loaded";
                } else {
                    status = "Incompatible: " + reason;
                }

            } catch (Exception error) {
                status = "Inspection failed: " +
                    error.getMessage();
            }

            plugins.add(new AsiPlugin(
                file.getName(),
                path,
                true,
                status
            ));
        }
    }
}

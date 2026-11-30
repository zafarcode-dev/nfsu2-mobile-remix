
package com.nfsu2.androidevolved;

import android.content.Context;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.Locale;

public final class AsiScanner {

    private AsiScanner() {}

    // Scan plugin yang diimpor ke penyimpanan aplikasi
    public static List<AsiPlugin> scan(Context context) {
        List<AsiPlugin> plugins = new ArrayList<>();

        File directory =
            AsiInstaller.getPluginDirectory(context);

        scanDirectory(directory, plugins, new HashSet<>());

        return plugins;
    }

    // Scan folder scripts milik game
    public static List<AsiPlugin> scanGameFolder(
            File gameDirectory) {

        List<AsiPlugin> plugins = new ArrayList<>();

        if (gameDirectory == null ||
            !gameDirectory.isDirectory()) {
            return plugins;
        }

        File[] folders = gameDirectory.listFiles();

        if (folders == null) return plugins;

        for (File folder : folders) {
            if (folder.isDirectory() &&
                (folder.getName().equalsIgnoreCase("scripts") ||
                 folder.getName().equalsIgnoreCase("script"))) {

                scanDirectory(
                    folder,
                    plugins,
                    new HashSet<>()
                );
            }
        }

        return plugins;
    }

    // Scan folder dan seluruh subfolder
    private static void scanDirectory(
            File directory,
            List<AsiPlugin> plugins,
            Set<String> scanned) {

        if (directory == null ||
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

            if (!file.getName()
                    .toLowerCase(Locale.ROOT)
                    .endsWith(".asi")) {
                continue;
            }

            String path = file.getAbsolutePath();

            if (!scanned.add(path)) continue;

            String status;

            try {
                // Gunakan inspector Java, bukan native library
                AsiPluginInspector.Report report =
                    AsiPluginInspector.inspect(file);

                if (report.validPe32X86) {
                    status = "Valid PE32 x86 | Not loaded";
                } else {
                    status = "Incompatible: " +
                        report.details();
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

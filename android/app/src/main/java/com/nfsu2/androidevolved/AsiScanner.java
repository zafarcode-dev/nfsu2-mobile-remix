package com.nfsu2.androidevolved;

import android.content.Context;
import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Scans the same Internal storage/nfsu2/scripts directory used by native runtime. */
public final class AsiScanner {
    private AsiScanner() {}

    public static List<AsiPlugin> scan(Context context) {
        return scanGameFolder(AsiInstaller.getGameDirectory());
    }

    public static List<AsiPlugin> scanGameFolder(File gameDirectory) {
        List<AsiPlugin> plugins = new ArrayList<>();
        if (gameDirectory == null || !gameDirectory.isDirectory()) return plugins;

        File scripts = new File(gameDirectory, "scripts");
        scanDirectory(scripts, plugins, new HashSet<String>());
        return plugins;
    }

    private static void scanDirectory(File directory, List<AsiPlugin> plugins, Set<String> scanned) {
        if (directory == null || !directory.isDirectory()) return;
        File[] files = directory.listFiles();
        if (files == null) return;

        for (File file : files) {
            if (file.isDirectory()) {
                scanDirectory(file, plugins, scanned);
                continue;
            }
            if (!file.isFile() ||
                    !file.getName().toLowerCase(Locale.ROOT).endsWith(".asi")) continue;

            String path;
            try { path = file.getCanonicalPath(); }
            catch (Exception error) { path = file.getAbsolutePath(); }
            if (!scanned.add(path)) continue;

            String status;
            try {
                AsiPluginInspector.Report report = AsiPluginInspector.inspect(file);
                status = report.validPe32X86
                        ? "Valid PE32 x86 | Native runtime will attempt initialization (limited API support)"
                        : "Incompatible: " + report.details();
            } catch (Exception error) {
                status = "Inspection failed: " + error.getMessage();
            }
            plugins.add(new AsiPlugin(file.getName(), path, true, status));
        }
        // Keep display order stable for the manager.
        java.util.Collections.sort(plugins, (a, b) -> a.name.compareToIgnoreCase(b.name));
    }
}

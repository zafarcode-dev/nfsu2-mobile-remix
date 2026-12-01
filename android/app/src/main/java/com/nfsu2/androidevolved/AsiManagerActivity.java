package com.nfsu2.androidevolved;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.Manifest;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.List;

public class AsiManagerActivity extends Activity {
    private static final int REQUEST_ASI = 901;
    private static final int REQUEST_STORAGE = 902;
    private LinearLayout list;
    private SharedPreferences preferences;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        preferences = getSharedPreferences("asi_plugins", MODE_PRIVATE);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(20, 20, 20, 20);
        root.setBackgroundColor(Color.rgb(10, 20, 12));

        TextView title = new TextView(this);
        title.setText("ASI PLUGIN MANAGER");
        title.setTextColor(Color.WHITE);
        title.setTextSize(22);
        title.setPadding(0, 0, 0, 8);
        root.addView(title);

        TextView location = new TextView(this);
        location.setText("Install location: Internal storage/nfsu2/scripts");
        location.setTextColor(Color.LTGRAY);
        location.setPadding(0, 0, 0, 14);
        root.addView(location);

        Button install = new Button(this);
        install.setText("INSTALL ASI PLUGIN");
        install.setOnClickListener(v -> openInstaller());
        root.addView(install);

        Button refresh = new Button(this);
        refresh.setText("SCAN PLUGINS");
        refresh.setOnClickListener(v -> refreshPlugins());
        root.addView(refresh);

        ScrollView scroll = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        Button back = new Button(this);
        back.setText("BACK");
        back.setOnClickListener(v -> finish());
        root.addView(back);

        setContentView(root);
        refreshPlugins();
    }

    @Override protected void onResume() {
        super.onResume();
        if (list != null) refreshPlugins();
    }

    private void openInstaller() {
        if (!ensureStorageAccess()) return;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.setType("*/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(intent, REQUEST_ASI);
    }

    private boolean ensureStorageAccess() {
        if (AsiInstaller.hasStorageAccess(this)) return true;
        new AlertDialog.Builder(this)
                .setTitle("Storage access required")
                .setMessage("NFSU2 Remix installs ASI files into Internal storage/nfsu2/scripts, the same folder read by the game runtime. Grant file access to continue.")
                .setNegativeButton("CANCEL", null)
                .setPositiveButton("OPEN SETTINGS", (d, w) -> {
                    if (Build.VERSION.SDK_INT >= 30) {
                        try {
                            startActivityForResult(new Intent(
                                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                    Uri.parse("package:" + getPackageName())), REQUEST_STORAGE);
                        } catch (Exception error) {
                            startActivityForResult(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION), REQUEST_STORAGE);
                        }
                    } else {
                        requestPermissions(new String[]{
                                Manifest.permission.READ_EXTERNAL_STORAGE,
                                Manifest.permission.WRITE_EXTERNAL_STORAGE
                        }, REQUEST_STORAGE);
                    }
                }).show();
        return false;
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_STORAGE) {
            refreshPlugins();
            return;
        }
        if (requestCode != REQUEST_ASI || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        try {
            File installed = AsiInstaller.install(this, data.getData());
            preferences.edit().putBoolean(installed.getName(), true).apply();
            showMessage("Imported " + installed.getName() + " into game/scripts.\n\nNote: the current native runtime can inspect but cannot execute Windows x86 ASI plugins yet.");
            refreshPlugins();
        } catch (Exception error) {
            showMessage("Import failed:\n" + error.getMessage());
        }
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == REQUEST_STORAGE) refreshPlugins();
    }

    private void refreshPlugins() {
        if (list == null) return;
        list.removeAllViews();
        if (!AsiInstaller.hasStorageAccess(this)) {
            addMessage("Grant file access to scan Internal storage/nfsu2/scripts.");
            return;
        }

        List<AsiPlugin> plugins = AsiScanner.scan(this);
        if (plugins.isEmpty()) {
            addMessage("No ASI plugins found.\nImport a 32-bit Windows .asi file to game/scripts.");
            return;
        }

        for (AsiPlugin plugin : plugins) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(10, 14, 10, 14);

            TextView name = new TextView(this);
            name.setText(plugin.name);
            name.setTextColor(Color.WHITE);
            name.setTextSize(16);
            row.addView(name);

            CheckBox enabled = new CheckBox(this);
            enabled.setText("Enabled (preference not connected to native loader yet)");
            enabled.setTextColor(Color.WHITE);
            enabled.setChecked(preferences.getBoolean(plugin.name, true));
            enabled.setOnCheckedChangeListener((button, checked) ->
                    preferences.edit().putBoolean(plugin.name, checked).apply());
            row.addView(enabled);

            TextView status = new TextView(this);
            status.setText("Inspection: " + plugin.status);
            status.setTextColor(Color.YELLOW);
            row.addView(status);

            Button delete = new Button(this);
            delete.setText("DELETE");
            delete.setOnClickListener(v -> new AlertDialog.Builder(this)
                    .setTitle("Delete plugin?")
                    .setMessage(plugin.name)
                    .setNegativeButton("CANCEL", null)
                    .setPositiveButton("DELETE", (dialog, which) -> {
                        File file = new File(plugin.path);
                        if (file.delete()) {
                            preferences.edit().remove(plugin.name).apply();
                            refreshPlugins();
                        } else {
                            showMessage("Could not delete plugin. Check storage permission.");
                        }
                    }).show());
            row.addView(delete);
            list.addView(row);

            View divider = new View(this);
            divider.setBackgroundColor(Color.DKGRAY);
            list.addView(divider, new LinearLayout.LayoutParams(-1, 1));
        }
    }

    private void addMessage(String message) {
        TextView empty = new TextView(this);
        empty.setText(message);
        empty.setTextColor(Color.WHITE);
        empty.setPadding(0, 20, 0, 20);
        list.addView(empty);
    }

    private void showMessage(String message) {
        new AlertDialog.Builder(this).setMessage(message).setPositiveButton("OK", null).show();
    }
}

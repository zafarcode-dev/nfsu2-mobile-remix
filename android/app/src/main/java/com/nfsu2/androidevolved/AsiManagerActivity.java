
package com.nfsu2.androidevolved;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.*;
import android.widget.Toast;

import java.io.File;
import java.util.List;

public class AsiManagerActivity extends Activity {

    private static final int REQUEST_ASI = 901;

    private LinearLayout list;
    private SharedPreferences preferences;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);

        preferences = getSharedPreferences(
            "asi_plugins", MODE_PRIVATE
        );

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(20, 20, 20, 20);
        root.setBackgroundColor(Color.rgb(10, 20, 12));

        TextView title = new TextView(this);
        title.setText("ASI PLUGIN MANAGER");
        title.setTextColor(Color.WHITE);
        title.setTextSize(22);
        title.setPadding(0, 0, 0, 20);
        root.addView(title);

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

        root.addView(scroll,
            new LinearLayout.LayoutParams(
                -1, 0, 1
            )
        );

        Button back = new Button(this);
        back.setText("KEMBALI");
        back.setOnClickListener(v -> finish());
        root.addView(back);

        setContentView(root);
        scanGameAsiPlugins();

        refreshPlugins();
    }

    private void scanGameAsiPlugins() {

        File gameDirectory =
            new File("/storage/emulated/0/nfsu2");
    
        List<AsiPlugin> plugins =
            AsiScanner.scanGameFolder(gameDirectory);
    
        StringBuilder result = new StringBuilder();
    
        if (plugins.isEmpty()) {
            result.append("No ASI plugins found.");
        } else {
            for (AsiPlugin plugin : plugins) {
                result.append(plugin.getName())
                      .append("\n")
                      .append(plugin.getStatus())
                      .append("\n\n");
            }
        }
    
        Toast.makeText(
            this,
            result.toString(),
            Toast.LENGTH_LONG
        ).show();
    }

    private void openInstaller() {

        Intent intent = new Intent(
            Intent.ACTION_OPEN_DOCUMENT
        );

        intent.setType("*/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);

        startActivityForResult(intent, REQUEST_ASI);
    }

    @Override
    protected void onActivityResult(
        int requestCode,
        int resultCode,
        Intent data
    ) {
        super.onActivityResult(
            requestCode, resultCode, data
        );

        if (requestCode != REQUEST_ASI ||
            resultCode != RESULT_OK ||
            data == null ||
            data.getData() == null) {
            return;
        }

        Uri uri = data.getData();

        try {
            File installed = AsiInstaller.install(
                this, uri
            );

            preferences.edit()
                .putBoolean(installed.getName(), true)
                .apply();

            showMessage(
                "Berhasil mengimpor " +
                installed.getName()
            );

            refreshPlugins();

        } catch (Exception error) {
            showMessage(
                "Gagal install: " + error.getMessage()
            );
        }
    }

    private void refreshPlugins() {

        list.removeAllViews();

        List<AsiPlugin> plugins =
            AsiScanner.scan(this);

        if (plugins.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText(
                "Belum ada ASI plugin terpasang."
            );
            empty.setTextColor(Color.WHITE);
            empty.setPadding(0, 20, 0, 20);
            list.addView(empty);
            return;
        }

        for (AsiPlugin plugin : plugins) {

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(10, 15, 10, 15);

            TextView name = new TextView(this);
            name.setText(plugin.name);
            name.setTextColor(Color.WHITE);
            name.setTextSize(16);

            row.addView(name);

            CheckBox enabled = new CheckBox(this);
            enabled.setText("Aktifkan");
            enabled.setTextColor(Color.WHITE);

            enabled.setChecked(
                preferences.getBoolean(
                    plugin.name, true
                )
            );

            enabled.setOnCheckedChangeListener(
                (button, checked) ->
                    preferences.edit()
                        .putBoolean(
                            plugin.name, checked
                        )
                        .apply()
            );

            row.addView(enabled);

            TextView status = new TextView(this);
            status.setText(
                "Status: " + plugin.status
            );
            status.setTextColor(Color.YELLOW);
            row.addView(status);

            Button delete = new Button(this);
            delete.setText("HAPUS");

            delete.setOnClickListener(v ->
                new AlertDialog.Builder(this)
                    .setTitle("Hapus plugin?")
                    .setMessage(plugin.name)
                    .setNegativeButton("BATAL", null)
                    .setPositiveButton("HAPUS",
                        (dialog, which) -> {
                            File file = new File(
                                plugin.path
                            );

                            if (file.delete()) {
                                preferences.edit()
                                    .remove(plugin.name)
                                    .apply();

                                refreshPlugins();
                            } else {
                                showMessage(
                                    "Gagal menghapus plugin"
                                );
                            }
                        })
                    .show()
            );

            row.addView(delete);

            list.addView(row);

            View divider = new View(this);
            divider.setBackgroundColor(
                Color.DKGRAY
            );

            list.addView(divider,
                new LinearLayout.LayoutParams(
                    -1, 1
                )
            );
        }
    }

    private void showMessage(String message) {
        new AlertDialog.Builder(this)
            .setMessage(message)
            .setPositiveButton("OK", null)
            .show();
    }
}

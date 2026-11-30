package com.nfsu2.androidevolved;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.Locale;

/** Local ASI library manager. It validates PE files but deliberately does not load Windows code. */
public final class AsiPluginManagerActivity extends Activity {
    private static final int REQUEST_ASI = 710;
    private static final int ACCENT = 0xFF8EE03A;
    private LinearLayout list;
    private TextView status;
    private File pluginDir;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        pluginDir = new File(getFilesDir(), "asi/plugins");
        if (!pluginDir.isDirectory()) pluginDir.mkdirs();
        buildUi();
        refresh();
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(18), dp(18), dp(18));
        root.setBackgroundColor(0xFF07110A);
        TextView title = new TextView(this);
        title.setText("ASI PLUGIN MANAGER"); title.setTextColor(ACCENT); title.setTextSize(20);
        title.setTypeface(Typeface.DEFAULT_BOLD); root.addView(title);
        TextView note = new TextView(this);
        note.setText("Import and inspect 32-bit Windows .asi files. Plugin execution is not available in this Android build.");
        note.setTextColor(0xCCFFFFFF); note.setTextSize(13); note.setPadding(0, dp(8), 0, dp(12)); root.addView(note);
        status = new TextView(this); status.setTextColor(0xFFB8F25A); status.setTextSize(13); root.addView(status);
        LinearLayout actions = new LinearLayout(this); actions.setOrientation(LinearLayout.HORIZONTAL);
        Button add = button("Import .asi"); add.setOnClickListener(v -> choosePlugin());
        Button scan = button("Refresh"); scan.setOnClickListener(v -> refresh());
        actions.addView(add, new LinearLayout.LayoutParams(0, dp(48), 1));
        LinearLayout.LayoutParams scanParams = new LinearLayout.LayoutParams(0, dp(48), 1); scanParams.leftMargin = dp(8);
        actions.addView(scan, scanParams); root.addView(actions);
        ScrollView scroll = new ScrollView(this);
        list = new LinearLayout(this); list.setOrientation(LinearLayout.VERTICAL); scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        Button back = button("Back"); back.setOnClickListener(v -> finish());
        LinearLayout.LayoutParams backParams = new LinearLayout.LayoutParams(-1, dp(48)); backParams.topMargin = dp(10); root.addView(back, backParams);
        setContentView(root);
    }

    private Button button(String text) {
        Button b = new Button(this); b.setText(text); b.setAllCaps(false); b.setTextColor(Color.WHITE);
        b.setBackground(tint()); return b;
    }
    private GradientDrawable tint() {
        GradientDrawable d = new GradientDrawable(); d.setColor(0xFF19331D); d.setCornerRadius(dp(10));
        d.setStroke(dp(1), 0x668EE03A); return d;
    }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private void choosePlugin() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")
                .addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(intent, REQUEST_ASI);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != REQUEST_ASI || result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        try {
            String name = displayName(uri);
            if (!name.toLowerCase(Locale.ROOT).endsWith(".asi")) throw new Exception("Please select a file with the .asi extension.");
            String safe = name.replaceAll("[^A-Za-z0-9._-]", "_");
            if (safe.length() > 120) safe = safe.substring(safe.length() - 120);
            File target = new File(pluginDir, safe);
            File temp = new File(pluginDir, safe + ".importing");
            long copied = 0;
            try (InputStream input = getContentResolver().openInputStream(uri);
                 FileOutputStream output = new FileOutputStream(temp)) {
                if (input == null) throw new Exception("Could not open the selected file.");
                byte[] buffer = new byte[32768];
                for (int n; (n = input.read(buffer)) != -1;) {
                    copied += n;
                    if (copied > 128L * 1024 * 1024) throw new Exception("ASI file exceeds the 128 MB import limit.");
                    output.write(buffer, 0, n);
                }
            }
            AsiPluginInspector.Report report = AsiPluginInspector.inspect(temp);
            if (!report.validPe32X86) {
                temp.delete();
                new AlertDialog.Builder(this).setTitle("Unsupported ASI plugin").setMessage(report.details())
                        .setPositiveButton("OK", null).show();
                return;
            }
            if (target.exists() && !target.delete()) throw new Exception("Could not replace the existing plugin.");
            if (!temp.renameTo(target)) throw new Exception("Could not save the imported plugin.");
            Toast.makeText(this, "Plugin imported and inspected.", Toast.LENGTH_SHORT).show();
            refresh();
        } catch (Exception error) {
            Toast.makeText(this, "Import failed: " + error.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private String displayName(Uri uri) {
        try (Cursor cursor = getContentResolver().query(uri, null, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (index >= 0) return cursor.getString(index);
            }
        } catch (Exception ignored) {}
        String segment = uri.getLastPathSegment();
        return segment == null ? "plugin.asi" : segment;
    }

    private void refresh() {
        list.removeAllViews();
        File[] files = pluginDir.listFiles((dir, name) -> name.toLowerCase(Locale.ROOT).endsWith(".asi") && new File(dir, name).isFile());
        int count = files == null ? 0 : files.length;
        status.setText(count + (count == 1 ? " plugin imported" : " plugins imported") + " · Stored in app-private storage");
        if (count == 0) {
            TextView empty = new TextView(this); empty.setText("No ASI plugins imported yet."); empty.setTextColor(0xAAFFFFFF);
            empty.setPadding(0, dp(20), 0, dp(20)); list.addView(empty); return;
        }
        java.util.Arrays.sort(files, (a,b) -> a.getName().compareToIgnoreCase(b.getName()));
        for (File file : files) addPluginRow(file);
    }

    private void addPluginRow(File file) {
        LinearLayout card = new LinearLayout(this); card.setOrientation(LinearLayout.VERTICAL); card.setPadding(dp(12), dp(10), dp(12), dp(10));
        card.setBackground(tint()); LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1, -2); cp.topMargin = dp(8); list.addView(card, cp);
        TextView name = new TextView(this); name.setText(file.getName()); name.setTextColor(Color.WHITE); name.setTextSize(15); name.setTypeface(Typeface.DEFAULT_BOLD); card.addView(name);
        boolean enabled = getPreferences(MODE_PRIVATE).getBoolean(file.getName(), false);
        TextView state = new TextView(this); state.setText(enabled ? "Marked enabled (not loaded)" : "Disabled");
        state.setTextColor(enabled ? ACCENT : 0x99FFFFFF); state.setTextSize(12); card.addView(state);
        LinearLayout buttons = new LinearLayout(this); buttons.setGravity(Gravity.END);
        Button inspect = smallButton("Inspect"); inspect.setOnClickListener(v -> inspect(file)); buttons.addView(inspect);
        Button toggle = smallButton(enabled ? "Disable" : "Enable");
        toggle.setOnClickListener(v -> { getPreferences(MODE_PRIVATE).edit().putBoolean(file.getName(), !enabled).apply(); refresh(); });
        buttons.addView(toggle);
        Button delete = smallButton("Delete"); delete.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("Delete plugin?")
                .setMessage(file.getName()).setNegativeButton("Cancel", null).setPositiveButton("Delete", (d,w) -> {
                    getPreferences(MODE_PRIVATE).edit().remove(file.getName()).apply();
                    if (file.delete()) refresh(); else Toast.makeText(this, "Could not delete plugin.", Toast.LENGTH_SHORT).show();
                }).show()); buttons.addView(delete); card.addView(buttons);
    }

    private Button smallButton(String text) {
        Button b = button(text); b.setTextSize(12); b.setMinWidth(0); b.setPadding(dp(6), 0, dp(6), 0);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, dp(40)); p.leftMargin = dp(5); b.setLayoutParams(p); return b;
    }

    private void inspect(File file) {
        try {
            AsiPluginInspector.Report report = AsiPluginInspector.inspect(file);
            new AlertDialog.Builder(this).setTitle(file.getName()).setMessage(report.details())
                    .setPositiveButton("OK", null).show();
        } catch (Exception error) {
            new AlertDialog.Builder(this).setTitle("Inspection failed").setMessage(error.getMessage())
                    .setPositiveButton("OK", null).show();
        }
    }
}

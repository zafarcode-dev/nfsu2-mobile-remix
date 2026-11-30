
package com.nfsu2.androidevolved;

import android.app.Activity;
import android.os.Bundle;
import android.content.Intent;
import android.net.Uri;
import java.util.List;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.ArrayAdapter;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;

public class ModInstallActivity extends Activity {

    private Spinner categorySpinner;
    private Uri zipUri;
    private Uri gameFolderUri;

    private ActivityResultLauncher<String[]> zipPicker;
    private ActivityResultLauncher<Uri> folderPicker;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);

        zipPicker = registerForActivityResult(
            new ActivityResultContracts.OpenDocument(),
            uri -> {
                if (uri != null) {
                    zipUri = uri;
                    getContentResolver().takePersistableUriPermission(
                        uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                    );
                    Toast.makeText(this, "ZIP selected",
                            Toast.LENGTH_SHORT).show();
                }
            }
        );

        folderPicker = registerForActivityResult(
            new ActivityResultContracts.OpenDocumentTree(),
            uri -> {
                if (uri != null) {
                    gameFolderUri = uri;
                    getContentResolver().takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION |
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    );
                    Toast.makeText(this, "Game folder selected",
                            Toast.LENGTH_SHORT).show();
                }
            }
        );

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(32, 32, 32, 32);

        categorySpinner = new Spinner(this);

        ArrayAdapter<ModCategory> adapter =
            new ArrayAdapter<>(
                this,
                android.R.layout.simple_spinner_item,
                ModCategory.values()
            );

        adapter.setDropDownViewResource(
            android.R.layout.simple_spinner_dropdown_item
        );

        categorySpinner.setAdapter(adapter);
        layout.addView(categorySpinner);

        Button chooseZip = new Button(this);
        chooseZip.setText("Select Mod ZIP");
        chooseZip.setOnClickListener(v ->
            zipPicker.launch(new String[]{
                "application/zip",
                "application/x-zip-compressed",
                "application/octet-stream"
            })
        );
        layout.addView(chooseZip);

        Button chooseFolder = new Button(this);
        chooseFolder.setText("Select NFSU2 Game Folder");
        chooseFolder.setOnClickListener(v ->
            folderPicker.launch(null)
        );
        layout.addView(chooseFolder);

        Button install = new Button(this);
        install.setText("Install Mod");
        install.setOnClickListener(v -> installMod());
        layout.addView(install);

        Button scanButton = new Button(this);
        scanButton.setText("Scan Game Mods");
        scanButton.setOnClickListener(v -> scanGame());
        layout.addView(scanButton);

        setContentView(layout);
    }

    private void scanGame() {

        if (gameFolderUri == null) {
            android.widget.Toast.makeText(
                this,
                "Please select the NFSU2 game folder first",
                android.widget.Toast.LENGTH_SHORT
            ).show();
            return;
        }
    
        try {
            List<GameModScanner.FileReport> files =
                GameModScanner.scanGameFolder(this, gameFolderUri);
    
            for (GameModScanner.FileReport file : files) {
                android.util.Log.d(
                    "NFSU2_MOD",
                    file.name + " | " +
                    file.extension + " | " +
                    file.status + " | " +
                    file.path
                );
            }
    
            android.widget.Toast.makeText(
                this,
                "Found " + files.size() + " supported files",
                android.widget.Toast.LENGTH_SHORT
            ).show();
    
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private void installMod() {

        if (zipUri == null || gameFolderUri == null) {
            Toast.makeText(
                this,
                "Select ZIP and game folder first",
                Toast.LENGTH_LONG
            ).show();
            return;
        }

        try {
            int count = ModInstaller.installZip(
                this,
                zipUri,
                gameFolderUri,
                false
            );

            Toast.makeText(
                this,
                count + " files installed",
                Toast.LENGTH_LONG
            ).show();

        } catch (Exception error) {

            Toast.makeText(
                this,
                "Installation failed: " + error.getMessage(),
                Toast.LENGTH_LONG
            ).show();
        }
    }
}

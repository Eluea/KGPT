/*
 * Copyright (c) 2025-2026 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.ui.settings;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import tn.eluea.kgpt.KGPTApplication;
import tn.eluea.kgpt.R;
import tn.eluea.kgpt.backup.BackupManager;
import tn.eluea.kgpt.backup.BackupOptions;
import tn.eluea.kgpt.backup.BackupOptionsBottomSheet;
import tn.eluea.kgpt.backup.BackupWarningDialog;

/**
 * Dedicated Activity for managing Local Backups and Restores.
 * Safe, 100% offline, and private.
 */
public class BackupSettingsActivity extends AppCompatActivity {

    private LinearLayout btnLocalExport, btnLocalImport;

    private BackupManager backupManager;

    private ActivityResultLauncher<Intent> backupLauncher;
    private ActivityResultLauncher<Intent> restoreLauncher;

    private BackupOptions pendingBackupOptions;
    private String pendingRestoreJson;

    @Override
    protected void attachBaseContext(android.content.Context newBase) {
        super.attachBaseContext(tn.eluea.kgpt.util.LocaleHelper.onAttach(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // Apply dynamic Material You & AMOLED theme before super.onCreate
        tn.eluea.kgpt.util.MaterialYouManager.getInstance(this).applyTheme(this);
        super.onCreate(savedInstanceState);

        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_backup_settings);
        tn.eluea.kgpt.ui.main.BottomSheetHelper.prepareEdgeToEdgeWindow(getWindow(), this);

        backupManager = new BackupManager(this);

        setupLaunchers();
        initViews();
        setupWindowInsets();
        setupListeners();
        applyAmoledIfNeeded();
        tn.eluea.kgpt.ui.view.WinterModeHelper.attach(this);
    }

    private void setupWindowInsets() {
        View coordinator = findViewById(R.id.coordinator);
        View rootLayout = findViewById(R.id.root_layout);
        if (coordinator == null || rootLayout == null) return;

        final int baseLeft = rootLayout.getPaddingLeft();
        final int baseTop = rootLayout.getPaddingTop();
        final int baseRight = rootLayout.getPaddingRight();
        final int baseBottom = rootLayout.getPaddingBottom();

        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(coordinator, (v, windowInsets) -> {
            androidx.core.graphics.Insets bars = windowInsets.getInsets(
                    androidx.core.view.WindowInsetsCompat.Type.systemBars()
                            | androidx.core.view.WindowInsetsCompat.Type.displayCutout());
            rootLayout.setPadding(
                    baseLeft + bars.left,
                    baseTop + bars.top,
                    baseRight + bars.right,
                    baseBottom + bars.bottom);
            return windowInsets;
        });
    }

    private void setupLaunchers() {
        // Local Backup File Creation Launcher
        backupLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (result.getResultCode() == Activity.RESULT_OK && result.getData() != null) {
                        Uri uri = result.getData().getData();
                        if (uri != null) {
                            performLocalBackup(uri);
                        }
                    }
                });

        // Local Restore File Selection Launcher
        restoreLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (result.getResultCode() == Activity.RESULT_OK && result.getData() != null) {
                        Uri uri = result.getData().getData();
                        if (uri != null) {
                            performLocalRestore(uri);
                        }
                    }
                });
    }

    private void initViews() {
        btnLocalExport = findViewById(R.id.btn_local_export);
        btnLocalImport = findViewById(R.id.btn_local_import);
    }

    private void setupListeners() {
        // Local Export
        if (btnLocalExport != null) {
            btnLocalExport.setOnClickListener(v -> startLocalBackup());
        }

        // Local Import
        if (btnLocalImport != null) {
            btnLocalImport.setOnClickListener(v -> startLocalRestore());
        }
    }

    private void startLocalBackup() {
        BackupOptionsBottomSheet.forBackup(this, options -> {
            if (options.isSelected(BackupOptions.Option.SENSITIVE_DATA)) {
                new BackupWarningDialog(this, () -> proceedToBackupFilePicker(options)).show();
            } else {
                proceedToBackupFilePicker(options);
            }
        }).show();
    }

    private void proceedToBackupFilePicker(BackupOptions options) {
        pendingBackupOptions = options;
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/json");
        intent.putExtra(Intent.EXTRA_TITLE, BackupManager.generateBackupFilename());
        backupLauncher.launch(intent);
    }

    private void performLocalBackup(Uri uri) {
        if (pendingBackupOptions == null) return;
        try {
            String json = backupManager.createBackup(pendingBackupOptions);
            boolean success = backupManager.saveToFile(uri, json);
            if (success) {
                Toast.makeText(this, getString(R.string.backup_exported), Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, getString(R.string.export_failed), Toast.LENGTH_LONG).show();
            }
        } catch (Exception e) {
            String errMsg = e.getMessage() != null ? e.getMessage() : getString(R.string.unknown_error);
            Toast.makeText(this, getString(R.string.backup_failed_fmt, errMsg), Toast.LENGTH_LONG).show();
        } finally {
            pendingBackupOptions = null;
        }
    }

    private void startLocalRestore() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/json");
        restoreLauncher.launch(intent);
    }

    private void performLocalRestore(Uri uri) {
        String json = backupManager.readFromFile(uri);
        if (json == null || json.isEmpty()) {
            Toast.makeText(this, getString(R.string.import_failed), Toast.LENGTH_LONG).show();
            return;
        }

        BackupManager.BackupAnalysis analysis = backupManager.analyzeBackup(json);
        if (!analysis.valid) {
            String errMsg = analysis.errorMessage != null ? analysis.errorMessage : getString(R.string.unknown_error);
            Toast.makeText(this, getString(R.string.backup_invalid_fmt, errMsg), Toast.LENGTH_LONG).show();
            return;
        }

        if (analysis.availableOptions.isEmpty()) {
            Toast.makeText(this, R.string.backup_empty_error, Toast.LENGTH_LONG).show();
            return;
        }

        pendingRestoreJson = json;
        BackupOptionsBottomSheet.forRestore(this, analysis.availableOptions, selectedOptions -> {
            androidx.appcompat.app.AlertDialog restoreDialog = new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.title_settings_restore)
                    .setMessage(R.string.desc_settings_restore)
                    .setPositiveButton(R.string.btn_ok, null)
                    .setNegativeButton(R.string.cancel, null)
                    .create();
            tn.eluea.kgpt.ui.main.BottomSheetHelper.applyBlur(restoreDialog);
            restoreDialog.show();
            tn.eluea.kgpt.util.DialogMotionHelper.bindAlertButton(
                    restoreDialog, android.content.DialogInterface.BUTTON_POSITIVE, () -> {
                        BackupManager.RestoreResult result = backupManager.restoreBackup(pendingRestoreJson, selectedOptions);
                        if (result.success) {
                            if (selectedOptions.isSelected(BackupOptions.Option.APP_TRIGGERS)) {
                                tn.eluea.kgpt.ui.lab.apptrigger.AppTriggerManager tm =
                                        tn.eluea.kgpt.ui.lab.apptrigger.AppTriggerManager.getInstance();
                                if (tm != null) {
                                    tm.reloadTriggers();
                                }
                            }
                            String restoredSummary = (result.restoredItems != null && !result.restoredItems.isEmpty())
                                    ? android.text.TextUtils.join(", ", result.restoredItems)
                                    : String.valueOf(result.itemsRestored);
                            showRestartDialog(restoredSummary);
                        } else {
                            String errMsg = result.errorMessage != null
                                    ? result.errorMessage
                                    : getString(R.string.unknown_error);
                            Toast.makeText(this, getString(R.string.restore_failed_fmt, errMsg), Toast.LENGTH_LONG).show();
                        }
                        pendingRestoreJson = null;
                    });
            tn.eluea.kgpt.util.DialogMotionHelper.bindAlertButton(
                    restoreDialog, android.content.DialogInterface.BUTTON_NEGATIVE, null);
        }).show();
    }

    private void showRestartDialog(String restoredSummary) {
        androidx.appcompat.app.AlertDialog restartDialog = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.restore_complete_title)
                .setMessage(getString(R.string.restore_complete_msg_fmt, restoredSummary))
                .setPositiveButton(R.string.btn_restart_now, null)
                .setNegativeButton(R.string.btn_later, null)
                .setCancelable(true)
                .create();
        tn.eluea.kgpt.ui.main.BottomSheetHelper.applyBlur(restartDialog);
        tn.eluea.kgpt.util.DialogMotionHelper.setCancelable(restartDialog, true);
        restartDialog.show();
        tn.eluea.kgpt.util.DialogMotionHelper.bindAlertButton(
                restartDialog, android.content.DialogInterface.BUTTON_POSITIVE, () -> {
                    KGPTApplication.restartApp(this);
                });
        tn.eluea.kgpt.util.DialogMotionHelper.bindAlertButton(
                restartDialog, android.content.DialogInterface.BUTTON_NEGATIVE, null);
    }

    private void applyAmoledIfNeeded() {
        boolean isDarkMode = tn.eluea.kgpt.ui.main.BottomSheetHelper.isDarkMode(this);
        boolean isAmoled = tn.eluea.kgpt.ui.main.BottomSheetHelper.isAmoledMode(this);

        if (isDarkMode && isAmoled) {
            View root = findViewById(R.id.coordinator);
            if (root != null) {
                root.setBackgroundColor(androidx.core.content.ContextCompat.getColor(this, R.color.background_amoled));
            }
        }
    }
}

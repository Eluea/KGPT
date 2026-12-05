/*
 * Copyright (c) 2025 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
/*
 * KGPT - AI in your keyboard
 * Copyright (C) 2024-2025 Amr Aldeeb @Eluea
 */
package tn.eluea.kgpt.ui.settings;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.documentfile.provider.DocumentFile;

import com.google.android.material.materialswitch.MaterialSwitch;

import tn.eluea.kgpt.BuildConfig;
import tn.eluea.kgpt.R;
import tn.eluea.kgpt.SPManager;
import tn.eluea.kgpt.updater.UpdateChecker;
import tn.eluea.kgpt.updater.UpdateInfo;
import tn.eluea.kgpt.updater.UpdateStatusBottomSheet;
import tn.eluea.kgpt.updater.UpdateWorker;

/**
 * Activity for managing update settings.
 */
public class UpdateSettingsActivity extends AppCompatActivity {

    private MaterialSwitch switchUpdates;
    private LinearLayout autoUpdatesContainer, btnUpdateInterval, btnCheckUpdate, btnDownloadPath;
    private TextView tvUpdateInterval, tvLastCheck, tvCurrentVersion, tvDownloadPath;
    private ImageView ivDockIcon;
    private View cardVersionHero;
    private tn.eluea.kgpt.ui.view.AmbientGlareView ambientGlareHero;
    private ObjectAnimator rotationAnimator;

    private final java.util.concurrent.ExecutorService updateCheckExecutor =
            java.util.concurrent.Executors.newSingleThreadExecutor();
    private ActivityResultLauncher<Uri> folderPickerLauncher;

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(tn.eluea.kgpt.util.LocaleHelper.onAttach(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // Apply theme before super.onCreate
        tn.eluea.kgpt.util.MaterialYouManager.getInstance(this).applyTheme(this);
        super.onCreate(savedInstanceState);

        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_update_settings);
        tn.eluea.kgpt.ui.main.BottomSheetHelper.prepareEdgeToEdgeWindow(getWindow(), this);

        setupFolderPicker();
        initViews();
        setupWindowInsets();
        loadSettings();
        setupListeners();
        tn.eluea.kgpt.ui.view.WinterModeHelper.attach(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (ambientGlareHero != null) {
            ambientGlareHero.onHostResume();
        }
    }

    @Override
    protected void onPause() {
        if (ambientGlareHero != null) {
            ambientGlareHero.onHostPause();
        }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        stopIconRotation();
        updateCheckExecutor.shutdownNow();
        super.onDestroy();
    }

    private void setupWindowInsets() {
        View coordinator = findViewById(R.id.coordinator);
        View rootLayout = findViewById(R.id.root_layout);
        if (coordinator == null || rootLayout == null) return;

        final int baseLeft = rootLayout.getPaddingLeft();
        final int baseTop = rootLayout.getPaddingTop();
        final int baseRight = rootLayout.getPaddingRight();
        final int baseBottom = rootLayout.getPaddingBottom();
        final int baseDockBottomMargin = (btnCheckUpdate != null
                && btnCheckUpdate.getLayoutParams() instanceof android.view.ViewGroup.MarginLayoutParams)
                ? ((android.view.ViewGroup.MarginLayoutParams) btnCheckUpdate.getLayoutParams()).bottomMargin
                : 0;
        final int minClearance = Math.round(8f * getResources().getDisplayMetrics().density);

        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(coordinator, (v, windowInsets) -> {
            androidx.core.graphics.Insets bars = windowInsets.getInsets(
                    androidx.core.view.WindowInsetsCompat.Type.systemBars()
                            | androidx.core.view.WindowInsetsCompat.Type.displayCutout());
            rootLayout.setPadding(
                    baseLeft + bars.left,
                    baseTop + bars.top,
                    baseRight + bars.right,
                    baseBottom + bars.bottom);
            if (btnCheckUpdate != null
                    && btnCheckUpdate.getLayoutParams() instanceof android.view.ViewGroup.MarginLayoutParams) {
                android.view.ViewGroup.MarginLayoutParams lp =
                        (android.view.ViewGroup.MarginLayoutParams) btnCheckUpdate.getLayoutParams();
                int targetBottom = Math.max(baseDockBottomMargin, bars.bottom + minClearance);
                if (lp.bottomMargin != targetBottom) {
                    lp.bottomMargin = targetBottom;
                    btnCheckUpdate.setLayoutParams(lp);
                }
            }
            return windowInsets;
        });
    }

    private void setupFolderPicker() {
        folderPickerLauncher = registerForActivityResult(
                new ActivityResultContracts.OpenDocumentTree(),
                uri -> {
                    if (uri != null) {
                        // Take persistent permission
                        try {
                            getContentResolver().takePersistableUriPermission(uri,
                                    Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                        } catch (SecurityException ignored) {
                        }

                        // Convert to file path when possible, otherwise persist SAF URI string
                        String path = getPathFromUri(uri);
                        String friendlyName = resolveFriendlyFolderName(uri, path);
                        if (SPManager.isReady()) {
                            SPManager.getInstance().setUpdateDownloadPath(path != null ? path : uri.toString());
                            updateDownloadPathDisplay();
                        }
                        android.widget.Toast.makeText(
                                this,
                                getString(R.string.msg_saf_folder_selected_fmt, friendlyName),
                                android.widget.Toast.LENGTH_SHORT).show();
                    }
                });
    }

    private String resolveFriendlyFolderName(Uri uri, String resolvedPath) {
        if (resolvedPath != null && !resolvedPath.isEmpty()) {
            String externalStorage = Environment.getExternalStorageDirectory().getPath();
            if (resolvedPath.startsWith(externalStorage)) {
                return resolvedPath.replace(externalStorage, getString(R.string.path_internal_storage));
            }
            return resolvedPath;
        }
        DocumentFile doc = DocumentFile.fromTreeUri(this, uri);
        if (doc != null && doc.getName() != null && !doc.getName().isEmpty()) {
            return doc.getName();
        }
        String lastSeg = uri.getLastPathSegment();
        return (lastSeg != null && !lastSeg.isEmpty()) ? lastSeg : uri.toString();
    }

    private String getPathFromUri(Uri uri) {
        DocumentFile documentFile = DocumentFile.fromTreeUri(this, uri);
        if (documentFile != null) {
            String docId = uri.getLastPathSegment();
            if (docId != null) {
                if (docId.startsWith("raw:")) {
                    return docId.substring(4);
                }
                if ("downloads".equalsIgnoreCase(docId)) {
                    return Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).getPath();
                }
                if (docId.contains(":")) {
                    String[] split = docId.split(":", 2);
                    String type = split[0];
                    String relativePath = split.length > 1 ? split[1] : "";

                    if ("primary".equalsIgnoreCase(type)) {
                        return relativePath.isEmpty()
                                ? Environment.getExternalStorageDirectory().getPath()
                                : Environment.getExternalStorageDirectory().getPath() + "/" + relativePath;
                    } else if ("home".equalsIgnoreCase(type)) {
                        String docsBase = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS).getPath();
                        return relativePath.isEmpty() ? docsBase : docsBase + "/" + relativePath;
                    } else {
                        java.io.File volRoot = new java.io.File("/storage/" + type);
                        if (volRoot.exists() && volRoot.isDirectory()) {
                            return relativePath.isEmpty() ? volRoot.getPath() : volRoot.getPath() + "/" + relativePath;
                        }
                    }
                }
            }
        }
        return null;
    }

    private void initViews() {
        autoUpdatesContainer = findViewById(R.id.auto_updates_container);
        switchUpdates = findViewById(R.id.switch_updates);
        btnUpdateInterval = findViewById(R.id.btn_update_interval);
        btnDownloadPath = findViewById(R.id.btn_download_path);

        // Dock button
        btnCheckUpdate = findViewById(R.id.dock_check_updates);

        tvUpdateInterval = findViewById(R.id.tv_update_interval);
        tvCurrentVersion = findViewById(R.id.tv_current_version);
        tvDownloadPath = findViewById(R.id.tv_download_path);
        cardVersionHero = findViewById(R.id.card_version_hero);
        ambientGlareHero = findViewById(R.id.ambient_glare_hero);
        if (cardVersionHero != null && ambientGlareHero != null) {
            applyMaterialYouHeroGlare();
            cardVersionHero.setOnClickListener(v -> ambientGlareHero.triggerSweep());
        }

        // Setup Dock UI
        if (btnCheckUpdate != null) {
            TextView tvDockText = btnCheckUpdate.findViewById(R.id.dock_action_text);
            ivDockIcon = btnCheckUpdate.findViewById(R.id.dock_action_icon);

            if (tvDockText != null)
                tvDockText.setText(R.string.check_for_updates);
            if (ivDockIcon != null)
                ivDockIcon.setImageResource(R.drawable.ic_refresh_circle_filled);
        }
    }

    private void loadSettings() {
        if (SPManager.isReady()) {
            boolean updatesEnabled = SPManager.getInstance().getUpdateCheckEnabled();
            int interval = SPManager.getInstance().getUpdateCheckInterval();

            switchUpdates.setChecked(updatesEnabled);
            tvUpdateInterval.setText(formatIntervalText(interval));

            // Update interval button state
            btnUpdateInterval.setAlpha(updatesEnabled ? 1.0f : 0.5f);
            btnUpdateInterval.setEnabled(updatesEnabled);

            // Update download path display
            updateDownloadPathDisplay();
        }

        // Current version
        if (tvCurrentVersion != null) {
            tvCurrentVersion.setText("v" + BuildConfig.VERSION_NAME);
        }
    }

    private void updateDownloadPathDisplay() {
        if (tvDownloadPath == null || !SPManager.isReady())
            return;

        String customPath = SPManager.getInstance().getUpdateDownloadPath();
        if (customPath == null || customPath.isEmpty()) {
            tvDownloadPath.setText(R.string.path_default_downloads_option);
        } else if (customPath.startsWith("content://")) {
            Uri savedUri = Uri.parse(customPath);
            tvDownloadPath.setText(resolveFriendlyFolderName(savedUri, null));
        } else {
            // Show shortened path
            String displayPath = customPath;
            String externalStorage = Environment.getExternalStorageDirectory().getPath();
            if (displayPath.startsWith(externalStorage)) {
                displayPath = displayPath.replace(externalStorage, getString(R.string.path_internal_storage));
            }
            tvDownloadPath.setText(displayPath);
        }
    }

    private void setupListeners() {
        // Auto-Updates full row toggle
        if (autoUpdatesContainer != null) {
            autoUpdatesContainer.setOnClickListener(v -> {
                if (switchUpdates != null && switchUpdates.isEnabled()) {
                    switchUpdates.toggle();
                }
            });
        }

        // Updates toggle
        switchUpdates.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (SPManager.isReady()) {
                SPManager.getInstance().setUpdateCheckEnabled(isChecked);

                // Update interval button state
                btnUpdateInterval.setAlpha(isChecked ? 1.0f : 0.5f);
                btnUpdateInterval.setEnabled(isChecked);

                // Reschedule or cancel WorkManager
                if (isChecked) {
                    int interval = SPManager.getInstance().getUpdateCheckInterval();
                    UpdateWorker.scheduleUpdateCheck(this, interval);
                } else {
                    UpdateWorker.cancelUpdateCheck(this);
                }
            }
        });

        // Interval picker
        btnUpdateInterval.setOnClickListener(v -> showIntervalPicker());

        // Download path picker
        if (btnDownloadPath != null) {
            btnDownloadPath.setOnClickListener(v -> showDownloadPathPicker());
        }

        // Check now
        if (btnCheckUpdate != null) {
            btnCheckUpdate.setOnClickListener(v -> performManualUpdateCheck());
        }
    }

    private void showDownloadPathPicker() {
        String[] options = { getString(R.string.path_default_downloads_option),
                getString(R.string.path_choose_custom) };

        View sheetView = getLayoutInflater().inflate(R.layout.bottom_sheet_update_interval, null);
        tn.eluea.kgpt.ui.main.BottomSheetHelper.applyTheme(this, sheetView);

        LinearLayout optionsContainer = sheetView.findViewById(R.id.options_container);
        optionsContainer.removeAllViews();

        tn.eluea.kgpt.ui.main.FloatingBottomSheet dialog = new tn.eluea.kgpt.ui.main.FloatingBottomSheet(this);

        String currentPath = SPManager.isReady() ? SPManager.getInstance().getUpdateDownloadPath() : "";
        boolean isDefault = (currentPath == null || currentPath.isEmpty());

        int colorOnPrimaryContainer = com.google.android.material.color.MaterialColors.getColor(this,
                com.google.android.material.R.attr.colorOnPrimaryContainer, 0);
        int colorOnSurface = com.google.android.material.color.MaterialColors.getColor(this,
                com.google.android.material.R.attr.colorOnSurface, 0);

        for (int i = 0; i < options.length; i++) {
            final int index = i;
            View itemView = getLayoutInflater().inflate(R.layout.item_search_engine_option, optionsContainer, false);

            TextView tvName = itemView.findViewById(R.id.tv_option_name);
            ImageView checkMark = itemView.findViewById(R.id.check_mark);

            tvName.setText(options[i]);

            boolean isSelected = (index == 0 && isDefault) || (index == 1 && !isDefault);

            if (isSelected) {
                itemView.setBackgroundResource(R.drawable.bg_option_selected_rounded);
                checkMark.setVisibility(View.VISIBLE);
                tvName.setTextColor(colorOnPrimaryContainer);
            } else {
                itemView.setBackgroundResource(R.drawable.bg_selectable_rounded);
                checkMark.setVisibility(View.INVISIBLE);
                tvName.setTextColor(colorOnSurface);
            }

            itemView.setOnClickListener(v -> {
                if (index == 0) {
                    // Reset to default
                    if (SPManager.isReady()) {
                        SPManager.getInstance().setUpdateDownloadPath("");
                        updateDownloadPathDisplay();
                    }
                    dialog.dismiss();
                } else {
                    // Open folder picker
                    dialog.dismiss();
                    folderPickerLauncher.launch(null);
                }
            });

            optionsContainer.addView(itemView);
        }

        dialog.setContentView(sheetView);
        dialog.show();
    }

    private void showIntervalPicker() {
        String[] options = { getString(R.string.interval_every_hour), getString(R.string.interval_every_6_hours),
                getString(R.string.interval_every_12_hours), getString(R.string.interval_every_day),
                getString(R.string.interval_every_2_days), getString(R.string.interval_every_week) };
        int[] values = { 1, 6, 12, 24, 48, 168 };

        int currentInterval = SPManager.isReady() ? SPManager.getInstance().getUpdateCheckInterval() : 24;

        // Inflate view
        View sheetView = getLayoutInflater().inflate(R.layout.bottom_sheet_update_interval, null);
        tn.eluea.kgpt.ui.main.BottomSheetHelper.applyTheme(this, sheetView);

        // Find container
        LinearLayout optionsContainer = sheetView.findViewById(R.id.options_container);
        optionsContainer.removeAllViews();

        // Setup Bottom Sheet
        tn.eluea.kgpt.ui.main.FloatingBottomSheet dialog = new tn.eluea.kgpt.ui.main.FloatingBottomSheet(this);

        int colorOnPrimaryContainer = com.google.android.material.color.MaterialColors.getColor(this,
                com.google.android.material.R.attr.colorOnPrimaryContainer, 0);
        int colorOnSurface = com.google.android.material.color.MaterialColors.getColor(this,
                com.google.android.material.R.attr.colorOnSurface, 0);

        for (int i = 0; i < options.length; i++) {
            final int index = i;
            View itemView = getLayoutInflater().inflate(R.layout.item_search_engine_option, optionsContainer, false);

            TextView tvName = itemView.findViewById(R.id.tv_option_name);
            ImageView checkMark = itemView.findViewById(R.id.check_mark);

            tvName.setText(options[i]);

            boolean isSelected = (values[i] == currentInterval);

            if (isSelected) {
                itemView.setBackgroundResource(R.drawable.bg_option_selected_rounded);
                checkMark.setVisibility(View.VISIBLE);
                tvName.setTextColor(colorOnPrimaryContainer);
            } else {
                itemView.setBackgroundResource(R.drawable.bg_selectable_rounded);
                checkMark.setVisibility(View.INVISIBLE);
                tvName.setTextColor(colorOnSurface);
            }

            itemView.setOnClickListener(v -> {
                int newInterval = values[index];
                if (SPManager.isReady()) {
                    SPManager.getInstance().setUpdateCheckInterval(newInterval);
                    tvUpdateInterval.setText(formatIntervalText(newInterval));

                    if (SPManager.getInstance().getUpdateCheckEnabled()) {
                        UpdateWorker.scheduleUpdateCheck(this, newInterval);
                    }
                }
                dialog.dismiss();
            });

            optionsContainer.addView(itemView);
        }

        dialog.setContentView(sheetView);
        dialog.show();
    }

    private void performManualUpdateCheck() {
        if (btnCheckUpdate == null)
            return;

        // Check internet connectivity first
        if (!isNetworkAvailable()) {
            UpdateStatusBottomSheet.forNoInternet(this).show();
            return;
        }

        // Show loading state on button
        btnCheckUpdate.setEnabled(false);
        btnCheckUpdate.setAlpha(0.7f);

        TextView tvDockText = btnCheckUpdate.findViewById(R.id.dock_action_text);
        if (tvDockText != null) {
            tvDockText.setText(R.string.checking_updates);
        }

        // Start rotation animation on icon
        startIconRotation();

        android.os.Handler mainHandler = new android.os.Handler(android.os.Looper.getMainLooper());

        updateCheckExecutor.execute(() -> {
            UpdateInfo updateInfo = null;
            Exception error = null;

            try {
                UpdateChecker checker = new UpdateChecker(this);
                updateInfo = checker.checkForUpdate();
            } catch (Exception e) {
                error = e;
            }

            final UpdateInfo finalUpdateInfo = updateInfo;
            final Exception finalError = error;

            mainHandler.post(() -> { if (isFinishing() || isDestroyed()) return;
                // Stop rotation animation
                stopIconRotation();

                // Restore button
                btnCheckUpdate.setEnabled(true);
                btnCheckUpdate.setAlpha(1.0f);

                if (tvDockText != null) {
                    tvDockText.setText(R.string.check_for_updates);
                }

                if (finalError != null) {
                    UpdateStatusBottomSheet.forError(this, finalError.getMessage(), this::performManualUpdateCheck).show();
                } else if (finalUpdateInfo != null) {
                    UpdateStatusBottomSheet.forUpdateAvailable(this, finalUpdateInfo).show();
                } else {
                    UpdateStatusBottomSheet.forUpToDate(this).show();
                }
            });
        });
    }

    private boolean isNetworkAvailable() {
        android.net.ConnectivityManager connectivityManager = (android.net.ConnectivityManager) getSystemService(
                Context.CONNECTIVITY_SERVICE);
        if (connectivityManager == null)
            return false;

        android.net.Network network = connectivityManager.getActiveNetwork();
        if (network == null)
            return false;

        android.net.NetworkCapabilities capabilities = connectivityManager.getNetworkCapabilities(network);
        return capabilities != null &&
                (capabilities.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) ||
                        capabilities.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) ||
                        capabilities.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET));
    }

    private void startIconRotation() {
        if (ivDockIcon == null)
            return;

        rotationAnimator = ObjectAnimator.ofFloat(ivDockIcon, "rotation", 0f, 360f);
        rotationAnimator.setDuration(1000);
        rotationAnimator.setRepeatCount(ValueAnimator.INFINITE);
        rotationAnimator.setInterpolator(new LinearInterpolator());
        rotationAnimator.start();
    }

    private void stopIconRotation() {
        if (rotationAnimator != null) {
            rotationAnimator.cancel();
            rotationAnimator = null;
        }
        if (ivDockIcon != null) {
            ivDockIcon.setRotation(0f);
        }
    }

    private void applyMaterialYouHeroGlare() {
        if (ambientGlareHero == null) return;
        tn.eluea.kgpt.ui.view.AmbientGlareView.GlassPalette p =
                tn.eluea.kgpt.ui.view.AmbientGlareView.resolveGlassPalette(
                        this, cardVersionHero != null ? cardVersionHero : ambientGlareHero);

        boolean isRtl = getResources().getConfiguration().getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        ambientGlareHero.setMotionStyle(
                tn.eluea.kgpt.ui.view.AmbientGlareView.STYLE_LINEAR_SWEEP);
        ambientGlareHero.configureShape(
                30f, 68f, 3.0f, 2.25f, 1.15f,
                1.65f, 0.08f, p.lightGlassMode ? 1.08f : 1.20f, 0.65f, 0.55f, 0.78f,
                p.lightGlassMode ? 1.05f : 1.15f, p.lightGlassMode ? 0.06f : 0.055f, !isRtl);
        ambientGlareHero.setPaletteColors(p.bg, p.cool, p.crest, p.front, p.lightGlassMode);
        ambientGlareHero.setActive(true);

        if (cardVersionHero instanceof com.google.android.material.card.MaterialCardView) {
            com.google.android.material.card.MaterialCardView heroCard =
                    (com.google.android.material.card.MaterialCardView) cardVersionHero;
            heroCard.setCardBackgroundColor(p.bg);
            heroCard.setStrokeColor(p.strokeColor);
        }
        View scrim = findViewById(R.id.view_hero_scrim);
        if (scrim != null) {
            scrim.setVisibility(p.scrimAlpha > 0.01f ? View.VISIBLE : View.GONE);
            scrim.setAlpha(p.scrimAlpha);
        }
        ImageView logo = findViewById(R.id.iv_hero_logo);
        if (logo != null) {
            logo.setColorFilter(p.titleColor);
        }
        TextView tvTitle = findViewById(R.id.tv_hero_title);
        if (tvTitle != null) {
            tvTitle.setTextColor(p.titleColor);
            if (p.lightGlassMode) {
                tvTitle.setShadowLayer(0f, 0f, 0f, 0);
            } else {
                tvTitle.setShadowLayer(8f, 0f, 2f, 0x80000000);
            }
        }
        TextView tvSub = findViewById(R.id.tv_hero_subtitle);
        if (tvSub != null) {
            tvSub.setTextColor(p.subtitleColor);
            if (p.lightGlassMode) {
                tvSub.setShadowLayer(0f, 0f, 0f, 0);
            } else {
                tvSub.setShadowLayer(4f, 0f, 1f, 0x66000000);
            }
        }
        View pill = findViewById(R.id.pill_current_version);
        if (pill != null) {
            android.graphics.drawable.GradientDrawable pillBg = new android.graphics.drawable.GradientDrawable();
            pillBg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
            pillBg.setCornerRadius(1000f);
            pillBg.setColor(p.pillBg);
            int strokePx = Math.max(1, Math.round(getResources().getDisplayMetrics().density));
            pillBg.setStroke(strokePx, p.pillStroke);
            pill.setBackground(pillBg);
        }
        if (tvCurrentVersion != null) {
            tvCurrentVersion.setTextColor(p.titleColor);
        }
    }

    private String formatIntervalText(int hours) {
        if (hours <= 0)
            return getString(R.string.interval_disabled);
        if (hours == 1)
            return getString(R.string.interval_every_hour);
        if (hours < 24)
            return getString(R.string.interval_every_n_hours, hours);
        if (hours == 24)
            return getString(R.string.interval_every_day);
        if (hours == 48)
            return getString(R.string.interval_every_2_days);
        if (hours == 168)
            return getString(R.string.interval_every_week);
        return getString(R.string.interval_every_n_hours, hours);
    }
}

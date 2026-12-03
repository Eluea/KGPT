/*
 * Copyright (c) 2025-2026 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.ui.lab;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;

import tn.eluea.kgpt.R;
import tn.eluea.kgpt.core.downloader.DownloaderBridge;
import tn.eluea.kgpt.core.downloader.SplitDownloaderManager;
import tn.eluea.kgpt.core.downloader.UrlExtractor;
import tn.eluea.kgpt.ui.main.BottomSheetHelper;
import tn.eluea.kgpt.ui.main.FloatingBottomSheet;

/**
 * Material 3 Floating Bottom Sheet for:
 * 1) Installing the optional :downloader Split APK on demand (from GitHub/local storage or file picker)
 * 2) Confirming & executing permanent self-removal of the Downloader Split + runtime engines.
 */
public final class SplitDownloaderBottomSheet {

    private SplitDownloaderBottomSheet() {
    }

    public static void showInstallSheet(Context context,
                                        @Nullable Runnable onPickLocalApk,
                                        @Nullable Runnable onInstalled) {
        FloatingBottomSheet sheet = new FloatingBottomSheet(context);

        int colorSurface = MaterialColors.getColor(context, com.google.android.material.R.attr.colorSurface, Color.DKGRAY);
        int colorOnSurface = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnSurface, Color.WHITE);
        int colorOnSurfaceVariant = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.LTGRAY);
        int colorPrimary = MaterialColors.getColor(context, androidx.appcompat.R.attr.colorPrimary, Color.CYAN);
        int colorOnPrimary = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnPrimary, Color.BLACK);

        LinearLayout root = createSheetContainer(context, colorSurface);

        TextView title = new TextView(context);
        title.setText(R.string.split_downloader_title);
        title.setTextColor(colorOnSurface);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        tn.eluea.kgpt.util.TypefaceHelper.setBold(title);
        title.setGravity(Gravity.CENTER);
        root.addView(title);

        TextView desc = new TextView(context);
        desc.setText(R.string.split_downloader_desc);
        desc.setTextColor(colorOnSurfaceVariant);
        desc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        desc.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams descLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        descLp.topMargin = dp(context, 10);
        root.addView(desc, descLp);

        LinearLayout progressRow = new LinearLayout(context);
        progressRow.setOrientation(LinearLayout.HORIZONTAL);
        progressRow.setGravity(Gravity.CENTER);
        progressRow.setVisibility(View.GONE);
        LinearLayout.LayoutParams progLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        progLp.topMargin = dp(context, 18);

        ProgressBar spinner = new ProgressBar(context);
        LinearLayout.LayoutParams spinLp = new LinearLayout.LayoutParams(dp(context, 24), dp(context, 24));
        progressRow.addView(spinner, spinLp);

        TextView tvStatus = new TextView(context);
        tvStatus.setTextColor(colorPrimary);
        tvStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        statusLp.setMarginStart(dp(context, 10));
        progressRow.addView(tvStatus, statusLp);
        root.addView(progressRow, progLp);

        MaterialButton btnAuto = new MaterialButton(context);
        btnAuto.setText(R.string.split_downloader_btn_install_auto);
        btnAuto.setAllCaps(false);
        btnAuto.setCornerRadius(sheetButtonRadiusPx(context));
        btnAuto.setBackgroundTintList(ColorStateList.valueOf(colorPrimary));
        btnAuto.setTextColor(colorOnPrimary);
        LinearLayout.LayoutParams btnAutoLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 50));
        btnAutoLp.topMargin = dp(context, 20);
        root.addView(btnAuto, btnAutoLp);

        MaterialButton btnLocal = null;
        if (onPickLocalApk != null) {
            btnLocal = new MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
            btnLocal.setText(R.string.split_downloader_btn_install_file);
            btnLocal.setAllCaps(false);
            btnLocal.setCornerRadius(sheetButtonRadiusPx(context));
            btnLocal.setTextColor(colorPrimary);
            LinearLayout.LayoutParams btnLocalLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 48));
            btnLocalLp.topMargin = dp(context, 8);
            root.addView(btnLocal, btnLocalLp);
        }

        MaterialButton finalBtnLocal = btnLocal;
        btnAuto.setOnClickListener(v -> {
            btnAuto.setEnabled(false);
            if (finalBtnLocal != null) finalBtnLocal.setEnabled(false);
            progressRow.setVisibility(View.VISIBLE);
            tvStatus.setText(R.string.status_installing_plugin);

            SplitDownloaderManager.downloadOrLocateAndInstall(context, new SplitDownloaderManager.ActionCallback() {
                @Override
                public void onStatus(String statusMessage) {
                    tvStatus.setText(statusMessage);
                }

                @Override
                public void onComplete(boolean success, String message) {
                    progressRow.setVisibility(View.GONE);
                    btnAuto.setEnabled(true);
                    if (finalBtnLocal != null) finalBtnLocal.setEnabled(true);
                    if (success) {
                        sheet.dismiss();
                        Toast.makeText(context, R.string.split_downloader_installed_toast, Toast.LENGTH_SHORT).show();
                        if (onInstalled != null) {
                            onInstalled.run();
                        } else {
                            SplitDownloaderManager.openDownloaderAfterInstall(context);
                        }
                    } else {
                        Toast.makeText(context,
                                message != null ? message : "Failed to install Split APK",
                                Toast.LENGTH_LONG).show();
                    }
                }
            });
        });

        if (btnLocal != null) {
            btnLocal.setOnClickListener(v -> {
                sheet.dismiss();
                onPickLocalApk.run();
            });
        }

        BottomSheetHelper.applyTheme(context, root);
        sheet.setContentView(root);
        sheet.show();
    }

    public static void showPermanentRemoveConfirmation(Context context, @Nullable Runnable onRemoved) {
        FloatingBottomSheet sheet = new FloatingBottomSheet(context)
                .setDestructiveDeleteMode(true);

        int colorSurface = MaterialColors.getColor(context, com.google.android.material.R.attr.colorSurface, Color.DKGRAY);
        int colorOnSurface = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnSurface, Color.WHITE);
        int colorOnSurfaceVariant = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.LTGRAY);
        int colorError = MaterialColors.getColor(context, androidx.appcompat.R.attr.colorError, Color.parseColor("#FF5252"));
        int colorOnError = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnError, Color.WHITE);

        long bytes = SplitDownloaderManager.calculateTotalDownloaderFootprintBytes(context);
        String formattedSize = UrlExtractor.formatFileSize(bytes);

        LinearLayout root = createSheetContainer(context, colorSurface);

        TextView title = new TextView(context);
        title.setText(R.string.split_remove_confirm_title);
        title.setTextColor(colorOnSurface);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        tn.eluea.kgpt.util.TypefaceHelper.setBold(title);
        title.setGravity(Gravity.CENTER);
        root.addView(title);

        TextView desc = new TextView(context);
        desc.setText(context.getString(R.string.split_remove_confirm_desc, formattedSize));
        desc.setTextColor(colorOnSurfaceVariant);
        desc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        desc.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams descLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        descLp.topMargin = dp(context, 10);
        root.addView(desc, descLp);

        TextView tvStatus = new TextView(context);
        tvStatus.setTextColor(colorError);
        tvStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tvStatus.setGravity(Gravity.CENTER);
        tvStatus.setVisibility(View.GONE);
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        statusLp.topMargin = dp(context, 14);
        root.addView(tvStatus, statusLp);

        MaterialButton btnRemove = new MaterialButton(context);
        btnRemove.setText(R.string.split_remove_btn);
        btnRemove.setAllCaps(false);
        btnRemove.setCornerRadius(sheetButtonRadiusPx(context));
        btnRemove.setBackgroundTintList(ColorStateList.valueOf(colorError));
        btnRemove.setTextColor(colorOnError);
        LinearLayout.LayoutParams btnRemoveLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 50));
        btnRemoveLp.topMargin = dp(context, 20);
        root.addView(btnRemove, btnRemoveLp);

        MaterialButton btnCancel = new MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        btnCancel.setText(android.R.string.cancel);
        btnCancel.setAllCaps(false);
        btnCancel.setCornerRadius(sheetButtonRadiusPx(context));
        btnCancel.setTextColor(colorOnSurface);
        LinearLayout.LayoutParams btnCancelLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 48));
        btnCancelLp.topMargin = dp(context, 8);
        root.addView(btnCancel, btnCancelLp);

        btnCancel.setOnClickListener(v -> sheet.dismiss());
        btnRemove.setOnClickListener(v -> {
            androidx.appcompat.app.AlertDialog doubleConfirm = new androidx.appcompat.app.AlertDialog.Builder(
                    context, R.style.AlertDialogTheme)
                    .setTitle(R.string.split_remove_confirm_title)
                    .setMessage(context.getString(R.string.split_remove_confirm_desc, formattedSize))
                    .setPositiveButton(R.string.split_remove_btn, null)
                    .setNegativeButton(android.R.string.cancel, null)
                    .create();
            doubleConfirm.setOnShowListener(d -> {
                tn.eluea.kgpt.util.DialogMotionHelper.bindAlertButton(
                        doubleConfirm,
                        android.content.DialogInterface.BUTTON_POSITIVE,
                        () -> {
                            btnRemove.setEnabled(false);
                            btnCancel.setEnabled(false);
                            tvStatus.setVisibility(View.VISIBLE);
                            tvStatus.setText(R.string.status_installing_plugin);

                            SplitDownloaderManager.uninstallDownloaderPermanently(context, new SplitDownloaderManager.ActionCallback() {
                                @Override
                                public void onStatus(String statusMessage) {
                                    tvStatus.setText(statusMessage);
                                }

                                @Override
                                public void onComplete(boolean success, String message) {
                                    if (success) {
                                        sheet.dismiss();
                                        Toast.makeText(context, R.string.split_downloader_removed_toast, Toast.LENGTH_LONG).show();
                                        if (onRemoved != null) {
                                            onRemoved.run();
                                        }
                                    } else {
                                        btnRemove.setEnabled(true);
                                        btnCancel.setEnabled(true);
                                        Toast.makeText(context,
                                                message != null ? message : context.getString(R.string.split_err_verify_failed_fmt, "uninstall"),
                                                Toast.LENGTH_LONG).show();
                                    }
                                }
                            });
                        });
                tn.eluea.kgpt.util.DialogMotionHelper.bindAlertButton(
                        doubleConfirm,
                        android.content.DialogInterface.BUTTON_NEGATIVE,
                        null);
            });
            tn.eluea.kgpt.util.DialogMotionHelper.attach(doubleConfirm);
            doubleConfirm.show();
        });

        BottomSheetHelper.applyTheme(context, root);
        sheet.setContentView(root);
        sheet.show();
    }

    private static LinearLayout createSheetContainer(Context context, int fallbackSurface) {
        LinearLayout root = new LinearLayout(context);
        root.setId(R.id.bottom_sheet_container);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        int padH = dp(context, 24);
        int padV = dp(context, 24);
        root.setPadding(padH, padV, padH, padV);
        root.setBackgroundColor(fallbackSurface);
        return root;
    }

    private static int sheetButtonRadiusPx(Context context) {
        return context.getResources().getDimensionPixelSize(R.dimen.radius_btn_in_sheet);
    }

    private static int dp(Context context, int value) {
        return (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, context.getResources().getDisplayMetrics());
    }
}

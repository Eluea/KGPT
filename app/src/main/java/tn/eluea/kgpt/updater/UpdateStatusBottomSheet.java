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
 * 
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package tn.eluea.kgpt.updater;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import com.google.android.material.button.MaterialButton;

import tn.eluea.kgpt.BuildConfig;
import tn.eluea.kgpt.R;
import tn.eluea.kgpt.ui.main.BottomSheetHelper;
import tn.eluea.kgpt.ui.main.FloatingBottomSheet;
import tn.eluea.kgpt.util.TransitionHelper;

/**
 * Bottom sheet for showing update check status:
 * - Update available
 * - Already up to date
 * - No internet connection
 * - Check failed
 */
public class UpdateStatusBottomSheet {

    public enum Status {
        UPDATE_AVAILABLE,
        UP_TO_DATE,
        NO_INTERNET,
        ERROR
    }

    private final Context context;
    private final Status status;
    private final UpdateInfo updateInfo; // Only used for UPDATE_AVAILABLE
    private final String errorMessage; // Only used for ERROR
    private final Handler mainHandler;

    private FloatingBottomSheet dialog;
    private ViewGroup rootContainer;
    private Runnable onRetryListener;

    public UpdateStatusBottomSheet(Context context, Status status, UpdateInfo updateInfo, String errorMessage) {
        this.context = context;
        this.status = status;
        this.updateInfo = updateInfo;
        this.errorMessage = errorMessage;
        this.mainHandler = new Handler(Looper.getMainLooper());
    }

    public UpdateStatusBottomSheet setOnRetryListener(Runnable onRetryListener) {
        this.onRetryListener = onRetryListener;
        return this;
    }

    public static UpdateStatusBottomSheet forUpdateAvailable(Context context, UpdateInfo info) {
        return new UpdateStatusBottomSheet(context, Status.UPDATE_AVAILABLE, info, null);
    }

    public static UpdateStatusBottomSheet forUpToDate(Context context) {
        return new UpdateStatusBottomSheet(context, Status.UP_TO_DATE, null, null);
    }

    public static UpdateStatusBottomSheet forError(Context context, String errorMessage) {
        return new UpdateStatusBottomSheet(context, Status.ERROR, null, errorMessage);
    }

    public static UpdateStatusBottomSheet forError(Context context, String errorMessage, Runnable onRetryListener) {
        return new UpdateStatusBottomSheet(context, Status.ERROR, null, errorMessage)
                .setOnRetryListener(onRetryListener);
    }

    public static UpdateStatusBottomSheet forNoInternet(Context context) {
        return new UpdateStatusBottomSheet(context, Status.NO_INTERNET, null, null);
    }

    public void show() {
        View sheetView = LayoutInflater.from(context).inflate(R.layout.bottom_sheet_update_status, null);

        BottomSheetHelper.applyTheme(context, sheetView);

        rootContainer = (ViewGroup) sheetView;

        dialog = new FloatingBottomSheet(context);
        dialog.setContentView(sheetView);
        dialog.setCancelable(true);

        setupView(sheetView);

        dialog.show();
    }

    private void setupView(View view) {
        ImageView ivStatus = view.findViewById(R.id.iv_status);
        TextView tvTitle = view.findViewById(R.id.tv_title);
        TextView tvMessage = view.findViewById(R.id.tv_message);
        MaterialButton btnPrimary = view.findViewById(R.id.btn_primary);
        MaterialButton btnSecondary = view.findViewById(R.id.btn_secondary);

        View iconContainer = view.findViewById(R.id.icon_container);

        int colorPrimary = com.google.android.material.color.MaterialColors.getColor(
                context, androidx.appcompat.R.attr.colorPrimary, 0);
        int colorPrimaryContainer = com.google.android.material.color.MaterialColors.getColor(
                context, com.google.android.material.R.attr.colorPrimaryContainer, 0);
        int colorOnPrimaryContainer = com.google.android.material.color.MaterialColors.getColor(
                context, com.google.android.material.R.attr.colorOnPrimaryContainer, 0);

        int errorInner = androidx.core.content.ContextCompat.getColor(context, R.color.error_glow_inner);
        int errorIcon = androidx.core.content.ContextCompat.getColor(context, R.color.error_icon_tint);

        switch (status) {
            case UPDATE_AVAILABLE:
                ivStatus.setImageResource(R.drawable.ic_download_filled);
                BottomSheetHelper.styleGlowBadge(context, iconContainer,
                        colorPrimary, colorPrimaryContainer, colorOnPrimaryContainer);

                tvTitle.setText(R.string.update_available_title);

                if (updateInfo != null) {
                    String remoteClean = updateInfo.getCleanVersionName();
                    String currentClean = BuildConfig.VERSION_NAME != null
                            ? BuildConfig.VERSION_NAME.replaceFirst("^[vV]+", "")
                            : "";
                    tvMessage.setText(context.getString(R.string.update_app_desc,
                            remoteClean != null ? remoteClean : "",
                            currentClean));
                }

                btnPrimary.setText(R.string.btn_download);
                btnPrimary.setIconResource(R.drawable.ic_download_filled);
                btnPrimary.setOnClickListener(v -> {
                    // Smooth transition: fade out current content, then show UpdateBottomSheet
                    TransitionHelper.fadeOutWithScale(rootContainer, TransitionHelper.DURATION_FAST, () -> {
                        dialog.dismissInstant();
                        // Small delay to ensure smooth transition
                        mainHandler.postDelayed(() -> {
                            new UpdateBottomSheet(context, updateInfo).show();
                        }, 50);
                    });
                });

                btnSecondary.setVisibility(View.VISIBLE);
                btnSecondary.setText(R.string.btn_later);
                btnSecondary.setOnClickListener(v -> dialog.dismiss());
                break;

            case UP_TO_DATE:
                ivStatus.setImageResource(R.drawable.ic_shield_tick_filled);
                BottomSheetHelper.styleGlowBadge(context, iconContainer,
                        colorPrimary, colorPrimaryContainer, colorOnPrimaryContainer);

                tvTitle.setText(R.string.up_to_date_title);
                tvMessage.setText(context.getString(R.string.up_to_date_desc, BuildConfig.VERSION_NAME));

                btnPrimary.setText(R.string.btn_great);
                btnPrimary.setIconResource(R.drawable.ic_check);
                btnPrimary.setOnClickListener(v -> dialog.dismiss());

                btnSecondary.setVisibility(View.GONE);
                break;

            case ERROR:
                ivStatus.setImageResource(R.drawable.ic_close_circle_filled);
                BottomSheetHelper.styleGlowBadge(context, iconContainer,
                        errorIcon, errorInner, errorIcon);

                tvTitle.setText(R.string.check_failed);

                tvMessage.setText(
                        context.getString(R.string.check_failed_desc, errorMessage != null ? errorMessage : ""));

                btnPrimary.setText(R.string.btn_try_again);
                btnPrimary.setIconResource(R.drawable.ic_refresh_filled);
                btnPrimary.setOnClickListener(v -> {
                    dialog.dismiss();
                    if (onRetryListener != null) {
                        mainHandler.postDelayed(onRetryListener, 180);
                    }
                });

                btnSecondary.setVisibility(View.VISIBLE);
                btnSecondary.setText(R.string.btn_close);
                btnSecondary.setOnClickListener(v -> dialog.dismiss());
                break;

            case NO_INTERNET:
                int colorSecondary = com.google.android.material.color.MaterialColors.getColor(
                        context, com.google.android.material.R.attr.colorSecondary, colorPrimary);
                int colorSecondaryContainer = com.google.android.material.color.MaterialColors.getColor(
                        context, com.google.android.material.R.attr.colorSecondaryContainer, 0);
                int colorOnSecondaryContainer = com.google.android.material.color.MaterialColors.getColor(
                        context, com.google.android.material.R.attr.colorOnSecondaryContainer, 0);

                ivStatus.setImageResource(R.drawable.ic_wifi_off_filled);
                BottomSheetHelper.styleGlowBadge(context, iconContainer,
                        colorSecondary, colorSecondaryContainer, colorOnSecondaryContainer);

                tvTitle.setText(R.string.no_internet);
                tvMessage.setText(R.string.no_internet_desc);

                btnPrimary.setText(R.string.btn_ok);
                btnPrimary.setIconResource(R.drawable.ic_check);
                btnPrimary.setOnClickListener(v -> dialog.dismiss());

                btnSecondary.setVisibility(View.GONE);
                break;
        }
    }

    public void dismiss() {
        if (dialog != null) {
            dialog.dismiss();
        }
    }
}

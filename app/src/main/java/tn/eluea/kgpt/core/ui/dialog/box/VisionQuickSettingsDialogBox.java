/*
 * Copyright (c) 2026 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.core.ui.dialog.box;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.materialswitch.MaterialSwitch;

import tn.eluea.kgpt.R;
import tn.eluea.kgpt.core.data.ConfigContainer;
import tn.eluea.kgpt.core.ui.dialog.DialogBoxManager;
import tn.eluea.kgpt.core.ui.dialog.DialogType;
import tn.eluea.kgpt.features.vision.VisionConfig;
import tn.eluea.kgpt.ui.lab.vision.GboardVisionFragment;
import tn.eluea.kgpt.ui.main.FloatingBottomSheet;

/**
 * Floating Quick-Switch sheet accessible anywhere from SettingsDialogBox or VisionGalleryDialogBox.
 */
public class VisionQuickSettingsDialogBox extends DialogBox {

    public VisionQuickSettingsDialogBox(
            DialogBoxManager dialogManager,
            Activity parent,
            Bundle inputBundle,
            ConfigContainer configContainer) {
        super(dialogManager, parent, inputBundle, configContainer);
    }

    @Override
    protected Dialog build() {
        Context ctx = getContext();
        FloatingBottomSheet sheet = new FloatingBottomSheet(ctx);
        View layout = LayoutInflater.from(ctx)
                .inflate(R.layout.dialog_vision_quick_settings, null);

        MaterialButton btnAuto = layout.findViewById(R.id.btn_qs_auto);
        MaterialButton btnLow = layout.findViewById(R.id.btn_qs_low);
        MaterialButton btnMed = layout.findViewById(R.id.btn_qs_medium);
        MaterialButton btnHigh = layout.findViewById(R.id.btn_qs_high);
        TextView tvHint = layout.findViewById(R.id.tv_qs_hint);
        MaterialSwitch switchSave = layout.findViewById(R.id.switch_qs_save_locally);
        MaterialButton btnOpenGallery = layout.findViewById(R.id.btn_qs_open_gallery);
        MaterialButton btnClose = layout.findViewById(R.id.btn_qs_close);

        Context themedCtx = sheet.getContext();
        Runnable refresh = () -> {
            String cur = VisionConfig.getResolutionMode(ctx);
            GboardVisionFragment.stylePillButton(themedCtx, btnAuto, VisionConfig.RES_AUTO.equals(cur));
            GboardVisionFragment.stylePillButton(themedCtx, btnLow, VisionConfig.RES_LOW.equals(cur));
            GboardVisionFragment.stylePillButton(themedCtx, btnMed, VisionConfig.RES_MEDIUM.equals(cur));
            GboardVisionFragment.stylePillButton(themedCtx, btnHigh, VisionConfig.RES_HIGH.equals(cur));

            if (VisionConfig.RES_LOW.equals(cur)) tvHint.setText(R.string.vision_quality_hint_low);
            else if (VisionConfig.RES_MEDIUM.equals(cur)) tvHint.setText(R.string.vision_quality_hint_medium);
            else if (VisionConfig.RES_HIGH.equals(cur)) tvHint.setText(R.string.vision_quality_hint_high);
            else tvHint.setText(R.string.vision_quality_hint_auto);
        };
        refresh.run();

        btnAuto.setOnClickListener(v -> { VisionConfig.setResolutionMode(VisionConfig.RES_AUTO); refresh.run(); });
        btnLow.setOnClickListener(v -> { VisionConfig.setResolutionMode(VisionConfig.RES_LOW); refresh.run(); });
        btnMed.setOnClickListener(v -> { VisionConfig.setResolutionMode(VisionConfig.RES_MEDIUM); refresh.run(); });
        btnHigh.setOnClickListener(v -> { VisionConfig.setResolutionMode(VisionConfig.RES_HIGH); refresh.run(); });

        switchSave.setChecked(VisionConfig.isSaveGalleryLocally(ctx));
        switchSave.setOnCheckedChangeListener((b, isChecked) -> VisionConfig.setSaveGalleryLocally(isChecked));

        btnOpenGallery.setOnClickListener(v -> {
            sheet.dismiss();
            switchToDialog(DialogType.VisionGallery);
        });
        btnClose.setOnClickListener(v -> sheet.dismiss());

        sheet.setContentView(layout);
        return sheet;
    }
}

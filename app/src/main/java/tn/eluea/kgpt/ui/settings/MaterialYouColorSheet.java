/*
 * Copyright (c) 2025-2026 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.ui.settings;

import android.content.Context;

import androidx.annotation.NonNull;

import tn.eluea.kgpt.R;
import tn.eluea.kgpt.ui.main.FloatingBottomSheet;

/**
 * Floating bottom sheet for Material You color picker, inheriting the
 * 3D Perspective + GPU Gaussian Blur Motion animation from {@link FloatingBottomSheet}.
 */
public class MaterialYouColorSheet extends FloatingBottomSheet {

    public MaterialYouColorSheet(@NonNull Context context) {
        super(context, R.style.FloatingBottomSheetTheme);
    }
}

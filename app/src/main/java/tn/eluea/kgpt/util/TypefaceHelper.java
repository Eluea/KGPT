/*
 * Copyright (c) 2025-2026 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.util;

import android.content.Context;
import android.graphics.Typeface;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.core.content.res.ResourcesCompat;

import tn.eluea.kgpt.R;

/**
 * Resolves RookeryNew font weights safely across both programmatic UI builders
 * and state toggles so custom typography never falls back to system Roboto.
 */
public final class TypefaceHelper {

    private static Typeface cachedRegular;
    private static Typeface cachedMedium;
    private static Typeface cachedBold;

    private TypefaceHelper() {
    }

    public static Typeface getRegular(@Nullable Context context) {
        if (cachedRegular == null && context != null) {
            try {
                cachedRegular = ResourcesCompat.getFont(context, R.font.rookery_new_regular);
            } catch (Throwable ignored) {
            }
        }
        return cachedRegular != null ? cachedRegular : Typeface.DEFAULT;
    }

    public static Typeface getMedium(@Nullable Context context) {
        if (cachedMedium == null && context != null) {
            try {
                cachedMedium = ResourcesCompat.getFont(context, R.font.rookery_new_medium);
            } catch (Throwable ignored) {
            }
        }
        return cachedMedium != null ? cachedMedium : getRegular(context);
    }

    public static Typeface getBold(@Nullable Context context) {
        if (cachedBold == null && context != null) {
            try {
                cachedBold = ResourcesCompat.getFont(context, R.font.rookery_new_bold);
            } catch (Throwable ignored) {
            }
        }
        return cachedBold != null ? cachedBold : Typeface.DEFAULT_BOLD;
    }

    public static void setRegular(@Nullable TextView tv) {
        if (tv == null) return;
        tv.setTypeface(getRegular(tv.getContext()), Typeface.NORMAL);
    }

    public static void setMedium(@Nullable TextView tv) {
        if (tv == null) return;
        tv.setTypeface(getMedium(tv.getContext()), Typeface.NORMAL);
    }

    public static void setBold(@Nullable TextView tv) {
        if (tv == null) return;
        tv.setTypeface(getBold(tv.getContext()), Typeface.NORMAL);
    }
}

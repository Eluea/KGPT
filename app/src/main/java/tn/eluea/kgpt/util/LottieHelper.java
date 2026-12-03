package tn.eluea.kgpt.util;

import android.graphics.ColorFilter;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.drawable.Drawable;

import com.airbnb.lottie.LottieAnimationView;
import com.airbnb.lottie.LottieProperty;
import com.airbnb.lottie.model.KeyPath;
import com.airbnb.lottie.value.LottieValueCallback;

import tn.eluea.kgpt.R;

public class LottieHelper {

    private static final class TintHolder {
        int color;
        ColorFilter filter;
        final LottieValueCallback<ColorFilter> callback;
        boolean appliedToComposition;
        boolean compositionListenerAttached;

        TintHolder(int color) {
            this.color = color;
            this.filter = new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_ATOP);
            this.callback = new LottieValueCallback<>(this.filter);
        }

        boolean update(int newColor) {
            if (this.filter == null || this.color != newColor) {
                this.color = newColor;
                this.filter = new PorterDuffColorFilter(newColor, PorterDuff.Mode.SRC_ATOP);
                this.callback.setValue(this.filter);
                return true;
            }
            return false;
        }
    }

    /**
     * Applies a lock-free reusable color tint to all paths of a {@link LottieAnimationView}.
     * Uses {@link LottieValueCallback#setValue(Object)} so even paused frames (frame 0)
     * invalidate their cached composition paint layers synchronously without stalling.
     */
    public static void tint(LottieAnimationView view, int color) {
        if (view == null) return;

        Object tag = view.getTag(R.id.tag_lottie_color_holder);
        final TintHolder holder;
        boolean changed;
        if (tag instanceof TintHolder) {
            holder = (TintHolder) tag;
            changed = holder.update(color);
        } else {
            holder = new TintHolder(color);
            view.setTag(R.id.tag_lottie_color_holder, holder);
            changed = true;
        }

        if (view.getComposition() != null) {
            if (!holder.appliedToComposition) {
                holder.appliedToComposition = true;
                view.addValueCallback(
                        new KeyPath("**"),
                        LottieProperty.COLOR_FILTER,
                        holder.callback
                );
            }
            if (changed) {
                Drawable d = view.getDrawable();
                if (d != null) {
                    d.invalidateSelf();
                }
                view.invalidate();
            }
        } else if (!holder.compositionListenerAttached) {
            holder.compositionListenerAttached = true;
            view.addLottieOnCompositionLoadedListener(composition -> {
                if (!holder.appliedToComposition) {
                    holder.appliedToComposition = true;
                    view.addValueCallback(
                            new KeyPath("**"),
                            LottieProperty.COLOR_FILTER,
                            holder.callback
                    );
                }
                holder.callback.setValue(holder.filter);
                Drawable d = view.getDrawable();
                if (d != null) {
                    d.invalidateSelf();
                }
                view.invalidate();
            });
        }
    }

    public static void setStaticFrame(LottieAnimationView view, int frame, int color) {
        if (view == null) return;
        view.cancelAnimation();
        view.pauseAnimation();
        if (view.getComposition() != null) {
            view.setFrame(frame);
        } else {
            view.addLottieOnCompositionLoadedListener(c -> {
                view.pauseAnimation();
                view.setFrame(frame);
            });
        }
        tint(view, color);
    }

    public static void playOnce(LottieAnimationView view, int color) {
        if (view == null) return;
        view.cancelAnimation();
        tint(view, color);
        view.setFrame(0);
        view.playAnimation();
    }
}

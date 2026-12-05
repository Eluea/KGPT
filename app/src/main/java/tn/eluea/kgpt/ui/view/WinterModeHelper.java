/*
 * Copyright (c) 2025-2026 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.ui.view;

import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.ScrollView;

import androidx.activity.ComponentActivity;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.widget.NestedScrollView;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.card.MaterialCardView;

import java.util.ArrayList;
import java.util.List;

import tn.eluea.kgpt.KGPTApplication;
import tn.eluea.kgpt.R;
import tn.eluea.kgpt.util.MotionSystem;
import tn.eluea.kgpt.util.SafePrefs;

/**
 * Attaches edge-to-edge Winter Mode snowfall and card-ledge snow accumulation to any
 * secondary Activity without requiring duplicate overlay XML in every activity layout.
 */
public final class WinterModeHelper {

    private static final String PREF_UI = "keyboard_gpt_ui";
    private static final String PREF_WINTER_MODE = "winter_mode";
    private static final String OVERLAY_TAG = "kgpt_winter_overlay";

    private WinterModeHelper() {
    }

    public static void attach(@Nullable ComponentActivity activity) {
        if (activity == null) return;
        new Controller(activity).bind();
    }

    public static boolean isWinterModeEnabled(@NonNull android.content.Context context) {
        try {
            KGPTApplication.ensureWinterDefaultV416(context);
            if ("tn.eluea.kgpt".equals(context.getPackageName())) {
                return SafePrefs.getBoolean(context, PREF_UI, PREF_WINTER_MODE, false);
            }
            if (tn.eluea.kgpt.SPManager.isReady()) {
                return tn.eluea.kgpt.SPManager.getInstance().getConfigClient()
                        .getBoolean(PREF_WINTER_MODE, false);
            }
        } catch (Throwable ignored) {
        }
        return SafePrefs.getBoolean(context, PREF_UI, PREF_WINTER_MODE, false);
    }

    private static final class Controller implements DefaultLifecycleObserver {
        private final ComponentActivity activity;
        private SnowfallView snowfallView;
        private boolean scrollHooksAttached = false;
        private boolean attachedLayoutListener = false;

        private final Runnable refreshObstaclesTask = this::refreshObstaclesNow;

        private final ViewTreeObserver.OnGlobalLayoutListener layoutListener = () -> {
            if (snowfallView != null && snowfallView.getVisibility() == View.VISIBLE) {
                scheduleRefresh(160L);
            }
        };

        Controller(@NonNull ComponentActivity activity) {
            this.activity = activity;
        }

        void bind() {
            activity.getLifecycle().addObserver(this);
            syncOverlayState(false);
        }

        @Override
        public void onResume(@NonNull LifecycleOwner owner) {
            if (snowfallView != null) {
                snowfallView.setHostPaused(false);
            }
            syncOverlayState(false);
        }

        @Override
        public void onPause(@NonNull LifecycleOwner owner) {
            if (snowfallView != null) {
                snowfallView.removeCallbacks(refreshObstaclesTask);
                snowfallView.setHostPaused(true);
            }
        }

        @Override
        public void onDestroy(@NonNull LifecycleOwner owner) {
            View content = activity.findViewById(android.R.id.content);
            if (content != null && attachedLayoutListener) {
                ViewTreeObserver vto = content.getViewTreeObserver();
                if (vto.isAlive()) {
                    vto.removeOnGlobalLayoutListener(layoutListener);
                }
                attachedLayoutListener = false;
            }
            if (snowfallView != null) {
                snowfallView.removeCallbacks(refreshObstaclesTask);
            }
        }

        private void syncOverlayState(boolean fromToggle) {
            View content = activity.findViewById(android.R.id.content);
            if (!(content instanceof ViewGroup)) return;
            ViewGroup contentGroup = (ViewGroup) content;

            boolean enabled = isWinterModeEnabled(activity) && !MotionSystem.shouldReduceMotion(activity);
            if (snowfallView == null) {
                View existing = contentGroup.findViewWithTag(OVERLAY_TAG);
                if (existing instanceof SnowfallView) {
                    snowfallView = (SnowfallView) existing;
                }
            }

            if (enabled) {
                if (snowfallView == null) {
                    snowfallView = new SnowfallView(activity);
                    snowfallView.setTag(OVERLAY_TAG);
                    snowfallView.setClickable(false);
                    snowfallView.setFocusable(false);
                    float density = activity.getResources().getDisplayMetrics().density;
                    snowfallView.setElevation(100f * density);
                    FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT);
                    contentGroup.addView(snowfallView, lp);
                }
                if (!scrollHooksAttached) {
                    scrollHooksAttached = true;
                    attachScrollHooksRecursively(contentGroup);
                }
                if (!attachedLayoutListener && contentGroup.getViewTreeObserver().isAlive()) {
                    contentGroup.getViewTreeObserver().addOnGlobalLayoutListener(layoutListener);
                    attachedLayoutListener = true;
                }
                snowfallView.refreshThemeColors();
                snowfallView.setVisibility(View.VISIBLE);
                snowfallView.bringToFront();
                snowfallView.startGradually(fromToggle);
                scheduleRefresh(140L);
            } else if (snowfallView != null) {
                snowfallView.removeCallbacks(refreshObstaclesTask);
                snowfallView.setVisibility(View.GONE);
            }
        }

        private void scheduleRefresh(long delayMs) {
            if (snowfallView == null || snowfallView.getVisibility() != View.VISIBLE) return;
            snowfallView.removeCallbacks(refreshObstaclesTask);
            snowfallView.postDelayed(refreshObstaclesTask, delayMs);
        }

        private void refreshObstaclesNow() {
            if (snowfallView == null || snowfallView.getVisibility() != View.VISIBLE
                    || activity.isFinishing() || activity.isDestroyed()) {
                return;
            }
            View content = activity.findViewById(android.R.id.content);
            if (!(content instanceof ViewGroup)) return;

            List<Rect> cards = new ArrayList<>();
            Rect dockRect = null;
            View dock = findFloatingActionDock(content);
            if (dock != null && dock.getVisibility() == View.VISIBLE) {
                dockRect = new Rect();
                if (!dock.getGlobalVisibleRect(dockRect)) {
                    dockRect = null;
                }
            }
            collectCardObstaclesRecursively(content, cards, dock);
            snowfallView.updateObstacles(cards, dockRect);
        }

        @Nullable
        private View findFloatingActionDock(View root) {
            View dock = root.findViewById(R.id.dock_check_updates);
            if (dock != null) return dock;
            return root.findViewById(R.id.floating_dock);
        }

        private void collectCardObstaclesRecursively(View view, List<Rect> out, @Nullable View skipDock) {
            if (view == null || view == snowfallView || view == skipDock
                    || view.getVisibility() != View.VISIBLE) {
                return;
            }
            if (view instanceof MaterialCardView) {
                Rect r = new Rect();
                if (view.getGlobalVisibleRect(r) && r.width() > 60 && r.height() > 28) {
                    out.add(r);
                }
                return;
            }
            if (view instanceof ViewGroup) {
                ViewGroup vg = (ViewGroup) view;
                for (int i = 0; i < vg.getChildCount(); i++) {
                    collectCardObstaclesRecursively(vg.getChildAt(i), out, skipDock);
                }
            }
        }

        private void onScrollDelta(float deltaY) {
            if (snowfallView != null && snowfallView.getVisibility() == View.VISIBLE) {
                float impulse = Math.max(-145f, Math.min(-40f, -Math.abs(deltaY) * 1.4f - 35f));
                snowfallView.shakeOff(impulse * activity.getResources().getDisplayMetrics().density);
                scheduleRefresh(180L);
            }
        }

        private void attachScrollHooksRecursively(View view) {
            if (view == null || view == snowfallView) return;
            if ((view instanceof NestedScrollView || view instanceof ScrollView)
                    && !Boolean.TRUE.equals(view.getTag(R.id.tag_snow_scroll_hooked))) {
                view.setTag(R.id.tag_snow_scroll_hooked, Boolean.TRUE);
                view.setTag(R.id.tag_snow_prev_scroll_y, view.getScrollY());
                ViewTreeObserver vto = view.getViewTreeObserver();
                if (vto.isAlive()) {
                    vto.addOnScrollChangedListener(() -> {
                        int cur = view.getScrollY();
                        Object prevObj = view.getTag(R.id.tag_snow_prev_scroll_y);
                        int prev = (prevObj instanceof Integer) ? (Integer) prevObj : cur;
                        int dy = cur - prev;
                        if (Math.abs(dy) > 1) {
                            view.setTag(R.id.tag_snow_prev_scroll_y, cur);
                            onScrollDelta(dy);
                        }
                    });
                }
            } else if (view instanceof RecyclerView
                    && !Boolean.TRUE.equals(view.getTag(R.id.tag_snow_scroll_hooked))) {
                view.setTag(R.id.tag_snow_scroll_hooked, Boolean.TRUE);
                ((RecyclerView) view).addOnScrollListener(new RecyclerView.OnScrollListener() {
                    @Override
                    public void onScrolled(@NonNull RecyclerView rv, int dx, int dy) {
                        if (Math.abs(dy) > 2) {
                            onScrollDelta(dy);
                        }
                    }
                });
            }
            if (view instanceof ViewGroup && !(view instanceof RecyclerView)) {
                ViewGroup vg = (ViewGroup) view;
                for (int i = 0; i < vg.getChildCount(); i++) {
                    attachScrollHooksRecursively(vg.getChildAt(i));
                }
            }
        }
    }
}

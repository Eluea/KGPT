/*
 * Copyright (c) 2026 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.ui.lab.vision;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.slider.Slider;
import com.google.android.material.textfield.TextInputEditText;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

import tn.eluea.kgpt.R;
import tn.eluea.kgpt.SPManager;
import tn.eluea.kgpt.features.vision.VisionConfig;
import tn.eluea.kgpt.features.vision.VisionGalleryStore;
import tn.eluea.kgpt.features.vision.VisionScreenshotCapturer;
import tn.eluea.kgpt.text.parse.ParsePattern;
import tn.eluea.kgpt.text.parse.PatternType;
import tn.eluea.kgpt.ui.UiInteractor;
import tn.eluea.kgpt.ui.main.BottomSheetHelper;
import tn.eluea.kgpt.ui.main.FloatingBottomSheet;
import tn.eluea.kgpt.ui.main.MainActivity;
import tn.eluea.kgpt.util.LSPosedHelper;

/**
 * Dedicated Gboard Vision settings page under Lab.
 * Places Enable toggle at top, hides setup status banner once ready,
 * offers concise Model Tip, Thinking Effort selector sheet, AI Invocation style triggers + AlertDialog,
 * Storage + AI Gallery accordion card, and an independent Root Verification card with Granted/Reverify states.
 */
public class GboardVisionFragment extends Fragment {

    private View rootLayout;
    private MaterialCardView cardGboardOnly;
    private TextView tvGboardOnlyDesc;
    private MaterialButton btnSwitchKeyboard;
    private MaterialButton btnRequestGboardScope;

    private MaterialCardView cardGeminiStatus;
    private MaterialButton btnGeminiAction;

    private LinearLayout layoutVisionControls;
    private MaterialSwitch switchMaster;
    private MaterialSwitch switchSaveLocally;

    private View rowThinkingEffort;
    private TextView tvThinkingEffortValue;
    private TextView tvQualityHint;

    private View triggerFullCard;
    private View triggerCropCard;
    private View triggerGalleryCard;

    private View layoutGalleryAccordion;
    private View rowOpenGallery;
    private MaterialButton btnOpenGallery;
    private TextView tvGalleryCountSubtitle;

    private TextView tvRootStatusDesc;
    private MaterialButton btnVerifyRoot;

    private ExecutorService rootCheckExecutor;
    private boolean updatingSwitches = false;
    private boolean isAmoledMode = false;

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_gboard_vision, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        rootCheckExecutor = Executors.newSingleThreadExecutor();
        bindViews(view);
        applyAmoledIfNeeded();
        wireActions();
        refreshState();
    }

    @Override
    public void onResume() {
        super.onResume();
        refreshState();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        if (rootCheckExecutor != null) {
            rootCheckExecutor.shutdownNow();
        }
    }

    private void bindViews(View v) {
        rootLayout = v.findViewById(R.id.root_layout);

        cardGboardOnly = v.findViewById(R.id.card_gboard_only_guard);
        tvGboardOnlyDesc = v.findViewById(R.id.tv_gboard_only_desc);
        btnSwitchKeyboard = v.findViewById(R.id.btn_switch_keyboard);
        btnRequestGboardScope = v.findViewById(R.id.btn_request_gboard_scope);

        cardGeminiStatus = v.findViewById(R.id.card_gemini_status);
        btnGeminiAction = v.findViewById(R.id.btn_gemini_action);

        layoutVisionControls = v.findViewById(R.id.layout_vision_controls);
        switchMaster = v.findViewById(R.id.switch_vision_master);
        switchSaveLocally = v.findViewById(R.id.switch_save_locally);

        rowThinkingEffort = v.findViewById(R.id.row_thinking_effort);
        tvThinkingEffortValue = v.findViewById(R.id.tv_thinking_effort_value);
        tvQualityHint = v.findViewById(R.id.tv_quality_hint);

        triggerFullCard = v.findViewById(R.id.trigger_full);
        triggerCropCard = v.findViewById(R.id.trigger_crop);
        triggerGalleryCard = v.findViewById(R.id.trigger_gallery);

        layoutGalleryAccordion = v.findViewById(R.id.layout_gallery_accordion_content);
        rowOpenGallery = v.findViewById(R.id.row_open_gallery);
        btnOpenGallery = v.findViewById(R.id.btn_open_gallery);
        tvGalleryCountSubtitle = v.findViewById(R.id.tv_gallery_count_subtitle);

        tvRootStatusDesc = v.findViewById(R.id.tv_root_status_desc);
        btnVerifyRoot = v.findViewById(R.id.btn_verify_root);
    }

    private void applyAmoledIfNeeded() {
        if (getContext() == null) return;
        SharedPreferences prefs = requireContext().getSharedPreferences("keyboard_gpt_ui", Context.MODE_PRIVATE);
        boolean isDarkMode = prefs.getBoolean("theme_mode", false);
        isAmoledMode = isDarkMode && prefs.getBoolean("amoled_mode", false);
        if (isAmoledMode && rootLayout != null) {
            rootLayout.setBackgroundColor(Color.BLACK);
        }
    }

    private void wireActions() {
        btnSwitchKeyboard.setOnClickListener(v -> {
            try {
                InputMethodManager imm = (InputMethodManager) requireContext()
                        .getSystemService(Context.INPUT_METHOD_SERVICE);
                if (imm != null) {
                    imm.showInputMethodPicker();
                } else {
                    startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS));
                }
            } catch (Throwable t) {
                startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS));
            }
        });

        btnRequestGboardScope.setOnClickListener(v -> {
            try {
                LSPosedHelper.requestScope(requireContext(), VisionConfig.GBOARD_PACKAGE, approved -> {
                    if (!isAdded() || getContext() == null) return;
                    Toast.makeText(requireContext(),
                            approved ? "Gboard scope approved in LSPosed" : "Open LSPosed Manager to enable Gboard",
                            Toast.LENGTH_SHORT).show();
                    refreshState();
                });
            } catch (Throwable t) {
                Toast.makeText(requireContext(), R.string.vision_request_gboard_scope, Toast.LENGTH_SHORT).show();
            }
        });

        btnGeminiAction.setOnClickListener(v -> {
            if (getActivity() instanceof MainActivity) {
                ((MainActivity) getActivity()).navigateToApiKeys();
            }
        });

        switchMaster.setOnCheckedChangeListener((btn, isChecked) -> {
            if (updatingSwitches) return;
            VisionConfig.setVisionEnabled(isChecked);
            syncOtherSettingsBroadcast();
        });

        rowThinkingEffort.setOnClickListener(v -> showThinkingEffortSheet());

        View btnCustom = requireView().findViewById(R.id.btn_custom_auto_sheet);
        if (btnCustom != null) {
            btnCustom.setOnClickListener(v -> showCustomAutoBottomSheet());
        }

        switchSaveLocally.setOnCheckedChangeListener((btn, isChecked) -> {
            if (updatingSwitches) return;
            VisionConfig.setSaveGalleryLocally(isChecked);
            syncOtherSettingsBroadcast();
            syncGalleryAccordionState(isChecked);
        });

        View.OnClickListener openGalleryListener = v -> {
            if (getActivity() instanceof MainActivity) {
                ((MainActivity) getActivity()).navigateToVisionGallery();
            }
        };
        rowOpenGallery.setOnClickListener(openGalleryListener);
        if (btnOpenGallery != null) {
            btnOpenGallery.setOnClickListener(openGalleryListener);
        }

        btnVerifyRoot.setOnClickListener(v -> runRootCaptureVerify());
    }

    private void refreshState() {
        if (!isAdded() || getContext() == null) return;
        Context ctx = requireContext();

        VisionConfig.GboardEligibility eligibility = VisionConfig.checkGboardEligibility(ctx);
        boolean geminiReady = VisionConfig.isGeminiKeyConfigured();

        // Hide guard & Gemini status cards completely when ready to save screen space
        if (!eligibility.eligible) {
            cardGboardOnly.setVisibility(View.VISIBLE);
            if (eligibility.reason == VisionConfig.EligibilityReason.GBOARD_NOT_INSTALLED) {
                tvGboardOnlyDesc.setText(R.string.vision_gboard_not_installed_desc);
                btnRequestGboardScope.setVisibility(View.GONE);
            } else {
                String detected = !eligibility.hookedPackage.isEmpty()
                        && !VisionConfig.GBOARD_PACKAGE.equals(eligibility.hookedPackage)
                        ? eligibility.hookedPackage
                        : (!eligibility.defaultImePackage.isEmpty() ? eligibility.defaultImePackage : "Unknown");
                tvGboardOnlyDesc.setText(getString(R.string.vision_gboard_only_desc_other_fmt, detected));
                btnRequestGboardScope.setVisibility(View.VISIBLE);
            }
        } else {
            cardGboardOnly.setVisibility(View.GONE);
        }

        cardGeminiStatus.setVisibility(geminiReady ? View.GONE : View.VISIBLE);

        boolean featureUsable = eligibility.eligible && geminiReady;
        updatingSwitches = true;
        switchMaster.setChecked(VisionConfig.isVisionEnabled(ctx));
        switchMaster.setEnabled(featureUsable);
        boolean saveLocal = VisionConfig.isSaveGalleryLocally(ctx);
        switchSaveLocally.setChecked(saveLocal);
        updatingSwitches = false;

        setEnabledRecursively(layoutVisionControls, featureUsable);
        layoutVisionControls.setAlpha(featureUsable ? 1.0f : 0.45f);

        updateThinkingEffortUI(VisionConfig.getResolutionMode(ctx));
        refreshTriggerCards();
        syncGalleryAccordionState(saveLocal);
        refreshRootStateAsync();
    }

    private void syncGalleryAccordionState(boolean isLocalSaveEnabled) {
        if (!isAdded() || getContext() == null) return;
        // Accordion remains open as long as local storage switch is active
        layoutGalleryAccordion.setVisibility(isLocalSaveEnabled ? View.VISIBLE : View.GONE);
        if (isLocalSaveEnabled) {
            int count = VisionGalleryStore.getItemCount(requireContext());
            if (count > 0) {
                tvGalleryCountSubtitle.setText(getString(R.string.vision_open_gallery_subtitle_fmt, count));
            } else {
                tvGalleryCountSubtitle.setText(R.string.vision_open_gallery_empty_sub);
            }
        }
    }

    private void updateThinkingEffortUI(String activeMode) {
        if (getContext() == null) return;
        if (VisionConfig.RES_LOW.equals(activeMode)) {
            tvThinkingEffortValue.setText(R.string.vision_mode_low);
            tvQualityHint.setText(R.string.vision_quality_hint_low);
        } else if (VisionConfig.RES_MEDIUM.equals(activeMode)) {
            tvThinkingEffortValue.setText(R.string.vision_mode_medium);
            tvQualityHint.setText(R.string.vision_quality_hint_medium);
        } else if (VisionConfig.RES_HIGH.equals(activeMode)) {
            tvThinkingEffortValue.setText(R.string.vision_mode_high);
            tvQualityHint.setText(R.string.vision_quality_hint_high);
        } else {
            tvThinkingEffortValue.setText(R.string.vision_mode_auto);
            tvQualityHint.setText(R.string.vision_quality_hint_auto);
        }
    }

    private void showThinkingEffortSheet() {
        if (!isAdded() || getContext() == null) return;
        Context ctx = requireContext();
        String current = VisionConfig.getResolutionMode(ctx);
        String[] keys = {
                VisionConfig.RES_AUTO,
                VisionConfig.RES_LOW,
                VisionConfig.RES_MEDIUM,
                VisionConfig.RES_HIGH
        };
        String[] titles = {
                getString(R.string.vision_mode_auto),
                getString(R.string.vision_mode_low),
                getString(R.string.vision_mode_medium),
                getString(R.string.vision_mode_high)
        };
        String[] subtitles = {
                getString(R.string.vision_quality_hint_auto),
                getString(R.string.vision_quality_hint_low),
                getString(R.string.vision_quality_hint_medium),
                getString(R.string.vision_quality_hint_high)
        };

        showChoiceBottomSheet(
                getString(R.string.vision_quality_title),
                getString(R.string.vision_quality_desc),
                keys,
                titles,
                subtitles,
                current,
                selectedKey -> {
                    VisionConfig.setResolutionMode(selectedKey);
                    updateThinkingEffortUI(selectedKey);
                    syncOtherSettingsBroadcast();
                }
        );
    }

    private void showCustomAutoBottomSheet() {
        if (!isAdded() || getContext() == null) return;
        Context ctx = requireContext();
        FloatingBottomSheet sheet = new FloatingBottomSheet(ctx);
        View sheetView = LayoutInflater.from(ctx)
                .inflate(R.layout.bottom_sheet_vision_custom, null);
        sheet.setContentView(sheetView);

        View rowMaxEdge = sheetView.findViewById(R.id.row_custom_max_edge);
        TextView tvValMaxEdge = sheetView.findViewById(R.id.tv_val_max_edge);

        View rowThinkingBudget = sheetView.findViewById(R.id.row_custom_thinking_budget);
        TextView tvValThinkingBudget = sheetView.findViewById(R.id.tv_val_thinking_budget);

        View rowTextModel = sheetView.findViewById(R.id.row_custom_text_model);
        TextView tvValTextModel = sheetView.findViewById(R.id.tv_val_text_model);

        View rowImageModel = sheetView.findViewById(R.id.row_custom_image_model);
        TextView tvValImageModel = sheetView.findViewById(R.id.tv_val_image_model);

        TextView tvQualityLabel = sheetView.findViewById(R.id.tv_webp_quality_label);
        Slider sliderQuality = sheetView.findViewById(R.id.slider_webp_quality);
        MaterialSwitch switchFallback = sheetView.findViewById(R.id.switch_router_fallback);
        MaterialButton btnDone = sheetView.findViewById(R.id.btn_custom_done);

        final int[] maxEdge = {VisionConfig.getMaxEdgePx(ctx)};
        final String[] thinking = {VisionConfig.getThinkingLevel(ctx)};
        final String[] textModel = {VisionConfig.getTextModelOverride(ctx)};
        final String[] imageModel = {VisionConfig.getImageModelOverride(ctx)};

        Runnable refreshLabels = () -> {
            tvValMaxEdge.setText(maxEdge[0] + " px");
            tvValThinkingBudget.setText(formatThinkingLabel(thinking[0]));
            tvValTextModel.setText(formatTextModelLabel(textModel[0]));
            tvValImageModel.setText(formatImageModelLabel(imageModel[0]));
        };
        refreshLabels.run();

        rowMaxEdge.setOnClickListener(v -> showChoiceBottomSheet(
                getString(R.string.vision_max_edge_label),
                null,
                new String[]{"1024", "1280", "1536"},
                new String[]{"1024 px", "1280 px", "1536 px"},
                null,
                String.valueOf(maxEdge[0]),
                val -> {
                    try {
                        maxEdge[0] = Integer.parseInt(val);
                    } catch (NumberFormatException ignored) {
                    }
                    refreshLabels.run();
                }
        ));

        rowThinkingBudget.setOnClickListener(v -> showChoiceBottomSheet(
                getString(R.string.vision_thinking_label),
                null,
                new String[]{
                        VisionConfig.THINK_AUTO,
                        VisionConfig.THINK_MINIMAL,
                        VisionConfig.THINK_LOW,
                        VisionConfig.THINK_MEDIUM
                },
                new String[]{
                        getString(R.string.vision_think_auto),
                        getString(R.string.vision_think_minimal),
                        getString(R.string.vision_think_low),
                        getString(R.string.vision_think_medium)
                },
                null,
                thinking[0],
                val -> {
                    thinking[0] = val;
                    refreshLabels.run();
                }
        ));

        rowTextModel.setOnClickListener(v -> showChoiceBottomSheet(
                getString(R.string.vision_text_model_label),
                null,
                new String[]{
                        "",
                        VisionConfig.DEFAULT_TEXT_FAST_MODEL,
                        VisionConfig.DEFAULT_TEXT_BALANCED_MODEL,
                        VisionConfig.DEFAULT_TEXT_FRONTIER_MODEL
                },
                new String[]{
                        getString(R.string.vision_model_auto_choice),
                        "Flash-Lite",
                        "Flash",
                        "Frontier"
                },
                null,
                textModel[0],
                val -> {
                    textModel[0] = val;
                    refreshLabels.run();
                }
        ));

        rowImageModel.setOnClickListener(v -> showChoiceBottomSheet(
                getString(R.string.vision_image_model_label),
                null,
                new String[]{
                        "",
                        VisionConfig.FALLBACK_IMAGE_MODEL
                },
                new String[]{
                        "Nano Banana (Auto)",
                        "Flash Lite Image"
                },
                null,
                VisionConfig.DEFAULT_IMAGE_MODEL.equals(imageModel[0]) ? "" : imageModel[0],
                val -> {
                    imageModel[0] = val;
                    refreshLabels.run();
                }
        ));

        int qInit = VisionConfig.getWebpQuality(ctx);
        sliderQuality.setValue(qInit);
        tvQualityLabel.setText(getString(R.string.vision_webp_quality_fmt, qInit));
        sliderQuality.addOnChangeListener((s, value, fromUser) ->
                tvQualityLabel.setText(getString(R.string.vision_webp_quality_fmt, Math.round(value))));

        switchFallback.setChecked(VisionConfig.isSmartRouterLlmFallback(ctx));

        btnDone.setOnClickListener(v -> {
            VisionConfig.setMaxEdgePx(maxEdge[0]);
            VisionConfig.setWebpQuality(Math.round(sliderQuality.getValue()));
            VisionConfig.setThinkingLevel(thinking[0]);
            VisionConfig.setTextModelOverride(textModel[0]);
            VisionConfig.setImageModelOverride(imageModel[0]);
            VisionConfig.setSmartRouterLlmFallback(switchFallback.isChecked());
            syncOtherSettingsBroadcast();
            sheet.dismiss();
        });

        sheet.show();
    }

    private interface OnChoiceSelected {
        void onSelected(String value);
    }

    private void showChoiceBottomSheet(
            String title,
            @Nullable String subtitle,
            String[] values,
            String[] labels,
            @Nullable String[] itemSubtitles,
            String selectedValue,
            OnChoiceSelected callback) {
        if (!isAdded() || getContext() == null) return;
        Context ctx = requireContext();
        FloatingBottomSheet pickerSheet = new FloatingBottomSheet(ctx);
        View view = LayoutInflater.from(ctx).inflate(R.layout.bottom_sheet_vision_choice, null);
        pickerSheet.setContentView(view);

        TextView tvTitle = view.findViewById(R.id.tv_choice_title);
        TextView tvSubtitle = view.findViewById(R.id.tv_choice_subtitle);
        LinearLayout container = view.findViewById(R.id.container_choices);

        tvTitle.setText(title);
        if (subtitle != null && !subtitle.isEmpty()) {
            tvSubtitle.setText(subtitle);
            tvSubtitle.setVisibility(View.VISIBLE);
        } else {
            tvSubtitle.setVisibility(View.GONE);
        }

        Context themed = pickerSheet.getContext();
        int primary = MaterialColors.getColor(themed, androidx.appcompat.R.attr.colorPrimary, Color.BLUE);
        int onSurface = MaterialColors.getColor(themed, com.google.android.material.R.attr.colorOnSurface, Color.BLACK);
        int onSurfaceVar = MaterialColors.getColor(themed, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.GRAY);
        int secondaryContainer = MaterialColors.getColor(themed, com.google.android.material.R.attr.colorSecondaryContainer, Color.LTGRAY);
        int surfaceContainer = MaterialColors.getColor(themed, com.google.android.material.R.attr.colorSurfaceContainer, Color.WHITE);
        float density = ctx.getResources().getDisplayMetrics().density;

        for (int i = 0; i < values.length; i++) {
            final String val = values[i];
            boolean isSelected = val != null && val.equals(selectedValue);

            MaterialCardView optionCard = new MaterialCardView(themed);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i < values.length - 1) {
                lp.bottomMargin = Math.round(8 * density);
            }
            optionCard.setLayoutParams(lp);
            optionCard.setRadius(14 * density);
            optionCard.setCardElevation(0f);
            optionCard.setStrokeWidth(0);
            optionCard.setCardBackgroundColor(isSelected ? secondaryContainer : surfaceContainer);
            optionCard.setClickable(true);
            optionCard.setFocusable(true);

            LinearLayout row = new LinearLayout(themed);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            int padH = Math.round(14 * density);
            int padV = Math.round(12 * density);
            row.setPadding(padH, padV, padH, padV);

            LinearLayout textCol = new LinearLayout(themed);
            textCol.setOrientation(LinearLayout.VERTICAL);
            textCol.setLayoutParams(new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView tvLabel = new TextView(themed);
            tvLabel.setText(labels[i]);
            tvLabel.setTextSize(14f);
            tvLabel.setTypeface(null, isSelected ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
            tvLabel.setTextColor(isSelected ? primary : onSurface);
            textCol.addView(tvLabel);

            if (itemSubtitles != null && i < itemSubtitles.length && itemSubtitles[i] != null && !itemSubtitles[i].isEmpty()) {
                TextView tvSub = new TextView(themed);
                tvSub.setText(itemSubtitles[i]);
                tvSub.setTextSize(11.5f);
                tvSub.setTextColor(onSurfaceVar);
                LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                subLp.topMargin = Math.round(2 * density);
                tvSub.setLayoutParams(subLp);
                textCol.addView(tvSub);
            }

            row.addView(textCol);

            if (isSelected) {
                ImageView ivCheck = new ImageView(themed);
                int iconSize = Math.round(20 * density);
                LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(iconSize, iconSize);
                iconLp.setMarginStart(Math.round(8 * density));
                ivCheck.setLayoutParams(iconLp);
                ivCheck.setImageResource(R.drawable.ic_check_circle_filled);
                ivCheck.setImageTintList(ColorStateList.valueOf(primary));
                row.addView(ivCheck);
            }

            optionCard.addView(row);
            optionCard.setOnClickListener(v -> {
                if (callback != null) {
                    callback.onSelected(val);
                }
                pickerSheet.dismiss();
            });
            container.addView(optionCard);
        }

        pickerSheet.show();
    }

    private String formatThinkingLabel(String level) {
        if (VisionConfig.THINK_MINIMAL.equals(level)) return getString(R.string.vision_think_minimal);
        if (VisionConfig.THINK_LOW.equals(level)) return getString(R.string.vision_think_low);
        if (VisionConfig.THINK_MEDIUM.equals(level)) return getString(R.string.vision_think_medium);
        return getString(R.string.vision_think_auto);
    }

    private String formatTextModelLabel(String override) {
        if (VisionConfig.DEFAULT_TEXT_FAST_MODEL.equals(override)) return "Flash-Lite";
        if (VisionConfig.DEFAULT_TEXT_BALANCED_MODEL.equals(override)) return "Flash";
        if (VisionConfig.DEFAULT_TEXT_FRONTIER_MODEL.equals(override)) return "Frontier";
        return getString(R.string.vision_model_auto_choice);
    }

    private String formatImageModelLabel(String override) {
        if (VisionConfig.FALLBACK_IMAGE_MODEL.equals(override)) return "Flash Lite Image";
        return "Nano Banana (Auto)";
    }

    private void refreshTriggerCards() {
        if (!SPManager.isReady() || getContext() == null) return;
        List<ParsePattern> patterns = SPManager.getInstance().getParsePatterns();
        bindTriggerItem(triggerFullCard, patterns, PatternType.VisionFull);
        bindTriggerItem(triggerCropCard, patterns, PatternType.VisionCrop);
        bindTriggerItem(triggerGalleryCard, patterns, PatternType.VisionGallery);
    }

    private void bindTriggerItem(View itemView, List<ParsePattern> patterns, PatternType type) {
        if (itemView == null || getContext() == null) return;
        Context ctx = requireContext();
        ParsePattern found = findOrCreatePattern(patterns, type);

        TextView tvName = itemView.findViewById(R.id.tv_pattern_name);
        TextView tvRegex = itemView.findViewById(R.id.tv_pattern_regex);
        TextView tvDesc = itemView.findViewById(R.id.tv_pattern_description);
        TextView tvExample = itemView.findViewById(R.id.tv_pattern_example);
        ImageView ivArrow = itemView.findViewById(R.id.iv_arrow);

        String title = getString(type.titleResId);
        if (!found.isEnabled()) {
            title += " (" + getString(R.string.status_disabled) + ")";
        }
        tvName.setText(title);

        String symbol = PatternType.regexToSymbol(found.getPattern().pattern());
        if (symbol == null || symbol.isEmpty()) {
            symbol = type.defaultSymbol;
        }
        tvRegex.setText(symbol);

        if (tvDesc != null) {
            if (type == PatternType.VisionFull) {
                tvDesc.setText(getString(R.string.pattern_desc_vision_full, symbol));
            } else if (type == PatternType.VisionCrop) {
                tvDesc.setText(getString(R.string.pattern_desc_vision_crop, symbol));
            } else {
                tvDesc.setText(getString(R.string.pattern_desc_vision_gallery, symbol));
            }
            tvDesc.setVisibility(View.VISIBLE);
        }

        if (tvExample != null) {
            String ex = getString(type.exampleResId, symbol);
            tvExample.setText("e.g. " + ex);
            tvExample.setVisibility(View.VISIBLE);
            if (isAmoledMode) {
                tvExample.setBackgroundResource(R.drawable.bg_example_chip_amoled);
            }
        }

        if (ivArrow != null) {
            ivArrow.setVisibility(View.VISIBLE);
        }

        itemView.setAlpha(found.isEnabled() ? 1.0f : 0.5f);
        itemView.setOnClickListener(v -> showEditTriggerDialog(type));
    }

    /**
     * Centered popup AlertDialog matching InvocationPatternsFragment's pattern editor dialog.
     */
    private void showEditTriggerDialog(PatternType type) {
        if (!SPManager.isReady() || !isAdded() || getContext() == null) return;
        Context ctx = requireContext();
        List<ParsePattern> patterns = SPManager.getInstance().getParsePatterns();
        ParsePattern current = findOrCreatePattern(patterns, type);
        int position = indexOfPattern(patterns, type);

        AlertDialog.Builder builder = new AlertDialog.Builder(ctx, R.style.AlertDialogTheme);
        View dialogView = LayoutInflater.from(ctx).inflate(R.layout.dialog_edit_pattern_symbol, null);
        builder.setView(dialogView);

        AlertDialog dialog = builder.create();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }

        TextView tvPatternType = dialogView.findViewById(R.id.tv_pattern_type);
        TextView tvDescription = dialogView.findViewById(R.id.tv_description);
        MaterialSwitch switchEnabled = dialogView.findViewById(R.id.switch_enabled);
        TextInputEditText etSymbol = dialogView.findViewById(R.id.et_symbol);
        TextView tvExample = dialogView.findViewById(R.id.tv_example);
        MaterialButton btnReset = dialogView.findViewById(R.id.btn_reset);
        MaterialButton btnCancel = dialogView.findViewById(R.id.btn_cancel);
        MaterialButton btnSave = dialogView.findViewById(R.id.btn_save);

        String currentSymbol = PatternType.regexToSymbol(current.getPattern().pattern());
        if (currentSymbol == null || currentSymbol.isEmpty()) {
            currentSymbol = type.defaultSymbol;
        }

        tvPatternType.setText(getString(type.titleResId));
        if (type == PatternType.VisionFull) {
            tvDescription.setText(R.string.desc_vision_full_trigger);
        } else if (type == PatternType.VisionCrop) {
            tvDescription.setText(R.string.desc_vision_crop_trigger);
        } else {
            tvDescription.setText(R.string.desc_vision_gallery_trigger);
        }

        switchEnabled.setChecked(current.isEnabled());
        etSymbol.setText(currentSymbol);
        etSymbol.setSelection(currentSymbol.length());
        tvExample.setText(getString(type.exampleResId, currentSymbol));

        etSymbol.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                String sym = s != null ? s.toString() : "";
                if (sym.isEmpty()) sym = type.defaultSymbol;
                tvExample.setText(getString(type.exampleResId, sym));
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        btnReset.setOnClickListener(v -> {
            etSymbol.setText(type.defaultSymbol);
            etSymbol.setSelection(type.defaultSymbol.length());
            switchEnabled.setChecked(true);
        });

        btnCancel.setOnClickListener(v -> BottomSheetHelper.dismissDialog(dialog));

        btnSave.setOnClickListener(v -> {
            String newSym = etSymbol.getText() != null ? etSymbol.getText().toString().trim() : "";
            if (newSym.isEmpty()) {
                Toast.makeText(ctx, R.string.msg_symbol_empty, Toast.LENGTH_SHORT).show();
                return;
            }
            for (ParsePattern existing : patterns) {
                if (existing.getType() == type) continue;
                String otherSym = PatternType.regexToSymbol(existing.getPattern().pattern());
                if (newSym.equals(otherSym)) {
                    Toast.makeText(ctx, R.string.msg_symbol_already_used, Toast.LENGTH_SHORT).show();
                    return;
                }
            }
            String newRegex = PatternType.symbolToRegex(newSym, type.groupCount);
            if (newRegex == null) {
                newRegex = Pattern.quote(newSym) + "$";
            }
            ParsePattern updated = new ParsePattern(type, newRegex, current.getExtras());
            updated.setEnabled(switchEnabled.isChecked());

            if (position >= 0 && position < patterns.size()) {
                patterns.set(position, updated);
            } else {
                patterns.add(updated);
            }
            SPManager.getInstance().setParsePatterns(patterns);
            syncPatternsBroadcast(patterns);
            refreshTriggerCards();
            BottomSheetHelper.dismissDialog(dialog);
            Toast.makeText(ctx, R.string.msg_config_saved, Toast.LENGTH_SHORT).show();
        });

        dialog.show();
        BottomSheetHelper.applyBlur(dialog);
    }

    private ParsePattern findOrCreatePattern(List<ParsePattern> patterns, PatternType type) {
        for (ParsePattern p : patterns) {
            if (p.getType() == type) {
                return p;
            }
        }
        return ParsePattern.createDefault(type);
    }

    private int indexOfPattern(List<ParsePattern> patterns, PatternType type) {
        for (int i = 0; i < patterns.size(); i++) {
            if (patterns.get(i).getType() == type) {
                return i;
            }
        }
        return -1;
    }

    private void refreshRootStateAsync() {
        if (rootCheckExecutor == null || !isAdded()) return;
        rootCheckExecutor.execute(() -> {
            boolean granted = VisionScreenshotCapturer.isRootCaptureAvailable();
            new Handler(Looper.getMainLooper()).post(() -> applyRootUiState(granted));
        });
    }

    private void runRootCaptureVerify() {
        if (!isAdded() || rootCheckExecutor == null) return;
        btnVerifyRoot.setEnabled(false);
        btnVerifyRoot.setAlpha(0.7f);
        rootCheckExecutor.execute(() -> {
            boolean ok = VisionScreenshotCapturer.isRootCaptureAvailable();
            new Handler(Looper.getMainLooper()).post(() -> {
                if (!isAdded() || getContext() == null) return;
                applyRootUiState(ok);
                Toast.makeText(requireContext(),
                        ok ? R.string.vision_root_test_desc_ready : R.string.vision_err_root_denied,
                        Toast.LENGTH_SHORT).show();
            });
        });
    }

    private void applyRootUiState(boolean granted) {
        if (!isAdded() || getContext() == null) return;
        Context ctx = requireContext();
        if (granted) {
            VisionConfig.setRootEverGranted(true);
            btnVerifyRoot.setText(R.string.vision_btn_granted);
            btnVerifyRoot.setEnabled(false);
            btnVerifyRoot.setAlpha(0.65f);
            tvRootStatusDesc.setText(R.string.vision_root_test_desc_ready);
        } else {
            boolean wasGranted = VisionConfig.wasRootEverGranted(ctx);
            btnVerifyRoot.setText(wasGranted ? R.string.vision_btn_reverify : R.string.vision_btn_test);
            btnVerifyRoot.setEnabled(true);
            btnVerifyRoot.setAlpha(1.0f);
            tvRootStatusDesc.setText(wasGranted
                    ? R.string.vision_root_test_desc_revoked
                    : R.string.vision_root_test_desc_pending);
        }
    }

    private void syncOtherSettingsBroadcast() {
        if (getContext() == null) return;
        try {
            Bundle otherSettings = new Bundle();
            otherSettings.putBoolean(VisionConfig.KEY_VISION_ENABLED, VisionConfig.isVisionEnabled(requireContext()));
            otherSettings.putString(VisionConfig.KEY_RESOLUTION_MODE, VisionConfig.getResolutionMode(requireContext()));
            otherSettings.putInt(VisionConfig.KEY_MAX_EDGE_PX, VisionConfig.getMaxEdgePx(requireContext()));
            otherSettings.putInt(VisionConfig.KEY_WEBP_QUALITY, VisionConfig.getWebpQuality(requireContext()));
            otherSettings.putString(VisionConfig.KEY_THINKING_LEVEL, VisionConfig.getThinkingLevel(requireContext()));
            otherSettings.putString(VisionConfig.KEY_TEXT_MODEL_OVERRIDE, VisionConfig.getTextModelOverride(requireContext()));
            otherSettings.putString(VisionConfig.KEY_IMAGE_MODEL_OVERRIDE, VisionConfig.getImageModelOverride(requireContext()));
            otherSettings.putBoolean(VisionConfig.KEY_SAVE_GALLERY_LOCALLY, VisionConfig.isSaveGalleryLocally(requireContext()));
            otherSettings.putBoolean(VisionConfig.KEY_SMART_ROUTER_LLM_FALLBACK, VisionConfig.isSmartRouterLlmFallback(requireContext()));

            Intent intent = new Intent(UiInteractor.ACTION_DIALOG_RESULT);
            intent.putExtra(UiInteractor.EXTRA_OTHER_SETTINGS, otherSettings);
            UiInteractor.sendDialogResultBroadcast(requireContext(), intent);
        } catch (Throwable ignored) {
        }
    }

    private void syncPatternsBroadcast(List<ParsePattern> patterns) {
        if (getContext() == null) return;
        try {
            Intent intent = new Intent(UiInteractor.ACTION_DIALOG_RESULT);
            intent.putExtra(UiInteractor.EXTRA_PATTERN_LIST, ParsePattern.encode(patterns));
            UiInteractor.sendDialogResultBroadcast(requireContext(), intent);
        } catch (Throwable ignored) {
        }
    }

    private static void setEnabledRecursively(View view, boolean enabled) {
        if (view == null) return;
        view.setEnabled(enabled);
        if (view instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) view;
            for (int i = 0; i < vg.getChildCount(); i++) {
                setEnabledRecursively(vg.getChildAt(i), enabled);
            }
        }
    }

    public static void stylePillButton(Context ctx, MaterialButton btn, boolean selected) {
        if (ctx == null || btn == null) return;
        if (selected) {
            int bg = MaterialColors.getColor(ctx, androidx.appcompat.R.attr.colorPrimary,
                    ContextCompat.getColor(ctx, R.color.primary));
            int fg = MaterialColors.getColor(ctx, com.google.android.material.R.attr.colorOnPrimary,
                    Color.WHITE);
            btn.setBackgroundTintList(ColorStateList.valueOf(bg));
            btn.setTextColor(fg);
        } else {
            int bg = MaterialColors.getColor(ctx, com.google.android.material.R.attr.colorSurfaceContainerHigh,
                    0xFFE6E8EC);
            int fg = MaterialColors.getColor(ctx, com.google.android.material.R.attr.colorOnSurfaceVariant,
                    Color.GRAY);
            btn.setBackgroundTintList(ColorStateList.valueOf(bg));
            btn.setTextColor(fg);
        }
    }
}

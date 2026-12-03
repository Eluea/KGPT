/*
 * Copyright (c) 2025 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
/*
 * Copyright (C) 2024-2025 Amr Aldeeb @Eluea
 * 
 * This file is part of KGPT - a fork of KeyboardGPT.
 * 
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 * 
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 */
package tn.eluea.kgpt.ui.main.fragments;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.widget.NestedScrollView;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.textfield.TextInputEditText;

import java.util.ArrayList;
import java.util.List;

import tn.eluea.kgpt.R;
import tn.eluea.kgpt.SPManager;
import tn.eluea.kgpt.llm.LanguageModel;
import tn.eluea.kgpt.ui.main.BottomSheetHelper;
import tn.eluea.kgpt.ui.main.FloatingBottomSheet;
import tn.eluea.kgpt.ui.main.adapters.AdditionalApiKeysAdapter;

public class ApiKeysFragment extends Fragment implements AdditionalApiKeysAdapter.OnKeyActionListener {

    private static final String PREF_AMOLED = "amoled_mode";
    private static final String PREF_THEME = "theme_mode";

    private TextInputEditText etGeminiKey;
    private ImageView ivGeminiStatus, btnDeleteGemini;
    private MaterialButton btnSaveGemini, btnTestGemini, btnGetGeminiKey, btnAddKey;
    private RecyclerView rvAdditionalKeys;
    private View rootView;

    private AdditionalApiKeysAdapter adapter;
    private List<LanguageModel> additionalModels = new ArrayList<>();

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_api_keys, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        rootView = view;
        initViews(view);
        setupKeyboardHandling(view);
        applyAmoledIfNeeded();
        loadGeminiKey();
        setupListeners();
        setupAdditionalKeys();

        // Apply candy colors when Material You is disabled
        // Candy colors removed
        // tn.eluea.kgpt.util.CandyColorHelper.applyToViewHierarchy(requireContext(),
        // rootView);
    }

    private void setupKeyboardHandling(View view) {
        // Handle keyboard insets to scroll content when keyboard appears
        ViewCompat.setOnApplyWindowInsetsListener(view, (v, windowInsets) -> {
            Insets imeInsets = windowInsets.getInsets(WindowInsetsCompat.Type.ime());
            Insets systemBars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());

            float density = v.getResources().getDisplayMetrics().density;
            boolean imeOpen = imeInsets.bottom > systemBars.bottom + Math.round(48 * density);
            int basePaddingPx = Math.round((imeOpen ? 32 : 110) * density);
            int bottomInset = Math.max(imeInsets.bottom, systemBars.bottom);

            // Find the scroll view content and update its padding
            if (v instanceof NestedScrollView && ((NestedScrollView) v).getChildCount() > 0) {
                View content = ((NestedScrollView) v).getChildAt(0);
                if (content != null) {
                    content.setPadding(
                            content.getPaddingLeft(),
                            content.getPaddingTop(),
                            content.getPaddingRight(),
                            basePaddingPx + bottomInset);
                }
            }

            return windowInsets;
        });
        ViewCompat.requestApplyInsets(view);
    }

    private void initViews(View view) {
        etGeminiKey = view.findViewById(R.id.et_gemini_key);
        ivGeminiStatus = view.findViewById(R.id.iv_gemini_status);
        btnDeleteGemini = view.findViewById(R.id.btn_delete_gemini);
        btnSaveGemini = view.findViewById(R.id.btn_save_gemini);
        btnTestGemini = view.findViewById(R.id.btn_test_gemini);
        btnGetGeminiKey = view.findViewById(R.id.btn_get_gemini_key);
        btnAddKey = view.findViewById(R.id.btn_add_key);
        rvAdditionalKeys = view.findViewById(R.id.rv_additional_keys);

        View standaloneHeader = view.findViewById(R.id.standalone_header);
        if (getParentFragment() == null) {
            if (standaloneHeader != null) standaloneHeader.setVisibility(View.VISIBLE);
        } else {
            if (standaloneHeader != null) standaloneHeader.setVisibility(View.GONE);
        }
    }

    private void applyAmoledIfNeeded() {
        SharedPreferences prefs = requireContext().getSharedPreferences("keyboard_gpt_ui", Context.MODE_PRIVATE);
        boolean isAmoled = prefs.getBoolean(PREF_AMOLED, false);
        boolean isDarkMode = prefs.getBoolean(PREF_THEME, false);

        if (isDarkMode && isAmoled) {
            if (rootView instanceof ViewGroup) {
                View scrollContent = ((ViewGroup) rootView).getChildAt(0);
                if (scrollContent != null) {
                    scrollContent
                            .setBackgroundColor(ContextCompat.getColor(requireContext(), R.color.background_amoled));
                }
            }
            rootView.setBackgroundColor(ContextCompat.getColor(requireContext(), R.color.background_amoled));
            applyAmoledToCards(rootView);
        }
    }

    private void applyAmoledToCards(View view) {
        if (view instanceof MaterialCardView) {
            ((MaterialCardView) view).setCardBackgroundColor(
                    ContextCompat.getColor(requireContext(), R.color.surface_amoled));
            ((MaterialCardView) view).setStrokeColor(
                    ContextCompat.getColor(requireContext(), R.color.divider_dark));
        } else if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                applyAmoledToCards(group.getChildAt(i));
            }
        }
    }

    private void loadGeminiKey() {
        if (SPManager.isReady()) {
            String key = SPManager.getInstance().getApiKey(LanguageModel.Gemini);
            if (key != null && !key.isEmpty()) {
                etGeminiKey.setText(key);
                ivGeminiStatus.setVisibility(View.VISIBLE);
                if (btnDeleteGemini != null) btnDeleteGemini.setVisibility(View.VISIBLE);
            } else {
                etGeminiKey.setText("");
                ivGeminiStatus.setVisibility(View.GONE);
                if (btnDeleteGemini != null) btnDeleteGemini.setVisibility(View.GONE);
            }
        }
    }

    private void setupListeners() {
        btnSaveGemini.setOnClickListener(v -> saveGeminiKey());
        if (btnTestGemini != null) {
            btnTestGemini.setOnClickListener(v -> testGeminiKey());
        }
        if (btnDeleteGemini != null) {
            btnDeleteGemini.setOnClickListener(v -> confirmRemoveGeminiKey());
        }
        btnGetGeminiKey.setOnClickListener(v -> openGetKeyUrl(LanguageModel.Gemini));
        btnAddKey.setOnClickListener(v -> showAddKeyBottomSheet());
    }

    private void confirmRemoveGeminiKey() {
        if (!SPManager.isReady()) return;
        Context ctx = requireContext();
        androidx.appcompat.app.AlertDialog dialog = new com.google.android.material.dialog.MaterialAlertDialogBuilder(ctx)
                .setTitle(R.string.confirm_delete_key_title)
                .setMessage(ctx.getString(R.string.confirm_delete_key_msg, LanguageModel.Gemini.label))
                .setPositiveButton(R.string.delete, null)
                .setNegativeButton(R.string.cancel, null)
                .create();
        BottomSheetHelper.applyBlur(dialog);
        tn.eluea.kgpt.util.DialogMotionHelper.attach(dialog);
        dialog.show();
        tn.eluea.kgpt.util.DialogMotionHelper.bindAlertButton(
                dialog, android.content.DialogInterface.BUTTON_POSITIVE, () -> {
                    if (!isAdded() || !SPManager.isReady()) return;
                    SPManager.getInstance().setApiKey(LanguageModel.Gemini, "");
                    if (etGeminiKey != null) etGeminiKey.setText("");
                    if (ivGeminiStatus != null) ivGeminiStatus.setVisibility(View.GONE);
                    if (btnDeleteGemini != null) btnDeleteGemini.setVisibility(View.GONE);
                    sendConfigBroadcast();
                    Toast.makeText(requireContext(),
                            getString(R.string.msg_api_key_removed_fmt, LanguageModel.Gemini.label),
                            Toast.LENGTH_SHORT).show();
                });
        tn.eluea.kgpt.util.DialogMotionHelper.bindAlertButton(
                dialog, android.content.DialogInterface.BUTTON_NEGATIVE, null);
    }

    private void testGeminiKey() {
        String key = etGeminiKey != null && etGeminiKey.getText() != null
                ? etGeminiKey.getText().toString().trim()
                : "";
        if (key.isEmpty()) {
            Toast.makeText(requireContext(), R.string.msg_enter_api_key, Toast.LENGTH_SHORT).show();
            return;
        }

        if (btnTestGemini != null) {
            btnTestGemini.setEnabled(false);
        }
        Toast.makeText(requireContext(), R.string.msg_testing_key, Toast.LENGTH_SHORT).show();

        final android.os.Handler mainHandler = new android.os.Handler(android.os.Looper.getMainLooper());
        new Thread(() -> {
            java.net.HttpURLConnection conn = null;
            boolean valid = false;
            String errorDetail = null;
            try {
                String urlStr = "https://generativelanguage.googleapis.com/v1beta/models?key="
                        + android.net.Uri.encode(key);
                conn = (java.net.HttpURLConnection) new java.net.URL(urlStr).openConnection();
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(8000);
                int code = conn.getResponseCode();
                if (code >= 200 && code < 300) {
                    valid = true;
                } else {
                    errorDetail = "HTTP " + code;
                    try (java.io.InputStream es = conn.getErrorStream()) {
                        if (es != null) {
                            java.io.BufferedReader br = new java.io.BufferedReader(
                                    new java.io.InputStreamReader(es, java.nio.charset.StandardCharsets.UTF_8));
                            StringBuilder sb = new StringBuilder();
                            String line;
                            while ((line = br.readLine()) != null) {
                                sb.append(line);
                            }
                            org.json.JSONObject errJson = new org.json.JSONObject(sb.toString());
                            org.json.JSONObject errObj = errJson.optJSONObject("error");
                            if (errObj != null && errObj.has("message")) {
                                errorDetail = errObj.getString("message");
                            }
                        }
                    } catch (Exception ignored) {
                    }
                }
            } catch (Exception e) {
                errorDetail = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            } finally {
                if (conn != null) {
                    conn.disconnect();
                }
            }

            final boolean finalValid = valid;
            final String finalError = errorDetail;
            mainHandler.post(() -> {
                if (!isAdded() || getContext() == null) return;
                if (btnTestGemini != null) {
                    btnTestGemini.setEnabled(true);
                }
                if (finalValid) {
                    Toast.makeText(requireContext(), R.string.msg_key_valid, Toast.LENGTH_SHORT).show();
                } else {
                    String reason = (finalError != null && !finalError.isEmpty())
                            ? finalError
                            : getString(R.string.unknown_error);
                    Toast.makeText(requireContext(),
                            getString(R.string.msg_key_invalid_fmt, reason),
                            Toast.LENGTH_LONG).show();
                }
            });
        }).start();
    }

    private void openGetKeyUrl(LanguageModel model) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(model.getKeyUrl));
            startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(requireContext(), R.string.msg_open_url_failed, Toast.LENGTH_SHORT).show();
        }
    }

    private void saveGeminiKey() {
        String key = etGeminiKey.getText() != null ? etGeminiKey.getText().toString().trim() : "";

        if (!SPManager.isReady()) {
            Toast.makeText(requireContext(), R.string.msg_settings_not_available, Toast.LENGTH_SHORT).show();
            return;
        }

        if (key.isEmpty()) {
            String existingKey = SPManager.getInstance().getApiKey(LanguageModel.Gemini);
            if (existingKey != null && !existingKey.isEmpty()) {
                SPManager.getInstance().setApiKey(LanguageModel.Gemini, "");
                ivGeminiStatus.setVisibility(View.GONE);
                if (btnDeleteGemini != null) btnDeleteGemini.setVisibility(View.GONE);
                sendConfigBroadcast();
                Toast.makeText(requireContext(),
                        getString(R.string.msg_api_key_removed_fmt, LanguageModel.Gemini.label),
                        Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(requireContext(), R.string.msg_enter_api_key, Toast.LENGTH_SHORT).show();
            }
            return;
        }

        SPManager.getInstance().setApiKey(LanguageModel.Gemini, key);
        ivGeminiStatus.setVisibility(View.VISIBLE);
        if (btnDeleteGemini != null) btnDeleteGemini.setVisibility(View.VISIBLE);

        // Send broadcast to sync with Xposed module
        sendConfigBroadcast();

        Toast.makeText(requireContext(), R.string.msg_gemini_key_saved, Toast.LENGTH_SHORT).show();
    }

    /**
     * Send broadcast to Xposed module to sync configuration
     */
    private void sendConfigBroadcast() {
        if (!SPManager.isReady())
            return;

        SPManager sp = SPManager.getInstance();

        Intent broadcastIntent = new Intent("tn.eluea.kgpt.DIALOG_RESULT");

        // Add selected model
        broadcastIntent.putExtra("tn.eluea.kgpt.config.SELECTED_MODEL", sp.getLanguageModel().name());

        // Add all model configurations
        broadcastIntent.putExtra("tn.eluea.kgpt.config.model", sp.getConfigBundle());

        requireContext().sendBroadcast(broadcastIntent);
    }

    private void setupAdditionalKeys() {
        additionalModels.clear();

        if (SPManager.isReady()) {
            for (LanguageModel model : LanguageModel.values()) {
                if (model != LanguageModel.Gemini) {
                    String key = SPManager.getInstance().getApiKey(model);
                    if (key != null && !key.isEmpty()) {
                        additionalModels.add(model);
                    }
                }
            }
        }

        adapter = new AdditionalApiKeysAdapter(requireContext(), additionalModels, this);

        rvAdditionalKeys.setLayoutManager(new LinearLayoutManager(requireContext()));
        rvAdditionalKeys.setAdapter(adapter);
    }

    private void showAddKeyBottomSheet() {
        // Get available models
        List<LanguageModel> availableModels = new ArrayList<>();
        for (LanguageModel model : LanguageModel.values()) {
            if (model != LanguageModel.Gemini && !additionalModels.contains(model)) {
                availableModels.add(model);
            }
        }

        if (availableModels.isEmpty()) {
            Toast.makeText(requireContext(), R.string.msg_all_providers_added, Toast.LENGTH_SHORT).show();
            return;
        }

        View sheetView = LayoutInflater.from(requireContext()).inflate(R.layout.bottom_sheet_add_api_key, null);

        // Apply theme
        BottomSheetHelper.applyTheme(requireContext(), sheetView);

        FloatingBottomSheet bottomSheet = new FloatingBottomSheet(requireContext());
        bottomSheet.setContentView(sheetView);

        SharedPreferences prefs = requireContext().getSharedPreferences("keyboard_gpt_ui", Context.MODE_PRIVATE);
        boolean isAmoled = prefs.getBoolean(PREF_AMOLED, false);
        boolean isDarkMode = prefs.getBoolean(PREF_THEME, false);

        com.airbnb.lottie.LottieAnimationView lottieHeader = sheetView.findViewById(R.id.lottie_api_header);
        if (lottieHeader != null) {
            int colorPrimary = resolveAttrColor(requireContext(), androidx.appcompat.R.attr.colorPrimary);
            tn.eluea.kgpt.util.LottieHelper.tint(lottieHeader, colorPrimary);
            lottieHeader.playAnimation();
        }

        LinearLayout providersContainer = sheetView.findViewById(R.id.providers_container);
        MaterialButton btnCancel = sheetView.findViewById(R.id.btn_cancel);

        // Add provider options
        for (LanguageModel model : availableModels) {
            View optionView = LayoutInflater.from(requireContext()).inflate(R.layout.item_provider_option,
                    providersContainer, false);

            TextView tvName = optionView.findViewById(R.id.tv_provider_name);
            ImageView ivIcon = optionView.findViewById(R.id.iv_provider_icon);
            MaterialCardView card = optionView.findViewById(R.id.card_provider);

            TextView tvStatus = optionView.findViewById(R.id.tv_api_status);
            MaterialCardView cvStatus = optionView.findViewById(R.id.cv_api_status);

            tvName.setText(model.label);
            if (ivIcon != null) {
                ivIcon.setImageResource(tn.eluea.kgpt.util.ProviderLogoHelper.getLogoRes(model));
            }

            if (model.isFree) {
                tvStatus.setText(R.string.label_free_api);
                cvStatus.setCardBackgroundColor(
                        resolveAttrColor(requireContext(), com.google.android.material.R.attr.colorPrimaryContainer));
                tvStatus.setTextColor(
                        resolveAttrColor(requireContext(), com.google.android.material.R.attr.colorOnPrimaryContainer));
            } else {
                tvStatus.setText(R.string.label_paid_api);
                cvStatus.setCardBackgroundColor(
                        resolveAttrColor(requireContext(), com.google.android.material.R.attr.colorTertiaryContainer));
                tvStatus.setTextColor(
                        resolveAttrColor(requireContext(),
                                com.google.android.material.R.attr.colorOnTertiaryContainer));
            }

            // Apply AMOLED to card if needed
            if (isDarkMode && isAmoled) {
                card.setCardBackgroundColor(ContextCompat.getColor(requireContext(), R.color.surface_amoled));
                card.setStrokeColor(ContextCompat.getColor(requireContext(), R.color.divider_dark));
            }

            card.setOnClickListener(v -> {
                additionalModels.add(model);
                adapter.notifyItemInserted(additionalModels.size() - 1);
                bottomSheet.dismiss();
            });

            providersContainer.addView(optionView);
        }

        btnCancel.setOnClickListener(v -> bottomSheet.dismiss());

        bottomSheet.show();
    }

    @Override
    public void onKeySaved(LanguageModel model, String key) {
        if (SPManager.isReady()) {
            SPManager.getInstance().setApiKey(model, key);
            sendConfigBroadcast();
            Toast.makeText(requireContext(), getString(R.string.msg_api_key_saved_fmt, model.label), Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onKeyDeleted(LanguageModel model, int position) {
        if (SPManager.isReady()) {
            SPManager.getInstance().setApiKey(model, "");
            sendConfigBroadcast();
        }
        additionalModels.remove(position);
        adapter.notifyItemRemoved(position);
        Toast.makeText(requireContext(), getString(R.string.msg_api_key_removed_fmt, model.label), Toast.LENGTH_SHORT).show();
    }

    @Override
    public void onGetKeyClicked(LanguageModel model) {
        openGetKeyUrl(model);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        // Clean up references to prevent memory leaks
        if (rvAdditionalKeys != null) {
            rvAdditionalKeys.setAdapter(null);
        }
        adapter = null;
        rootView = null;
        etGeminiKey = null;
        ivGeminiStatus = null;
        btnDeleteGemini = null;
        btnSaveGemini = null;
        btnTestGemini = null;
        btnGetGeminiKey = null;
        btnAddKey = null;
        rvAdditionalKeys = null;

    }

    private int resolveAttrColor(Context context, int attr) {
        android.util.TypedValue typedValue = new android.util.TypedValue();
        context.getTheme().resolveAttribute(attr, typedValue, true);
        return typedValue.data;
    }
}

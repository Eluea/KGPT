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
 * 
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 */
package tn.eluea.kgpt.features.websearch;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Build;
import android.os.Bundle;
import android.os.Message;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.animation.PathInterpolator;
import android.view.inputmethod.EditorInfo;
import android.webkit.CookieManager;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.SslErrorHandler;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;
import androidx.core.graphics.Insets;
import androidx.core.view.OneShotPreDrawListener;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.google.android.material.color.MaterialColors;

import tn.eluea.kgpt.BuildConfig;
import tn.eluea.kgpt.R;
import tn.eluea.kgpt.ui.UiInteractor;

/**
 * Web search activity that displays search results in a floating bottom sheet.
 * 
 * Receives search engine preference via Intent from Xposed Module,
 * avoiding the need to initialize SPManager in KGPT's context.
 */
public class WebSearchActivity extends AppCompatActivity {

    private static final String TAG = "WebSearchActivity";
    private static final int MIN_SHEET_HEIGHT_DP = 200;
    private static final int FULLSCREEN_THRESHOLD_DP = 100;

    private WebView webView;
    private ProgressBar progressBar;
    private TextView tvUrl;
    private EditText etUrl;
    private LinearLayout urlDisplayContainer;
    private LinearLayout urlEditContainer;
    private View bottomSheetContainer;
    private View handleBar;
    private View dimBackground;
    private View fullscreenTopSpacer;
    private String currentUrl;
    private String searchEngine;

    private float initialTouchY;
    private int initialSheetMargin;
    private boolean isFullscreen = false;
    private int screenHeight;
    private int statusBarHeight = 0;
    private int navBarHeight = 0;
    private int leftInset = 0;
    private int rightInset = 0;
    private boolean isFinishingWithAnim = false;
    private boolean hasUserDragged = false;

    private static final long SHEET_OPEN_DURATION_MS = 280L;
    private static final long SHEET_CLOSE_DURATION_MS = 210L;

    @Override
    protected void attachBaseContext(android.content.Context newBase) {
        super.attachBaseContext(tn.eluea.kgpt.util.LocaleHelper.onAttach(newBase));
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        overridePendingTransition(0, 0);
        tn.eluea.kgpt.util.MaterialYouManager.getInstance(this).applyTheme(this);
        super.onCreate(savedInstanceState);

        Log.d(TAG, "onCreate started");

        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);

        setContentView(R.layout.activity_web_search);

        // Edge-to-edge without black/cutout bars or window-level dim/blur-behind
        // (FLAG_BLUR_BEHIND breaks WebView render composition; dimBackground handles dim smoothly).
        tn.eluea.kgpt.ui.main.BottomSheetHelper.applyBlurToWindow(getWindow(), this, false, false);

        screenHeight = getResources().getDisplayMetrics().heightPixels;

        currentUrl = getIntent().getStringExtra(UiInteractor.EXTRA_WEBVIEW_URL);
        String title = getIntent().getStringExtra(UiInteractor.EXTRA_WEBVIEW_TITLE);
        // Get search engine from Intent (sent by Xposed Module)
        searchEngine = getIntent().getStringExtra(UiInteractor.EXTRA_SEARCH_ENGINE);
        if (searchEngine == null) {
            searchEngine = "duckduckgo";
        }

        Log.d(TAG, "Original URL: " + currentUrl + ", Title: " + title + ", SearchEngine: " + searchEngine);

        if (currentUrl == null) {
            Log.e(TAG, "URL is null, finishing");
            finish();
            return;
        }

        // Apply search engine from Intent
        currentUrl = applySearchEngine(currentUrl);
        Log.d(TAG, "Final URL after applying search engine: " + currentUrl);

        initViews();

        if (dimBackground != null) {
            dimBackground.setOnClickListener(v -> finish());
        }

        setupDragBehavior();
        setupUrlEditing();
        configureWebView();

        updateDisplayedUrl(currentUrl);

        webView.loadUrl(currentUrl);
        hideKeyboard();

        getOnBackPressedDispatcher().addCallback(this, new androidx.activity.OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (urlEditContainer != null && urlEditContainer.getVisibility() == View.VISIBLE) {
                    hideUrlEdit();
                } else if (webView != null && webView.canGoBack()) {
                    webView.goBack();
                } else {
                    setEnabled(false);
                    getOnBackPressedDispatcher().onBackPressed();
                    setEnabled(true);
                }
            }
        });
    }

    /**
     * Apply the user's preferred search engine to the URL
     * If the URL is a DuckDuckGo search URL, convert it to the preferred engine
     */
    private String applySearchEngine(String url) {
        if (url == null)
            return url;

        // Extract query from known search engine URLs
        String query = extractSearchQuery(url);
        if (query != null && !query.isEmpty()) {
            // Build URL using search engine from Intent
            Log.d(TAG, "Applying search engine: " + searchEngine + " for query: " + query);
            return buildSearchUrl(searchEngine, query);
        }

        return url;
    }

    /**
     * Build search URL for the given engine and query
     */
    private String buildSearchUrl(String engine, String query) {
        String encodedQuery;
        try {
            encodedQuery = java.net.URLEncoder.encode(query, "UTF-8");
        } catch (Exception e) {
            encodedQuery = query;
        }

        switch (engine) {
            case "google":
                return "https://www.google.com/search?q=" + encodedQuery;
            case "google_ai":
                return "https://www.google.com/search?udm=50&q=" + encodedQuery;
            case "bing":
                return "https://www.bing.com/search?q=" + encodedQuery;
            case "yahoo":
                return "https://search.yahoo.com/search?p=" + encodedQuery;
            case "yandex":
                return "https://yandex.com/search/?text=" + encodedQuery;
            case "brave":
                return "https://search.brave.com/search?q=" + encodedQuery;
            case "ecosia":
                return "https://www.ecosia.org/search?q=" + encodedQuery;
            case "qwant":
                return "https://www.qwant.com/?q=" + encodedQuery;
            case "startpage":
                return "https://www.startpage.com/do/dsearch?query=" + encodedQuery;
            case "perplexity":
                return "https://www.perplexity.ai/?q=" + encodedQuery;
            case "you":
                return "https://you.com/search?q=" + encodedQuery;
            case "copilot":
                return "https://www.bing.com/search?q=" + encodedQuery + "&showconv=1";
            case "blackbox":
                return "https://www.blackbox.ai/?q=" + encodedQuery;
            case "duckduckgo":
            default:
                return "https://duckduckgo.com/?q=" + encodedQuery;
        }
    }

    /**
     * Extract search query from various search engine URLs
     */
    private String extractSearchQuery(String url) {
        try {
            Uri uri = Uri.parse(url);
            String host = uri.getHost();
            if (host == null)
                return null;

            // DuckDuckGo
            if (host.contains("duckduckgo.com")) {
                return uri.getQueryParameter("q");
            }
            // Google
            if (host.contains("google.com")) {
                return uri.getQueryParameter("q");
            }
            // Copilot (Bing Chat) must be checked BEFORE generic Bing search
            if (host.contains("bing.com") && url.contains("showconv=1")) {
                return uri.getQueryParameter("q");
            }
            // Bing
            if (host.contains("bing.com")) {
                return uri.getQueryParameter("q");
            }
            // Yahoo
            if (host.contains("yahoo.com")) {
                return uri.getQueryParameter("p");
            }
            // Yandex
            if (host.contains("yandex.com")) {
                return uri.getQueryParameter("text");
            }
            // Brave
            if (host.contains("brave.com")) {
                return uri.getQueryParameter("q");
            }
            // Ecosia
            if (host.contains("ecosia.org")) {
                return uri.getQueryParameter("q");
            }
            // Qwant
            if (host.contains("qwant.com")) {
                return uri.getQueryParameter("q");
            }
            // StartPage
            if (host.contains("startpage.com")) {
                return uri.getQueryParameter("query");
            }
            // Perplexity
            if (host.contains("perplexity.ai")) {
                return uri.getQueryParameter("q");
            }
            // Phind removed

            // You.com
            if (host.contains("you.com")) {
                return uri.getQueryParameter("q");
            }
            // Blackbox AI
            if (host.contains("blackbox.ai")) {
                return uri.getQueryParameter("q");
            }
        } catch (Exception e) {
            Log.e(TAG, "Error extracting search query", e);
        }
        return null;
    }

    private void initViews() {
        tvUrl = findViewById(R.id.tv_url);
        etUrl = findViewById(R.id.et_url);
        urlDisplayContainer = findViewById(R.id.url_display_container);
        urlEditContainer = findViewById(R.id.url_edit_container);
        ImageView btnClose = findViewById(R.id.btn_close);
        ImageView btnOpenBrowser = findViewById(R.id.btn_open_browser);
        ImageView btnSwitchEngine = findViewById(R.id.btn_switch_engine);
        progressBar = findViewById(R.id.progress_bar);
        webView = findViewById(R.id.web_view);
        dimBackground = findViewById(R.id.dim_background);
        bottomSheetContainer = findViewById(R.id.bottom_sheet_container);
        handleBar = findViewById(R.id.handle_bar);
        fullscreenTopSpacer = findViewById(R.id.fullscreen_top_spacer);

        // Keep handle bar hidden; the slim rounded URL bar itself serves as the drag handle
        if (handleBar != null)
            handleBar.setVisibility(View.GONE);
        if (fullscreenTopSpacer != null)
            fullscreenTopSpacer.setVisibility(View.GONE);
        applySheetSurfaces(false);

        if (btnSwitchEngine != null) {
            btnSwitchEngine.setOnClickListener(v -> showEngineSwitcherSheet());
        }

        btnClose.setOnClickListener(v -> finish());

        btnOpenBrowser.setOnClickListener(v -> {
            Intent browserIntent = new Intent(Intent.ACTION_VIEW, Uri.parse(currentUrl));
            browserIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(browserIntent);
            finish();
        });

        dimBackground.setOnClickListener(v -> finish());

        bottomSheetContainer.setOnClickListener(v -> {
            // Consume click
        });

        // Handle full edge-to-edge system bar, cutout, and IME insets cleanly without top/bottom bars
        View decorRoot = findViewById(android.R.id.content);
        ViewCompat.setOnApplyWindowInsetsListener(decorRoot != null ? decorRoot : bottomSheetContainer, (v, windowInsets) -> {
            Insets bars = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            Insets ime = windowInsets.getInsets(WindowInsetsCompat.Type.ime());
            statusBarHeight = bars.top;
            leftInset = bars.left;
            rightInset = bars.right;
            navBarHeight = Math.max(bars.bottom, ime.bottom);

            if (!isFullscreen && !hasUserDragged
                    && bottomSheetContainer.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams lp =
                        (ViewGroup.MarginLayoutParams) bottomSheetContainer.getLayoutParams();
                int safeTopMargin = Math.max(dpToPx(80), statusBarHeight + dpToPx(20));
                if (lp.topMargin != safeTopMargin) {
                    lp.topMargin = safeTopMargin;
                    bottomSheetContainer.setLayoutParams(lp);
                }
            }
            applyPadding();
            return WindowInsetsCompat.CONSUMED;
        });

        playEnterAnimation();
    }

    private void playEnterAnimation() {
        if (bottomSheetContainer == null) return;
        if (tn.eluea.kgpt.util.MotionSystem.shouldReduceMotion(this)) {
            if (dimBackground != null) dimBackground.setAlpha(0.5f);
            bottomSheetContainer.setAlpha(1f);
            bottomSheetContainer.setTranslationY(0f);
            bottomSheetContainer.setScaleX(1f);
            bottomSheetContainer.setScaleY(1f);
            bottomSheetContainer.setRotationX(0f);
            return;
        }
        float density = getResources().getDisplayMetrics().density;
        bottomSheetContainer.setCameraDistance(1300f * density);
        if (dimBackground != null) {
            dimBackground.setAlpha(0f);
            dimBackground.animate()
                    .alpha(0.5f)
                    .setDuration(220L)
                    .setInterpolator(tn.eluea.kgpt.util.MotionSystem.M3_STANDARD_DECEL)
                    .start();
        }
        bottomSheetContainer.setAlpha(0f);
        OneShotPreDrawListener.add(bottomSheetContainer, () -> {
            if (isFinishing() || isFinishingWithAnim) return;
            int h = Math.max(bottomSheetContainer.getHeight(), dpToPx(420));
            bottomSheetContainer.setPivotX(bottomSheetContainer.getWidth() * 0.5f);
            bottomSheetContainer.setPivotY(h);
            bottomSheetContainer.setTranslationY(dpToPx(72));
            bottomSheetContainer.setScaleX(0.94f);
            bottomSheetContainer.setScaleY(0.94f);
            bottomSheetContainer.setRotationX(6f);
            bottomSheetContainer.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .rotationX(0f)
                    .setDuration(SHEET_OPEN_DURATION_MS)
                    .setInterpolator(tn.eluea.kgpt.util.MotionSystem.M3_EMPHASIZED_DECEL)
                    .start();
        });
    }

    @Override
    public void finish() {
        if (isFinishingWithAnim
                || bottomSheetContainer == null
                || !bottomSheetContainer.isAttachedToWindow()
                || tn.eluea.kgpt.util.MotionSystem.shouldReduceMotion(this)) {
            super.finish();
            overridePendingTransition(0, 0);
            return;
        }
        isFinishingWithAnim = true;
        if (dimBackground != null) {
            dimBackground.animate().cancel();
            dimBackground.animate()
                    .alpha(0f)
                    .setDuration(SHEET_CLOSE_DURATION_MS)
                    .setInterpolator(tn.eluea.kgpt.util.MotionSystem.M3_STANDARD)
                    .start();
        }
        int h = Math.max(bottomSheetContainer.getHeight(), dpToPx(420));
        bottomSheetContainer.animate().cancel();
        bottomSheetContainer.setPivotX(bottomSheetContainer.getWidth() * 0.5f);
        bottomSheetContainer.setPivotY(h);
        bottomSheetContainer.animate()
                .alpha(0f)
                .translationY(dpToPx(64))
                .scaleX(0.94f)
                .scaleY(0.94f)
                .rotationX(-6f)
                .setDuration(SHEET_CLOSE_DURATION_MS)
                .setInterpolator(tn.eluea.kgpt.util.MotionSystem.M3_EMPHASIZED_ACCEL)
                .setListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        WebSearchActivity.super.finish();
                        overridePendingTransition(0, 0);
                    }
                })
                .start();
    }

    private void applyPadding() {
        if (bottomSheetContainer == null)
            return;

        int topPadding = isFullscreen ? statusBarHeight : 0;
        bottomSheetContainer.setPadding(leftInset,
                topPadding,
                rightInset,
                navBarHeight);
    }

    private void setupUrlEditing() {
        // Note: Opening edit mode is handled by Drag/Touch listener on
        // urlDisplayContainer

        etUrl.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                String newUrl = etUrl.getText().toString().trim();
                if (!newUrl.isEmpty()) {
                    if (!newUrl.startsWith("http://") && !newUrl.startsWith("https://")) {
                        newUrl = "https://" + newUrl;
                    }
                    currentUrl = newUrl;
                    updateDisplayedUrl(currentUrl);
                    webView.loadUrl(currentUrl);
                }
                hideUrlEdit();
                return true;
            }
            return false;
        });

        ImageView btnCancelEdit = findViewById(R.id.btn_cancel_edit);
        btnCancelEdit.setOnClickListener(v -> hideUrlEdit());

        ImageView btnGoUrl = findViewById(R.id.btn_go_url);
        btnGoUrl.setOnClickListener(v -> {
            String newUrl = etUrl.getText().toString().trim();
            if (!newUrl.isEmpty()) {
                if (!newUrl.startsWith("http://") && !newUrl.startsWith("https://")) {
                    newUrl = "https://" + newUrl;
                }
                currentUrl = newUrl;
                updateDisplayedUrl(currentUrl);
                webView.loadUrl(currentUrl);
            }
            hideUrlEdit();
        });
    }

    private void hideUrlEdit() {
        urlEditContainer.setVisibility(View.GONE);
        urlDisplayContainer.setVisibility(View.VISIBLE);
        hideKeyboard();
    }

    private void showKeyboard() {
        if (etUrl != null) {
            WindowInsetsControllerCompat controller = WindowCompat.getInsetsController(getWindow(), etUrl);
            if (controller != null) {
                controller.show(WindowInsetsCompat.Type.ime());
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private void setupDragBehavior() {
        urlDisplayContainer.setOnClickListener(v -> startUrlEdit());

        View dragTarget = findViewById(R.id.drag_handle_area);
        if (dragTarget == null) dragTarget = urlDisplayContainer;

        View.OnTouchListener dragListener = new View.OnTouchListener() {
            private float startRawY;
            private float initialTy;
            private int safeTopMargin;
            private boolean isDragging = false;
            private static final int TOUCH_SLOP = 20;
            private long startTime;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        bottomSheetContainer.animate().cancel();
                        startRawY = event.getRawY();
                        initialTy = bottomSheetContainer.getTranslationY();
                        safeTopMargin = Math.max(dpToPx(80), statusBarHeight + dpToPx(20));
                        isDragging = false;
                        startTime = System.currentTimeMillis();
                        return true;

                    case MotionEvent.ACTION_MOVE:
                        float deltaY = event.getRawY() - startRawY;
                        if (!isDragging && Math.abs(deltaY) > TOUCH_SLOP) {
                            isDragging = true;
                            hasUserDragged = true;
                        }
                        if (isDragging) {
                            float minTy = isFullscreen ? 0f : -safeTopMargin;
                            float nextTy = Math.max(minTy, Math.min(screenHeight - dpToPx(MIN_SHEET_HEIGHT_DP), initialTy + deltaY));
                            bottomSheetContainer.setTranslationY(nextTy);
                            if (dimBackground != null && !isFullscreen) {
                                float alpha = Math.max(0.1f, Math.min(0.5f, 0.5f * (1f - Math.max(0f, nextTy) / (screenHeight * 0.7f))));
                                dimBackground.setAlpha(alpha);
                            }
                        }
                        return true;

                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        long duration = System.currentTimeMillis() - startTime;
                        if (!isDragging && duration < 500) {
                            v.performClick();
                            return true;
                        }
                        float ty = bottomSheetContainer.getTranslationY();
                        if (!isFullscreen && ty < -dpToPx(48)) {
                            animateToFullscreen();
                        } else if (isFullscreen && ty > dpToPx(90)) {
                            collapseFromFullscreen();
                        } else if (ty > dpToPx(130)) {
                            finish();
                        } else {
                            bottomSheetContainer.animate()
                                    .translationY(0f)
                                    .setDuration(200L)
                                    .setInterpolator(tn.eluea.kgpt.util.MotionSystem.M3_EMPHASIZED_DECEL)
                                    .start();
                            if (dimBackground != null && !isFullscreen) {
                                dimBackground.animate().alpha(0.5f).setDuration(200L).start();
                            }
                        }
                        return true;
                }
                return false;
            }
        };

        urlDisplayContainer.setOnTouchListener(dragListener);
        if (dragTarget != null && dragTarget != urlDisplayContainer) {
            dragTarget.setOnTouchListener(dragListener);
        }
    }

    private void showEngineSwitcherSheet() {
        final String[][] engines = new String[][] {
                { "duckduckgo", "DuckDuckGo" },
                { "google", "Google" },
                { "google_ai", "Google AI Mode" },
                { "bing", "Bing" },
                { "brave", "Brave Search" },
                { "ecosia", "Ecosia" },
                { "yahoo", "Yahoo" },
                { "yandex", "Yandex" },
                { "qwant", "Qwant" },
                { "startpage", "StartPage" },
                { "perplexity", "Perplexity AI" },
                { "you", "You.com" },
                { "copilot", "Copilot" },
                { "blackbox", "Blackbox AI" }
        };
        tn.eluea.kgpt.ui.main.FloatingBottomSheet sheet = new tn.eluea.kgpt.ui.main.FloatingBottomSheet(this);
        View sheetView = getLayoutInflater().inflate(R.layout.bottom_sheet_search_engine, null);
        tn.eluea.kgpt.ui.main.BottomSheetHelper.applyTheme(this, sheetView);
        sheet.setContentView(sheetView);

        LinearLayout optionsContainer = sheetView.findViewById(R.id.options_container);
        if (optionsContainer != null) {
            for (String[] engine : engines) {
                View optionView = getLayoutInflater().inflate(R.layout.item_search_engine_option, optionsContainer, false);
                TextView tvName = optionView.findViewById(R.id.tv_option_name);
                View checkMark = optionView.findViewById(R.id.check_mark);
                View container = optionView.findViewById(R.id.option_container);
                if (tvName != null) tvName.setText(engine[1]);
                if (checkMark != null) checkMark.setVisibility(engine[0].equals(searchEngine) ? View.VISIBLE : View.INVISIBLE);
                if (engine[0].equals(searchEngine) && container != null) {
                    container.setBackgroundResource(R.drawable.bg_search_option_selected);
                }
                optionView.setOnClickListener(v -> {
                    searchEngine = engine[0];
                    if (tn.eluea.kgpt.SPManager.isReady()) {
                        tn.eluea.kgpt.SPManager.getInstance().setSearchEngine(searchEngine);
                    }
                    String q = extractSearchQuery(currentUrl);
                    if (q != null && !q.isEmpty()) {
                        currentUrl = buildSearchUrl(searchEngine, q);
                        updateDisplayedUrl(currentUrl);
                        webView.loadUrl(currentUrl);
                    }
                    sheet.dismiss();
                });
                optionsContainer.addView(optionView);
            }
        }
        sheet.show();
    }

    private void collapseFromFullscreen() {
        isFullscreen = false;
        int safeTopMargin = Math.max(dpToPx(80), statusBarHeight + dpToPx(20));
        ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) bottomSheetContainer.getLayoutParams();
        lp.topMargin = safeTopMargin;
        bottomSheetContainer.setLayoutParams(lp);
        applySheetSurfaces(false);
        applyPadding();
        bottomSheetContainer.setTranslationY(0f);
        if (dimBackground != null) dimBackground.setAlpha(0.5f);
    }

    private void startUrlEdit() {
        urlDisplayContainer.setVisibility(View.GONE);
        urlEditContainer.setVisibility(View.VISIBLE);
        etUrl.setText(currentUrl);
        etUrl.requestFocus();
        etUrl.setSelection(etUrl.getText().length());
        showKeyboard();
    }

    private void updateFullscreenState(int topMargin) {
        boolean shouldBeFullscreen = topMargin < dpToPx(FULLSCREEN_THRESHOLD_DP);

        if (shouldBeFullscreen != isFullscreen) {
            isFullscreen = shouldBeFullscreen;
            dimBackground.setAlpha(isFullscreen ? 0f : 1f);
            applySheetSurfaces(isFullscreen);
            applyPadding();
        }
    }

    private void animateToFullscreen() {
        isFullscreen = true;
        ViewGroup.MarginLayoutParams layoutParams = (ViewGroup.MarginLayoutParams) bottomSheetContainer.getLayoutParams();
        layoutParams.topMargin = 0;
        bottomSheetContainer.setLayoutParams(layoutParams);
        applySheetSurfaces(true);
        applyPadding();
        if (dimBackground != null) dimBackground.setAlpha(0f);
        bottomSheetContainer.animate()
                .translationY(0f)
                .setDuration(200L)
                .setInterpolator(tn.eluea.kgpt.util.MotionSystem.M3_EMPHASIZED_DECEL)
                .start();
    }

    private void applySheetSurfaces(boolean fullscreen) {
        if (bottomSheetContainer == null) return;

        int sheetColor = fullscreen
                ? MaterialColors.getColor(bottomSheetContainer,
                        com.google.android.material.R.attr.colorSurface,
                        ContextCompat.getColor(this, R.color.surface_color))
                : MaterialColors.getColor(bottomSheetContainer,
                        com.google.android.material.R.attr.colorSurfaceContainerLow,
                        ContextCompat.getColor(this, R.color.surface_color));

        if (fullscreen) {
            bottomSheetContainer.setBackgroundTintList(null);
            bottomSheetContainer.setBackgroundColor(sheetColor);
        } else {
            bottomSheetContainer.setBackgroundResource(R.drawable.bg_bottom_sheet_material);
            bottomSheetContainer.setBackgroundTintList(ColorStateList.valueOf(sheetColor));
        }

        int surfaceHigh = MaterialColors.getColor(bottomSheetContainer,
                com.google.android.material.R.attr.colorSurfaceContainerHighest, sheetColor);
        int secondaryContainer = MaterialColors.getColor(bottomSheetContainer,
                com.google.android.material.R.attr.colorSecondaryContainer, surfaceHigh);
        int primary = MaterialColors.getColor(bottomSheetContainer,
                androidx.appcompat.R.attr.colorPrimary, sheetColor);
        int outlineVariant = MaterialColors.getColor(bottomSheetContainer,
                com.google.android.material.R.attr.colorOutlineVariant, primary);

        // Distinct elevated capsule color/shade relative to surrounding sheet container
        int urlPillBg = ColorUtils.blendARGB(surfaceHigh, secondaryContainer, 0.28f);
        urlPillBg = ColorUtils.blendARGB(urlPillBg, primary, 0.08f);
        int pillStroke = ColorUtils.setAlphaComponent(
                ColorUtils.blendARGB(outlineVariant, primary, 0.30f), 115);

        float pillRadius = getResources().getDimensionPixelSize(R.dimen.radius_input_in_sheet);

        if (urlDisplayContainer != null) {
            GradientDrawable pillDrawable = new GradientDrawable();
            pillDrawable.setShape(GradientDrawable.RECTANGLE);
            pillDrawable.setCornerRadius(pillRadius);
            pillDrawable.setColor(urlPillBg);
            pillDrawable.setStroke(Math.max(1, dpToPx(1)), pillStroke);
            urlDisplayContainer.setBackgroundTintList(null);
            urlDisplayContainer.setBackground(pillDrawable);
        }

        if (urlEditContainer != null) {
            GradientDrawable editDrawable = new GradientDrawable();
            editDrawable.setShape(GradientDrawable.RECTANGLE);
            editDrawable.setCornerRadius(pillRadius);
            editDrawable.setColor(ColorUtils.blendARGB(urlPillBg, sheetColor, 0.15f));
            editDrawable.setStroke(Math.max(2, Math.round(1.5f * getResources().getDisplayMetrics().density)), primary);
            urlEditContainer.setBackgroundTintList(null);
            urlEditContainer.setBackground(editDrawable);
        }
    }

    private void updateDisplayedUrl(String url) {
        if (tvUrl == null) return;
        int hostColor = MaterialColors.getColor(tvUrl,
                com.google.android.material.R.attr.colorOnSurface, Color.WHITE);
        int baseSecondary = MaterialColors.getColor(tvUrl,
                com.google.android.material.R.attr.colorOnSurfaceVariant, Color.LTGRAY);
        int secondaryColor = ColorUtils.setAlphaComponent(baseSecondary, 185);
        tvUrl.setText(formatUrlWithDomainHighlight(url, hostColor, secondaryColor),
                TextView.BufferType.SPANNABLE);
    }

    static CharSequence formatUrlWithDomainHighlight(String url, int hostColor, int secondaryColor) {
        UrlVisualParts parts = parseUrlVisualParts(url);
        if (parts.fullText.isEmpty()) {
            return "";
        }
        SpannableStringBuilder ssb = new SpannableStringBuilder(parts.fullText);
        if (parts.hostStart > 0) {
            ssb.setSpan(new ForegroundColorSpan(secondaryColor), 0, parts.hostStart,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        if (parts.hostEnd > parts.hostStart) {
            ssb.setSpan(new ForegroundColorSpan(hostColor), parts.hostStart, parts.hostEnd,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        if (parts.hostEnd < parts.fullText.length()) {
            ssb.setSpan(new ForegroundColorSpan(secondaryColor), parts.hostEnd, parts.fullText.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return ssb;
    }

    static UrlVisualParts parseUrlVisualParts(String rawUrl) {
        if (rawUrl == null || rawUrl.trim().isEmpty()) {
            return new UrlVisualParts("", 0, 0);
        }
        String trimmed = rawUrl.trim();
        // Omit redundant https:// like Chrome while preserving http:// / custom schemes dimly
        String visible = trimmed;
        int schemeEnd = visible.indexOf("://");
        int prefixEnd = 0;
        if (schemeEnd > 0) {
            String scheme = visible.substring(0, schemeEnd).toLowerCase(java.util.Locale.ROOT);
            if ("https".equals(scheme)) {
                visible = visible.substring(schemeEnd + 3);
            } else {
                prefixEnd = schemeEnd + 3;
            }
        }

        int pathStart = visible.length();
        for (int i = prefixEnd; i < visible.length(); i++) {
            char c = visible.charAt(i);
            if (c == '/' || c == '?' || c == '#') {
                pathStart = i;
                break;
            }
        }

        int hostStart = prefixEnd;
        if (visible.regionMatches(true, prefixEnd, "www.", 0, 4) && prefixEnd + 4 < pathStart) {
            hostStart = prefixEnd + 4;
        }
        return new UrlVisualParts(visible, hostStart, pathStart);
    }

    static final class UrlVisualParts {
        final String fullText;
        final int hostStart;
        final int hostEnd;

        UrlVisualParts(String fullText, int hostStart, int hostEnd) {
            this.fullText = fullText;
            this.hostStart = hostStart;
            this.hostEnd = hostEnd;
        }
    }

    private int dpToPx(int dp) {
        return (int) (dp * getResources().getDisplayMetrics().density);
    }

    private void hideKeyboard() {
        WindowInsetsControllerCompat controller = WindowCompat.getInsetsController(getWindow(),
                getWindow().getDecorView());
        if (controller != null) {
            controller.hide(WindowInsetsCompat.Type.ime());
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void configureWebView() {
        Log.d(TAG, "Configuring WebView");

        // Allow default rendering layer
        webView.setLayerType(View.LAYER_TYPE_NONE, null);

        WebSettings webSettings = webView.getSettings();
        webSettings.setJavaScriptEnabled(true);
        webSettings.setDomStorageEnabled(true);
        webSettings.setDatabaseEnabled(true);
        webSettings.setLoadWithOverviewMode(true);
        webSettings.setUseWideViewPort(true);
        webSettings.setBuiltInZoomControls(true);
        webSettings.setDisplayZoomControls(false);
        webSettings.setSupportZoom(true);
        webSettings.setDefaultTextEncodingName("utf-8");
        webSettings.setLoadsImagesAutomatically(true);
        webSettings.setBlockNetworkImage(false);
        webSettings.setBlockNetworkLoads(false);
        webSettings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        webSettings.setAllowFileAccess(false);
        webSettings.setAllowContentAccess(false);
        webSettings.setMediaPlaybackRequiresUserGesture(false);
        webSettings.setSupportMultipleWindows(false);
        webSettings.setJavaScriptCanOpenWindowsAutomatically(false);
        webSettings.setCacheMode(WebSettings.LOAD_DEFAULT);
        // SafeBrowsing stays ON (the old code disabled it)

        // Default User-Agent is preserved to ensure Sec-CH-UA consistency with Chromium
        // Enable Cookies & Third Party Cookies
        try {
            CookieManager cookieManager = CookieManager.getInstance();
            cookieManager.setAcceptCookie(true);
            cookieManager.setAcceptThirdPartyCookies(webView, true);
        } catch (Throwable t) {
            Log.w(TAG, "Failed to configure CookieManager: " + t.getMessage());
        }

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                super.onPageStarted(view, url, favicon);
                Log.d(TAG, "Page started loading: " + url);
                if (url != null && !url.equals("about:blank")) {
                    currentUrl = url;
                    updateDisplayedUrl(url);
                }
                if (progressBar != null) progressBar.setVisibility(View.VISIBLE);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                Log.d(TAG, "Page finished loading: " + url);
                if (progressBar != null) progressBar.setVisibility(View.GONE);
                if (url != null && !url.equals("about:blank")) {
                    currentUrl = url;
                    updateDisplayedUrl(url);
                }
                view.requestLayout();
                view.invalidate();
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                if (request != null && request.getUrl() != null) {
                    return handleUrlNavigation(view, request.getUrl().toString());
                }
                return false;
            }

            @SuppressWarnings("deprecation")
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return handleUrlNavigation(view, url);
            }

            @Override
            public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
                // Never bypass certificate errors: proceeding would expose
                // every navigated page to MITM. The historical "white screen
                // on redirects" this tried to mask is fixed at the root by
                // removing window blur-behind (see onCreate).
                if (handler != null) {
                    handler.cancel();
                }
            }

            @Override
            public void onReceivedError(WebView view, int errorCode, String description, String failingUrl) {
                Log.e(TAG, "WebView error: " + errorCode + " - " + description + " for " + failingUrl);
            }

            @Override
            public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                Log.e(TAG, "onRenderProcessGone (crashed=" + (detail != null && detail.didCrash())
                        + "), recovering WebView...");
                try {
                    if (webView != null && view == webView) {
                        ViewGroup parent = (ViewGroup) webView.getParent();
                        // Preserve the original layout params and position so the
                        // recreated WebView occupies exactly the same slot
                        android.view.ViewGroup.LayoutParams originalParams = webView.getLayoutParams();
                        int originalIndex = parent != null ? parent.indexOfChild(webView) : -1;

                        webView.stopLoading();
                        if (parent != null) {
                            parent.removeView(webView);
                        }
                        webView.destroy();

                        webView = new WebView(WebSearchActivity.this);
                        configureWebView();
                        if (parent != null) {
                            ViewGroup.LayoutParams paramsToUse = originalParams != null
                                    ? originalParams
                                    : new FrameLayout.LayoutParams(
                                            FrameLayout.LayoutParams.MATCH_PARENT,
                                            FrameLayout.LayoutParams.MATCH_PARENT);
                            if (originalIndex >= 0) {
                                parent.addView(webView, originalIndex, paramsToUse);
                            } else {
                                parent.addView(webView, paramsToUse);
                            }
                        }
                        if (currentUrl != null) {
                            webView.loadUrl(currentUrl);
                        }
                    }
                } catch (Throwable t) {
                    Log.e(TAG, "Failed to recover WebView after render process gone", t);
                }
                return true;
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                if (progressBar != null) {
                    if (newProgress < 100) {
                        progressBar.setVisibility(View.VISIBLE);
                    } else {
                        progressBar.setVisibility(View.GONE);
                    }
                }
            }

            @Override
            public void onReceivedTitle(WebView view, String title) {
                super.onReceivedTitle(view, title);
                Log.d(TAG, "WebView Title received: " + title);
            }

            @Override
            public boolean onConsoleMessage(android.webkit.ConsoleMessage consoleMessage) {
                Log.d(TAG, "JS Console: [" + consoleMessage.messageLevel() + "] " + consoleMessage.message()
                        + " (source: " + consoleMessage.sourceId() + ":" + consoleMessage.lineNumber() + ")");
                return true;
            }
        });

        // Remote debugging only in debug builds — never in production
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG);
    }

    private boolean handleUrlNavigation(WebView view, String url) {
        if (url == null) return false;
        Log.d(TAG, "handleUrlNavigation: " + url);

        // Standard web URLs: load internally in this WebView
        if (url.startsWith("http://") || url.startsWith("https://") || url.startsWith("about:") || url.startsWith("data:") || url.startsWith("javascript:")) {
            return false;
        }

        // Custom app schemes — INTENT-REDIRECTION HARDENED:
        // intent:// URIs are only honored through their browser_fallback_url
        // (http/https). Arbitrary component/extras launching from web content
        // is refused. Non-http schemes (tel:, mailto:, ...) open via ACTION_VIEW.
        try {
            if (url.startsWith("intent://")) {
                Intent intent = Intent.parseUri(url, Intent.URI_INTENT_SCHEME);
                String fallbackUrl = intent != null ? intent.getStringExtra("browser_fallback_url") : null;
                if (fallbackUrl != null && (fallbackUrl.startsWith("http://") || fallbackUrl.startsWith("https://"))) {
                    view.loadUrl(fallbackUrl);
                    return true;
                }
                Log.w(TAG, "Blocked intent:// without safe http(s) fallback: " + url);
                return true;
            }
            String scheme = Uri.parse(url).getScheme();
            if ("tel".equals(scheme) || "mailto".equals(scheme) || "sms".equals(scheme) || "geo".equals(scheme)) {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                return true;
            }
            Log.w(TAG, "Blocked non-http scheme navigation: " + url);
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "Failed to handle scheme navigation for URL: " + url, t);
        }
        return true;
    }

    @Override
    protected void onResume() {
        super.onResume();
        Log.d(TAG, "onResume");
        if (webView != null) {
            webView.onResume();
        }
        hideKeyboard();
    }

    @Override
    protected void onPause() {
        super.onPause();
        Log.d(TAG, "onPause");
        if (webView != null) {
            webView.onPause();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        Log.d(TAG, "onDestroy");

        // Properly cleanup WebView to prevent crashes on re-open
        if (webView != null) {
            // Stop loading
            webView.stopLoading();

            // Clear transient WebView navigation history without wiping the app-wide Chromium HTTP cache
            webView.clearHistory();
            webView.loadUrl("about:blank");

            // Remove from parent before destroying
            ViewGroup parent = (ViewGroup) webView.getParent();
            if (parent != null) {
                parent.removeView(webView);
            }

            // Destroy WebView
            webView.removeAllViews();
            webView.destroy();
            webView = null;
        }
    }

    // onBackPressed removed. Handled by OnBackPressedDispatcher in onCreate.
}

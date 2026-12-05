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
package tn.eluea.kgpt.features.textactions;

import android.content.BroadcastReceiver;
import tn.eluea.kgpt.features.textactions.domain.TextAction;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.inputmethodservice.InputMethodService;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;

import androidx.core.content.ContextCompat;

import tn.eluea.kgpt.features.textactions.ui.TextActionsMenuActivity;
import tn.eluea.kgpt.provider.XposedConfigReader;

/**
 * Handles text selection detection and floating menu display.
 * Uses a transparent Activity to show the floating menu (works without
 * SYSTEM_ALERT_WINDOW permission).
 */
public class SelectionHandler {

    public static final String ACTION_COMMIT_TEXT = "tn.eluea.kgpt.ACTION_COMMIT_TEXT";
    public static final String ACTION_MENU_DISMISSED = "tn.eluea.kgpt.ACTION_MENU_DISMISSED";
    public static final String EXTRA_TEXT_TO_COMMIT = "commit_text";

    private static final String PREF_TEXT_ACTIONS_ENABLED = "text_actions_enabled";
    private static final long SELECTION_DEBOUNCE_MS = 600; // Increased from 400ms for better UX
    private static final long MENU_COOLDOWN_MS = 1500; // Reduced from 2000ms for better responsiveness
    private static final long MENU_STALE_TIMEOUT_MS = 20_000L;

    private final java.lang.ref.WeakReference<Context> contextRef;
    private final OnTextActionListener actionListener;

    private String lastSelectedText = null;
    private int lastSelStart = -1;
    private int lastSelEnd = -1;
    private long lastMenuShowTime = 0;
    private volatile boolean isMenuShowing = false;

    // Track current IMS to commit text (use WeakReference to prevent leaks)
    private java.lang.ref.WeakReference<InputMethodService> currentImsRef;

    private final Handler debounceHandler = new Handler(Looper.getMainLooper());
    private Runnable pendingShowMenu;

    private BroadcastReceiver resultReceiver;
    private volatile boolean receiverRegistered = false;
    private volatile String pendingMenuToken = null;

    public interface OnTextActionListener {
        void onTextActionRequested(TextAction action, String selectedText);
    }

    public SelectionHandler(Context context, OnTextActionListener listener) {
        this.contextRef = new java.lang.ref.WeakReference<>(context);
        this.actionListener = listener;

        // Register broadcast receiver for action results
        registerResultReceiver();
    }

    /**
     * Register broadcast receiver to get results from TextActionsMenuActivity.
     */
    private void registerResultReceiver() {
        if (receiverRegistered)
            return;

        Context context = contextRef.get();
        if (context == null) {
            tn.eluea.kgpt.util.Logger.log("SelectionHandler: Context is null, cannot register receiver");
            return;
        }

        resultReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent == null || intent.getAction() == null) return;
                String action = intent.getAction();
                if (ACTION_MENU_DISMISSED.equals(action)) {
                    String tgt = intent.getStringExtra("target_package");
                    String myPkg = context != null ? context.getPackageName() : null;
                    if (tgt != null && myPkg != null && !tgt.equals(myPkg)) return;
                    String expectedToken = pendingMenuToken;
                    String receivedToken = intent.getStringExtra("menu_token");
                    if (expectedToken == null || !expectedToken.equals(receivedToken)) return;
                    pendingMenuToken = null;
                    isMenuShowing = false;
                    return;
                }
                if (ACTION_COMMIT_TEXT.equals(action)) {
                    // Drop responses addressed to other hooked processes
                    String tgt = intent.getStringExtra("target_package");
                    String myPkg = context != null ? context.getPackageName() : null;
                    if (tgt != null && myPkg != null && !tgt.equals(myPkg)) return;
                    String expectedToken = pendingMenuToken;
                    String receivedToken = intent.getStringExtra("menu_token");
                    if (expectedToken == null || !expectedToken.equals(receivedToken)) {
                        android.util.Log.w("KGPT_Selection", "Rejected ACTION_COMMIT_TEXT with missing or mismatched menu_token");
                        return;
                    }
                    pendingMenuToken = null;

                    String text = intent.getStringExtra(EXTRA_TEXT_TO_COMMIT);
                    int start = intent.getIntExtra("selection_start", -1);
                    int end = intent.getIntExtra("selection_end", -1);
                    commitTextWhenHostFocused(text, start, end, 0);
                }
            }
        };

        IntentFilter filter = new IntentFilter();
        filter.addAction(ACTION_COMMIT_TEXT);
        filter.addAction(ACTION_MENU_DISMISSED);
        // Use ContextCompat for proper backward compatibility
        ContextCompat.registerReceiver(context, resultReceiver, filter, ContextCompat.RECEIVER_EXPORTED);
        receiverRegistered = true;
    }

    private void commitTextWhenHostFocused(String text, int start, int end, int attempt) {
        InputMethodService currentIms = currentImsRef != null ? currentImsRef.get() : null;
        if (text == null || currentIms == null) {
            isMenuShowing = false;
            return;
        }
        android.view.inputmethod.EditorInfo ei = currentIms.getCurrentInputEditorInfo();
        InputConnection ic = currentIms.getCurrentInputConnection();
        if ((ic == null || (ei != null && "tn.eluea.kgpt".equals(ei.packageName))) && attempt < 15) {
            debounceHandler.postDelayed(() -> commitTextWhenHostFocused(text, start, end, attempt + 1), 60L);
            return;
        }
        if (ic == null) {
            android.util.Log.w("KGPT_Selection", "No InputConnection available after wait; skipping commit");
            isMenuShowing = false;
            return;
        }
        try {
            ic.beginBatchEdit();
            if (start >= 0 && end >= 0 && start != end) {
                int selStart = Math.min(start, end);
                int selEnd = Math.max(start, end);
                int selectedLength = selEnd - selStart;
                ic.setSelection(selEnd, selEnd);
                ic.deleteSurroundingText(selectedLength, 0);
                ic.commitText(text, 1);
                tn.eluea.kgpt.util.Logger.log("Replaced " + selectedLength + " chars at ["
                        + selStart + ", " + selEnd + "] with " + text.length() + " chars");
            } else {
                ic.commitText(text, 1);
                tn.eluea.kgpt.util.Logger.log("Committed text at cursor (no selection)");
            }
            ic.endBatchEdit();
            lastMenuShowTime = System.currentTimeMillis();
        } catch (Exception e) {
            android.util.Log.w("KGPT_Selection", "Failed to commit text: " + e.getMessage());
        } finally {
            isMenuShowing = false;
        }
    }

    /**
     * Check if the text actions feature is enabled.
     */
    public boolean isEnabled() {
        return XposedConfigReader.getBoolean(PREF_TEXT_ACTIONS_ENABLED, false);
    }

    /**
     * Called when selection changes in the input field.
     */
    public void onSelectionChanged(InputMethodService ims, int oldSelStart, int oldSelEnd,
            int newSelStart, int newSelEnd) {
        this.currentImsRef = new java.lang.ref.WeakReference<>(ims);

        boolean enabled = isEnabled();
        tn.eluea.kgpt.util.Logger.log("SelectionHandler: onSelectionChanged. Enabled=" + enabled);
        if (!enabled) {
            return;
        }

        // Check if there's a selection (not just cursor position)
        if (newSelStart != newSelEnd && newSelEnd > newSelStart) { // Initial check
            // Let's rely on getSelectedText for accurate check or just range check
            // Actually newSelEnd > newSelStart assumes order.
            // Let's normalize here.
            final int s = Math.min(newSelStart, newSelEnd);
            final int e = Math.max(newSelStart, newSelEnd);

            if (e > s) {
                // There's selected text
                String selectedText = getSelectedText(ims, s, e);

                if (selectedText != null && !selectedText.isEmpty() && selectedText.length() > 1) {
                    // Debug log
                    tn.eluea.kgpt.util.Logger.log("Selection detected: " + selectedText.length() + " chars");

                    // Check if this is a new selection
                    if (selectedText.equals(lastSelectedText) &&
                            s == lastSelStart && e == lastSelEnd) {
                        return; // Same selection, ignore
                    }

                    // Debounce to avoid flickering
                    if (pendingShowMenu != null) {
                        debounceHandler.removeCallbacks(pendingShowMenu);
                    }

                    final String finalText = selectedText;
                    final int finalStart = s;
                    final int finalEnd = e;

                    pendingShowMenu = () -> {
                        lastSelectedText = finalText;
                        lastSelStart = finalStart;
                        lastSelEnd = finalEnd;
                        showMenu(ims, finalStart, finalEnd, finalText);
                    };

                    debounceHandler.postDelayed(pendingShowMenu, SELECTION_DEBOUNCE_MS);
                }
            }
        } else {
            // No selection - cancel pending menu
            if (pendingShowMenu != null) {
                debounceHandler.removeCallbacks(pendingShowMenu);
                pendingShowMenu = null;
            }
            lastSelectedText = null;
            lastSelStart = -1;
            lastSelEnd = -1;
        }
    }

    /**
     * Get the selected text from the input connection.
     */
    private String getSelectedText(InputMethodService ims, int selStart, int selEnd) {
        if (ims == null)
            return null;

        InputConnection ic = ims.getCurrentInputConnection();
        if (ic == null)
            return null;

        try {
            // Try to get selected text directly
            CharSequence selected = ic.getSelectedText(0);
            if (selected != null && selected.length() > 0) {
                return selected.toString();
            }

            // Fallback: get from extracted text
            ExtractedText extractedText = ic.getExtractedText(new ExtractedTextRequest(), 0);
            if (extractedText != null && extractedText.text != null) {
                String fullText = extractedText.text.toString();
                int start = Math.max(0, Math.min(selStart, selEnd));
                int end = Math.min(fullText.length(), Math.max(selStart, selEnd));
                if (end > start) {
                    return fullText.substring(start, end);
                }
            }
        } catch (Exception e) {
            tn.eluea.kgpt.util.Logger.log("Error getting selected text: " + e.getMessage());
        }

        return null;
    }

    /**
     * Show the floating action menu activity.
     */
    private void showMenu(InputMethodService ims, int start, int end, String selectedText) {
        // Check cooldown
        long now = System.currentTimeMillis();
        if (now - lastMenuShowTime < MENU_COOLDOWN_MS) {
            tn.eluea.kgpt.util.Logger.log("Menu on cooldown, skipping");
            return;
        }

        if (isMenuShowing) {
            if (now - lastMenuShowTime > MENU_STALE_TIMEOUT_MS) {
                tn.eluea.kgpt.util.Logger.log("Stale menu flag expired, resetting isMenuShowing");
                isMenuShowing = false;
            } else {
                tn.eluea.kgpt.util.Logger.log("Menu already showing, skipping");
                return;
            }
        }

        Context context = contextRef.get();
        if (context == null) {
            tn.eluea.kgpt.util.Logger.log("Context is null, cannot show menu");
            return;
        }

        lastMenuShowTime = now;
        isMenuShowing = true;
        final String menuToken = java.util.UUID.randomUUID().toString();
        pendingMenuToken = menuToken;

        try {
            // Launch the floating menu activity in an isolated empty-affinity task
            // so MainActivity is NEVER pulled to the foreground from Recents.
            Intent intent = new Intent();
            intent.setComponent(new android.content.ComponentName("tn.eluea.kgpt", "tn.eluea.kgpt.features.textactions.ui.TextActionsMenuActivity"));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_MULTIPLE_TASK
                    | Intent.FLAG_ACTIVITY_NO_ANIMATION);
            intent.putExtra(TextActionsMenuActivity.EXTRA_SELECTED_TEXT, selectedText);
            intent.putExtra("selection_start", start);
            intent.putExtra("selection_end", end);
            intent.putExtra(TextActionsMenuActivity.EXTRA_READONLY, !isEditableTarget(ims));
            // Echo target so the commit broadcast only affects this IME
            intent.putExtra("target_package", context.getPackageName());
            intent.putExtra("menu_token", menuToken);

            context.startActivity(intent);

            tn.eluea.kgpt.util.Logger.log("Showing text actions menu for: " +
                    selectedText.substring(0, Math.min(20, selectedText.length())) + "...");
        } catch (Exception e) {
            tn.eluea.kgpt.util.Logger.log("Failed to show text actions menu: " + e.getMessage());
            pendingMenuToken = null;
            isMenuShowing = false;
        }
    }

    /**
     * Checks whether the current IME target supports in-place text editing.
     */
    private boolean isEditableTarget(InputMethodService ims) {
        if (ims == null) {
            return false;
        }
        InputConnection ic = ims.getCurrentInputConnection();
        if (ic == null) {
            return false;
        }
        android.view.inputmethod.EditorInfo ei = ims.getCurrentInputEditorInfo();
        if (ei != null && ei.inputType == android.text.InputType.TYPE_NULL) {
            return false;
        }
        return true;
    }

    public static boolean isEditableTarget(android.view.View view) {
        if (view instanceof android.widget.EditText) {
            return view.isEnabled() && ((android.widget.EditText) view).isFocusable();
        }
        if (view instanceof android.widget.TextView) {
            android.widget.TextView tv = (android.widget.TextView) view;
            return tv.isEnabled() && tv.onCheckIsTextEditor();
        }
        return false;
    }

    /**
     * Hide the floating action menu (if showing).
     */
    public void hideMenu() {
        isMenuShowing = false;
    }

    /**
     * Clean up resources.
     */
    public void destroy() {
        pendingMenuToken = null;
        isMenuShowing = false;
        if (pendingShowMenu != null) {
            debounceHandler.removeCallbacks(pendingShowMenu);
            pendingShowMenu = null;
        }
        debounceHandler.removeCallbacksAndMessages(null);

        // Clear references
        currentImsRef = null;

        if (receiverRegistered && resultReceiver != null) {
            try {
                Context context = contextRef.get();
                if (context != null) {
                    context.unregisterReceiver(resultReceiver);
                }
                receiverRegistered = false;
            } catch (Exception e) {
                tn.eluea.kgpt.util.Logger.log("Error unregistering receiver: " + e.getMessage());
            }
        }
    }
}

/*
 * Copyright (c) 2025 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.hook;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.ActionMode;
import android.view.Menu;
import android.widget.TextView;

import java.lang.ref.WeakReference;

import tn.eluea.kgpt.features.textactions.domain.TextAction;
import tn.eluea.kgpt.provider.XposedConfigReader;

/**
 * Hook for intercepting text selection in any app.
 * Adds KGPT AI actions to the text selection menu.
 */
public class TextSelectionHook {

    private static final String TAG = "KGPT_TextSelection";
    private static final String PREF_TEXT_ACTIONS_ENABLED = "text_actions_enabled";

    // Menu item IDs for our actions
    private static final int MENU_ID_KGPT_BASE = 0x7F0F0000;
    private static final int MENU_ID_REPHRASE = MENU_ID_KGPT_BASE + 1;
    private static final int MENU_ID_FIX = MENU_ID_KGPT_BASE + 2;
    private static final int MENU_ID_IMPROVE = MENU_ID_KGPT_BASE + 3;
    private static final int MENU_ID_EXPAND = MENU_ID_KGPT_BASE + 4;
    private static final int MENU_ID_SHORTEN = MENU_ID_KGPT_BASE + 5;
    private static final int MENU_ID_FORMAL = MENU_ID_KGPT_BASE + 6;
    private static final int MENU_ID_CASUAL = MENU_ID_KGPT_BASE + 7;
    private static final int MENU_ID_TRANSLATE = MENU_ID_KGPT_BASE + 8;

    private static WeakReference<Context> appContextRef = new WeakReference<>(null);
    private static WeakReference<Context> kgptPackageContextRef = new WeakReference<>(null);
    private static BroadcastReceiver resultReceiver;
    private static volatile boolean receiverRegistered = false;
    private static final android.os.Handler MAIN_HANDLER = new android.os.Handler(android.os.Looper.getMainLooper());
    private static final java.util.concurrent.ConcurrentHashMap<String, PendingTextRequest> PENDING_REQUESTS =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final long REQUEST_TTL_MS = 2 * 60 * 1000L;

    private static final class PendingTextRequest {
        final WeakReference<TextView> textViewRef;
        final int selStart;
        final int selEnd;
        final String targetPackage;
        final long createdAtMs;

        PendingTextRequest(TextView tv, int selStart, int selEnd, String targetPackage) {
            this.textViewRef = new WeakReference<>(tv);
            this.selStart = selStart;
            this.selEnd = selEnd;
            this.targetPackage = targetPackage;
            this.createdAtMs = System.currentTimeMillis();
        }
    }

    public static void hook(HookManager hookManager, ClassLoader classLoader) {
        log("TextSelectionHook initializing...");

        hookActionModeCallback(hookManager);
        hookTextViewSelection(hookManager);
    }

    private static void hookActionModeCallback(HookManager hookManager) {
        try {
            hookManager.hook(
                    Activity.class,
                    "onActionModeStarted",
                    new Class<?>[]{ActionMode.class},
                    MethodHook.after(param -> {
                        if (!isEnabled()) return;

                        Activity activity = (Activity) param.getThisObject();
                        ActionMode mode = (ActionMode) param.getArgs()[0];
                        if (mode == null) return;

                        appContextRef = new WeakReference<>(activity.getApplicationContext());

                        // Inject for BOTH floating and primary action modes —
                        // many editors use the primary type, which previously
                        // never received the items.
                        if (mode.getType() == ActionMode.TYPE_FLOATING
                                || mode.getType() == ActionMode.TYPE_PRIMARY) {
                            log("ActionMode started (type=" + mode.getType() + "), adding KGPT actions");
                            addKGPTMenuItems(mode, activity);
                        }
                    })
            );
            log("Hooked Activity.onActionModeStarted");
        } catch (Throwable t) {
            log("Failed to hook Activity.onActionModeStarted: " + t.getMessage());
        }
    }

    private static void hookTextViewSelection(HookManager hookManager) {
        try {
            hookManager.hook(
                    TextView.class,
                    "onTextContextMenuItem",
                    new Class<?>[]{int.class},
                    MethodHook.before(param -> {
                        int id = (int) param.getArgs()[0];
                        TextView textView = (TextView) param.getThisObject();

                        if (id >= MENU_ID_KGPT_BASE && id <= MENU_ID_TRANSLATE) {
                            handleKGPTAction(textView, id);
                            param.setResult(true);
                        }
                    })
            );
            log("Hooked TextView.onTextContextMenuItem");
        } catch (Throwable t) {
            log("Failed to hook TextView.onTextContextMenuItem: " + t.getMessage());
        }
    }

    private static void addKGPTMenuItems(ActionMode mode, Activity activity) {
        try {
            Menu menu = mode.getMenu();
            if (menu == null) return;

            Context labelCtx = getKgptPackageContext(activity);
            java.util.List<TextAction> actions = getConfiguredTextActions();
            int order = 100;
            for (TextAction action : actions) {
                int menuId = actionToMenuId(action);
                if (menuId == -1) continue;
                String title = getLocalizedActionLabel(labelCtx, action);
                menu.add(Menu.NONE, menuId, order++, title);
            }

            // Force the mode to re-render its menu; without this, items added
            // after the floating popup was measured may not show up (the
            // random "first time works, then never" behavior).
            try {
                mode.invalidate();
            } catch (Throwable t) {
                log("ActionMode.invalidate warning: " + t.getMessage());
            }

            log("Added KGPT menu items");
        } catch (Throwable t) {
            log("Failed to add menu items: " + t.getMessage());
        }
    }

    private static Context getKgptPackageContext(Context hostContext) {
        Context cached = kgptPackageContextRef.get();
        if (cached != null) return cached;
        if (hostContext == null) return null;
        try {
            Context appCtx = hostContext.getApplicationContext();
            Context base = appCtx != null ? appCtx : hostContext;
            Context kgptCtx = base.createPackageContext("tn.eluea.kgpt", Context.CONTEXT_IGNORE_SECURITY);
            kgptPackageContextRef = new WeakReference<>(kgptCtx);
            return kgptCtx;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static java.util.List<TextAction> getConfiguredTextActions() {
        java.util.List<TextAction> defaults = java.util.Arrays.asList(
                TextAction.REPHRASE,
                TextAction.FIX_ERRORS,
                TextAction.IMPROVE,
                TextAction.EXPAND,
                TextAction.SHORTEN,
                TextAction.FORMAL,
                TextAction.CASUAL,
                TextAction.TRANSLATE
        );
        try {
            String rawJson = XposedConfigReader.getString("text_actions_list", null);
            if (rawJson == null || rawJson.trim().isEmpty()) {
                return defaults;
            }
            org.json.JSONArray arr = new org.json.JSONArray(rawJson);
            java.util.Set<TextAction> configured = new java.util.HashSet<>();
            for (int i = 0; i < arr.length(); i++) {
                try {
                    configured.add(TextAction.valueOf(arr.getString(i)));
                } catch (IllegalArgumentException ignored) {
                }
            }
            java.util.List<TextAction> ordered = new java.util.ArrayList<>();
            for (TextAction candidate : defaults) {
                if (configured.contains(candidate)) {
                    ordered.add(candidate);
                }
            }
            return ordered.isEmpty() ? defaults : ordered;
        } catch (Throwable t) {
            return defaults;
        }
    }

    private static int actionToMenuId(TextAction action) {
        if (action == null) return -1;
        switch (action) {
            case REPHRASE: return MENU_ID_REPHRASE;
            case FIX_ERRORS: return MENU_ID_FIX;
            case IMPROVE: return MENU_ID_IMPROVE;
            case EXPAND: return MENU_ID_EXPAND;
            case SHORTEN: return MENU_ID_SHORTEN;
            case FORMAL: return MENU_ID_FORMAL;
            case CASUAL: return MENU_ID_CASUAL;
            case TRANSLATE: return MENU_ID_TRANSLATE;
            default: return -1;
        }
    }

    private static String getLocalizedActionLabel(Context kgptContext, TextAction action) {
        if (kgptContext != null) {
            try {
                String resLabel = kgptContext.getString(action.labelRes);
                if (resLabel != null && !resLabel.trim().isEmpty()) {
                    return resLabel;
                }
            } catch (Throwable ignored) {
            }
        }
        switch (action) {
            case REPHRASE: return "Rephrase";
            case FIX_ERRORS: return "Fix Errors";
            case IMPROVE: return "Improve";
            case EXPAND: return "Expand";
            case SHORTEN: return "Shorten";
            case FORMAL: return "Formal";
            case CASUAL: return "Casual";
            case TRANSLATE: return "Translate";
            default: return action.name();
        }
    }

    private static void handleKGPTAction(TextView textView, int menuId) {
        int start = textView.getSelectionStart();
        int end = textView.getSelectionEnd();

        if (start < 0 || end < 0 || start == end) {
            log("No text selected");
            return;
        }

        CharSequence text = textView.getText();
        if (text == null) return;

        int selStart = Math.min(start, end);
        int selEnd = Math.max(start, end);
        String selectedText = text.subSequence(selStart, selEnd).toString();
        if (selectedText.isEmpty()) return;

        TextAction action = menuIdToAction(menuId);
        if (action == null) return;

        Context context = textView.getContext();
        String targetPackage = context.getPackageName();
        String token = java.util.UUID.randomUUID().toString();
        pruneExpiredRequests();
        PENDING_REQUESTS.put(token, new PendingTextRequest(textView, selStart, selEnd, targetPackage));

        registerResultReceiver(context);
        launchTextAction(context, action, selectedText, targetPackage, token);
    }

    private static void pruneExpiredRequests() {
        long now = System.currentTimeMillis();
        java.util.Iterator<java.util.Map.Entry<String, PendingTextRequest>> it =
                PENDING_REQUESTS.entrySet().iterator();
        while (it.hasNext()) {
            PendingTextRequest req = it.next().getValue();
            if (req == null || (now - req.createdAtMs) > REQUEST_TTL_MS || req.textViewRef.get() == null) {
                it.remove();
            }
        }
        while (PENDING_REQUESTS.size() > 16) {
            java.util.Iterator<String> keyIt = PENDING_REQUESTS.keySet().iterator();
            if (keyIt.hasNext()) {
                PENDING_REQUESTS.remove(keyIt.next());
            } else {
                break;
            }
        }
    }

    private static TextAction menuIdToAction(int menuId) {
        switch (menuId) {
            case MENU_ID_REPHRASE: return TextAction.REPHRASE;
            case MENU_ID_FIX: return TextAction.FIX_ERRORS;
            case MENU_ID_IMPROVE: return TextAction.IMPROVE;
            case MENU_ID_EXPAND: return TextAction.EXPAND;
            case MENU_ID_SHORTEN: return TextAction.SHORTEN;
            case MENU_ID_FORMAL: return TextAction.FORMAL;
            case MENU_ID_CASUAL: return TextAction.CASUAL;
            case MENU_ID_TRANSLATE: return TextAction.TRANSLATE;
            default: return null;
        }
    }

    private static void launchTextAction(Context context, TextAction action,
                                         String selectedText, String targetPackage, String requestToken) {
        try {
            Intent intent = new Intent("tn.eluea.kgpt.TEXT_ACTION_REQUEST");
            intent.putExtra("action", action.name());
            intent.putExtra("text", selectedText);
            intent.putExtra("target_package", targetPackage);
            intent.putExtra("request_token", requestToken);
            intent.setPackage("tn.eluea.kgpt");
            context.sendBroadcast(intent);

            log("Sent text action request: " + action.name());
        } catch (Throwable t) {
            PENDING_REQUESTS.remove(requestToken);
            log("Failed to send text action: " + t.getMessage());
        }
    }

    private static synchronized void registerResultReceiver(Context context) {
        if (receiverRegistered || context == null) return;

        Context regCtx = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        appContextRef = new WeakReference<>(regCtx);

        try {
            resultReceiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context ctx, Intent intent) {
                    if (intent == null || !"tn.eluea.kgpt.TEXT_ACTION_RESPONSE".equals(intent.getAction())) {
                        return;
                    }
                    // Verify echoed per-request token to prevent cross-request mixups and spoofed commits
                    String token = intent.getStringExtra("request_token");
                    if (token == null) return;
                    PendingTextRequest req = PENDING_REQUESTS.remove(token);
                    if (req == null) return;

                    String tgt = intent.getStringExtra("target_package");
                    String myPkg = ctx != null ? ctx.getPackageName() : req.targetPackage;
                    if (tgt != null && myPkg != null && !tgt.equals(myPkg)) return;

                    String result = intent.getStringExtra("result");
                    if (result != null && req.textViewRef.get() != null) {
                        replaceSelectedText(req, result);
                    }
                }
            };

            IntentFilter filter = new IntentFilter("tn.eluea.kgpt.TEXT_ACTION_RESPONSE");
            androidx.core.content.ContextCompat.registerReceiver(
                    regCtx, resultReceiver, filter, androidx.core.content.ContextCompat.RECEIVER_EXPORTED);
            receiverRegistered = true;
            log("Result receiver registered on ApplicationContext");
        } catch (Throwable t) {
            log("Failed to register receiver: " + t.getMessage());
        }
    }

    private static void replaceSelectedText(PendingTextRequest req, String newText) {
        TextView textView = req.textViewRef.get();
        if (textView == null) return;

        MAIN_HANDLER.post(() -> {
            try {
                TextView currentTv = req.textViewRef.get();
                if (currentTv == null) return;

                // Prefer offsets captured when the action was requested
                int start = req.selStart;
                int end = req.selEnd;
                if (start < 0 || end < 0) {
                    start = currentTv.getSelectionStart();
                    end = currentTv.getSelectionEnd();
                }

                if (start >= 0 && end >= 0 && start != end) {
                    CharSequence text = currentTv.getText();
                    if (text instanceof android.text.Editable) {
                        int safeStart = Math.max(0, Math.min(Math.min(start, end), text.length()));
                        int safeEnd = Math.max(safeStart, Math.min(Math.max(start, end), text.length()));
                        ((android.text.Editable) text).replace(safeStart, safeEnd, newText);
                        log("Replaced text successfully");
                    }
                }
            } catch (Throwable t) {
                log("Failed to replace text: " + t.getMessage());
            }
        });
    }

    private static boolean isEnabled() {
        return XposedConfigReader.getBoolean(PREF_TEXT_ACTIONS_ENABLED, false);
    }

    private static void log(String message) {
        Log.d(TAG, message);
    }
}

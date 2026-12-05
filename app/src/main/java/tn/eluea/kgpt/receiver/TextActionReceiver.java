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
package tn.eluea.kgpt.receiver;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import tn.eluea.kgpt.features.textactions.domain.TextAction;
import tn.eluea.kgpt.features.textactions.TextActionPrompts;
import tn.eluea.kgpt.llm.GenerativeAIController;
import tn.eluea.kgpt.listener.GenerativeAIListener;

/**
 * Receives text action requests from hooked apps and processes them with AI.
 */
public class TextActionReceiver extends BroadcastReceiver implements GenerativeAIListener {

    private static final String TAG = "KGPT_TextActionReceiver";
    public static final String ACTION_REQUEST = "tn.eluea.kgpt.TEXT_ACTION_REQUEST";
    public static final String ACTION_RESPONSE = "tn.eluea.kgpt.TEXT_ACTION_RESPONSE";

    private Context context;
    private StringBuilder responseBuilder;
    private PendingResult pendingResult;
    private String responseTargetPackage;
    private String responseRequestToken;

    @Override
    public void onReceive(Context context, Intent intent) {
        if (!ACTION_REQUEST.equals(intent.getAction()))
            return;

        // Keep the (background) KGPT process alive for the whole AI round-trip.
        // Without this, Android could kill the process right after onReceive
        // returns, so the in-place replacement never arrived and the user had
        // to fall back to opening the app manually.
        pendingResult = goAsync();
        this.context = context != null ? context.getApplicationContext() : null;

        String actionName = intent.getStringExtra("action");
        String text = intent.getStringExtra("text");
        String targetPackage = intent.getStringExtra("target_package");
        String requestToken = intent.getStringExtra("request_token");
        // Hardening: cap input (any app can send this exported broadcast; a
        // forged megabyte request would burn AI tokens and memory).
        if (text != null && text.length() > 20_000) {
            text = text.substring(0, 20_000);
        }

        if (actionName == null || text == null || text.isEmpty()) {
            Log.w(TAG, "Invalid text action request");
            finishPending();
            return;
        }
        final TextAction action;
        try {
            action = TextAction.valueOf(actionName);
        } catch (IllegalArgumentException e) {
            Log.w(TAG, "Rejected unknown action: " + actionName);
            finishPending();
            return;
        }

        Log.d(TAG, "Received text action request: " + actionName);

        try {
            processTextAction(action, text, targetPackage, requestToken);
        } catch (Exception e) {
            Log.e(TAG, "Failed to dispatch text action: " + actionName, e);
            finishPending();
        }
    }

    private void processTextAction(TextAction action, String text, String targetPackage, String requestToken) {
        responseBuilder = new StringBuilder();

        // Get prompts for this action
        String systemMessage = TextActionPrompts.getSystemMessage(action, context);
        String prompt = TextActionPrompts.buildPrompt(action, text);

        // Create AI controller and generate response
        GenerativeAIController aiController = new GenerativeAIController();
        aiController.addListener(this);
        responseTargetPackage = targetPackage;
        responseRequestToken = requestToken;

        // Run in shared bounded background IO pool
        tn.eluea.kgpt.util.AppExecutors.io().execute(() -> {
            try {
                aiController.generateResponse(prompt, systemMessage);
            } catch (Throwable t) {
                Log.e(TAG, "AI text action execution failed", t);
                sendResponse("[Error: " + (t.getMessage() != null ? t.getMessage() : "Failed") + "]");
            }
        });
    }

    @Override
    public void onAIPrepare() {
        Log.d(TAG, "AI preparing...");
    }

    @Override
    public void onAINext(String chunk) {
        responseBuilder.append(chunk);
    }

    @Override
    public void onAIError(Throwable t) {
        Log.e(TAG, "AI error: " + t.getMessage());
        sendResponse("[Error: " + t.getMessage() + "]");
    }

    @Override
    public void onAIComplete() {
        String result = responseBuilder.toString();
        Log.d(TAG, "AI complete, result length: " + result.length());
        sendResponse(result);
    }

    private void sendResponse(String result) {
        if (context == null) {
            finishPending();
            return;
        }

        // NOTE: keep this broadcast IMPLICIT — the listener is a dynamic
        // receiver registered inside the HOOKED app process; pinning the
        // package would route it back to KGPT and never deliver.
        Intent responseIntent = new Intent(ACTION_RESPONSE);
        responseIntent.putExtra("result", result);
        if (responseTargetPackage != null) {
            responseIntent.putExtra("target_package", responseTargetPackage);
        }
        if (responseRequestToken != null) {
            responseIntent.putExtra("request_token", responseRequestToken);
        }
        context.sendBroadcast(responseIntent);

        Log.d(TAG, "Sent response broadcast");
        finishPending();
    }

    private void finishPending() {
        if (pendingResult != null) {
            try {
                pendingResult.finish();
            } catch (Throwable t) {
                Log.w(TAG, "PendingResult.finish error: " + t.getMessage());
            }
            pendingResult = null;
        }
    }
}

/*
 * Copyright (c) 2025-2026 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.llm.internet;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.util.Log;

import androidx.core.content.ContextCompat;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashMap;
import java.util.List;

import tn.eluea.kgpt.core.network.InternetService;
import tn.eluea.kgpt.llm.service.ExternalInternetProvider;
import tn.eluea.kgpt.llm.service.InternetRequestListener;

/**
 * Resilient dual-path HTTP transport for hooked keyboards and host apps:
 *
 * 1. If the current process holds {@code android.permission.INTERNET}, attempts
 *    direct low-latency HTTPS first (avoiding Android 11+ package-visibility and
 *    OEM background-service bind restrictions).
 * 2. If the current process lacks {@code INTERNET} permission (e.g., offline keyboards
 *    like HeliBoard / FlorisBoard / Fossify) OR if a firewall/network policy blocks
 *    direct socket access in the keyboard process, seamlessly routes the request
 *    through KGPT's exported {@link ExternalInternetProvider} IPC bridge.
 */
public class SmartInternetProvider implements InternetProvider {
    private static final String TAG = "KGPT_SmartNet";

    private final Context context;
    private final SimpleInternetProvider directProvider = new SimpleInternetProvider();
    private final ExternalInternetProvider externalProvider;
    private volatile boolean allowExternalFallback;

    public SmartInternetProvider(Context context, boolean allowExternalFallback) {
        this.context = context;
        this.allowExternalFallback = allowExternalFallback;
        this.externalProvider = context != null ? new ExternalInternetProvider(context) : null;
    }

    public void setAllowExternalFallback(boolean allowExternalFallback) {
        this.allowExternalFallback = allowExternalFallback;
    }

    private boolean hasDirectInternetPermission() {
        if (context == null) {
            return true;
        }
        try {
            return ContextCompat.checkSelfPermission(context, Manifest.permission.INTERNET)
                    == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable ignored) {
            return true;
        }
    }

    @Override
    public InputStream sendRequest(HttpURLConnection con, String body, InternetRequestListener irl) throws IOException {
        URL url = con.getURL();
        String method = con.getRequestMethod();
        HashMap<String, List<String>> savedHeaders = InternetService.extractHeaders(con);

        if (hasDirectInternetPermission()) {
            try {
                return directProvider.sendRequest(con, body, irl);
            } catch (SecurityException | IOException directErr) {
                if (!allowExternalFallback || externalProvider == null) {
                    throw (directErr instanceof IOException) ? (IOException) directErr : new IOException(directErr);
                }
                Log.w(TAG, "Direct HTTPS blocked in host process (" + directErr.getClass().getSimpleName()
                        + ": " + directErr.getMessage() + ") — falling back to KGPT InternetService proxy");
                HttpURLConnection clonedCon = (HttpURLConnection) url.openConnection();
                clonedCon.setRequestMethod(method);
                InternetService.applyHeaders(savedHeaders, clonedCon);
                return externalProvider.sendRequest(clonedCon, body, irl);
            }
        }

        if (externalProvider != null) {
            return externalProvider.sendRequest(con, body, irl);
        }

        return directProvider.sendRequest(con, body, irl);
    }
}

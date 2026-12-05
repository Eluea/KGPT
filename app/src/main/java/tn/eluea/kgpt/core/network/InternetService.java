/*
 * Copyright (c) 2025-2026 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.core.network;

import android.app.Service;
import android.content.Intent;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.RemoteException;
import android.util.Log;

import androidx.annotation.NonNull;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

public class InternetService extends Service {
    private static final String TAG = "LSPosed-Bridge";
    public static final int SEND_REQUEST_WHAT = 2608;
    public static final int REQUEST_RESULT_WHAT = 2609;

    private static final ExecutorService REQUEST_EXECUTOR;

    static {
        ThreadPoolExecutor pool = new ThreadPoolExecutor(
                4,
                4,
                30L,
                TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(),
                r -> {
                    Thread t = new Thread(r, "KGPT_NetService");
                    t.setDaemon(true);
                    return t;
                }
        );
        pool.allowCoreThreadTimeOut(true);
        REQUEST_EXECUTOR = pool;
    }

    private final Handler incomingHandler = new Handler(Looper.getMainLooper(), new Handler.Callback() {
        private void handleMessageAsync(Messenger replyMessenger, Bundle requestBundle, int what) {
            if (what != SEND_REQUEST_WHAT || replyMessenger == null || requestBundle == null) {
                return;
            }

            long requestId = requestBundle.getLong("request_id");
            boolean statusSent = false;

            HttpURLConnection con = null;
            try {
                String urlStr = requestBundle.getString("url");
                if (urlStr == null || urlStr.trim().isEmpty()) {
                    sendTransportError(replyMessenger, requestId, "Target URL is null");
                    return;
                }
                URL url = new URL(urlStr);
                HashMap<String, List<String>> headers = new HashMap<>();
                Bundle headersBundle = requestBundle.getBundle("request_headers_bundle");
                if (headersBundle != null) {
                    for (String key : headersBundle.keySet()) {
                        ArrayList<String> vals = headersBundle.getStringArrayList(key);
                        if (key != null && vals != null) {
                            headers.put(key, vals);
                        }
                    }
                }
                String method = requestBundle.getString("request_method");
                String body = requestBundle.getString("request_body");

                String protocol = url.getProtocol() != null ? url.getProtocol().toLowerCase(Locale.ROOT) : "";
                if (!"https".equals(protocol) && !"http".equals(protocol)) {
                    sendTransportError(replyMessenger, requestId, "Unsupported URL scheme: " + protocol);
                    return;
                }

                con = (HttpURLConnection) url.openConnection();
                con.setConnectTimeout(20_000);
                con.setReadTimeout(60_000);

                if (!headers.isEmpty()) {
                    applyHeaders(headers, con);
                }
                if (method != null) {
                    con.setRequestMethod(method);
                }

                if (body != null) {
                    con.setDoOutput(true);
                    byte[] input = body.getBytes(StandardCharsets.UTF_8);
                    try (OutputStream os = con.getOutputStream()) {
                        os.write(input, 0, input.length);
                    }
                }

                int responseCode = con.getResponseCode();
                replyMessenger.send(craftStatusCodeReply(requestId, responseCode));
                statusSent = true;

                InputStream is = (responseCode >= 200 && responseCode < 300)
                        ? con.getInputStream()
                        : con.getErrorStream();

                if (is != null) {
                    try (BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = reader.readLine()) != null) {
                            replyMessenger.send(craftInputStreamReply(requestId, line));
                        }
                    }
                }

                replyMessenger.send(craftCompleteReply(requestId));
            } catch (Throwable t) {
                Log.e(TAG, "Error processing proxied network request", t);
                if (!statusSent) {
                    sendTransportError(replyMessenger, requestId,
                            t.getClass().getSimpleName() + ": " + (t.getMessage() != null ? t.getMessage() : "connection failed"));
                } else {
                    try {
                        replyMessenger.send(craftCompleteReply(requestId));
                    } catch (RemoteException ignored) {
                    }
                }
            } finally {
                if (con != null) {
                    try {
                        con.disconnect();
                    } catch (Throwable ignored) {
                    }
                }
            }
        }

        @Override
        public boolean handleMessage(@NonNull Message msg) {
            Messenger messenger = msg.replyTo;
            Bundle rawData = msg.getData();
            Bundle data = new Bundle();
            if (rawData != null) {
                data.putAll(rawData);
            }
            int what = msg.what;

            int callingUid = msg.sendingUid > 0 ? msg.sendingUid : Binder.getCallingUid();
            if (!tn.eluea.kgpt.security.CallerSecurityValidator.isAuthorizedForInternetProxy(
                    InternetService.this, callingUid)) {
                Log.w(TAG, "Blocked unauthorized InternetService request from uid=" + callingUid);
                if (messenger != null && data.containsKey("request_id")) {
                    sendTransportError(messenger, data.getLong("request_id"),
                            "Unauthorized caller UID " + callingUid);
                }
                return false;
            }

            REQUEST_EXECUTOR.execute(() -> handleMessageAsync(messenger, data, what));
            return true;
        }
    });

    private final Messenger serviceMessenger = new Messenger(incomingHandler);

    private static void sendTransportError(Messenger replyMessenger, long requestId, String errorMsg) {
        try {
            Message reply = craftReply(requestId, InternetServiceMessageType.STATUS_CODE);
            reply.getData().putInt("status_code", 599);
            reply.getData().putString("transport_error", errorMsg);
            replyMessenger.send(reply);
        } catch (RemoteException ignored) {
        }
    }

    private static Message craftReply(long requestId, InternetServiceMessageType type) {
        Message reply = Message.obtain(null, REQUEST_RESULT_WHAT);
        Bundle data = new Bundle();
        data.putLong("request_id", requestId);
        data.putString("message_type_name", type.name());
        reply.setData(data);
        return reply;
    }

    private static Message craftStatusCodeReply(long requestId, int statusCode) {
        Message reply = craftReply(requestId, InternetServiceMessageType.STATUS_CODE);
        reply.getData().putInt("status_code", statusCode);
        return reply;
    }

    private static Message craftInputStreamReply(long requestId, String chunk) {
        Message reply = craftReply(requestId, InternetServiceMessageType.INPUT_STREAM);
        reply.getData().putString("inputstream_chunk", chunk);
        return reply;
    }

    private static Message craftCompleteReply(long requestId) {
        return craftReply(requestId, InternetServiceMessageType.COMPLETE);
    }

    @Override
    public IBinder onBind(Intent intent) {
        return serviceMessenger.getBinder();
    }

    public static HashMap<String, List<String>> extractHeaders(URLConnection conn) {
        HashMap<String, List<String>> headers = new HashMap<>();
        for (Map.Entry<String, List<String>> entry : conn.getRequestProperties().entrySet()) {
            String key = entry.getKey();
            if (key != null) {
                headers.put(key, new ArrayList<>(entry.getValue()));
            }
        }
        return headers;
    }

    public static void applyHeaders(Map<String, List<String>> headers, URLConnection conn) {
        for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
            for (String value : entry.getValue()) {
                conn.addRequestProperty(entry.getKey(), value);
            }
        }
    }
}

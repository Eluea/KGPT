/*
 * Copyright (c) 2025-2026 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.llm.service;

import android.content.Context;
import android.os.Bundle;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import tn.eluea.kgpt.MainHook;
import tn.eluea.kgpt.core.network.InternetService;
import tn.eluea.kgpt.core.network.InternetServiceMessageType;
import tn.eluea.kgpt.llm.internet.InternetProvider;

public class ExternalInternetProvider extends AbstractServiceClient implements InternetProvider {
    private static final long STATUS_TIMEOUT_MS = 45_000L;

    private final AtomicLong requestIdGen = new AtomicLong(0L);
    private final Map<Long, InternetRequestSubscriber> listeners = new ConcurrentHashMap<>();
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "KGPT_ExtStreamWorker");
        t.setDaemon(true);
        return t;
    });
    private final ConcurrentLinkedQueue<Bundle> incomingPayloads = new ConcurrentLinkedQueue<>();
    private final AtomicBoolean handlerRunning = new AtomicBoolean(false);

    public ExternalInternetProvider(Context context) {
        super(context,
                "tn.eluea.kgpt.INTERNET_SERVICE",
                "tn.eluea.kgpt",
                "tn.eluea.kgpt.core.network.InternetService");
    }

    @Override
    protected void onServiceUnavailable() {
        failAllPending(new IOException("KGPT internet service unavailable"));
        synchronized (messageQueue) {
            messageQueue.clear();
        }
    }

    private void failAllPending(Throwable reason) {
        if (listeners.isEmpty()) return;
        List<InternetRequestSubscriber> pending = new ArrayList<>(listeners.values());
        listeners.clear();
        for (InternetRequestSubscriber irs : pending) {
            if (irs.statusDeadline != null) {
                BRIDGE_HANDLER.removeCallbacks(irs.statusDeadline);
                irs.statusDeadline = null;
            }
            try {
                irs.irl.onRequestError(reason);
            } catch (Throwable ignored) {
            }
            disposeIrs(irs);
        }
    }

    @Override
    public InputStream sendRequest(HttpURLConnection con, String body, InternetRequestListener irl) throws IOException {
        final long reqId = requestIdGen.incrementAndGet();

        URL url = con.getURL();
        HashMap<String, List<String>> headers = InternetService.extractHeaders(con);
        String requestMethod = con.getRequestMethod();

        Bundle requestBundle = new Bundle();
        requestBundle.putLong("request_id", reqId);
        requestBundle.putString("url", url != null ? url.toString() : null);
        Bundle headersBundle = new Bundle();
        if (headers != null) {
            for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null) {
                    headersBundle.putStringArrayList(entry.getKey(), new ArrayList<>(entry.getValue()));
                }
            }
        }
        requestBundle.putBundle("request_headers_bundle", headersBundle);
        requestBundle.putString("request_method", requestMethod);
        requestBundle.putString("request_body", body);

        InternetRequestSubscriber subscriber = new InternetRequestSubscriber(irl);
        Runnable statusTimeoutTask = () -> {
            InternetRequestSubscriber removed = listeners.remove(reqId);
            if (removed == null) return;
            try {
                irl.onRequestError(new IOException("KGPT internet proxy: request timed out"));
            } catch (Throwable ignored) {
            }
            disposeIrs(removed);
        };
        subscriber.statusDeadline = statusTimeoutTask;
        listeners.put(reqId, subscriber);
        BRIDGE_HANDLER.postDelayed(statusTimeoutTask, STATUS_TIMEOUT_MS);

        sendMessage(requestBundle, InternetService.SEND_REQUEST_WHAT);
        return subscriber.is;
    }

    private void drainIncomingPayloads() {
        try {
            Bundle message;
            while ((message = incomingPayloads.poll()) != null) {
                handleServiceMessage(message, message.getInt("what"));
            }
        } finally {
            handlerRunning.set(false);
            if (!incomingPayloads.isEmpty() && handlerRunning.compareAndSet(false, true)) {
                executor.execute(this::drainIncomingPayloads);
            }
        }
    }

    private void handleServiceMessage(Bundle message, int what) {
        if (what != InternetService.REQUEST_RESULT_WHAT || !message.containsKey("request_id")) {
            return;
        }
        long requestId = message.getLong("request_id");
        InternetRequestSubscriber irs = listeners.get(requestId);
        if (irs == null) {
            return;
        }
        String typeName = message.getString("message_type_name");
        if (typeName == null) {
            return;
        }
        final InternetServiceMessageType responseType;
        try {
            responseType = InternetServiceMessageType.valueOf(typeName);
        } catch (IllegalArgumentException ignored) {
            return;
        }

        switch (responseType) {
            case STATUS_CODE:
                int statusCode = message.getInt("status_code");
                if (irs.statusDeadline != null) {
                    BRIDGE_HANDLER.removeCallbacks(irs.statusDeadline);
                    irs.statusDeadline = null;
                }
                if (statusCode == 599) {
                    String transportErr = message.getString("transport_error", "Network connection error");
                    listeners.remove(requestId);
                    irs.irl.onRequestError(new IOException(transportErr));
                    disposeIrs(irs);
                } else {
                    irs.irl.onRequestStatusCode(statusCode);
                }
                break;
            case INPUT_STREAM:
                String chunk = message.getString("inputstream_chunk");
                if (chunk != null) {
                    handleInputStreamChunk(chunk, irs);
                }
                break;
            case COMPLETE:
                listeners.remove(requestId);
                irs.irl.onRequestComplete();
                disposeOnlyOutput(irs);
                break;
            default:
                break;
        }
    }

    @Override
    protected void onServiceMessage(Bundle message, int what) {
        message.putInt("what", what);
        incomingPayloads.add(message);
        if (handlerRunning.compareAndSet(false, true)) {
            executor.execute(this::drainIncomingPayloads);
        }
    }

    private void disposeOnlyOutput(InternetRequestSubscriber irs) {
        try {
            if (irs.os != null) {
                irs.os.close();
                irs.os = null;
            }
        } catch (IOException e) {
            MainHook.log(e);
        }
    }

    private void disposeIrs(InternetRequestSubscriber irs) {
        try {
            if (irs.os != null) {
                irs.os.close();
                irs.os = null;
            }
            if (irs.is != null) {
                irs.is.close();
                irs.is = null;
            }
        } catch (IOException e) {
            MainHook.log(e);
        }
    }

    private void handleInputStreamChunk(String chunk, InternetRequestSubscriber irs) {
        try {
            if (irs.os != null) {
                irs.os.write((chunk + System.lineSeparator()).getBytes(StandardCharsets.UTF_8));
                irs.os.flush();
            }
        } catch (IOException e) {
            MainHook.log(e);
        }
    }

    private static class InternetRequestSubscriber {
        public final InternetRequestListener irl;
        public InputStream is;
        public OutputStream os;
        public Runnable statusDeadline;

        private InternetRequestSubscriber(InternetRequestListener irl) throws IOException {
            this.irl = irl;
            PipedInputStream pipedInputStream = new PipedInputStream(65536);
            this.is = pipedInputStream;
            this.os = new PipedOutputStream(pipedInputStream);
        }
    }
}

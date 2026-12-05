/*
 * Copyright (c) 2025-2026 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.llm.internet;

import android.util.Log;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import tn.eluea.kgpt.llm.service.InternetRequestListener;

public class SimpleInternetProvider implements InternetProvider {
    private static final String TAG = "KGPT_SimpleInternet";
    private final ExecutorService executor = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "KGPT_DirectHttpStream");
        t.setDaemon(true);
        return t;
    });

    @Override
    public InputStream sendRequest(HttpURLConnection con, String body, InternetRequestListener irl) throws IOException {
        Log.d(TAG, "Sending direct HTTPS request to " + con.getURL());

        try {
            con.setConnectTimeout(20_000);
            con.setReadTimeout(60_000);

            if (body != null) {
                con.setDoOutput(true);
                byte[] input = body.getBytes(StandardCharsets.UTF_8);
                try (OutputStream os = con.getOutputStream()) {
                    os.write(input, 0, input.length);
                }
            }

            int responseCode = con.getResponseCode();
            Log.d(TAG, "Direct HTTPS response code = " + responseCode);
            irl.onRequestStatusCode(responseCode);

            PipedInputStream inputStream = new PipedInputStream(65536);
            PipedOutputStream outputStream = new PipedOutputStream(inputStream);

            final InputStream responseStream = (responseCode >= 200 && responseCode < 300)
                    ? con.getInputStream()
                    : con.getErrorStream();

            executor.execute(() -> {
                try {
                    if (responseStream != null) {
                        try (BufferedReader reader = new BufferedReader(
                                new InputStreamReader(responseStream, StandardCharsets.UTF_8))) {
                            String line;
                            while ((line = reader.readLine()) != null) {
                                outputStream.write((line + System.lineSeparator()).getBytes(StandardCharsets.UTF_8));
                                outputStream.flush();
                            }
                        }
                    }
                } catch (IOException e) {
                    Log.e(TAG, "Error streaming response: " + e.getMessage());
                } finally {
                    try {
                        outputStream.close();
                    } catch (IOException ignored) {
                    }
                    try {
                        con.disconnect();
                    } catch (Throwable ignored) {
                    }
                    irl.onRequestComplete();
                }
            });

            return inputStream;
        } catch (IOException | RuntimeException | Error t) {
            try {
                con.disconnect();
            } catch (Throwable ignored) {
            }
            throw t;
        }
    }
}

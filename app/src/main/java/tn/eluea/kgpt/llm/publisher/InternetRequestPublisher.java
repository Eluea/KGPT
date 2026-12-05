/*
 * Copyright (c) 2025-2026 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.llm.publisher;

import android.util.Log;

import org.reactivestreams.Publisher;
import org.reactivestreams.Subscriber;
import org.reactivestreams.Subscription;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import tn.eluea.kgpt.llm.service.InternetRequestListener;

public class InternetRequestPublisher implements
        Publisher<String>, InternetRequestListener {
    private static final String TAG = "KGPT_InternetPub";
    private static final long RESPONSE_TIMEOUT_MS = 60_000L;

    private final AtomicInteger mStatusCode = new AtomicInteger(-1);
    private final AtomicReference<Throwable> mFatalError = new AtomicReference<>(null);
    private volatile boolean mCancelled = false;
    private final Object mLock = new Object();
    private final Callback mOnStatusCodeSuccess;
    private final Callback mOnStatusCodeError;
    private InputStream mInputStream = null;

    public InternetRequestPublisher(Callback onStatusCodeSuccess,
                                    Callback onStatusCodeError) {
        mOnStatusCodeSuccess = onStatusCodeSuccess;
        mOnStatusCodeError = onStatusCodeError;
    }

    @Override
    public void subscribe(Subscriber<? super String> subscriber) {
        subscriber.onSubscribe(new Subscription() {
            @Override
            public void request(long n) {
                if (n <= 0) {
                    subscriber.onError(new IllegalArgumentException("Demand must be positive"));
                    return;
                }

                long deadline = System.currentTimeMillis() + RESPONSE_TIMEOUT_MS;
                synchronized (mLock) {
                    while (mStatusCode.get() == -1 && mFatalError.get() == null && !mCancelled) {
                        long remaining = deadline - System.currentTimeMillis();
                        if (remaining <= 0) {
                            Log.e(TAG, "Timed out waiting for HTTP status");
                            subscriber.onError(new IOException("KGPT internet proxy: timed out waiting for response"));
                            return;
                        }
                        try {
                            mLock.wait(Math.min(remaining, 5_000L));
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            break;
                        }
                    }
                    Throwable fatal = mFatalError.get();
                    if (fatal != null) {
                        subscriber.onError(fatal);
                        return;
                    }
                    if (mCancelled) {
                        return;
                    }
                }

                int code = mStatusCode.get();
                Log.d(TAG, "Received status code " + code);
                boolean hasError = false;
                InputStream stream = mInputStream != null
                        ? mInputStream
                        : new ByteArrayInputStream(new byte[0]);
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                    if (code >= 200 && code < 300) {
                        mOnStatusCodeSuccess.callback(subscriber, reader);
                    } else {
                        mOnStatusCodeError.callback(subscriber, reader);
                    }
                } catch (Throwable t) {
                    Log.e(TAG, "Error", t);
                    hasError = true;
                    subscriber.onError(t);
                }

                if (!hasError) {
                    subscriber.onComplete();
                }
            }

            @Override
            public void cancel() {
                mCancelled = true;
                InputStream streamToClose = mInputStream;
                if (streamToClose != null) {
                    try {
                        streamToClose.close();
                    } catch (IOException ignored) {
                    }
                }
                synchronized (mLock) {
                    mLock.notifyAll();
                }
            }
        });
    }

    @Override
    public void onRequestStatusCode(int code) {
        synchronized (mLock) {
            mStatusCode.set(code);
            mLock.notifyAll();
        }
    }

    @Override
    public void onRequestComplete() {
    }

    @Override
    public void onRequestError(Throwable t) {
        mFatalError.set(t);
        synchronized (mLock) {
            mLock.notifyAll();
        }
    }

    public void setInputStream(InputStream inputStream) {
        mInputStream = inputStream;
    }

    public interface Callback {
        void callback(Subscriber<? super String> subscriber, BufferedReader reader) throws Throwable;
    }
}

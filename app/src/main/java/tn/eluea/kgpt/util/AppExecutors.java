/*
 * KGPT - AI in your keyboard
 * Copyright (C) 2024-2025 Amr Aldeeb @Eluea
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package tn.eluea.kgpt.util;

import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Shared bounded daemon executors for short-lived background I/O and UI posting.
 * Threads automatically reclaim after 30 seconds of idle time so idle pools do not
 * hold permanent OS threads across Process lifecycles.
 */
public final class AppExecutors {

    private static volatile Handler mainHandlerInstance;
    private static final AtomicInteger THREAD_SEQ = new AtomicInteger(1);

    private static final ThreadPoolExecutor IO_EXECUTOR;

    static {
        ThreadPoolExecutor pool = new ThreadPoolExecutor(
                4,
                4,
                30L,
                TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(),
                r -> {
                    Thread t = new Thread(r, "KGPT_IO_" + THREAD_SEQ.getAndIncrement());
                    t.setDaemon(true);
                    return t;
                }
        );
        pool.allowCoreThreadTimeOut(true);
        IO_EXECUTOR = pool;
    }

    private AppExecutors() {
    }

    public static ExecutorService io() {
        return IO_EXECUTOR;
    }

    public static Handler mainHandler() {
        Handler h = mainHandlerInstance;
        if (h == null) {
            synchronized (AppExecutors.class) {
                h = mainHandlerInstance;
                if (h == null) {
                    h = new Handler(Looper.getMainLooper());
                    mainHandlerInstance = h;
                }
            }
        }
        return h;
    }

    public static void postMain(Runnable runnable) {
        if (runnable == null) return;
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runnable.run();
        } else {
            mainHandler().post(runnable);
        }
    }
}

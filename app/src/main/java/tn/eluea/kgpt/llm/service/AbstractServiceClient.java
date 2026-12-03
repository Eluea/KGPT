/*
 * Copyright (c) 2025-2026 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.llm.service;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Message;
import android.os.Messenger;
import android.os.RemoteException;

import java.util.LinkedList;
import java.util.Queue;

import tn.eluea.kgpt.MainHook;

/**
 * Deadlock-free IPC Messenger client.
 *
 * Uses a dedicated background {@link HandlerThread} for incoming Binder replies
 * and timeouts so waiting on a response can NEVER starve {@code Looper.getMainLooper()}.
 */
public abstract class AbstractServiceClient {
    private static final HandlerThread BRIDGE_THREAD;
    protected static final Handler BRIDGE_HANDLER;

    static {
        BRIDGE_THREAD = new HandlerThread("KGPT_ServiceBridge");
        BRIDGE_THREAD.setDaemon(true);
        BRIDGE_THREAD.start();
        BRIDGE_HANDLER = new Handler(BRIDGE_THREAD.getLooper());
    }

    private volatile Messenger serviceMessenger = null;
    private volatile boolean bound = false;
    private volatile boolean connecting = false;
    private final Object queueLock = new Object();
    public final Queue<Bundle> messageQueue = new LinkedList<>();

    private final Context context;
    private final String intentAction;
    private final String intentPackage;
    private final String serviceClassName;

    private final Messenger incomingMessenger = new Messenger(new Handler(BRIDGE_THREAD.getLooper(), msg -> {
        Bundle copy = new Bundle();
        if (msg.getData() != null) {
            copy.putAll(msg.getData());
        }
        onServiceMessage(copy, msg.what);
        return true;
    }));

    private final Runnable connectWatchdog = () -> {
        if (connecting && !bound) {
            connecting = false;
            MainHook.log("InternetService bind timed out — failing pending requests");
            onServiceUnavailable();
        }
    };

    private final ServiceConnection connection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName className, IBinder service) {
            BRIDGE_HANDLER.removeCallbacks(connectWatchdog);
            connecting = false;

            if (service == null) {
                bound = false;
                onServiceUnavailable();
                return;
            }

            serviceMessenger = new Messenger(service);
            bound = true;
            MainHook.log("Connected to InternetService");

            try {
                service.linkToDeath(() -> {
                    MainHook.log("InternetService binder died");
                    serviceMessenger = null;
                    bound = false;
                    connecting = false;
                    onServiceUnavailable();
                }, 0);
            } catch (Throwable t) {
                MainHook.log("linkToDeath failed: " + t.getMessage());
            }

            flushPendingQueue();
        }

        @Override
        public void onServiceDisconnected(ComponentName arg0) {
            BRIDGE_HANDLER.removeCallbacks(connectWatchdog);
            serviceMessenger = null;
            bound = false;
            connecting = false;
            MainHook.log("Disconnected from InternetService");
            onServiceUnavailable();
        }

        @Override
        public void onBindingDied(ComponentName name) {
            BRIDGE_HANDLER.removeCallbacks(connectWatchdog);
            serviceMessenger = null;
            bound = false;
            connecting = false;
            onServiceUnavailable();
        }

        @Override
        public void onNullBinding(ComponentName name) {
            BRIDGE_HANDLER.removeCallbacks(connectWatchdog);
            serviceMessenger = null;
            bound = false;
            connecting = false;
            onServiceUnavailable();
        }
    };

    protected void onServiceUnavailable() {
    }

    public AbstractServiceClient(Context context, String intentAction, String intentPackage) {
        this(context, intentAction, intentPackage, "tn.eluea.kgpt.core.network.InternetService");
    }

    public AbstractServiceClient(Context context, String intentAction, String intentPackage, String serviceClassName) {
        this.context = context;
        this.intentAction = intentAction;
        this.intentPackage = intentPackage;
        this.serviceClassName = serviceClassName;
    }

    public boolean connect() {
        if (bound && serviceMessenger != null) {
            return true;
        }
        if (context == null) {
            onServiceUnavailable();
            return false;
        }
        if (!connecting) {
            connecting = true;
            Intent intent = new Intent(intentAction);
            intent.setPackage(intentPackage);
            if (serviceClassName != null && !serviceClassName.isEmpty()) {
                intent.setComponent(new ComponentName(intentPackage, serviceClassName));
            }
            boolean initiated = false;
            try {
                initiated = context.bindService(intent, connection, Context.BIND_AUTO_CREATE);
            } catch (Throwable t) {
                MainHook.log("bindService failed: " + t.getMessage());
            }
            if (!initiated) {
                connecting = false;
                onServiceUnavailable();
                return false;
            }
            BRIDGE_HANDLER.removeCallbacks(connectWatchdog);
            BRIDGE_HANDLER.postDelayed(connectWatchdog, 6_000L);
        }
        return true;
    }

    public void disconnect() {
        BRIDGE_HANDLER.removeCallbacks(connectWatchdog);
        if (bound && context != null) {
            try {
                context.unbindService(connection);
            } catch (Throwable ignored) {
            }
            bound = false;
            serviceMessenger = null;
        }
    }

    public void sendMessage(Bundle message, int what) {
        Messenger target = serviceMessenger;
        if (!bound || target == null) {
            queueMessage(message, what);
            connect();
            return;
        }

        if (!dispatchNow(target, message, what)) {
            // Stale binder: reset and re-bind once
            bound = false;
            serviceMessenger = null;
            queueMessage(message, what);
            connect();
        }
    }

    private void flushPendingQueue() {
        while (true) {
            Bundle next;
            synchronized (queueLock) {
                next = messageQueue.poll();
            }
            if (next == null) {
                break;
            }
            Messenger target = serviceMessenger;
            if (!bound || target == null) {
                synchronized (queueLock) {
                    messageQueue.add(next);
                }
                break;
            }
            int what = next.getInt("what");
            if (!dispatchNow(target, next, what)) {
                onServiceUnavailable();
                break;
            }
        }
    }

    private boolean dispatchNow(Messenger target, Bundle message, int what) {
        Message msg = Message.obtain(null, what);
        msg.setData(message);
        msg.replyTo = incomingMessenger;
        try {
            target.send(msg);
            return true;
        } catch (RemoteException e) {
            MainHook.log(e);
            return false;
        }
    }

    private void queueMessage(Bundle message, int what) {
        message.putInt("what", what);
        synchronized (queueLock) {
            messageQueue.add(message);
        }
    }

    protected abstract void onServiceMessage(Bundle message, int what);
}

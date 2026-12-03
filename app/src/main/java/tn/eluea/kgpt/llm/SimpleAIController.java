/*
 * Copyright (c) 2025-2026 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.llm;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.reactivestreams.Publisher;
import org.reactivestreams.Subscriber;
import org.reactivestreams.Subscription;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import tn.eluea.kgpt.SPManager;
import tn.eluea.kgpt.listener.GenerativeAIListener;
import tn.eluea.kgpt.llm.client.LanguageModelClient;
import tn.eluea.kgpt.llm.internet.SimpleInternetProvider;
import tn.eluea.kgpt.llm.publisher.SimpleStringPublisher;

/**
 * Simplified AI Controller for use in app context (ProcessTextActivity, etc.).
 * Executes network I/O strictly on a background worker thread.
 */
public class SimpleAIController {
    private static final String TAG = "KGPT_SimpleAI";
    private static final ExecutorService WORKER = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "KGPT_SimpleAIWorker");
        t.setDaemon(true);
        return t;
    });

    private volatile LanguageModelClient mModelClient = null;
    private final SPManager mSPManager;
    private final Handler mMainHandler;
    private final List<GenerativeAIListener> mListeners = new CopyOnWriteArrayList<>();

    public SimpleAIController() {
        mSPManager = SPManager.getInstance();
        mMainHandler = new Handler(Looper.getMainLooper());
        refreshModelFromStore();
    }

    private synchronized void refreshModelFromStore() {
        if (tn.eluea.kgpt.llm.model.CustomProviderManager.getInstance().isCustomProviderSelected()) {
            tn.eluea.kgpt.llm.model.CustomProvider p =
                    tn.eluea.kgpt.llm.model.CustomProviderManager.getInstance().getSelectedCustomProvider();
            if (p != null) {
                tn.eluea.kgpt.llm.client.CustomProviderClient customClient =
                        new tn.eluea.kgpt.llm.client.CustomProviderClient(p);
                String apiKey = tn.eluea.kgpt.llm.model.CustomProviderManager.getInstance()
                        .getCustomProviderApiKey(p.getId());
                String subModel = tn.eluea.kgpt.llm.model.CustomProviderManager.getInstance()
                        .getCustomProviderSubModel(p.getId());
                customClient.setField(LanguageModelField.ApiKey, apiKey);
                if (subModel != null && !subModel.isEmpty()) {
                    customClient.setField(LanguageModelField.SubModel, subModel);
                }
                customClient.setInternetProvider(new SimpleInternetProvider());
                mModelClient = customClient;
                return;
            }
        }

        LanguageModel model = mSPManager.hasLanguageModel()
                ? mSPManager.getLanguageModel()
                : LanguageModel.Gemini;
        setModel(model);
    }

    private synchronized void setModel(LanguageModel model) {
        Log.d(TAG, "setModel " + model.label);
        LanguageModelClient client = LanguageModelClient.forModel(model);
        for (LanguageModelField field : LanguageModelField.values()) {
            client.setField(field, mSPManager.getLanguageModelField(model, field));
        }
        client.setInternetProvider(new SimpleInternetProvider());
        mModelClient = client;
    }

    public boolean needModelClient() {
        return mModelClient == null;
    }

    public boolean needApiKey() {
        LanguageModelClient client = mModelClient;
        return client == null ||
                client.getApiKey() == null ||
                client.getApiKey().isEmpty();
    }

    public void addListener(GenerativeAIListener listener) {
        mListeners.add(listener);
    }

    public void removeListener(GenerativeAIListener listener) {
        mListeners.remove(listener);
    }

    public void generateResponse(String prompt) {
        generateResponse(prompt, null);
    }

    public void generateResponse(String prompt, String systemMessage) {
        if (prompt == null || prompt.isEmpty()) {
            return;
        }

        mMainHandler.post(() -> {
            for (GenerativeAIListener l : mListeners) {
                l.onAIPrepare();
            }
        });

        WORKER.execute(() -> {
            refreshModelFromStore();

            Publisher<String> publisher;
            if (needModelClient() || needApiKey()) {
                String missingKeyMsg = "Missing API Key. Please configure your API key in KGPT settings.";
                try {
                    android.content.Context ctx = tn.eluea.kgpt.KGPTApplication.getContext();
                    if (ctx != null) {
                        missingKeyMsg = ctx.getString(tn.eluea.kgpt.R.string.missing_api_key_generic);
                    }
                } catch (Exception ignored) {
                }
                publisher = new SimpleStringPublisher(missingKeyMsg);
            } else {
                publisher = mModelClient.submitPrompt(prompt, systemMessage);
            }

            publisher.subscribe(new Subscriber<String>() {
                boolean completed = false;
                boolean hasError = false;

                @Override
                public void onSubscribe(Subscription s) {
                    s.request(Long.MAX_VALUE);
                }

                @Override
                public void onNext(String s) {
                    if (s == null || s.isEmpty()) {
                        return;
                    }
                    mMainHandler.post(() -> {
                        for (GenerativeAIListener l : mListeners) {
                            l.onAINext(s);
                        }
                    });
                }

                @Override
                public void onError(Throwable t) {
                    if (completed || hasError) {
                        return;
                    }
                    hasError = true;
                    completed = true;
                    Log.e(TAG, "AI Error", t);
                    mMainHandler.post(() -> {
                        for (GenerativeAIListener l : mListeners) {
                            l.onAIError(t);
                        }
                    });
                }

                @Override
                public void onComplete() {
                    if (completed) {
                        return;
                    }
                    completed = true;
                    mMainHandler.post(() -> {
                        for (GenerativeAIListener l : mListeners) {
                            l.onAIComplete();
                        }
                    });
                }
            });
        });
    }

    public LanguageModel getLanguageModel() {
        LanguageModelClient client = mModelClient;
        return client != null ? client.getLanguageModel() : LanguageModel.Gemini;
    }
}

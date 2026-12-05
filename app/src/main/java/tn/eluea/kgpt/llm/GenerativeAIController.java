/*
 * Copyright (c) 2025-2026 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.llm;

import android.os.Bundle;

import org.reactivestreams.Publisher;
import org.reactivestreams.Subscriber;
import org.reactivestreams.Subscription;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import tn.eluea.kgpt.SPManager;
import tn.eluea.kgpt.listener.ConfigChangeListener;
import tn.eluea.kgpt.listener.GenerativeAIListener;
import tn.eluea.kgpt.llm.client.LanguageModelClient;
import tn.eluea.kgpt.llm.internet.InternetProvider;
import tn.eluea.kgpt.llm.internet.SmartInternetProvider;
import tn.eluea.kgpt.llm.publisher.SimpleStringPublisher;
import tn.eluea.kgpt.settings.OtherSettingsType;
import tn.eluea.kgpt.ui.UiInteractor;

public class GenerativeAIController implements ConfigChangeListener {
    private static final ExecutorService AI_REQUEST_EXECUTOR = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "KGPT_AIRequestWorker");
        t.setDaemon(true);
        return t;
    });

    private volatile LanguageModelClient mModelClient = null;

    private final SPManager mSPManager;
    private final UiInteractor mInteractor;
    private SmartInternetProvider mSmartInternetProvider = null;

    private final List<GenerativeAIListener> mListeners = new CopyOnWriteArrayList<>();
    private InternetProvider mInternetProvider;

    public GenerativeAIController() {
        mSPManager = SPManager.getInstance();
        mInteractor = UiInteractor.getInstance();

        mSmartInternetProvider = new SmartInternetProvider(mInteractor.getContext(), true);
        mInternetProvider = mSmartInternetProvider;

        mInteractor.registerConfigChangeListener(this);
        syncLatestConfigFromStore();
    }

    /**
     * Ensures the controller always reflects the latest provider, sub-model,
     * base URL, and API key stored in SPManager/RemotePreferences even if an
     * implicit cross-process broadcast was throttled by Android 13–16.
     */
    public synchronized void syncLatestConfigFromStore() {
        try {
            boolean externalEnabled = true;
            try {
                externalEnabled = mSPManager.getEnableExternalInternet();
            } catch (Throwable ignored) {
            }
            if (mSmartInternetProvider != null) {
                mSmartInternetProvider.setAllowExternalFallback(externalEnabled);
            }

            if (tn.eluea.kgpt.llm.model.CustomProviderManager.getInstance().isCustomProviderSelected()) {
                tn.eluea.kgpt.llm.model.CustomProvider p =
                        tn.eluea.kgpt.llm.model.CustomProviderManager.getInstance().getSelectedCustomProvider();
                if (p != null) {
                    setCustomProvider(p);
                    return;
                }
            }

            LanguageModel targetModel = mSPManager.hasLanguageModel()
                    ? mSPManager.getLanguageModel()
                    : LanguageModel.Gemini;
            setModel(targetModel);
        } catch (Throwable t) {
            tn.eluea.kgpt.util.Logger.error("syncLatestConfigFromStore error: " + t.getMessage());
            if (mModelClient == null) {
                mModelClient = LanguageModelClient.forModel(LanguageModel.Gemini);
                mModelClient.setInternetProvider(mInternetProvider);
            }
        }
    }

    public synchronized void setCustomProvider(tn.eluea.kgpt.llm.model.CustomProvider provider) {
        if (provider == null) return;
        tn.eluea.kgpt.llm.client.CustomProviderClient customClient =
                new tn.eluea.kgpt.llm.client.CustomProviderClient(provider);
        String apiKey = tn.eluea.kgpt.llm.model.CustomProviderManager.getInstance()
                .getCustomProviderApiKey(provider.getId());
        String subModel = tn.eluea.kgpt.llm.model.CustomProviderManager.getInstance()
                .getCustomProviderSubModel(provider.getId());
        customClient.setField(LanguageModelField.ApiKey, apiKey);
        if (subModel != null && !subModel.isEmpty()) {
            customClient.setField(LanguageModelField.SubModel, subModel);
        }
        customClient.setInternetProvider(mInternetProvider);
        mModelClient = customClient;
    }

    private void updateInternetProvider(Boolean enableExternalInternet) {
        boolean allowExternal = enableExternalInternet != null ? enableExternalInternet : true;
        if (mSmartInternetProvider == null) {
            mSmartInternetProvider = new SmartInternetProvider(mInteractor.getContext(), allowExternal);
        } else {
            mSmartInternetProvider.setAllowExternalFallback(allowExternal);
        }
        mInternetProvider = mSmartInternetProvider;
        if (mModelClient != null) {
            mModelClient.setInternetProvider(mInternetProvider);
        }
    }

    public boolean needModelClient() {
        return mModelClient == null;
    }

    public boolean needApiKey() {
        LanguageModelClient client = mModelClient;
        return client == null || client.getApiKey() == null || client.getApiKey().isEmpty();
    }

    private synchronized void setModel(LanguageModel model) {
        LanguageModelClient client = LanguageModelClient.forModel(model);
        for (LanguageModelField field : LanguageModelField.values()) {
            client.setField(field, mSPManager.getLanguageModelField(model, field));
        }
        client.setInternetProvider(mInternetProvider);
        mModelClient = client;
    }

    @Override
    public void onLanguageModelChange(LanguageModel model) {
        setModel(model);
    }

    @Override
    public void onCustomProviderChange(tn.eluea.kgpt.llm.model.CustomProvider provider) {
        setCustomProvider(provider);
    }

    @Override
    public void onLanguageModelFieldChange(LanguageModel model, LanguageModelField field, String value) {
        if (value == null && field == LanguageModelField.ApiKey) {
            return;
        }
        LanguageModelClient client = mModelClient;
        if (client != null && client.getLanguageModel() == model) {
            client.setField(field, value);
        }
    }

    @Override
    public void onCommandsChange(String commandsRaw) {
    }

    @Override
    public void onPatternsChange(String patternsRaw) {
    }

    @Override
    public void onOtherSettingsChange(Bundle otherSettings) {
        String enableInternetKey = OtherSettingsType.EnableExternalInternet.name();
        if (otherSettings.containsKey(enableInternetKey)) {
            boolean enableExternalInternet = otherSettings.getBoolean(enableInternetKey);
            updateInternetProvider(enableExternalInternet);
        }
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

        mInteractor.post(() -> mListeners.forEach(GenerativeAIListener::onAIPrepare));

        // Execute off the main/IME UI thread so waiting on HTTP / IPC responses
        // NEVER blocks Looper.getMainLooper() or ServiceConnection callbacks.
        AI_REQUEST_EXECUTOR.execute(() -> {
            syncLatestConfigFromStore();

            Publisher<String> publisher;
            LanguageModelClient client = mModelClient;
            if (client == null) {
                publisher = new SimpleStringPublisher("Missing API Key");
            } else {
                publisher = client.submitPrompt(prompt, systemMessage);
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
                    mInteractor.post(() -> mListeners.forEach(l -> l.onAINext(s)));
                }

                @Override
                public void onError(Throwable t) {
                    if (completed || hasError) {
                        return;
                    }
                    hasError = true;
                    completed = true;
                    tn.eluea.kgpt.util.Logger.error(t != null ? t.getMessage() : "Unknown AI error");
                    mInteractor.post(() -> mListeners.forEach(l -> l.onAIError(t)));
                }

                @Override
                public void onComplete() {
                    if (completed) {
                        return;
                    }
                    completed = true;
                    mInteractor.post(() -> mListeners.forEach(GenerativeAIListener::onAIComplete));
                }
            });
        });
    }

    public LanguageModel getLanguageModel() {
        LanguageModelClient client = mModelClient;
        return client != null ? client.getLanguageModel() : LanguageModel.Gemini;
    }

    public LanguageModelClient getModelClient() {
        return mModelClient;
    }
}

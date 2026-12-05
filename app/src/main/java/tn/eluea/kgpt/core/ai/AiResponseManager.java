/*
 * Copyright (c) 2025 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.core.ai;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import android.content.Context;
import tn.eluea.kgpt.R;
import tn.eluea.kgpt.listener.GenerativeAIListener;
import tn.eluea.kgpt.llm.GenerativeAIController;
import tn.eluea.kgpt.ui.IMSController;
import tn.eluea.kgpt.ui.UiInteractor;

public class AiResponseManager implements GenerativeAIListener {

    private final GenerativeAIController mAIController;
    private final Runnable onAiPrepareCallback;
    private boolean justPrepared = true;

    // State for text actions (replace mode)
    private boolean isTextActionMode = false;
    private String pendingSelectedText = null;

    // Store original prompt to restore it in case of failure
    private String lastPrompt = null;

    // Use method to get string to support locale changes and resources
    private String getGeneratingContentString() {
        Context ctx = UiInteractor.getInstance().getContext();
        if (ctx != null) {
            try {
                return ctx.getString(R.string.generating_content);
            } catch (Exception e) {
                // Fallback if resource not found (e.g. running in Xposed context with wrong
                // Resources)
                return "<Generating Content...>";
            }
        }
        return "<Generating Content...>";
    }

    // Thread pool for AI requests - reuse threads instead of creating new ones
    private static final ExecutorService aiExecutor = Executors.newFixedThreadPool(2);

    // Shutdown hook to clean up executor
    static {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            aiExecutor.shutdown();
            try {
                if (!aiExecutor.awaitTermination(5, TimeUnit.SECONDS)) {
                    aiExecutor.shutdownNow();
                }
            } catch (InterruptedException e) {
                aiExecutor.shutdownNow();
            }
        }));
    }

    public AiResponseManager(GenerativeAIController aiController, Runnable onAiPrepareCallback) {
        this.mAIController = aiController;
        this.onAiPrepareCallback = onAiPrepareCallback;
        this.mAIController.addListener(this);
    }

    public void generateResponse(String prompt, String systemMessage) {
        // If prompt is empty, don't trigger anything - treat as normal text
        if (prompt == null || prompt.trim().isEmpty()) {
            return;
        }

        this.lastPrompt = prompt;

        // Sync from authoritative store off the main thread BEFORE rejecting on missing
        // model client or API key so a key saved in KGPT never stays masked by stale
        // boot/in-memory controller state.
        aiExecutor.execute(() -> {
            mAIController.syncLatestConfigFromStore();

            if (mAIController.needModelClient()) {
                UiInteractor.getInstance().post(() -> {
                    if (UiInteractor.getInstance().showChoseModelDialog()) {
                        Context ctx = UiInteractor.getInstance().getContext();
                        String msg = "Chose and configure your language model";
                        if (ctx != null) {
                            try {
                                msg = ctx.getString(R.string.choose_model_message);
                            } catch (Exception ignored) {
                            }
                        }
                        UiInteractor.getInstance().toastLong(msg);
                    }
                });
                return;
            }

            if (mAIController.needApiKey()) {
                UiInteractor.getInstance().post(() -> {
                    if (UiInteractor.getInstance().showChoseModelDialog()) {
                        Context ctx = UiInteractor.getInstance().getContext();
                        String label = mAIController.getLanguageModel().label;
                        String msg = label + " is Missing API Key";
                        if (ctx != null) {
                            try {
                                msg = ctx.getString(R.string.missing_api_key_message, label);
                            } catch (Exception ignored) {
                            }
                        }
                        UiInteractor.getInstance().toastLong(msg);
                    }
                });
                return;
            }

            mAIController.generateResponse(prompt, systemMessage);
        });
    }

    public void setTextActionMode(boolean enabled, String selectedText) {
        this.isTextActionMode = enabled;
        this.pendingSelectedText = selectedText;
    }

    public GenerativeAIController getController() {
        return mAIController;
    }

    // --- GenerativeAIListener Implementation ---

    @Override
    public void onAIPrepare() {
        if (onAiPrepareCallback != null) {
            onAiPrepareCallback.run();
        }

        // In text action mode, delete the selected text first
        if (isTextActionMode && pendingSelectedText != null) {
            // The selected text should already be selected, so we just need to delete it
            // and the AI response will replace it
            IMSController.getInstance().flush();
        } else {
            IMSController.getInstance().flush();
        }

        String generatingContent = getGeneratingContentString();
        IMSController.getInstance().commit(generatingContent);
        IMSController.getInstance().stopNotifyInput();
        IMSController.getInstance().startInputLock();
        justPrepared = true;
    }

    private void clearGeneratingContent() {
        if (justPrepared) {
            justPrepared = false;
            IMSController.getInstance().flush();
            String generatingContent = getGeneratingContentString();
            IMSController.getInstance().delete(generatingContent.length());
        }
    }

    @Override
    public void onAINext(String chunk) {
        IMSController.getInstance().endInputLock();
        clearGeneratingContent();
        IMSController.getInstance().flush();
        IMSController.getInstance().commit(chunk);
        IMSController.getInstance().startInputLock();
    }

    @Override
    public void onAIError(Throwable t) {
        IMSController.getInstance().endInputLock();
        clearGeneratingContent();

        String errorMsg = t.getMessage();
        Context ctx = UiInteractor.getInstance().getContext();

        String unknownError = "Unknown error occurred";
        if (ctx != null) {
            try {
                unknownError = ctx.getString(R.string.unknown_error);
            } catch (Exception e) {
                // Fallback
            }
        }

        if (errorMsg == null || errorMsg.isEmpty()) {
            errorMsg = unknownError;
        }

        String displayError = "[Error: " + errorMsg + "]";
        if (ctx != null) {
            try {
                displayError = ctx.getString(R.string.error_format, errorMsg);
            } catch (Exception e) {
                // Fallback
            }
        }

        IMSController.getInstance().flush();
        IMSController.getInstance().commit(displayError);
        IMSController.getInstance().startNotifyInput();

        // Reset text action mode
        setTextActionMode(false, null);
    }

    @Override
    public void onAIComplete() {
        IMSController.getInstance().endInputLock();

        // If content was just prepared but never received any chunks (onAINext never
        // called)
        // or received empty chunks, we need to handle it.
        // The check 'justPrepared' is true if onAIPrepare was called but onAINext
        // wasn't (or didn't reset it)
        // However, onAINext resets justPrepared to false.

        if (justPrepared) {
            // We received NO content chunks at all
            clearGeneratingContent();

            String noResponseError = "No response from AI";
            Context ctx = UiInteractor.getInstance().getContext();
            if (ctx != null) {
                try {
                    noResponseError = ctx.getString(R.string.msg_ai_no_response_error);
                } catch (Exception e) {
                    // Fallback
                }
            }

            String displayError = "[Error: " + noResponseError + "]";

            // Restore original text
            String textToRestore = "";
            if (isTextActionMode && pendingSelectedText != null) {
                textToRestore = pendingSelectedText;
            } else if (lastPrompt != null) {
                textToRestore = lastPrompt;
            }

            if (!textToRestore.isEmpty()) {
                displayError = textToRestore + "\n\n" + displayError;
            }

            IMSController.getInstance().flush();
            IMSController.getInstance().commit(displayError);
        } else {
            // Normal completion with content
            clearGeneratingContent();
        }

        IMSController.getInstance().startNotifyInput();

        // Reset text action mode
        setTextActionMode(false, null);
    }
}

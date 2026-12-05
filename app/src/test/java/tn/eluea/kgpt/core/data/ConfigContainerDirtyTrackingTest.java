package tn.eluea.kgpt.core.data;

import android.os.Bundle;

import org.junit.Before;
import org.junit.Test;
import org.mockito.Mockito;

import java.util.Collections;

import tn.eluea.kgpt.llm.LanguageModel;
import tn.eluea.kgpt.llm.LanguageModelField;
import tn.eluea.kgpt.provider.ConfigClient;
import tn.eluea.kgpt.settings.OtherSettingsType;
import tn.eluea.kgpt.text.parse.ParsePattern;
import tn.eluea.kgpt.text.parse.PatternType;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

public class ConfigContainerDirtyTrackingTest {

    private ConfigClient mockClient;
    private ConfigContainer container;

    @Before
    public void setUp() {
        mockClient = mock(ConfigClient.class);
        container = new ConfigContainer();
        container.setClientForTesting(mockClient);
        // Simulate an untouched full languageModelsConfig snapshot loaded from an Activity/Intent
        container.languageModelsConfig = mock(Bundle.class);
    }

    @Test
    public void saveToProvider_writesOnlyDirtyKeysAndNeverTouchesUntouchedApiKeys() {
        assertFalse(container.hasDirtyChanges());

        container.selectedModel = LanguageModel.ChatGPT;
        container.markSelectedModelDirty(LanguageModel.ChatGPT);
        container.patterns = Collections.singletonList(
                new ParsePattern(PatternType.CommandAI, "\\$\\$"));
        container.markPatternsDirty();
        container.markOtherSettingDirty(OtherSettingsType.SearchEngine, "google");

        assertTrue(container.hasDirtyChanges());
        container.saveToProvider();

        verify(mockClient).putString("language_model_v2", "ChatGPT");
        verify(mockClient).putString(eq("parse_patterns"), anyString());
        verify(mockClient).putString("other_setting.SearchEngine", "google");
        verify(mockClient, never()).putString(contains("ApiKey"), anyString());
        verify(mockClient, never()).putString(contains("SubModel"), anyString());
        verifyNoMoreInteractions(mockClient);
        assertFalse(container.hasDirtyChanges());
    }

    @Test
    public void markModelFieldDirty_persistsOnlyModifiedFieldForTargetModel() {
        container.markModelFieldDirty(LanguageModel.Gemini, LanguageModelField.SubModel, "gemini-3.8-pro");
        assertTrue(container.hasDirtyChanges());

        container.saveToProvider();

        verify(mockClient).putString("Gemini.SubModel", "gemini-3.8-pro");
        verify(mockClient, never()).putString(contains("ApiKey"), anyString());
        verifyNoMoreInteractions(mockClient);
        assertFalse(container.hasDirtyChanges());

        Mockito.reset(mockClient);
        container.markModelFieldDirty(LanguageModel.Gemini, LanguageModelField.ApiKey, "new-secret-key");
        container.saveToProvider();
        verify(mockClient).putString("Gemini.ApiKey", "new-secret-key");
        verifyNoMoreInteractions(mockClient);
    }
}

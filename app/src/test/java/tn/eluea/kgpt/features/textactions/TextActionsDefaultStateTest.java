/*
 * Copyright (c) 2026 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.features.textactions;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.content.SharedPreferences;

import org.junit.Assume;
import org.junit.Test;

import java.io.File;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import tn.eluea.kgpt.features.textactions.data.TextActionManager;
import tn.eluea.kgpt.hook.TextSelectionHook;
import tn.eluea.kgpt.provider.XposedConfigReader;

/**
 * Verifies that fresh installs keep KGPT Text Actions disabled by default across
 * AndroidManifest, TextActionManager, SelectionHandler, and TextSelectionHook.
 */
public class TextActionsDefaultStateTest {

    @Test
    public void hooksAndManagers_defaultToDisabledWhenKeyMissing() throws Exception {
        XposedConfigReader.clearCache();

        assertFalse("XposedConfigReader should default text_actions_enabled to false",
                XposedConfigReader.getBoolean("text_actions_enabled", false));

        Method hookEnabled = TextSelectionHook.class.getDeclaredMethod("isEnabled");
        hookEnabled.setAccessible(true);
        assertFalse("TextSelectionHook must default to disabled on fresh install",
                (Boolean) hookEnabled.invoke(null));

        Context mockContext = mock(Context.class);
        SharedPreferences mockPrefs = mock(SharedPreferences.class);
        when(mockContext.getApplicationContext()).thenReturn(mockContext);
        when(mockContext.createDeviceProtectedStorageContext()).thenReturn(mockContext);
        when(mockContext.getSharedPreferences(anyString(), anyInt())).thenReturn(mockPrefs);
        when(mockPrefs.getBoolean(anyString(), anyBoolean())).thenAnswer(inv -> inv.getArgument(1));
        when(mockPrefs.getString(anyString(), nullable(String.class))).thenAnswer(inv -> inv.getArgument(1));

        SelectionHandler handler = new SelectionHandler(mockContext, null);
        assertFalse("SelectionHandler must default to disabled on fresh install",
                handler.isEnabled());

        TextActionManager manager = new TextActionManager(mockContext);
        assertFalse("TextActionManager must default to disabled on fresh install",
                manager.isFeatureEnabled());
    }

    @Test
    public void manifest_declaresProcessTextActivityDisabledByDefault() throws Exception {
        File manifest = new File("src/main/AndroidManifest.xml");
        Assume.assumeTrue("AndroidManifest.xml not present at working dir", manifest.exists());

        String xml = new String(Files.readAllBytes(manifest.toPath()), StandardCharsets.UTF_8);
        int idx = xml.indexOf(".features.textactions.ui.ProcessTextActivity");
        assertTrue("ProcessTextActivity must be declared in AndroidManifest.xml", idx >= 0);

        int tagEnd = xml.indexOf('>', idx);
        assertTrue("Malformed ProcessTextActivity tag", tagEnd > idx);
        String activityTag = xml.substring(idx, tagEnd);
        assertTrue("ProcessTextActivity must start disabled (android:enabled=\"false\")",
                activityTag.contains("android:enabled=\"false\""));
    }
}

package tn.eluea.kgpt.updater;

import android.content.Context;
import android.content.SharedPreferences;

import org.junit.Test;
import org.mockito.Mockito;

import tn.eluea.kgpt.BuildConfig;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class UpdateSemVerAndCacheTest {

    @Test
    public void compareVersions_handlesMultiDigitSegmentsProperly() {
        assertTrue(UpdateChecker.compareVersions("4.2.3", "4.1.15") > 0);
        assertTrue(UpdateChecker.compareVersions("4.1.15", "4.2.3") < 0);
        assertTrue(UpdateChecker.compareVersions("4.2.10", "4.2.3") > 0);
        assertTrue(UpdateChecker.compareVersions("4.10.0", "4.2.9") > 0);
        assertEquals(0, UpdateChecker.compareVersions("v4.2.3", "4.2.3"));
        assertEquals(0, UpdateChecker.compareVersions("vv4.2.3", "4.2.3"));
        assertTrue(UpdateChecker.compareVersions("4.2.3-beta", "4.2.3") < 0);
        assertTrue(UpdateChecker.compareVersions("4.2.3", "4.2.3-rc1") > 0);
    }

    @Test
    public void isVersionNewer_handlesEdgeCasesAndNulls() {
        assertFalse(UpdateChecker.isVersionNewer(null, "4.2.3"));
        assertFalse(UpdateChecker.isVersionNewer("", "4.2.3"));
        assertFalse(UpdateChecker.isVersionNewer("4.1.15", "4.2.3"));
        assertFalse(UpdateChecker.isVersionNewer("vv4.2.3", "4.2.3"));
        assertTrue(UpdateChecker.isVersionNewer("v4.2.4", "4.2.3"));
        assertTrue(UpdateChecker.isVersionNewer("v4.10.0", "4.2.99"));
        assertTrue(UpdateChecker.isVersionNewer("4.2.3", ""));
    }

    @Test
    public void getCachedUpdate_rejectsAndClearsStaleOrSplitUrlCache() {
        Context ctx = mock(Context.class);
        SharedPreferences prefs = mock(SharedPreferences.class);
        SharedPreferences.Editor editor = mock(SharedPreferences.Editor.class);
        when(ctx.getSharedPreferences("kgpt_update_prefs", Context.MODE_PRIVATE)).thenReturn(prefs);
        when(prefs.edit()).thenReturn(editor);
        when(editor.remove(anyString())).thenReturn(editor);

        // Stale older version cached (4.1.15 vs current BuildConfig.VERSION_NAME >= 4.2.3)
        when(prefs.getString("available_update_version", null)).thenReturn("4.1.15");
        when(prefs.getString("available_update_url", null))
                .thenReturn("https://example.com/KGPT-release-v4.1.15.apk");

        assertNull("Stale cached older update must be rejected", UpdateWorker.getCachedUpdate(ctx));
        verify(editor).remove("available_update_version");
        verify(editor).apply();

        // Current version cached — must also be rejected
        when(prefs.getString("available_update_version", null)).thenReturn(BuildConfig.VERSION_NAME);
        when(prefs.getString("available_update_url", null))
                .thenReturn("https://example.com/KGPT-release-v" + BuildConfig.VERSION_NAME + ".apk");
        assertNull("Current version must not surface as an available update",
                UpdateWorker.getCachedUpdate(ctx));

        // Newer version pointing to split-downloader APK — must be rejected
        when(prefs.getString("available_update_version", null)).thenReturn("99.0.0");
        when(prefs.getString("available_update_url", null))
                .thenReturn("https://example.com/KGPT-split-downloader-release-v99.0.0.apk");
        assertNull("Split-downloader APK URL must not be surfaced as main update",
                UpdateWorker.getCachedUpdate(ctx));

        // Valid newer main APK — must succeed
        when(prefs.getString("available_update_version", null)).thenReturn("v99.0.0");
        when(prefs.getString("available_update_url", null))
                .thenReturn("https://example.com/KGPT-release-v99.0.0.apk");
        when(prefs.getString("available_update_changelog", "")).thenReturn("Changelog");
        when(prefs.getString("available_update_checksum", null)).thenReturn("abc123");

        UpdateInfo info = UpdateWorker.getCachedUpdate(ctx);
        assertNotNull(info);
        assertEquals("99.0.0", info.getCleanVersionName());
        assertEquals("https://example.com/KGPT-release-v99.0.0.apk", info.getDownloadUrl());
        assertEquals("abc123", info.getChecksum());
    }
}

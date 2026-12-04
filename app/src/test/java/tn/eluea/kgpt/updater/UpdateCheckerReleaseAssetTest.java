package tn.eluea.kgpt.updater;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.mockito.Mockito;

import static org.junit.Assert.*;

public class UpdateCheckerReleaseAssetTest {

    @Test
    public void prefersMainAppApkOverSplitDownloaderAssetRegardlessOfOrder() throws Exception {
        Context mockCtx = Mockito.mock(Context.class);
        UpdateChecker checker = new UpdateChecker(mockCtx);

        JSONObject splitAsset = new JSONObject()
                .put("name", "KGPT-split-downloader-release-v4.2.1.apk")
                .put("browser_download_url", "https://example.com/KGPT-split-downloader-release-v4.2.1.apk")
                .put("size", 7_250_000L);
        JSONObject mainAsset = new JSONObject()
                .put("name", "KGPT-release-v4.2.1.apk")
                .put("browser_download_url", "https://example.com/KGPT-release-v4.2.1.apk")
                .put("size", 5_870_000L);

        JSONObject release = new JSONObject()
                .put("tag_name", "v4.2.1")
                .put("body", "## v4.2.1")
                .put("assets", new JSONArray().put(splitAsset).put(mainAsset));

        UpdateInfo info = checker.parseReleaseInfo(release);
        assertNotNull(info);
        assertEquals("https://example.com/KGPT-release-v4.2.1.apk", info.getDownloadUrl());
        assertEquals(5_870_000L, info.getFileSize());
        assertTrue(info.getVersionCode() > 4020);
    }
}

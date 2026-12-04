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
                .put("name", "KGPT-split-downloader-release-v4.2.3.apk")
                .put("browser_download_url", "https://example.com/KGPT-split-downloader-release-v4.2.3.apk")
                .put("size", 7_250_000L);
        JSONObject mainAsset = new JSONObject()
                .put("name", "KGPT-release-v4.2.3.apk")
                .put("browser_download_url", "https://example.com/KGPT-release-v4.2.3.apk")
                .put("size", 5_870_000L);

        JSONObject release = new JSONObject()
                .put("tag_name", "v4.2.3")
                .put("body", "## v4.2.3\n\n**Checksum (SHA256):**\n`aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa`\n\n**Downloader Split APK SHA256:**\n`bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb`")
                .put("assets", new JSONArray().put(splitAsset).put(mainAsset));

        UpdateInfo info = checker.parseReleaseInfo(release);
        assertNotNull(info);
        assertEquals("https://example.com/KGPT-release-v4.2.3.apk", info.getDownloadUrl());
        assertEquals(5_870_000L, info.getFileSize());
        assertEquals("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", info.getChecksum());
        assertEquals("4.2.3", info.getCleanVersionName());
        assertTrue(info.getVersionCode() > 4022);
    }

    @Test
    public void cleanVersionNameNeverProducesDoubleVPrefix() {
        assertEquals("4.2.3", new UpdateInfo("v4.2.3", 4023, "", "", null, "", 0).getCleanVersionName());
        assertEquals("4.2.3", new UpdateInfo("V4.2.3", 4023, "", "", null, "", 0).getCleanVersionName());
        assertEquals("4.2.3", new UpdateInfo("vv4.2.3", 4023, "", "", null, "", 0).getCleanVersionName());
        assertEquals("4.2.3", new UpdateInfo("4.2.3", 4023, "", "", null, "", 0).getCleanVersionName());
    }

    @Test
    public void extractsChecksumFromReleaseMarkdownFormats() {
        String style415 = "**Checksum (SHA256):**\n`1257ee9790323e6752ee9e8ea05eeb23547b6ae5c49be9f8be5a99640279e66c`";
        assertEquals("1257ee9790323e6752ee9e8ea05eeb23547b6ae5c49be9f8be5a99640279e66c",
                UpdateChecker.extractChecksum(style415));

        String styleInline = "**SHA256:** `89d69f40c30f79c0d1201b2b98e012c062dd2c732a7626c1d1006b555a662645`";
        assertEquals("89d69f40c30f79c0d1201b2b98e012c062dd2c732a7626c1d1006b555a662645",
                UpdateChecker.extractChecksum(styleInline));
    }
}

package tn.eluea.kgpt.core.downloader;

import org.junit.Assert;
import org.junit.Test;

import java.util.List;

import tn.eluea.kgpt.security.CallerSecurityValidator;

public class UrlExtractorAndSecurityTest {

    @Test
    public void testUrlExtractorFindsCleanUrls() {
        String text = "Watch https://youtu.be/dQw4w9WgXcQ, and also https://x.com/openai/status/123456).";
        List<String> all = UrlExtractor.extractAllUrls(text);
        Assert.assertEquals(2, all.size());
        Assert.assertEquals("https://youtu.be/dQw4w9WgXcQ", all.get(0));
        Assert.assertEquals("https://x.com/openai/status/123456", all.get(1));
        Assert.assertEquals("https://youtu.be/dQw4w9WgXcQ", UrlExtractor.extractUrl(text));
    }

    @Test
    public void testSensitiveConfigKeyClassification() {
        Assert.assertTrue(CallerSecurityValidator.isSensitiveConfigKey("llm_gemini_api_key"));
        Assert.assertTrue(CallerSecurityValidator.isSensitiveConfigKey("custom_providers_json"));
        Assert.assertTrue(CallerSecurityValidator.isSensitiveConfigKey("gen_ai_commands"));
        Assert.assertFalse(CallerSecurityValidator.isSensitiveConfigKey("text_actions_enabled"));
        Assert.assertFalse(CallerSecurityValidator.isSensitiveConfigKey("text_window_chars"));
    }

    @Test
    public void testExternalWriteWhitelist() {
        Assert.assertTrue(CallerSecurityValidator.isAllowedExternalWriteKey("module_activation_heartbeat"));
        Assert.assertTrue(CallerSecurityValidator.isAllowedExternalWriteKey("module_activation_process"));
        Assert.assertFalse(CallerSecurityValidator.isAllowedExternalWriteKey("llm_openai_api_key"));
        Assert.assertFalse(CallerSecurityValidator.isAllowedExternalWriteKey("gen_ai_commands"));
    }
}

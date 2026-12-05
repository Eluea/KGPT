package tn.eluea.kgpt.features.vision;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

public class VisionGeminiClientCacheKeyTest {

    @Test
    public void buildUploadCacheKey_isolatesDifferentApiKeysAndEndpoints() {
        String sha = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";

        String keyA = VisionGeminiClient.buildUploadCacheKey(
                "AIzaSy-secret-key-A", "https://generativelanguage.googleapis.com", sha);
        String keyB = VisionGeminiClient.buildUploadCacheKey(
                "AIzaSy-secret-key-B", "https://generativelanguage.googleapis.com", sha);
        String keyOtherEndpoint = VisionGeminiClient.buildUploadCacheKey(
                "AIzaSy-secret-key-A", "https://custom.proxy.example", sha);

        assertNotNull(keyA);
        assertNotNull(keyB);
        assertNotNull(keyOtherEndpoint);
        assertNotEquals("Identical image hash under different API keys must not collide", keyA, keyB);
        assertNotEquals("Identical image hash under different endpoints must not collide", keyA, keyOtherEndpoint);
        assertEquals("Equal inputs must produce deterministic cache key",
                keyA, VisionGeminiClient.buildUploadCacheKey(
                        "AIzaSy-secret-key-A", "https://generativelanguage.googleapis.com", sha));
        assertFalse("Raw API key must never be stored in cache key", keyA.contains("AIzaSy-secret-key-A"));
    }

    @Test
    public void buildUploadCacheKey_returnsNullWhenShaMissing() {
        assertNull(VisionGeminiClient.buildUploadCacheKey("key", "https://example.com", null));
        assertNull(VisionGeminiClient.buildUploadCacheKey("key", "https://example.com", ""));
    }
}

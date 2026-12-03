package tn.eluea.kgpt.llm;

import org.junit.Assert;
import org.junit.Test;

import tn.eluea.kgpt.llm.client.GeminiClient;
import tn.eluea.kgpt.util.ModelCatalog;

public class GeminiLiveClientTest {

    @Test
    public void testAllProvidersHaveValidDefaultAndPresets() {
        for (LanguageModel model : LanguageModel.values()) {
            String defSub = model.getDefault(LanguageModelField.SubModel);
            String defBase = model.getDefault(LanguageModelField.BaseUrl);
            Assert.assertNotNull("Default SubModel missing for " + model, defSub);
            Assert.assertFalse("Default SubModel empty for " + model, defSub.trim().isEmpty());
            Assert.assertNotNull("Default BaseUrl missing for " + model, defBase);
            Assert.assertTrue("BaseUrl must be https for " + model, defBase.startsWith("https://"));

            String[] presets = ModelCatalog.PRESETS.get(model);
            Assert.assertNotNull("Presets missing in ModelCatalog for " + model, presets);
            Assert.assertTrue("Presets empty in ModelCatalog for " + model, presets.length > 0);
        }
    }

    @Test
    public void testGeminiThinkingResponseExtraction() throws Exception {
        String sampleGemini4Json = "{\"candidates\":[{\"content\":{\"parts\":["
                + "{\"thought\":true,\"text\":\"Internal reasoning steps...\"},"
                + "{\"text\":\"مرحباً بك من KGPT!\",\"thoughtSignature\":\"EooFCocFAVjVB\"}"
                + "],\"role\":\"model\"},\"finishReason\":\"STOP\"}]}";
        String extracted = GeminiClient.extractTextFromGeminiJson(sampleGemini4Json);
        Assert.assertEquals("مرحباً بك من KGPT!", extracted);
    }
}

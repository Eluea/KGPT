package tn.eluea.kgpt.features.websearch;

import org.junit.Test;

import static org.junit.Assert.*;

public class WebSearchUrlFormatTest {

    @Test
    public void separatesWwwAndQueryFromCoreDomainForHttpsUrls() {
        WebSearchActivity.UrlVisualParts parts = WebSearchActivity.parseUrlVisualParts(
                "https://www.google.com/search?udm=50&q=chill");
        assertEquals("www.google.com/search?udm=50&q=chill", parts.fullText);
        assertEquals("www.", parts.fullText.substring(0, parts.hostStart));
        assertEquals("google.com", parts.fullText.substring(parts.hostStart, parts.hostEnd));
        assertEquals("/search?udm=50&q=chill", parts.fullText.substring(parts.hostEnd));
    }

    @Test
    public void highlightsApexDomainWithoutWwwLikeChrome() {
        WebSearchActivity.UrlVisualParts parts = WebSearchActivity.parseUrlVisualParts(
                "https://getgems.io/collection/EQB");
        assertEquals("getgems.io/collection/EQB", parts.fullText);
        assertEquals(0, parts.hostStart);
        assertEquals("getgems.io", parts.fullText.substring(parts.hostStart, parts.hostEnd));
        assertEquals("/collection/EQB", parts.fullText.substring(parts.hostEnd));
    }

    @Test
    public void retainsNonHttpsSchemeDimlyForTransparency() {
        WebSearchActivity.UrlVisualParts parts = WebSearchActivity.parseUrlVisualParts(
                "http://localhost:8080/test");
        assertEquals("http://localhost:8080/test", parts.fullText);
        assertEquals("http://", parts.fullText.substring(0, parts.hostStart));
        assertEquals("localhost:8080", parts.fullText.substring(parts.hostStart, parts.hostEnd));
        assertEquals("/test", parts.fullText.substring(parts.hostEnd));
    }

    @Test
    public void handlesEmptyAndRootOnlyUrlsSafely() {
        WebSearchActivity.UrlVisualParts empty = WebSearchActivity.parseUrlVisualParts("");
        assertEquals("", empty.fullText);
        assertEquals(0, empty.hostStart);
        assertEquals(0, empty.hostEnd);

        WebSearchActivity.UrlVisualParts rootOnly = WebSearchActivity.parseUrlVisualParts("https://duckduckgo.com");
        assertEquals("duckduckgo.com", rootOnly.fullText);
        assertEquals(0, rootOnly.hostStart);
        assertEquals(rootOnly.fullText.length(), rootOnly.hostEnd);
    }
}

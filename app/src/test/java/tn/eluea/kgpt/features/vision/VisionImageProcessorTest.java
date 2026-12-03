package tn.eluea.kgpt.features.vision;

import org.junit.Test;

import static org.junit.Assert.*;

public class VisionImageProcessorTest {

    @Test
    public void computeSafeCropRectRemovesStatusBarAndImeBounds() {
        int[] rect = VisionImageProcessor.computeSafeCropRect(1080, 2400, 96, 820);
        assertEquals(0, rect[0]);
        assertEquals(96, rect[1]);
        assertEquals(1080, rect[2]);
        assertEquals(1484, rect[3]);
    }

    @Test
    public void computeSafeCropRectClampsExcessiveInsetsSafely() {
        int[] rect = VisionImageProcessor.computeSafeCropRect(1080, 2000, 900, 1500);
        assertEquals(1080, rect[2]);
        assertTrue("Expected at least 1/5 height remaining, got " + rect[3], rect[3] >= 400);
    }

    @Test
    public void computeScaledDimensionsPreservesAspectRatio() {
        int[] landscape = VisionImageProcessor.computeScaledDimensions(1920, 1080, 1280);
        assertEquals(1280, landscape[0]);
        assertEquals(720, landscape[1]);

        int[] portrait = VisionImageProcessor.computeScaledDimensions(1080, 2400, 1280);
        assertEquals(576, portrait[0]);
        assertEquals(1280, portrait[1]);

        int[] smaller = VisionImageProcessor.computeScaledDimensions(800, 600, 1280);
        assertEquals(800, smaller[0]);
        assertEquals(600, smaller[1]);
    }
}

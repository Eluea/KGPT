package tn.eluea.kgpt.ui.lab.vision;

import org.junit.Test;

import static org.junit.Assert.*;

public class VisionGalleryCornerLogicTest {

    @Test
    public void singleItemRoundsAllFourOuterCorners() {
        assertArrayEquals(new boolean[]{true, true, true, true},
                VisionGalleryAdapter.computeSmartTileCorners(0, 1, 3, false));
        assertArrayEquals(new boolean[]{true, true, true, true},
                VisionGalleryAdapter.computeSmartTileCorners(0, 1, 3, true));
    }

    @Test
    public void twoItemsFormUnifiedRoundedStripInLtrAndRtl() {
        // LTR: tile 0 owns left corners, tile 1 owns right corners
        assertArrayEquals(new boolean[]{true, false, false, true},
                VisionGalleryAdapter.computeSmartTileCorners(0, 2, 3, false));
        assertArrayEquals(new boolean[]{false, true, true, false},
                VisionGalleryAdapter.computeSmartTileCorners(1, 2, 3, false));

        // RTL: tile 0 owns right corners, tile 1 owns left corners
        assertArrayEquals(new boolean[]{false, true, true, false},
                VisionGalleryAdapter.computeSmartTileCorners(0, 2, 3, true));
        assertArrayEquals(new boolean[]{true, false, false, true},
                VisionGalleryAdapter.computeSmartTileCorners(1, 2, 3, true));
    }

    @Test
    public void fullTwoRowsRoundsStrictlyFourOuterMosaicCorners() {
        assertArrayEquals(new boolean[]{true, false, false, false},
                VisionGalleryAdapter.computeSmartTileCorners(0, 6, 3, false));
        assertArrayEquals(new boolean[]{false, false, false, false},
                VisionGalleryAdapter.computeSmartTileCorners(1, 6, 3, false));
        assertArrayEquals(new boolean[]{false, true, false, false},
                VisionGalleryAdapter.computeSmartTileCorners(2, 6, 3, false));
        assertArrayEquals(new boolean[]{false, false, false, true},
                VisionGalleryAdapter.computeSmartTileCorners(3, 6, 3, false));
        assertArrayEquals(new boolean[]{false, false, false, false},
                VisionGalleryAdapter.computeSmartTileCorners(4, 6, 3, false));
        assertArrayEquals(new boolean[]{false, false, true, false},
                VisionGalleryAdapter.computeSmartTileCorners(5, 6, 3, false));
    }

    @Test
    public void staggeredSecondRowRoundsExposedExteriorConvexCornersCleanly() {
        // 4 items: row 0 has [0,1,2], row 1 has [3]
        assertArrayEquals(new boolean[]{true, false, false, false},
                VisionGalleryAdapter.computeSmartTileCorners(0, 4, 3, false));
        assertArrayEquals(new boolean[]{false, false, false, false},
                VisionGalleryAdapter.computeSmartTileCorners(1, 4, 3, false));
        assertArrayEquals(new boolean[]{false, true, true, false},
                VisionGalleryAdapter.computeSmartTileCorners(2, 4, 3, false));
        assertArrayEquals(new boolean[]{false, false, true, true},
                VisionGalleryAdapter.computeSmartTileCorners(3, 4, 3, false));
    }
}

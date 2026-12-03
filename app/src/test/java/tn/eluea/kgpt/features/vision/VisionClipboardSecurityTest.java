package tn.eluea.kgpt.features.vision;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.*;

public class VisionClipboardSecurityTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    @Test
    public void capabilityTokenGrantsReadOnlyAccessAndBlocksTraversalOrForgery() throws Exception {
        File filesDir = tempFolder.newFolder("files");
        File galleryDir = new File(filesDir, "vision_gallery");
        assertTrue(galleryDir.mkdirs());
        File img = new File(galleryDir, "ai_test_image.jpg");
        try (FileOutputStream fos = new FileOutputStream(img)) {
            // JPEG SOI + APP0 header bytes
            fos.write(new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0x00, 0x10});
        }
        File secretFile = new File(filesDir, "secret.txt");
        try (FileOutputStream fos = new FileOutputStream(secretFile)) {
            fos.write("api-key-secret".getBytes());
        }

        String token = VisionGalleryStore.mintOrGetClipToken(filesDir, img, "image/jpeg");
        assertNotNull(token);
        assertEquals(32, token.length());
        // Calling twice returns same token instead of bloating table
        assertEquals(token, VisionGalleryStore.mintOrGetClipToken(filesDir, img, "image/jpeg"));

        // Valid capability URI resolves exact image and MIME type
        VisionGalleryStore.AuthorizedClipFile valid =
                VisionGalleryStore.resolveAuthorizedClipPath(
                        filesDir, Arrays.asList("clip", token, "ai_test_image.jpg"));
        assertNotNull(valid);
        assertEquals(img.getCanonicalPath(), valid.file.getCanonicalPath());
        assertEquals("image/jpeg", valid.mimeType);

        // Wrong filename or directory listing must be denied
        assertNull(VisionGalleryStore.resolveAuthorizedClipPath(
                filesDir, Collections.singletonList("clip")));
        assertNull(VisionGalleryStore.resolveAuthorizedClipPath(
                filesDir, Arrays.asList("clip", token, "../secret.txt")));
        assertNull(VisionGalleryStore.resolveAuthorizedClipPath(
                filesDir, Arrays.asList("clip", token, "other.jpg")));

        // 1-char altered token must be denied
        char flipped = token.charAt(0) == 'a' ? 'b' : 'a';
        String forgedToken = flipped + token.substring(1);
        assertNull(VisionGalleryStore.resolveAuthorizedClipPath(
                filesDir, Arrays.asList("clip", forgedToken, "ai_test_image.jpg")));

        // Secret file outside gallery/clipboard dir cannot even register a token
        assertNull(VisionGalleryStore.mintOrGetClipToken(filesDir, secretFile, "image/jpeg"));

        // Revoking removes access cleanly
        VisionGalleryStore.revokeTokenForFileName(filesDir, "ai_test_image.jpg");
        assertNull(VisionGalleryStore.resolveAuthorizedClipPath(
                filesDir, Arrays.asList("clip", token, "ai_test_image.jpg")));
    }
}

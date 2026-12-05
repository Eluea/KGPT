package tn.eluea.kgpt.core.downloader;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Verifies that SplitDownloaderManager accurately accepts the compiled :downloader
 * Feature Split APK (which AOSP PackageManager.getPackageArchiveInfo rejects with null!)
 * while rejecting base APKs and invalid files.
 */
public class SplitApkValidationTest {

    @Test
    public void verifyRealReleaseSplitApkPassesValidation() {
        File splitApk = new File("../downloader/build/outputs/apk/release/downloader-release.apk");
        if (!splitApk.exists()) {
            splitApk = new File("../downloader/build/outputs/apk/release/KGPT-split-downloader-release-v4.2.4.apk");
        }
        if (!splitApk.exists()) {
            splitApk = new File("downloader/build/outputs/apk/release/downloader-release.apk");
        }
        if (!splitApk.exists()) {
            splitApk = new File("downloader/build/outputs/apk/release/KGPT-split-downloader-release-v4.2.4.apk");
        }
        if (splitApk.exists()) {
            String err = SplitDownloaderManager.verifySplitArchiveStructure(splitApk, "tn.eluea.kgpt");
            assertNull("Expected downloader-release.apk to pass split validation, got: " + err, err);
        }
    }

    @Test
    public void verifyBaseApkIsDistinguishedFromSplitApk() {
        File baseApk = new File("build/outputs/apk/release/KGPT-release-v4.2.4.apk");
        if (!baseApk.exists()) {
            baseApk = new File("app/build/outputs/apk/release/KGPT-release-v4.2.4.apk");
        }
        if (baseApk.exists()) {
            String err = SplitDownloaderManager.verifySplitArchiveStructure(baseApk, "tn.eluea.kgpt");
            assertNotNull("Expected base APK to be rejected as non-split", err);
            assertTrue("Expected helpful base APK message, got: " + err,
                    err.contains("downloader-release.apk"));
        }
    }

    @Test
    public void verifyMissingOrEmptyFileIsRejected() {
        File missing = new File("non_existent_split_file_12345.apk");
        assertNotNull(SplitDownloaderManager.verifySplitArchiveStructure(missing, "tn.eluea.kgpt"));
    }

    @Test
    public void verifyCompatTokenExtractionHandlesValidAndLegacyZips() throws Exception {
        ByteArrayOutputStream withToken = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(withToken)) {
            zos.putNextEntry(new ZipEntry("assets/" + SplitCompatVerifier.SPLIT_COMPAT_ASSET));
            zos.write("abc123def4567890\n".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
        assertEquals("abc123def4567890",
                SplitCompatVerifier.readTokenFromZipStream(new ByteArrayInputStream(withToken.toByteArray())));

        ByteArrayOutputStream legacyZip = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(legacyZip)) {
            zos.putNextEntry(new ZipEntry("classes.dex"));
            zos.write(new byte[]{1, 2, 3, 4});
            zos.closeEntry();
        }
        assertNull(SplitCompatVerifier.readTokenFromZipStream(new ByteArrayInputStream(legacyZip.toByteArray())));
    }

    @Test
    public void verifyBuiltBaseAndSplitShareIdenticalCompatToken() throws Exception {
        File baseApk = new File("build/outputs/apk/release/KGPT-release-v4.2.4.apk");
        if (!baseApk.exists()) {
            baseApk = new File("app/build/outputs/apk/release/KGPT-release-v4.2.4.apk");
        }
        File splitApk = new File("../downloader/build/outputs/apk/release/downloader-release.apk");
        if (!splitApk.exists()) {
            splitApk = new File("../downloader/build/outputs/apk/release/KGPT-split-downloader-release-v4.2.4.apk");
        }
        if (!splitApk.exists()) {
            splitApk = new File("downloader/build/outputs/apk/release/downloader-release.apk");
        }
        if (!splitApk.exists()) {
            splitApk = new File("downloader/build/outputs/apk/release/KGPT-split-downloader-release-v4.2.4.apk");
        }
        if (baseApk.exists() && splitApk.exists()) {
            String appToken;
            try (ZipFile zip = new ZipFile(baseApk)) {
                ZipEntry entry = zip.getEntry("assets/" + SplitCompatVerifier.APP_COMPAT_ASSET);
                assertNotNull("Expected base APK to contain assets/" + SplitCompatVerifier.APP_COMPAT_ASSET, entry);
                try (InputStream is = zip.getInputStream(entry)) {
                    appToken = new String(is.readAllBytes(), StandardCharsets.UTF_8).trim();
                }
            }
            String splitToken = SplitCompatVerifier.readTokenFromZipFile(splitApk);
            assertNotNull("Expected split APK to contain assets/" + SplitCompatVerifier.SPLIT_COMPAT_ASSET, splitToken);
            assertEquals("Base and Split compat tokens must match for the same build", appToken, splitToken);
        }
    }
}

package tn.eluea.kgpt.i18n;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class StringsEncodingTest {

    private static final Pattern MOJIBAKE_ARABIC_OR_REPLACEMENT = Pattern.compile(
            "[\\u0600-\\u06FF\\u0750-\\u077F\\uFB50-\\uFDFF\\uFE70-\\uFEFC\\uFFFD]");

    private static File resolveResDir() {
        File direct = new File("src/main/res");
        if (direct.isDirectory()) return direct;
        File fromRoot = new File("app/src/main/res");
        if (fromRoot.isDirectory()) return fromRoot;
        fail("Could not locate app/src/main/res from CWD=" + new File(".").getAbsolutePath());
        return null;
    }

    private static boolean usesArabicScriptLocale(String dirName) {
        String lower = dirName.toLowerCase(Locale.ROOT);
        return lower.startsWith("values-ar")
                || lower.startsWith("values-ur")
                || lower.startsWith("values-fa")
                || lower.startsWith("values-ps")
                || lower.startsWith("values-ug")
                || lower.startsWith("values-ku");
    }

    @Test
    public void nonArabicLocalesContainZeroMojibakeOrWindows1252Artifacts() throws Exception {
        File resDir = resolveResDir();
        File[] valueDirs = resDir.listFiles(f -> f.isDirectory() && f.getName().startsWith("values"));
        assertTrue("Expected resource values directories", valueDirs != null && valueDirs.length > 0);

        List<String> failures = new ArrayList<>();
        for (File dir : valueDirs) {
            File stringsXml = new File(dir, "strings.xml");
            if (!stringsXml.isFile()) continue;

            String content = new String(Files.readAllBytes(stringsXml.toPath()), StandardCharsets.UTF_8);
            if (content.startsWith("\uFEFF")) {
                content = content.substring(1);
            }
            if (content.contains("â€¢") || content.indexOf('\uFFFD') >= 0) {
                failures.add(dir.getName() + "/strings.xml contains replacement/cp1252 bullet artifact");
            }
            if (!usesArabicScriptLocale(dir.getName())) {
                Matcher m = MOJIBAKE_ARABIC_OR_REPLACEMENT.matcher(content);
                if (m.find()) {
                    failures.add(dir.getName() + "/strings.xml contains unexpected Arabic/replacement char '"
                            + m.group() + "' at offset " + m.start());
                }
            }
        }

        assertTrue("Found mojibake in strings.xml:\n" + String.join("\n", failures), failures.isEmpty());
    }
}

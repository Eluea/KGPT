/*
 * Copyright (c) 2026 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.features.vision;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * Silent screenshot capturer running inside KGPT's own process using KernelSU / Magisk root (`su`).
 * Keeps Gboard clean (Gboard UID normally lacks su grant) and streams PNG bytes straight to disk
 * without leaving artifacts on external storage.
 */
public final class VisionScreenshotCapturer {

    private static final long CAPTURE_TIMEOUT_MS = 8000L;
    private static final long ROOT_CHECK_TIMEOUT_MS = 4000L;

    private VisionScreenshotCapturer() {
    }

    public static boolean isRootCaptureAvailable() {
        Process process = null;
        try {
            process = new ProcessBuilder("su", "-c", "id -u").start();
            ByteArrayOutputStream stdout = new ByteArrayOutputStream();
            drainStream(process.getInputStream(), stdout);
            if (!process.waitFor(ROOT_CHECK_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                process.destroyForcibly();
                return false;
            }
            if (process.exitValue() != 0) {
                return false;
            }
            String out = stdout.toString(StandardCharsets.UTF_8.name()).trim();
            return "0".equals(out);
        } catch (Throwable t) {
            return false;
        } finally {
            if (process != null) {
                try {
                    process.destroy();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    public static void captureScreenToRawPng(File outPngFile) throws IOException {
        if (outPngFile == null) {
            throw new IOException("Target screenshot file is null");
        }
        File parent = outPngFile.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }

        Process process = null;
        try {
            process = new ProcessBuilder("su", "-c", "screencap -p").start();
            final Process procRef = process;
            final ByteArrayOutputStream errBuf = new ByteArrayOutputStream();

            Thread stderrReader = new Thread(() -> {
                try {
                    drainStream(procRef.getErrorStream(), errBuf);
                } catch (Throwable ignored) {
                }
            }, "kgpt-screencap-err");
            stderrReader.start();

            try (InputStream is = process.getInputStream();
                 FileOutputStream fos = new FileOutputStream(outPngFile)) {
                byte[] buf = new byte[16384];
                int len;
                while ((len = is.read(buf)) != -1) {
                    fos.write(buf, 0, len);
                }
                fos.flush();
            }

            if (!process.waitFor(CAPTURE_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                process.destroyForcibly();
                throw new IOException("Screenshot capture timed out");
            }
            try {
                stderrReader.join(500L);
            } catch (InterruptedException ignored) {
            }

            int exitCode = process.exitValue();
            if (exitCode != 0 || outPngFile.length() == 0) {
                String err = errBuf.toString(StandardCharsets.UTF_8.name()).trim();
                throw new IOException(err.isEmpty()
                        ? "Root screencap failed (exit " + exitCode + ")"
                        : err);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Screenshot capture interrupted", e);
        } finally {
            if (process != null) {
                try {
                    process.destroy();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static void drainStream(InputStream is, ByteArrayOutputStream out) throws IOException {
        byte[] buf = new byte[1024];
        int len;
        while ((len = is.read(buf)) != -1) {
            out.write(buf, 0, len);
        }
    }
}

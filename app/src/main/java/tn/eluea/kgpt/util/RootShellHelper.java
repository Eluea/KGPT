/*
 * KGPT - AI in your keyboard
 * Copyright (C) 2024-2025 Amr Aldeeb @Eluea
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package tn.eluea.kgpt.util;

import java.io.BufferedReader;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * Bounded subprocess execution helper for shell and root (`su`) commands
 * (supports Magisk, KernelSU, and APatch `su` binaries). Enforces wall-clock
 * timeouts, drains combined stdout/stderr concurrently to avoid pipe deadlocks,
 * and cleans up timed-out child processes via destroyForcibly().
 */
public final class RootShellHelper {

    public static final long DEFAULT_TIMEOUT_MS = 8_000L;
    private static final int MAX_OUTPUT_CHARS = 1_000_000;

    public static final class CommandResult {
        public final int exitCode;
        public final String output;
        public final boolean timedOut;
        public final String error;

        CommandResult(int exitCode, String output, boolean timedOut, String error) {
            this.exitCode = exitCode;
            this.output = output != null ? output : "";
            this.timedOut = timedOut;
            this.error = error;
        }

        public boolean isSuccess() {
            return !timedOut && error == null && exitCode == 0;
        }
    }

    private RootShellHelper() {
    }

    public static CommandResult runShellCommand(String command, long timeoutMs) {
        if (command == null || command.trim().isEmpty()) {
            return new CommandResult(-1, "", false, "Empty command");
        }
        return executeProcess(new ProcessBuilder("sh", "-c", command), null, timeoutMs);
    }

    public static CommandResult runRootCommand(String command, long timeoutMs) {
        if (command == null || command.trim().isEmpty()) {
            return new CommandResult(-1, "", false, "Empty root command");
        }
        return executeProcess(new ProcessBuilder("su"), command, timeoutMs);
    }

    private static CommandResult executeProcess(ProcessBuilder builder, String stdinCommand, long timeoutMs) {
        long effectiveTimeout = timeoutMs > 0 ? timeoutMs : DEFAULT_TIMEOUT_MS;
        Process process = null;
        Thread readerThread = null;
        final StringBuilder output = new StringBuilder();
        final Throwable[] readError = new Throwable[1];

        try {
            builder.redirectErrorStream(true);
            process = builder.start();

            if (stdinCommand != null) {
                try (DataOutputStream os = new DataOutputStream(process.getOutputStream())) {
                    byte[] cmdBytes = (stdinCommand + "\nexit\n").getBytes(StandardCharsets.UTF_8);
                    os.write(cmdBytes);
                    os.flush();
                } catch (IOException writeEx) {
                    // Closed pipe (e.g., su denied root immediately); continue to collect output/exit code.
                    readError[0] = writeEx;
                }
            } else {
                try {
                    process.getOutputStream().close();
                } catch (IOException ignored) {
                }
            }

            final Process runningProcess = process;
            readerThread = new Thread(() -> {
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(runningProcess.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        if (output.length() < MAX_OUTPUT_CHARS) {
                            output.append(line).append('\n');
                        }
                    }
                } catch (Throwable t) {
                    if (readError[0] == null) {
                        readError[0] = t;
                    }
                }
            }, "KGPT_ShellReader");
            readerThread.setDaemon(true);
            readerThread.start();

            boolean finished = process.waitFor(effectiveTimeout, TimeUnit.MILLISECONDS);
            if (!finished) {
                process.destroyForcibly();
                readerThread.join(400L);
                return new CommandResult(-1, output.toString(), true, "Command timed out after " + effectiveTimeout + "ms");
            }

            readerThread.join(1_000L);
            int code = process.exitValue();
            return new CommandResult(code, output.toString(), false, null);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            if (process != null) {
                process.destroyForcibly();
            }
            return new CommandResult(-1, output.toString(), true, "Interrupted");
        } catch (Throwable t) {
            if (process != null) {
                process.destroyForcibly();
            }
            String errMsg = t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
            return new CommandResult(-1, output.toString(), false, errMsg);
        } finally {
            if (process != null) {
                try {
                    process.getInputStream().close();
                } catch (IOException ignored) {
                }
                try {
                    process.getErrorStream().close();
                } catch (IOException ignored) {
                }
                process.destroy();
            }
        }
    }
}

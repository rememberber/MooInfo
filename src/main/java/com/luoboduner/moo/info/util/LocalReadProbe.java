package com.luoboduner.moo.info.util;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

/** Runs only caller-specified read-only local probes, with bounded output and time.
 * No command output, arguments or user machine identifiers are logged. */
public final class LocalReadProbe {
    private LocalReadProbe() {}
    public static byte[] run(List<String> command, int timeoutMillis, int maxBytes) {
        Process process = null;
        try {
            process = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            Process child = process;
            FutureTask<byte[]> bytes = new FutureTask<>(() -> readBounded(child.getInputStream(), maxBytes));
            Thread.ofVirtual().start(bytes);
            if (!process.waitFor(timeoutMillis, TimeUnit.MILLISECONDS) || process.exitValue() != 0) return null;
            return bytes.get(Math.max(100, timeoutMillis), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Exception e) {
            return null;
        } finally {
            if (process != null) {
                if (process.isAlive()) process.destroyForcibly();
                try { process.getInputStream().close(); } catch (IOException ignored) {}
                try { process.getOutputStream().close(); } catch (IOException ignored) {}
                try { process.getErrorStream().close(); } catch (IOException ignored) {}
            }
        }
    }

    private static byte[] readBounded(InputStream in, int limit) throws IOException {
        try (in; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int n;
            while ((n = in.read(buffer)) >= 0) {
                if (out.size() + n > limit) throw new IOException("Local probe output too large");
                out.write(buffer, 0, n);
            }
            return out.toByteArray();
        }
    }
}

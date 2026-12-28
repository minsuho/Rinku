package de.keksuccino.rinku;

import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * GTWebUI fork: when the game is closing but the process is still alive after a while (CEF shutdown stuck, a mod's
 * non-daemon thread, a stuck shutdown hook), dump all threads to a file, kill child processes and halt the JVM.
 * The thread is a daemon, so a normal exit never waits for it.
 */
public final class RinkuExitWatchdog {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final long TIMEOUT_MS = Long.getLong("rinku.exitWatchdogMs", 20_000L);
    private static final AtomicBoolean STARTED = new AtomicBoolean();

    private RinkuExitWatchdog() {
    }

    public static void start(Path logDir) {
        if (TIMEOUT_MS <= 0 || !STARTED.compareAndSet(false, true)) {
            return;
        }
        Thread t = new Thread(() -> run(logDir), "Rinku-ExitWatchdog");
        t.setDaemon(true);
        t.start();
    }

    private static void run(Path logDir) {
        try {
            Thread.sleep(TIMEOUT_MS);
        } catch (InterruptedException e) {
            return;
        }
        Path dump = logDir.resolve("gtwebui-exit-hang-" + System.currentTimeMillis() + ".txt");
        try {
            Files.createDirectories(logDir);
            Files.writeString(dump, threadDump(), StandardCharsets.UTF_8);
        } catch (Throwable e) {
            dump = null;
        }
        // The logger may already be shut down; stderr still reaches the launcher.
        String msg = "[Rinku] game still running " + TIMEOUT_MS / 1000 + " s after close, forcing exit"
                + (dump != null ? " (threads: " + dump + ")" : "");
        System.err.println(msg);
        try {
            LOGGER.warn(msg);
        } catch (Throwable ignored) {
        }
        try {
            ProcessHandle.current().descendants().forEach(ProcessHandle::destroyForcibly);
        } catch (Throwable ignored) {
        }
        Runtime.getRuntime().halt(0);
    }

    private static String threadDump() {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<Thread, StackTraceElement[]> e : Thread.getAllStackTraces().entrySet()) {
            Thread th = e.getKey();
            sb.append('"').append(th.getName()).append('"')
                    .append(th.isDaemon() ? " daemon" : "")
                    .append(' ').append(th.getState()).append('\n');
            for (StackTraceElement el : e.getValue()) {
                sb.append("    at ").append(el).append('\n');
            }
            sb.append('\n');
        }
        return sb.toString();
    }
}

package net.dimaskama.mcef.impl;

import com.mojang.blaze3d.systems.RenderSystem;
import de.keksuccino.rinku.Rinku;
import de.keksuccino.rinku.binarydownload.RinkuDownloadListener;
import java.util.concurrent.CompletableFuture;
import net.dimaskama.mcef.api.MCEFApi;
import net.dimaskama.mcef.api.MCEFBrowser;

/** Rinku starts CEF by itself on the title screen; this only reports it. */
public final class RinkuMcefApi implements MCEFApi, MCEFApi.Initialization {

    private static final RinkuMcefApi INSTANCE = new RinkuMcefApi();

    private final CompletableFuture<MCEFApi> future = new CompletableFuture<>();
    private boolean exitGuardStarted;

    private RinkuMcefApi() {
        if (Rinku.isInitialized()) {
            future.complete(this);
        } else if (!Rinku.isInitializationAllowed()) {
            fail();
        } else {
            Rinku.scheduleForInit(ok -> {
                if (ok) future.complete(this);
                else fail();
            });
        }
    }

    public static Initialization initialization() {
        return INSTANCE;
    }

    public static MCEFApi await() {
        // CEF starts on the render thread: waiting there would never end
        if (!INSTANCE.future.isDone() && RenderSystem.isOnRenderThread()) {
            throw new IllegalStateException("CEF is not running yet, use MCEFApi.getInstanceFuture()");
        }
        return INSTANCE.future.join();
    }

    private void fail() {
        future.completeExceptionally(new IllegalStateException("Rinku could not start CEF"));
    }

    @Override
    public MCEFBrowser createBrowser(String url, boolean transparent) {
        if (!exitGuardStarted && RenderSystem.isOnRenderThread()) {
            exitGuardStarted = true;
            startExitGuard(Thread.currentThread());
        }
        return new RinkuMcefBrowser(Rinku.createBrowser(url, transparent));
    }

    /**
     * ACAmonitor never stops its local HttpServer, whose non-daemon thread keeps the JVM alive after the game has
     * ended until the vanilla watchdog writes a crash report. The render thread is the JVM's main thread, so once it
     * is dead the game has finished saving and closing.
     */
    private static void startExitGuard(Thread renderThread) {
        Thread guard = new Thread(() -> {
            try {
                renderThread.join();
                Thread.sleep(3000);
            } catch (InterruptedException e) {
                return;
            }
            System.exit(0);
        }, "Rinku-McefExitGuard");
        guard.setDaemon(true);
        guard.start();
    }

    @Override
    public Stage getStage() {
        if (future.isDone()) return Stage.DONE;
        return RinkuDownloadListener.INSTANCE.isDone() ? Stage.INITIALIZING : Stage.DOWNLOADING;
    }

    @Override
    public float getPercentage() {
        return RinkuDownloadListener.INSTANCE.getProgress();
    }

    @Override
    public CompletableFuture<MCEFApi> getFuture() {
        return future;
    }
}

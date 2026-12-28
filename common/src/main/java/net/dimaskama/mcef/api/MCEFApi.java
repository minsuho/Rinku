package net.dimaskama.mcef.api;

import net.dimaskama.mcef.impl.RinkuMcefApi;
import java.util.concurrent.CompletableFuture;

/** GTWebUI fork: the MCEF Modern 0.3.4 API, served by Rinku's CEF (one CEF per process). */
public interface MCEFApi {

    static Initialization initialize() {
        return RinkuMcefApi.initialization();
    }

    /** Completes on the render thread once CEF runs, exceptionally if it cannot start. */
    static CompletableFuture<MCEFApi> getInstanceFuture() {
        return initialize().getFuture();
    }

    static MCEFApi getInstance() {
        return RinkuMcefApi.await();
    }

    MCEFBrowser createBrowser(String url, boolean transparent);

    interface Initialization {

        Stage getStage();

        float getPercentage();

        CompletableFuture<MCEFApi> getFuture();

        default boolean isDone() {
            return getStage() == Stage.DONE;
        }

        enum Stage {
            NOT_STARTED,
            DOWNLOADING,
            EXTRACTING,
            INSTALL,
            INITIALIZING,
            DONE
        }
    }
}

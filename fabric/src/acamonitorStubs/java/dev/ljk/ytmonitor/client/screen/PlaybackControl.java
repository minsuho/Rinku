package dev.ljk.ytmonitor.client.screen;

import net.dimaskama.mcef.api.MCEFBrowser;

/** Compile-time signature of the ACAmonitor class (package-private there); never packaged. */
public final class PlaybackControl {

    public static native void preparePageScreen(MCEFBrowser browser, int volume, boolean playing, int ticks);
}

package dev.ljk.ytmonitor.client.screen;

/** Compile-time signature of the ACAmonitor class; never packaged. */
public final class RemoteScreen {
    public native String url();

    public native byte orientation();

    public native dev.ljk.ytmonitor.geometry.PanelGeometry geometry();

    public native double widthBlocks();

    public native double heightBlocks();

    public native double centerX();

    public native double centerY();

    public native double centerZ();

    public native double rangeBlocks();
}

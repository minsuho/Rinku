package net.dimaskama.mcef.impl;

import com.mojang.blaze3d.platform.cursor.CursorType;
import com.mojang.blaze3d.platform.cursor.CursorTypes;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import de.keksuccino.rinku.RinkuBrowser;
import net.dimaskama.mcef.api.MCEFBrowser;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import org.cef.browser.CefBrowser;
import org.cef.misc.CefCursorType;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

final class RinkuMcefBrowser implements MCEFBrowser {

    private static final long CREATION_TIMEOUT_NANOS = TimeUnit.SECONDS.toNanos(60);

    private final RinkuBrowser browser;
    private final long createdAt = System.nanoTime();
    private volatile int cursor;
    private boolean closed;

    RinkuMcefBrowser(RinkuBrowser browser) {
        this.browser = browser;
        // MCEF only reports the cursor, Rinku's default listener would change the game window's
        browser.setCursorChangeListener(id -> cursor = id);
    }

    @Override
    public void resize(int width, int height) {
        browser.resize(width, height);
    }

    @Override
    public void setFocus(boolean focus) {
        browser.setFocus(focus);
    }

    @Override
    public void onMouseClicked(MouseButtonEvent event, boolean doubleClick) {
        browser.sendMousePress((int) event.x(), (int) event.y(), event.button());
    }

    @Override
    public void onMouseReleased(MouseButtonEvent event) {
        browser.sendMouseRelease((int) event.x(), (int) event.y(), event.button());
    }

    @Override
    public void onMouseScrolled(int x, int y, double amount) {
        browser.sendMouseWheel(x, y, amount, 0);
    }

    @Override
    public void onMouseMoved(int x, int y) {
        browser.sendMouseMove(x, y);
    }

    @Override
    public void onKeyPressed(KeyEvent event) {
        browser.sendKeyPress(event);
    }

    @Override
    public void onKeyReleased(KeyEvent event) {
        browser.sendKeyRelease(event);
    }

    @Override
    public void onCharTyped(CharacterEvent event) {
        for (char c : Character.toChars(event.codepoint())) browser.sendKeyTyped(c, 0);
    }

    @Override
    public GpuTexture getTexture() {
        return !closed && browser.isTextureReady() ? browser.getRenderer().getTexture() : null;
    }

    @Override
    public GpuTextureView getTextureView() {
        if (closed || !browser.isTextureReady()) return null;
        return Minecraft.getInstance().getTextureManager().getTexture(browser.getTextureIdentifier()).getTextureView();
    }

    @Override
    public CursorType getCursorType() {
        return switch (CefCursorType.fromId(cursor)) {
            case CROSS -> CursorTypes.CROSSHAIR;
            case HAND -> CursorTypes.POINTING_HAND;
            case IBEAM -> CursorTypes.IBEAM;
            case NORTH_RESIZE, SOUTH_RESIZE, NORTH_SOUTH_RESIZE -> CursorTypes.RESIZE_NS;
            case EAST_RESIZE, WEST_RESIZE, EAST_WEST_RESIZE -> CursorTypes.RESIZE_EW;
            default -> CursorTypes.ARROW;
        };
    }

    /**
     * CEF creates the native browser later, on its own thread. JCEF answers a close() made before that by closing the
     * browser inside OnAfterCreated, and CEF then crashes on the browser it is still creating. ACAmonitor does this
     * when the server sends the same state twice right after joining, so the close waits for the creation.
     */
    @Override
    public void close() {
        if (closed) return;
        closed = true;
        closeOnceCreated();
    }

    private void closeOnceCreated() {
        // Checked before the delay: isValid() turns true shortly before OnAfterCreated returns
        boolean ready = browser.isValid() || System.nanoTime() - createdAt > CREATION_TIMEOUT_NANOS;
        CompletableFuture.delayedExecutor(100, TimeUnit.MILLISECONDS, Minecraft.getInstance())
                .execute(ready ? browser::close : this::closeOnceCreated);
    }

    @Override
    public CefBrowser getCefBrowser() {
        return browser;
    }
}

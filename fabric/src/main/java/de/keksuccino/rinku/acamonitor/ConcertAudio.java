package de.keksuccino.rinku.acamonitor;

import dev.ljk.ytmonitor.client.screen.RemoteScreen;
import net.dimaskama.mcef.api.MCEFBrowser;
import net.minecraft.client.Minecraft;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class ConcertAudio {
    private static boolean disabled;

    private ConcertAudio() {}

    public static void update(Minecraft minecraft, RemoteScreen screen, MCEFBrowser browser) {
        if (disabled) return;
        try {
            send(minecraft, screen, browser);
        } catch (RuntimeException | LinkageError failure) {
            disable(failure);
        }
    }

    public static void disable(Throwable failure) {
        if (disabled) return;
        disabled = true;
        System.getLogger("Rinku").log(System.Logger.Level.WARNING,
                "Concert spatial audio disabled for this session: " + failure.getClass().getSimpleName());
    }

    private static void send(Minecraft minecraft, RemoteScreen screen, MCEFBrowser browser) {
        double width = screen.widthBlocks();
        if (!ConcertScreen.supported(width, screen.heightBlocks()) || !ConcertScreen.isConcertPage(screen.url())
                || !ConcertScreen.PAGE.equals(browser.getCefBrowser().getURL())) return;
        int face = screen.orientation();
        if (face < 0 || face > 3) return;
        var camera = minecraft.gameRenderer.mainCamera();
        var eye = camera.position();
        var center = new Vector3f((float) (screen.centerX() - eye.x), (float) (screen.centerY() - eye.y),
                (float) (screen.centerZ() - eye.z));
        var g = screen.geometry();
        float rad = (float) (Math.PI / 180);
        var rotation = new Quaternionf().rotationXYZ(g.rx() * rad, g.ry() * rad, g.rz() * rad);
        var leftDir = direction(center, edge(face, -width / 2, rotation), camera.rotation());
        var rightDir = direction(center, edge(face, width / 2, rotation), camera.rotation());
        if (!leftDir.isFinite() || !rightDir.isFinite()) return;
        PageHelper.run(browser, "if(location.href==='" + ConcertScreen.PAGE + "')window.__rinkuSpeakers?.("
                + leftDir.x + "," + leftDir.y + "," + leftDir.z + ","
                + rightDir.x + "," + rightDir.y + "," + rightDir.z + ");");
    }

    // ScreenRenderer draws 0.01 outside the block face, then rotates about the block center.
    static Vector3f edge(int face, double offset, Quaternionf rotation) {
        float u = (float) offset;
        var v = switch (face) {
            case 0 -> new Vector3f(-u, 0, -0.51f);
            case 1 -> new Vector3f(u, 0, 0.51f);
            case 2 -> new Vector3f(-0.51f, 0, u);
            case 3 -> new Vector3f(0.51f, 0, -u);
            default -> throw new IllegalArgumentException("Not a wall");
        };
        return v.rotate(rotation);
    }

    // Camera-local +X right, +Y up, -Z forward, as in Web Audio.
    static Vector3f direction(Vector3f center, Vector3f edge, Quaternionf camera) {
        var v = new Vector3f(center).add(edge);
        if (v.lengthSquared() < 1e-8f) return new Vector3f(0, 0, -1);
        return camera.transformInverse(v.normalize());
    }
}

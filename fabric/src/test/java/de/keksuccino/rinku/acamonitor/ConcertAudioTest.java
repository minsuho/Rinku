package de.keksuccino.rinku.acamonitor;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import static org.junit.jupiter.api.Assertions.*;

class ConcertAudioTest {
    @Test
    @ResourceLock(Resources.SYSTEM_PROPERTIES)
    void serverPagePrefixOnlyAppliesToExactConcertPanels() {
        String key = "rinku.concertWidth";
        String old = System.clearProperty(key);
        String page = ConcertScreen.PAGE;
        try {
            for (String url : new String[]{page, "page:" + page}) {
                assertTrue(ConcertScreen.isConcertPage(url));
                assertArrayEquals(new int[]{3312, 768}, ConcertScreen.size(69, 16, url));
                assertArrayEquals(new int[]{3916, 1080}, ConcertScreen.size(87, 24, url));
                assertNull(ConcertScreen.size(69, 24, url));
                assertNull(ConcertScreen.size(87, 16, url));
                for (String suffix : new String[]{"/", "2", "?test=1", "#other"}) {
                    assertFalse(ConcertScreen.isConcertPage(url + suffix));
                    assertNull(ConcertScreen.size(69, 16, url + suffix));
                    assertNull(ConcertScreen.size(87, 24, url + suffix));
                }
            }
            for (String other : new String[]{null, "", "page:page:" + page, "PAGE:" + page,
                    " " + page, page.replace("://", "://other.")}) {
                assertFalse(ConcertScreen.isConcertPage(other));
                assertNull(ConcertScreen.size(69, 16, other));
                assertNull(ConcertScreen.size(87, 24, other));
            }
        } finally {
            if (old == null) System.clearProperty(key);
            else System.setProperty(key, old);
        }
    }

    @Test
    void onlyExistingVolumeControlsDistance() {
        assertEquals(0, DistanceVolume.fade(0, 10, 100));
        assertEquals(40, DistanceVolume.fade(80, 50, 100));
        assertEquals(0, DistanceVolume.fade(80, 100, 100));
        assertEquals(0, DistanceVolume.fade(80, 110, 100));
    }

    @Test
    void audienceAndCamera() {
        for (int width : new int[]{69, 87}) checkWall(width);
    }

    private void checkWall(int width) {
        // Camera yaw in Minecraft degrees when facing each wall.
        int[] yaw = {0, 180, -90, 90};
        for (int i = 0; i < yaw.length; i++) {
            var facing = new Quaternionf().rotationY((float) Math.toRadians(180 - yaw[i]));
            var center = facing.transform(new Vector3f(0, 0, -40));
            for (int side : new int[]{-1, 1}) {
                var edge = ConcertAudio.edge(i, side * width / 2.0, new Quaternionf());
                var front = ConcertAudio.direction(center, edge, facing);
                assertTrue(front.x * side > 0 && front.z < 0);
                assertEquals(width / 2.0 / 39.49, Math.abs(front.x / front.z), 1e-5);
                var back = ConcertAudio.direction(center, edge, new Quaternionf(facing).rotateY(3.1415927f));
                assertTrue(back.x * side < 0 && back.z > 0);
                for (int turn : new int[]{-1, 1}) {
                    var tilted = ConcertAudio.direction(center, edge, new Quaternionf(facing).rotateX(turn * 1.57f));
                    assertTrue(tilted.y * turn < 0 && tilted.x * side > 0);
                    var head = ConcertAudio.direction(center, edge, new Quaternionf(facing).rotateY(turn * 1.57f));
                    assertTrue(head.x * turn > 0);
                    var offset = facing.transform(new Vector3f(-turn * width, 0, -40));
                    assertTrue(ConcertAudio.direction(offset, edge, facing).x * turn < 0);
                }
            }
        }
        assertEquals(-width / 2f, ConcertAudio.edge(1, width / 2.0,
                new Quaternionf().rotateY((float) Math.PI / 2)).z, 1e-4);
    }
}

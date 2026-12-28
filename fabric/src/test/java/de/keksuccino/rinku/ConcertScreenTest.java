package de.keksuccino.rinku;

import de.keksuccino.rinku.acamonitor.ConcertScreen;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import static org.junit.jupiter.api.Assertions.*;

class ConcertScreenTest {
    @Test
    @ResourceLock(Resources.SYSTEM_PROPERTIES)
    void onlyConcertPanelsUseNativeSizeOrExplicitFallback() {
        String key = "rinku.concertWidth";
        String old = System.clearProperty(key);
        try {
            assertArrayEquals(new int[]{3312, 768}, ConcertScreen.size(69, 16));
            assertArrayEquals(new int[]{3916, 1080}, ConcertScreen.size(87, 24));
            assertTrue(ConcertScreen.linear(3312, 768));
            assertTrue(ConcertScreen.linear(3916, 1080));
            assertFalse(ConcertScreen.linear(3915, 1080));
            assertNull(ConcertScreen.size(87, 24, "about:blank"));
            assertNull(ConcertScreen.size(69, 16, "about:blank"));
            assertNull(ConcertScreen.size(69, 24));
            assertNull(ConcertScreen.size(87, 16));
            assertNull(ConcertScreen.size(16, 9));
            for (String invalid : new String[]{"", "invalid", "-1", "0", "4096", "0x780"}) {
                System.setProperty(key, invalid);
                assertArrayEquals(new int[]{3312, 768}, ConcertScreen.size(69, 16));
                assertNull(ConcertScreen.size(68, 16));
            }
            for (int[] size : new int[][]{{1920, 445}, {2560, 594}, {3312, 768}}) {
                System.setProperty(key, Integer.toString(size[0]));
                assertArrayEquals(size, ConcertScreen.size(69, 16));
                assertEquals(size[0] > 1920, ConcertScreen.linear(size[0], size[1]));
                int[] big = ConcertScreen.size(87, 24);
                assertArrayEquals(switch (size[0]) {
                    case 1920 -> new int[]{1920, 530};
                    case 2560 -> new int[]{2560, 706};
                    default -> new int[]{3916, 1080};
                }, big);
                assertNull(ConcertScreen.size(16, 9));
                assertNull(ConcertScreen.size(69, 15));
                assertNull(ConcertScreen.size(16, 69));
            }
        } finally {
            if (old == null) System.clearProperty(key);
            else System.setProperty(key, old);
        }
    }
}

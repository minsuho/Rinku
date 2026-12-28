package de.keksuccino.rinku.acamonitor;

/** Only concert panels need to exceed ACAmonitor's 1920px cap. */
public final class ConcertScreen {
    static final String PAGE = "https://concert.gitter0.xyz/screen";

    private ConcertScreen() {}

    static boolean supported(double width, double height) {
        return width == 69 && height == 16 || width == 87 && height == 24;
    }

    // ACA keeps the optional page: prefix on RemoteScreen, but strips it for CEF.
    static boolean isConcertPage(String url) {
        return PAGE.equals(url) || ("page:" + PAGE).equals(url);
    }

    public static int[] size(double width, double height, String url) {
        return isConcertPage(url) ? size(width, height) : null;
    }

    public static int[] size(double width, double height) {
        if (!supported(width, height)) return null;
        int limit = switch (System.getProperty("rinku.concertWidth", "")) {
            case "1920" -> 1920;
            case "2560" -> 2560;
            default -> 0;
        };
        if (limit != 0) return new int[]{limit, (int) Math.round(limit * height / width)};
        if (width == 69) return new int[]{3312, 768};
        return new int[]{3916, 1080};
    }

    public static boolean linear(int width, int height) {
        return width > 1920 && (matches(width, height, 69, 16)
                || matches(width, height, 87, 24));
    }

    private static boolean matches(int width, int height, int columns, int rows) {
        int[] size = size(columns, rows);
        return width == size[0] && height == size[1];
    }
}

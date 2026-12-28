package de.keksuccino.rinku.acamonitor;

public final class DistanceVolume {

    private DistanceVolume() {
    }

    public static int fade(int volume, double distance, double range) {
        if (distance >= range) return 0;
        return (int) Math.round(volume * (1.0 - distance / range));
    }
}

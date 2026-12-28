package dev.ljk.ytmonitor.client.net;

/** Compile-time signature of the ACAmonitor class; never packaged. */
public record PersonalPlayPayload(String url, long referenceTimestampMillis, long referencePositionSeconds, boolean playing) {
}

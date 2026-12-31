package org.locallecture.recorder;

import java.util.Arrays;

/** Audio time advances on successful microphone writes, never on a UI refresh. */
final class LiveWaveform {
    static final int COLUMNS = 75;
    static final int NOW = COLUMNS / 2;
    private final int[] levels = new int[COLUMNS];
    private long revision;

    synchronized void reset() {
        Arrays.fill(levels, 0);
        revision++;
    }

    synchronized void append(int peak) {
        System.arraycopy(levels, 1, levels, 0, NOW);
        levels[NOW] = (int) Math.round(10 * Math.sqrt(Math.min(1, peak / 11000.)));
        revision++;
    }

    synchronized long snapshot(int[] dest, long previous) {
        if (previous != revision) System.arraycopy(levels, 0, dest, 0, COLUMNS);
        return revision;
    }
}

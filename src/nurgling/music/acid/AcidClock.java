package nurgling.music.acid;

import haven.Audio;

/**
 * The time the acid voices render against: one smoothed clock for all of them.
 *
 * The audio thread asks each sound for a block when the sound card has room, and those requests come unevenly.
 * Reading the wall clock at each request put every note early or late by that unevenness (tens of ms: a sloppy hat
 * line). Here each block advances the clock by exactly its own length and the clock is only nudged toward the wall
 * clock, so notes land evenly. Voices asked within the same mixing pass get the same time, so they stay in step.
 */
final class AcidClock {
    private static final double FS = Audio.SAMPLE_RATE;
    /** Calls closer together than this are the same mixing pass. */
    private static final long SAME_PASS_NS = 3_000_000L;
    /** Further off than this (a stall, a new song), jump to the wall clock instead of drifting toward it. */
    private static final double RESET = 0.25;
    /** How much of the error to correct per block: slow enough to smooth uneven requests out. */
    private static final double CORRECT = 0.02;
    private static final double REPORT_EVERY = 10.0;

    private static double est = Double.NaN;
    private static long lastCall = 0;
    private static int lastBlock = 0;
    private static double worst = 0, reportAt = 0;

    private AcidClock() {
    }

    /** The wall-clock time (seconds) at the start of the block a voice is asked for, {@code ns} samples long. */
    static double blockStart(int ns) {
        return step(System.nanoTime(), System.currentTimeMillis() / 1000.0, ns);
    }

    /** {@link #blockStart} with the clocks given: {@code now} in ns, {@code wall} in seconds. */
    static synchronized double step(long now, double wall, int ns) {
        if (Double.isNaN(est) || now - lastCall > 1_000_000_000L) {
            est = wall;
        } else if (now - lastCall > SAME_PASS_NS) {
            est += lastBlock / FS;
            double err = wall - est;
            if (Math.abs(err) > RESET) {
                est = wall;
            } else {
                est += err * CORRECT;
                worst = Math.max(worst, Math.abs(err));
            }
            if (wall > reportAt) {
                if (reportAt > 0)
                    System.out.printf(java.util.Locale.ROOT, "[Acid] audio requests came up to %.1f ms off even spacing (smoothed out)%n", worst * 1000);
                worst = 0;
                reportAt = wall + REPORT_EVERY;
            }
        }
        lastCall = now;
        lastBlock = ns;
        return est;
    }
}

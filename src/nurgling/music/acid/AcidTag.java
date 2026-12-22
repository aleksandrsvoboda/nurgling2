package nurgling.music.acid;

/**
 * How a Nurgling client marks its notes as acid, inside the note times the game already sends. Vanilla clients just
 * hear notes a few milliseconds shorter.
 *
 * <ul>
 * <li><b>Acid and the knobs</b> are in note lengths: (end - start) mod {@link #DQ} lands in one of {@link #LEVELS}
 * levels, a 4-bit code per note. Notes go in frames of {@link #FRAME}: {@link #CODE_A}, {@link #CODE_B}, then the
 * five knobs and a saw/square bit with a 3-bit checksum (see {@link AcidKnobs}). A listener takes a player as acid
 * after two good frames in a row and uses that player's knobs; two frames' worth of notes without one, and the
 * player is back to the plain instrument.</li>
 * <li><b>Accent</b> is in the gap between note starts: (start - previous start) mod {@link #AQ} near the middle
 * means accent, near 0 means none. It moves a start by at most 3.9 ms.</li>
 * <li><b>Slide</b> needs no tag: a note whose start meets the previous note's end ({@link #TIE}) slides.</li>
 * </ul>
 * Both are differences of times from one player, so they survive if the server shifts that player's times.
 */
public final class AcidTag {
    public static final double DQ = 1.0 / 32;
    public static final int LEVELS = 16;
    /** The frame's two sync codes. */
    public static final int CODE_A = 5, CODE_B = 11;
    public static final int FRAME = 8;
    public static final double AQ = 1.0 / 256;
    /** A tagged note ends at least this long before its stop time, so no tagged note looks tied. */
    public static final double MIN_GAP = 0.012;
    /** A start within this of the previous end is a tie (slide). */
    public static final double TIE = 0.005;

    private AcidTag() {
    }

    /** The tagged end of a note that starts at {@code start} and would end at {@code end}. Never later than {@code end}. */
    public static double encodeEnd(double start, double end, int code) {
        double c = (code + 0.5) / LEVELS * DQ;
        double n = Math.floor((end - start - MIN_GAP - c) / DQ);
        if (n < 0)
            n = 0;
        return start + n * DQ + c;
    }

    /** The length level of a note, or -1 when it has no length yet. */
    public static int decodeLength(double start, double end) {
        double d = end - start;
        if (d <= 0)
            return -1;
        double frac = (d % DQ) / DQ;
        return (int) Math.floor(frac * LEVELS) % LEVELS;
    }

    /** A start moved to carry the accent bit, at most {@code AQ} from where it was. */
    public static double encodeStart(double prevStart, double start, boolean accent) {
        double ioi = start - prevStart;
        double q = Math.round(ioi / AQ) * AQ + (accent ? AQ / 2 : 0);
        return prevStart + q;
    }

    public static boolean decodeAccent(double prevStart, double start) {
        double frac = ((start - prevStart) % AQ) / AQ;
        if (frac < 0)
            frac += 1;
        return frac >= 0.25 && frac < 0.75;
    }
}

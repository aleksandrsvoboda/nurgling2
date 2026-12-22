package nurgling.music.acid;

/**
 * A listener's view of one player: is that player tagging notes as acid, and with which knobs (see {@link AcidTag})?
 * Fed each finished note; tied notes carry no code and are skipped. Not thread-safe.
 */
public final class AcidDetector {
    private final int[] last = new int[AcidTag.FRAME];
    private int count = 0, lastFrameEnd = Integer.MIN_VALUE / 2, run = 0;
    private boolean acid = false;
    private AcidKnobs knobs = null;

    public boolean acid() {
        return acid;
    }

    /** The player's knobs from their last good frame, or null before one arrived. */
    public AcidKnobs knobs() {
        return knobs;
    }

    /**
     * A note that started at {@code start} and ended at {@code end}, followed by a note at {@code next}.
     * @return the note's code, or -1 when it carried none (tied, or no end yet)
     */
    public int observe(double start, double end, double next) {
        if (Double.isNaN(end) || end <= 0 || Double.isNaN(start))
            return -1;
        /* A slide, or not the last note of its moment (a drum burst, a chord): no code. */
        if (Math.abs(next - end) <= AcidTag.TIE || (next >= start && next - start < DrumMap.BURST))
            return -1;
        int code = AcidTag.decodeLength(start, end);
        last[count % AcidTag.FRAME] = code;
        count++;
        if (count >= AcidTag.FRAME) {
            int[] f = new int[AcidTag.FRAME];
            for (int i = 0; i < AcidTag.FRAME; i++)
                f[i] = last[(count + i) % AcidTag.FRAME];
            if (f[0] == AcidTag.CODE_A && f[1] == AcidTag.CODE_B) {
                int[] d = new int[AcidTag.FRAME - 2];
                System.arraycopy(f, 2, d, 0, d.length);
                AcidKnobs k = AcidKnobs.fromFrame(d);
                if (k != null) {
                    run = (count - lastFrameEnd == AcidTag.FRAME) ? run + 1 : 1;
                    lastFrameEnd = count;
                    if (run >= 2) {
                        acid = true;
                        knobs = k;
                    }
                }
            }
        }
        if (acid && count - lastFrameEnd >= 2 * AcidTag.FRAME) {
            acid = false;
            run = 0;
        }
        return code;
    }
}

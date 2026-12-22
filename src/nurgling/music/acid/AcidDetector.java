package nurgling.music.acid;

/**
 * A listener's view of one player: is that player tagging notes as acid (see {@link AcidTag})? Fed each finished
 * note; tied notes carry no tag and are skipped. Not thread-safe.
 */
public final class AcidDetector {
    private int streak = 0, misses = 0, lastHit = -1;
    private boolean acid = false;

    public boolean acid() {
        return acid;
    }

    /**
     * A note that started at {@code start} and ended at {@code end}, followed by a note at {@code next}.
     * @return the note's length code, or -1 when it carried none (tied, or no end yet)
     */
    public int observe(double start, double end, double next) {
        if (Double.isNaN(end) || end <= 0 || Double.isNaN(start))
            return -1;
        if (Math.abs(next - end) <= AcidTag.TIE)
            return -1;
        int code = AcidTag.decodeLength(start, end);
        boolean hit = (code == AcidTag.CODE_A || code == AcidTag.CODE_B) && code != lastHit;
        if (hit) {
            streak++;
            misses = 0;
            lastHit = code;
            if (!acid && streak >= AcidTag.ON_STREAK)
                acid = true;
        } else {
            streak = 0;
            lastHit = -1;
            if (acid && ++misses >= AcidTag.OFF_MISSES)
                acid = false;
        }
        return code;
    }
}

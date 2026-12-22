package nurgling.music.acid;

import java.util.HashMap;
import java.util.Map;

/** One keyboard's outgoing tagging (see {@link AcidTag}): what time to send for each play and stop. Not thread-safe. */
public final class AcidTagger {
    private double lastStart = Double.NaN;
    private boolean lastWasTie = false;
    private int count = 0;
    private final Map<Integer, Double> open = new HashMap<>();

    /** The time to send for a play: moved to carry the accent, unless the note is slid into. */
    public double play(int key, double t, boolean accent) {
        double sent = (lastWasTie || Double.isNaN(lastStart)) ? t : AcidTag.encodeStart(lastStart, t, accent);
        sent = (float) sent;
        lastStart = sent;
        lastWasTie = false;
        open.put(key, sent);
        return sent;
    }

    /** The time to send for a stop: tagged with the acid code, unless the note slides into the next (then exact). */
    public double stop(int key, double t, boolean tie) {
        Double start = open.remove(key);
        if (start == null || tie) {
            lastWasTie = tie && start != null;
            return t;
        }
        int code = (count++ % 2 == 0) ? AcidTag.CODE_A : AcidTag.CODE_B;
        return AcidTag.encodeEnd(start, t, code);
    }
}

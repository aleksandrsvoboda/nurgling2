package nurgling.music.acid;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * One keyboard's outgoing tagging (see {@link AcidTag}): what time to send for each play and stop. Untied notes carry
 * the frame's codes in turn: the two sync codes, then the knobs as they are when the frame starts. Not thread-safe.
 */
public final class AcidTagger {
    private final Supplier<AcidKnobs> knobs;
    private double lastStart = Double.NaN;
    private boolean lastWasTie = false;
    private int pos = 0;
    private int[] data = null;
    private final Map<Integer, Double> open = new HashMap<>();

    public AcidTagger(Supplier<AcidKnobs> knobs) {
        this.knobs = knobs;
    }

    /** The time to send for a play: moved to carry the accent, unless the note is slid into. */
    public double play(int key, double t, boolean accent) {
        double sent = (lastWasTie || Double.isNaN(lastStart)) ? t : AcidTag.encodeStart(lastStart, t, accent);
        sent = (float) sent;
        lastStart = sent;
        lastWasTie = false;
        open.put(key, sent);
        return sent;
    }

    /** The time to send for a stop: tagged with the frame's next code, unless the note slides into the next (then exact). */
    public double stop(int key, double t, boolean tie) {
        Double start = open.remove(key);
        if (start == null || tie) {
            lastWasTie = tie && start != null;
            return t;
        }
        if (pos == 0)
            data = knobs.get().frameData();
        int code = pos == 0 ? AcidTag.CODE_A : pos == 1 ? AcidTag.CODE_B : data[pos - 2];
        pos = (pos + 1) % AcidTag.FRAME;
        return AcidTag.encodeEnd(start, t, code);
    }
}

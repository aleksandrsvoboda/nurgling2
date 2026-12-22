package nurgling.music.acid;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * One keyboard's outgoing tagging (see {@link AcidTag}): what time to send for each play and stop. Untied notes carry
 * the frame's codes in turn: the two sync codes, then the knobs as they are when the frame starts. Not thread-safe.
 * <p>
 * Notes that start within {@link DrumMap#BURST} of each other are one moment (a drum burst, a chord): only the last of
 * them carries a code, since a listener skips any note the next one starts right after. The rest move with the first,
 * which alone carries the accent.
 */
public final class AcidTagger {
    private final Supplier<AcidKnobs> knobs;
    private double lastStart = Double.NaN;
    private boolean lastWasTie = false;
    private int pos = 0;
    private int[] data = null;
    private final Map<Integer, Double> open = new HashMap<>();
    /** The last untied start as the player meant it, and how far sending moved it. */
    private double lastRaw = Double.NaN, lastShift = 0;
    private final Map<Integer, Double> shift = new HashMap<>();
    /** The note started last: whether it has stopped, whether its stop spent a code, and the code position before. */
    private Integer lastKey = null;
    private boolean lastStopped = false, lastCoded = false;
    private int lastPos = 0;
    /** Notes that started before another of the same moment: they end without a code. */
    private final Set<Integer> noCode = new HashSet<>();

    public AcidTagger(Supplier<AcidKnobs> knobs) {
        this.knobs = knobs;
    }

    /** The time to send for a play: moved to carry the accent, unless the note is slid into. */
    public double play(int key, double t, boolean accent) {
        if (!Double.isNaN(lastRaw) && t >= lastRaw && t - lastRaw < DrumMap.BURST) {
            /* The note before is not the moment's last: it must not carry a code. */
            if (lastKey != null) {
                if (!lastStopped)
                    noCode.add(lastKey);
                else if (lastCoded)
                    pos = lastPos;
            }
            double sent = (float) (t + lastShift);
            started(key, sent, lastShift);
            return sent;
        }
        double sent = (lastWasTie || Double.isNaN(lastStart)) ? t : AcidTag.encodeStart(lastStart, t, accent);
        sent = (float) sent;
        lastStart = sent;
        lastRaw = t;
        lastShift = sent - t;
        lastWasTie = false;
        started(key, sent, lastShift);
        return sent;
    }

    private void started(int key, double sent, double moved) {
        open.put(key, sent);
        shift.put(key, moved);
        noCode.remove(key);
        lastKey = key;
        lastStopped = false;
        lastCoded = false;
    }

    /** The time to send for a stop: tagged with the frame's next code, unless the note slides into the next (then exact). */
    public double stop(int key, double t, boolean tie) {
        Double start = open.remove(key);
        Double moved = shift.remove(key);
        boolean last = lastKey != null && lastKey == key;
        if (last)
            lastStopped = true;
        if (start == null || tie) {
            lastWasTie = tie && start != null;
            return t;
        }
        if (noCode.remove(key))
            return (float) (t + (moved == null ? 0 : moved));
        if (last) {
            lastCoded = true;
            lastPos = pos;
        }
        if (pos == 0)
            data = knobs.get().frameData();
        int code = pos == 0 ? AcidTag.CODE_A : pos == 1 ? AcidTag.CODE_B : data[pos - 2];
        pos = (pos + 1) % AcidTag.FRAME;
        return AcidTag.encodeEnd(start, t, code);
    }
}

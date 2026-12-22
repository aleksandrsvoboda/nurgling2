package nurgling.music.acid;

import nurgling.music.Arranger;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** A 303 pattern: 16 sixteenth-note steps, each a note (C..B), an octave up or down, accent, slide, or a rest. */
public final class AcidPattern {
    public static final int STEPS = 16;
    /** Key of C in the keyboard's middle octave. */
    static final int BASE_KEY = 12;
    /** A plain step sounds for this share of its length; a slide runs into the next step. */
    static final double GATE = 0.5;

    public final int[] note = new int[STEPS];
    public final int[] octave = new int[STEPS];
    public final boolean[] accent = new boolean[STEPS];
    public final boolean[] slide = new boolean[STEPS];
    public final boolean[] on = new boolean[STEPS];
    public int length = STEPS;

    public static AcidPattern demo() {
        AcidPattern p = new AcidPattern();
        int[] n = {0, 0, 12, 0, 3, 0, 10, 7, 0, 0, 5, 3, 0, 12, 10, 7};
        for (int i = 0; i < STEPS; i++) {
            p.on[i] = true;
            p.note[i] = n[i] % 12;
            p.octave[i] = n[i] / 12;
        }
        p.accent[0] = p.accent[6] = p.accent[13] = true;
        p.slide[4] = p.slide[10] = p.slide[14] = true;
        p.on[1] = p.on[9] = false;
        return p;
    }

    /** A fresh acid line on C minor pentatonic. */
    public static AcidPattern random(Random r) {
        int[] scale = {0, 3, 5, 7, 10};
        AcidPattern p = new AcidPattern();
        for (int i = 0; i < STEPS; i++) {
            p.on[i] = r.nextDouble() < 0.8;
            p.note[i] = scale[r.nextInt(scale.length)];
            double o = r.nextDouble();
            p.octave[i] = o < 0.15 ? 1 : (o < 0.25 ? -1 : 0);
            p.accent[i] = r.nextDouble() < 0.3;
            p.slide[i] = r.nextDouble() < 0.2;
        }
        p.on[0] = true;
        return p;
    }

    public int key(int i) {
        return Math.max(0, Math.min(Arranger.KEYS - 1, BASE_KEY + note[i] + 12 * octave[i]));
    }

    /** One bar of notes at {@code bpm}: plain steps last half a step, slides run into the next sounding step. */
    public List<Arranger.PlayNote> bar(double bpm) {
        double step = 60.0 / bpm / 4;
        List<Arranger.PlayNote> out = new ArrayList<>();
        int len = Math.max(1, Math.min(STEPS, length));
        for (int i = 0; i < len; i++) {
            if (!on[i])
                continue;
            double start = i * step;
            boolean tie = slide[i] && i + 1 < len && on[i + 1];
            Arranger.PlayNote n = new Arranger.PlayNote(key(i), start, tie ? start + step : start + step * GATE, false);
            n.accent = accent[i];
            n.tieNext = tie;
            out.add(n);
        }
        return out;
    }

    public double barLength(double bpm) {
        return Math.max(1, Math.min(STEPS, length)) * 60.0 / bpm / 4;
    }

    public JSONObject toJson() {
        JSONObject o = new JSONObject();
        o.put("length", length);
        JSONArray steps = new JSONArray();
        for (int i = 0; i < STEPS; i++) {
            JSONObject s = new JSONObject();
            s.put("n", note[i]);
            s.put("o", octave[i]);
            s.put("a", accent[i]);
            s.put("s", slide[i]);
            s.put("on", on[i]);
            steps.put(s);
        }
        o.put("steps", steps);
        return o;
    }

    public static AcidPattern fromJson(JSONObject o) {
        AcidPattern p = new AcidPattern();
        p.length = Math.max(1, Math.min(STEPS, o.optInt("length", STEPS)));
        JSONArray steps = o.optJSONArray("steps");
        for (int i = 0; steps != null && i < Math.min(STEPS, steps.length()); i++) {
            JSONObject s = steps.optJSONObject(i);
            if (s == null)
                continue;
            /* A note (0-11) on a 303 track; on a drum track a mask of drum voices, so keep the value as stored. */
            p.note[i] = Math.max(0, Math.min(0xFFFF, s.optInt("n", 0)));
            p.octave[i] = Math.max(-1, Math.min(1, s.optInt("o", 0)));
            p.accent[i] = s.optBoolean("a", false);
            p.slide[i] = s.optBoolean("s", false);
            p.on[i] = s.optBoolean("on", true);
        }
        return p;
    }
}

package nurgling.music.acid;

import nurgling.NConfig;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Locale;

/**
 * The 303 knobs a player sets: cutoff, resonance, env mod, decay and accent, each 0..15, and saw or square. They
 * travel to listeners in the acid tag (see {@link AcidTag}), so every knob has 16 positions.
 */
public final class AcidKnobs {
    public static final int CUTOFF = 0, RESONANCE = 1, ENVMOD = 2, DECAY = 3, ACCENT = 4, COUNT = 5;
    public static final String[] KEYS = {"cutoff", "resonance", "envmod", "decay", "accent"};

    public final int[] v = new int[COUNT];
    public boolean square = false;

    /** The classic squelch: also what a listener uses until a player's knobs arrive. */
    public static AcidKnobs defaults() {
        AcidKnobs k = new AcidKnobs();
        k.v[CUTOFF] = 5;
        k.v[RESONANCE] = 13;
        k.v[ENVMOD] = 10;
        k.v[DECAY] = 5;
        k.v[ACCENT] = 12;
        return k;
    }

    public AcidKnobs copy() {
        AcidKnobs k = new AcidKnobs();
        System.arraycopy(v, 0, k.v, 0, COUNT);
        k.square = square;
        return k;
    }

    public void set(int knob, int value) {
        v[knob] = Math.max(0, Math.min(15, value));
    }

    /** The drum machine's knobs (tune, kick decay, snare snap, hat decay, level), from the config. */
    public static AcidKnobs drums() {
        Object raw = nurgling.NConfig.get(nurgling.NConfig.Key.drumKnobs);
        if (raw instanceof String && !((String) raw).isEmpty()) {
            try {
                return fromJson(new JSONObject((String) raw));
            } catch (JSONException e) {
                System.out.println("[Acid] bad saved drum knobs: " + e.getMessage());
            }
        }
        AcidKnobs k = new AcidKnobs();
        k.v[0] = 8;
        k.v[1] = 8;
        k.v[2] = 8;
        k.v[3] = 6;
        k.v[4] = 11;
        return k;
    }

    public void saveDrums() {
        nurgling.NConfig.set(nurgling.NConfig.Key.drumKnobs, toJson().toString());
    }

    /** This client's knobs, from the config. */
    public static AcidKnobs current() {
        Object raw = NConfig.get(NConfig.Key.acidKnobs);
        if (raw instanceof String && !((String) raw).isEmpty()) {
            try {
                return fromJson(new JSONObject((String) raw));
            } catch (JSONException e) {
                System.out.println("[Acid] bad saved knobs: " + e.getMessage());
            }
        }
        return defaults();
    }

    public void save() {
        NConfig.set(NConfig.Key.acidKnobs, toJson().toString());
    }

    public JSONObject toJson() {
        JSONObject o = new JSONObject();
        for (int i = 0; i < COUNT; i++)
            o.put(KEYS[i], v[i]);
        o.put("square", square);
        return o;
    }

    public static AcidKnobs fromJson(JSONObject o) {
        AcidKnobs k = defaults();
        for (int i = 0; i < COUNT; i++)
            k.set(i, o.optInt(KEYS[i], k.v[i]));
        k.square = o.optBoolean("square", false);
        return k;
    }

    /** As text, for a MIDI file's text event: "nurgling-acid cutoff=5 resonance=13 ... square=0". */
    public String toText() {
        StringBuilder sb = new StringBuilder("nurgling-acid");
        for (int i = 0; i < COUNT; i++)
            sb.append(' ').append(KEYS[i]).append('=').append(v[i]);
        return sb.append(" square=").append(square ? 1 : 0).toString();
    }

    /** From {@link #toText()}, or null when the text is something else. */
    public static AcidKnobs fromText(String s) {
        if (s == null || !s.startsWith("nurgling-acid"))
            return null;
        AcidKnobs k = defaults();
        for (String part : s.substring("nurgling-acid".length()).trim().split("\\s+")) {
            int eq = part.indexOf('=');
            if (eq < 0)
                continue;
            String key = part.substring(0, eq).toLowerCase(Locale.ROOT);
            int val;
            try {
                val = Integer.parseInt(part.substring(eq + 1));
            } catch (NumberFormatException e) {
                continue;
            }
            if (key.equals("square"))
                k.square = val != 0;
            for (int i = 0; i < COUNT; i++)
                if (KEYS[i].equals(key))
                    k.set(i, val);
        }
        return k;
    }

    /** The six data codes of a tag frame: five knobs, then saw/square and a 3-bit checksum. */
    int[] frameData() {
        int[] d = new int[COUNT + 1];
        int sum = 0;
        for (int i = 0; i < COUNT; i++) {
            d[i] = v[i];
            sum += v[i];
        }
        d[COUNT] = (square ? 8 : 0) | (sum & 7);
        return d;
    }

    /** Knobs from a frame's six data codes, or null when the checksum is wrong. */
    static AcidKnobs fromFrame(int[] d) {
        int sum = 0;
        AcidKnobs k = new AcidKnobs();
        for (int i = 0; i < COUNT; i++) {
            if (d[i] < 0 || d[i] > 15)
                return null;
            k.v[i] = d[i];
            sum += d[i];
        }
        if (d[COUNT] < 0 || (d[COUNT] & 7) != (sum & 7))
            return null;
        k.square = (d[COUNT] & 8) != 0;
        return k;
    }

    /** Onto a 303 (knob 0..15 to 0..1). */
    void apply(Acid303 s) {
        s.cutoff = v[CUTOFF] / 15f;
        s.resonance = v[RESONANCE] / 15f;
        s.envMod = v[ENVMOD] / 15f;
        s.decay = v[DECAY] / 15f;
        s.accent = v[ACCENT] / 15f;
        s.waveform = square ? 1 : 0;
        s.refresh();
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof AcidKnobs))
            return false;
        AcidKnobs k = (AcidKnobs) o;
        return square == k.square && java.util.Arrays.equals(v, k.v);
    }

    @Override
    public int hashCode() {
        return java.util.Arrays.hashCode(v) * 2 + (square ? 1 : 0);
    }
}

package nurgling.music.acid;

import java.util.Locale;

/**
 * The sound each instrument makes as acid. Every Nurgling listener picks the same preset from the instrument, so a
 * player sounds the same to all of them without sending any settings.
 */
public final class AcidPreset {
    public final boolean drums;
    public final int waveform;
    public final float cutoff, resonance, envMod, decay, accent, slideMs;
    /** Semitones added to the game's note: a 303 lives low. */
    public final int shift;

    private AcidPreset(boolean drums, int waveform, float cutoff, float resonance, float envMod, float decay, float accent, float slideMs, int shift) {
        this.drums = drums;
        this.waveform = waveform;
        this.cutoff = cutoff;
        this.resonance = resonance;
        this.envMod = envMod;
        this.decay = decay;
        this.accent = accent;
        this.slideMs = slideMs;
        this.shift = shift;
    }

    static final AcidPreset SQUELCH = new AcidPreset(false, 0, 0.30f, 0.85f, 0.65f, 0.30f, 0.80f, 60f, -12);
    static final AcidPreset FIDDLE = new AcidPreset(false, 0, 0.42f, 0.70f, 0.50f, 0.45f, 0.70f, 60f, -12);
    static final AcidPreset SQUARE = new AcidPreset(false, 1, 0.28f, 0.75f, 0.55f, 0.50f, 0.70f, 60f, -12);
    static final AcidPreset DEEP = new AcidPreset(false, 0, 0.18f, 0.60f, 0.40f, 0.60f, 0.60f, 80f, -24);
    static final AcidPreset BRIGHT = new AcidPreset(false, 1, 0.50f, 0.60f, 0.40f, 0.30f, 0.70f, 50f, -12);
    static final AcidPreset BLIP = new AcidPreset(false, 1, 0.55f, 0.90f, 0.70f, 0.20f, 0.90f, 40f, 0);
    static final AcidPreset PLUCK = new AcidPreset(false, 0, 0.40f, 0.65f, 0.50f, 0.25f, 0.70f, 60f, -12);
    static final AcidPreset DRUMS = new AcidPreset(true, 0, 0, 0, 0, 0, 0, 0, 0);

    /** By the note sprite's resource name, e.g. "...flute"; unknown instruments get the classic squelch. */
    public static AcidPreset of(String resName) {
        String n = resName == null ? "" : resName.toLowerCase(Locale.ROOT);
        if (n.contains("drum")) return DRUMS;
        if (n.contains("flute")) return SQUELCH;
        if (n.contains("fiddle")) return FIDDLE;
        if (n.contains("bagpipe")) return SQUARE;
        if (n.contains("lur")) return DEEP;
        if (n.contains("harmonica")) return BRIGHT;
        if (n.contains("cuckoo")) return BLIP;
        if (n.contains("lute")) return PLUCK;
        return SQUELCH;
    }

    void apply(Acid303 v) {
        v.waveform = waveform;
        v.cutoff = cutoff;
        v.resonance = resonance;
        v.envMod = envMod;
        v.decay = decay;
        v.accent = accent;
        v.slideMs = slideMs;
        v.refresh();
    }
}

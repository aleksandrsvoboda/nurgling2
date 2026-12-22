package nurgling.music.acid;

import haven.ActAudio;
import haven.Audio;
import haven.Gob;
import haven.render.RenderTree;
import haven.Resource;
import haven.Sprite;
import nurgling.music.Arranger;

import java.lang.reflect.Field;
import java.util.PriorityQueue;

/**
 * One player's acid sound: a 303 (or the 909 kit for the Drum), heard from the player's position through the game's
 * own positional audio. It follows the timeline of the player's music base overlay (the game's {@code MusicOverlay},
 * whose {@code start} maps note times to now), so it keeps the same timing the instrument would have had.
 *
 * Notes come from the loader thread, samples are pulled by the audio thread: a small locked queue joins them.
 */
public final class AcidVoice extends Sprite implements Audio.CS {
    private static final double FS = Audio.SAMPLE_RATE;
    private static final float GAIN_303 = 0.55f, GAIN_DRUM = 0.6f;
    /** Gone silent with no base overlay for this long: remove the voice. */
    private static final double LINGER = 2.0;

    private final Gob gob;
    public final int bid;
    private final AcidPreset preset;
    private final Acid303 synth;
    private final Drum909 kit;
    private final RenderTree.Node player;
    private volatile double start;
    /** {time, on(1)/off(0), key, accent, legato}, by time; at the same time an end goes before a start. */
    private final PriorityQueue<double[]> events = new PriorityQueue<>((a, b) -> a[0] != b[0] ? Double.compare(a[0], b[0]) : Double.compare(a[1], b[1]));
    private int current = -1;
    private double quiet = 0;
    /** Taken off the gob: a new note needs a new voice. */
    volatile boolean dead = false;

    AcidVoice(Gob gob, Resource res, int bid, AcidPreset preset, double start, double ownKeyboardStart) {
        super(gob, res);
        this.ownKeyboardStart = ownKeyboardStart;
        this.gob = gob;
        this.bid = bid;
        this.preset = preset;
        this.start = start;
        if (preset.drums) {
            synth = null;
            kit = new Drum909(FS);
            kit.gain = GAIN_DRUM;
        } else {
            kit = null;
            synth = new Acid303(FS, 2);
            preset.apply(synth);
            synth.gain = GAIN_303;
        }
        player = new ActAudio.PosClip(this);
    }

    @Override
    public void added(RenderTree.Slot slot) {
        slot.add(player);
    }

    /** The player's knobs (null: keep the instrument's preset); applied on the audio thread before the next sample. */
    private volatile AcidKnobs knobs = null;
    private AcidKnobs applied = null;

    void knobs(AcidKnobs k) {
        if (k != null)
            knobs = k;
    }

    /** Legato is decided as the note plays: a gate still up (the last note not yet ended, or tied) means slide. */
    void noteOn(int key, double ns, boolean accent) {
        syncStart();
        if (!Double.isNaN(ownKeyboardStart)) {
            synchronized (events) {
                events.add(new double[]{ns, 1, key, accent ? 1 : 0, 1});
            }
            return;
        }
        /* As the game's MusicOverlay does: a note far from where the timeline expects it means this client's
         * reference is stale (it saw the keyboard late); restart the timeline so the note plays now. */
        double rnow = System.currentTimeMillis() / 1000.0 - start;
        if (ns > rnow + 1 || ns < rnow - 1)
            start = System.currentTimeMillis() / 1000.0 - ns;
        synchronized (events) {
            events.add(new double[]{ns, 1, key, accent ? 1 : 0, 1});
        }
    }

    void noteOff(int key, double ne) {
        synchronized (events) {
            events.add(new double[]{ne, 0, key, 0, 0});
        }
    }

    /** The base overlay corrects its start as notes come in late; follow it. */
    /**
     * For your own characters: the start of the keyboard that plays, in its own session (NaN for other players).
     * Their timelines then come from where the notes were really stamped, not from when this session happened to see
     * each keyboard open, so your characters play in step with each other.
     */
    private final double ownKeyboardStart;
    /**
     * The delay all your characters share: the longest a keyboard's notes took to reach this client (its base overlay
     * started that much after its window). Playing every own character that late keeps them together and in time.
     */
    private static volatile double ownDelay = 0;

    private void syncStart() {
        Gob.Overlay ol = gob.findol(bid);
        double base = (ol != null && ol.spr != null) ? field(ol.spr, "start") : Double.NaN;
        if (!Double.isNaN(ownKeyboardStart)) {
            if (!Double.isNaN(base)) {
                double d = Math.max(0, Math.min(1.0, base - ownKeyboardStart));
                if (d > ownDelay)
                    ownDelay = d;
            }
            start = ownKeyboardStart + ownDelay;
            return;
        }
        if (!Double.isNaN(base))
            start = base;
    }

    @Override
    public int get(double[][] buf, int ns) {
        AcidKnobs k = knobs;
        if (k != null && !k.equals(applied)) {
            if (synth != null)
                k.apply(synth);
            else
                kit.knobs(k);
            applied = k;
        }
        double rnow = AcidClock.blockStart(ns) - start;
        int nch = buf.length;
        int pos = 0;
        while (pos < ns) {
            double[] next;
            synchronized (events) {
                next = events.peek();
            }
            int until = ns;
            if (next != null) {
                int at = (int) Math.round((next[0] - rnow) * FS);
                if (at <= pos) {
                    boolean tiedOn;
                    synchronized (events) {
                        events.poll();
                        double[] after = events.peek();
                        /* An end met by the next start is a tie: keep the gate up, so the 303 slides. */
                        tiedOn = next[1] == 0 && after != null && after[1] == 1 && after[0] - next[0] <= AcidTag.TIE;
                    }
                    if (!tiedOn)
                        apply(next);
                    continue;
                }
                until = Math.min(ns, at);
            }
            for (; pos < until; pos++) {
                double v = synth != null ? synth.tick() : kit.tick();
                for (int c = 0; c < nch; c++)
                    buf[c][pos] = v;
            }
        }
        return ns;
    }

    private void apply(double[] e) {
        int key = (int) e[2];
        if (e[1] == 1) {
            if (kit != null) {
                kit.trigger(DrumMap.voiceOfKey(key), e[3] == 1);
            } else {
                synth.trigger(key + Arranger.LOW_PITCH + preset.shift, e[3] == 1, e[4] == 1);
                current = key;
            }
        } else if (synth != null && key == current) {
            synth.release();
            current = -1;
        }
    }

    @Override
    public boolean tick(double dt) {
        boolean sounding = synth != null ? synth.sounding() : kit.sounding();
        if (gob.findol(bid) == null && !sounding) {
            quiet += dt;
            if (quiet > LINGER)
                dead = true;
            return dead;
        }
        quiet = 0;
        return false;
    }

    private static final java.util.Map<Class<?>, java.util.Map<String, Field>> FIELDS = new java.util.HashMap<>();

    /** A public double field of a game sprite (its class comes from the server), or NaN. */
    static double field(Object o, String name) {
        Field f;
        synchronized (FIELDS) {
            f = FIELDS.computeIfAbsent(o.getClass(), k -> new java.util.HashMap<>()).computeIfAbsent(name, n -> {
                try {
                    return o.getClass().getField(n);
                } catch (NoSuchFieldException e) {
                    return null;
                }
            });
        }
        if (f == null)
            return Double.NaN;
        try {
            return f.getDouble(o);
        } catch (IllegalAccessException | IllegalArgumentException e) {
            return Double.NaN;
        }
    }
}

package nurgling.music.acid;

import nurgling.music.Arranger;
import nurgling.music.Song;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

/**
 * How a Drum plays the 909-style machine: one keyboard key per voice, numbered as General MIDI drums (key = GM note -
 * 36: kick 0, rim 1, snare 2, clap 3, closed hat 6, open hat 10, crash 13, ride 15, toms 5/9/14). A Drum sounds one note
 * at a time, so hits on the same step go out as a burst of notes {@link #SPREAD} apart; a Nurgling listener hears the
 * whole burst at the time of its first note. Vanilla players hear a drum with tiny flams.
 */
public final class DrumMap {
    /** Gap between the notes of one burst. */
    public static final double SPREAD = 0.002;
    /** Notes that start this close after a burst's first note belong to it. */
    public static final double BURST = 0.025;
    /** The key (GM note - 36) of each voice. */
    static final int[] KEY = {0, 1, 2, 3, 5, 9, 14, 6, 10, 13, 15};
    /** GM drum notes in the order a burst sends them: kick first, so the strongest hit is the one on time. */
    public static final int[] GM = {36, 37, 38, 39, 41, 45, 50, 42, 46, 49, 51};

    private DrumMap() {
    }

    /** The voice a key plays on the machine, or -1. */
    public static int voiceOfKey(int key) {
        int v = voiceOfGm(key + 36);
        /* Keys without a General MIDI drum (a Drum played by hand): the drum of the same key an octave or two down. */
        return v >= 0 ? v : voiceOfGm(36 + Math.floorMod(key, 12));
    }

    /** The voice for a General MIDI drum note (35-81), or -1 for ones the machine has no sound for. */
    public static int voiceOfGm(int gm) {
        switch (gm) {
            case 35: case 36: return Drum909.KICK;
            case 37: return Drum909.RIM;
            case 38: case 40: return Drum909.SNARE;
            case 39: return Drum909.CLAP;
            case 41: case 43: return Drum909.TOM_LO;
            case 45: case 47: return Drum909.TOM_MID;
            case 48: case 50: return Drum909.TOM_HI;
            case 42: case 44: case 54: return Drum909.HAT_CLOSED;
            case 46: return Drum909.HAT_OPEN;
            case 49: case 52: case 55: case 57: return Drum909.CRASH;
            case 51: case 53: case 59: return Drum909.RIDE;
            case 56: return Drum909.RIM;
            default: return -1;
        }
    }

    /** The older mapping, for drum parts written as plain keys (C-F kick, F#-B hat, the top octave clap). */
    public static int voiceOfLegacyKey(int key) {
        if (key >= 24)
            return Drum909.CLAP;
        return key % 12 < 6 ? Drum909.KICK : Drum909.HAT_CLOSED;
    }

    /**
     * Whether a drum part is written in General MIDI drum notes. Older parts (Night Rave's, the first drum tracks) put
     * kick, hat and clap on plain keys, mostly notes General MIDI has no drum for: those read with the older mapping.
     */
    public static boolean looksGm(List<Song.Note> notes) {
        int mapped = 0;
        for (Song.Note n : notes)
            if (voiceOfGm(n.pitch) >= 0)
                mapped++;
        return mapped * 2 >= notes.size();
    }

    /**
     * A drum part as the notes a Drum plays: every hit mapped to a voice, hits on the same moment sent as one burst.
     *
     * @param gm    the part holds General MIDI drum notes (a MIDI drum channel, or a Track studio drum track); otherwise
     *              its notes are keys of the older kick/hat/clap mapping (MIDI pitch - 48)
     * @param speed tempo factor
     */
    public static Arranger.Arrangement arrange(List<Song.Note> notes, boolean gm, double speed, int maxPoly) {
        if (gm && !looksGm(notes))
            gm = false;
        TreeMap<Long, int[]> hits = new TreeMap<>(); // ms -> {voice mask, accent}
        for (Song.Note n : notes) {
            int voice = gm ? voiceOfGm(n.pitch) : voiceOfLegacyKey(n.pitch - Arranger.LOW_PITCH);
            if (voice < 0)
                continue;
            long at = Math.round(n.on / speed * 1000);
            /* Hits a few ms apart in the file are one moment. */
            Long near = hits.floorKey(at);
            if (near != null && at - near <= 5)
                at = near;
            int[] h = hits.computeIfAbsent(at, k -> new int[2]);
            h[0] |= 1 << voice;
            if (n.velocity >= 100)
                h[1] = 1;
        }
        List<Arranger.PlayNote> out = new ArrayList<>();
        Long[] times = hits.keySet().toArray(new Long[0]);
        for (int i = 0; i < times.length; i++) {
            double t = times[i] / 1000.0;
            double next = i + 1 < times.length ? times[i + 1] / 1000.0 : t + 0.25;
            int[] h = hits.get(times[i]);
            List<Integer> voices = new ArrayList<>();
            for (int v = 0; v < Drum909.VOICES; v++)
                if ((h[0] & (1 << v)) != 0)
                    voices.add(v);
            for (int j = 0; j < voices.size(); j++) {
                double on = t + j * SPREAD;
                boolean last = j == voices.size() - 1;
                /* The burst's last note lasts until shortly before the next hit (it carries the acid tag); the
                 * others end before the next note of the burst starts, as a Drum plays one at a time. */
                double off = last ? Math.max(on + 0.045, Math.min(on + 0.12, next - 0.02)) : on + SPREAD * 0.5;
                Arranger.PlayNote p = new Arranger.PlayNote(KEY[voices.get(j)], on, off, false);
                p.accent = j == 0 && h[1] == 1;
                out.add(p);
            }
        }
        return Arranger.exact(out, maxPoly);
    }
}

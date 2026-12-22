package nurgling.music;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Turns notes from a song into notes the game's keyboard can play.
 *
 * The keyboard ({@code ui/music}, MusicWnd) has 36 keys, three octaves. Plain keys are notes 12-23, Shift is 24-35,
 * Ctrl is 0-11. Most instruments sound one note at a time; the window's maxpoly says how many.
 */
public final class Arranger {
    public static final int KEYS = 36;
    /**
     * MIDI pitch of key 0. The instrument sounds are pitched in semitones around one sample, and the game's note code
     * names A4 as 9, so key 12 is taken to be middle C (MIDI 60). Not yet checked by ear in game.
     */
    public static final int LOW_PITCH = 48;

    /** Notes starting this close together are one chord. */
    static final double CHORD_WINDOW = 0.03;
    /** A note released just before a lower note starts is legato, not a melody over a bass. */
    static final double LEGATO = 0.08;
    /** Silence kept between two notes on the same key, so the second one is heard. */
    static final double GAP = 0.02;
    /** Notes shorter than this after trimming are dropped. */
    static final double MIN_LENGTH = 0.015;

    private Arranger() {
    }

    public static final class Options {
        /** Semitones to shift the song; null picks the shift that keeps the most notes in range. */
        public Integer transpose = null;
        /** 1.0 = the song's own tempo, 1.5 = half again as fast. */
        public double tempo = 1.0;
        public int maxPoly = 1;
    }

    public static final class PlayNote {
        /** The MIDI pitch while voices are picked, then the keyboard key. */
        public int key;
        public final double on;
        public double off;
        /** Moved by an octave to fit the keyboard. */
        public boolean folded;
        /** Played harder (MIDI velocity 100 and up, or an accented sequencer step): a 303 accent. */
        public boolean accent;
        /** Runs straight into the next note (they overlapped): a 303 slides into it. */
        public boolean tieNext;

        public PlayNote(int key, double on, double off, boolean folded) {
            this.key = key;
            this.on = on;
            this.off = off;
            this.folded = folded;
        }

        public PlayNote copy() {
            PlayNote c = new PlayNote(key, on, off, folded);
            c.accent = accent;
            c.tieNext = tieNext;
            return c;
        }
    }

    public static final class Event {
        public final double t;
        public final boolean play;
        public final int key;
        /** On a play: the note is accented. On a stop: the note slides into the next one. */
        public final boolean accent, tie;

        Event(double t, boolean play, int key, boolean accent, boolean tie) {
            this.t = t;
            this.play = play;
            this.key = key;
            this.accent = accent;
            this.tie = tie;
        }
    }

    public static final class Arrangement {
        public final List<PlayNote> notes;
        /** play and stop messages in send order: by time, stops before plays at the same moment. */
        public final List<Event> events;
        public final int transpose;
        public final int folded;
        public final int dropped;
        public final int maxPoly;
        public final double length;

        Arrangement(List<PlayNote> notes, List<Event> events, int transpose, int folded, int dropped, int maxPoly, double length) {
            this.notes = Collections.unmodifiableList(notes);
            this.events = Collections.unmodifiableList(events);
            this.transpose = transpose;
            this.folded = folded;
            this.dropped = dropped;
            this.maxPoly = maxPoly;
            this.length = length;
        }

        public String summary() {
            int len = (int) Math.round(length);
            return String.format(Locale.ROOT, "%d notes, %d:%02d, transpose %+d, %d folded, %d dropped",
                    notes.size(), len / 60, len % 60, transpose, folded, dropped);
        }
    }

    /** The shift that keeps the most notes on the keyboard; ties go to whole octaves, then to the smallest shift. */
    public static int bestTranspose(Collection<Song.Note> notes) {
        if (notes.isEmpty())
            return 0;
        int[] hist = new int[128];
        for (Song.Note n : notes)
            hist[n.pitch]++;
        int best = 0, bestCount = -1;
        for (int t = -60; t <= 60; t++) {
            int count = 0;
            for (int p = 0; p < 128; p++) {
                int key = p + t - LOW_PITCH;
                if (key >= 0 && key < KEYS)
                    count += hist[p];
            }
            if (count > bestCount || (count == bestCount && better(t, best))) {
                best = t;
                bestCount = count;
            }
        }
        return best;
    }

    private static boolean better(int t, int than) {
        boolean oct = t % 12 == 0, thanOct = than % 12 == 0;
        if (oct != thanOct)
            return oct;
        return Math.abs(t) < Math.abs(than);
    }

    /**
     * The part most likely to carry the tune: a part named as the melody, else the part that plays the song's top line
     * most often (same moment, same note name in any octave). A doubling that drops out for a verse loses to the line
     * that plays it all; among equals the higher part wins.
     */
    public static Song.Part pickMelody(Song song) {
        for (Song.Part p : song.parts) {
            if (p.drums || p.notes.isEmpty())
                continue;
            String l = p.label.toLowerCase(Locale.ROOT);
            if (l.contains("melody") || l.contains("lead") || l.contains("vocal") || l.contains("voice"))
                return p;
        }
        /* The top line: the highest note at each onset. */
        java.util.TreeMap<Double, Integer> top = new java.util.TreeMap<>();
        List<Song.Note> all = merged(song);
        all.sort(Comparator.comparingDouble(n -> n.on));
        double clusterStart = -1;
        for (Song.Note n : all) {
            if (clusterStart < 0 || n.on - clusterStart > CHORD_WINDOW) {
                clusterStart = n.on;
                top.put(clusterStart, n.pitch);
            } else {
                top.merge(clusterStart, n.pitch, Math::max);
            }
        }
        Song.Part best = null;
        int bestHits = -1;
        for (Song.Part p : song.parts) {
            if (p.drums || p.notes.isEmpty())
                continue;
            int hits = 0;
            for (Song.Note n : p.notes) {
                java.util.Map.Entry<Double, Integer> e = top.floorEntry(n.on + 1e-9);
                if (e != null && n.on - e.getKey() <= CHORD_WINDOW && (e.getValue() - n.pitch) % 12 == 0)
                    hits++;
            }
            if (hits > bestHits || (hits == bestHits && p.averagePitch() > best.averagePitch())) {
                best = p;
                bestHits = hits;
            }
        }
        return best;
    }

    /** Every pitched part's notes in one list, so the top line of the whole song can be played. */
    public static List<Song.Note> merged(Song song) {
        List<Song.Note> all = new ArrayList<>();
        for (Song.Part p : song.parts)
            if (!p.drums)
                all.addAll(p.notes);
        return all;
    }

    /**
     * An arrangement of notes already on the keyboard, such as hand-edited ones: same-key overlaps get their gap,
     * too-short notes go. The notes are copied.
     */
    public static Arrangement fromNotes(List<PlayNote> source, int transpose, int maxPoly) {
        List<PlayNote> out = new ArrayList<>(source.size());
        for (PlayNote n : source)
            if (n.key >= 0 && n.key < KEYS)
                out.add(n.copy());
        out.sort(Comparator.comparingDouble(n -> n.on));
        int[] dropped = {0};
        List<PlayNote> notes = finish(out, dropped);
        int folded = 0;
        for (PlayNote n : notes)
            if (n.folded)
                folded++;
        return build(notes, transpose, folded, dropped[0], maxPoly);
    }

    public static Arrangement arrange(List<Song.Note> source, Options opt) {
        int maxPoly = Math.max(1, opt.maxPoly);
        double speed = opt.tempo > 0 ? opt.tempo : 1.0;

        List<PlayNote> mapped = new ArrayList<>(source.size());
        for (Song.Note n : source) {
            PlayNote pn = new PlayNote(n.pitch, n.on / speed, n.off / speed, false);
            pn.accent = n.velocity >= 100;
            mapped.add(pn);
        }
        mapped.sort(Comparator.comparingDouble((PlayNote n) -> n.on).thenComparing((a, b) -> Integer.compare(b.key, a.key)));
        int folded = 0, dropped = 0;

        /* Voice limit, chord by chord. */
        List<PlayNote> out = new ArrayList<>(mapped.size());
        List<PlayNote> active = new ArrayList<>();
        int i = 0;
        while (i < mapped.size()) {
            double start = mapped.get(i).on;
            List<PlayNote> chord = new ArrayList<>();
            while (i < mapped.size() && mapped.get(i).on - start <= CHORD_WINDOW)
                chord.add(mapped.get(i++));
            active.removeIf(a -> a.off <= start);

            /* Highest notes first, one per key (the longest), at most maxPoly. */
            chord.sort((a, b) -> a.key != b.key ? Integer.compare(b.key, a.key) : Double.compare(b.off - b.on, a.off - a.on));
            List<PlayNote> keep = new ArrayList<>();
            for (PlayNote n : chord) {
                boolean dup = false;
                for (PlayNote k : keep)
                    dup |= k.key == n.key;
                if (dup || keep.size() >= maxPoly) {
                    dropped++;
                    continue;
                }
                keep.add(n);
            }

            /* A lower note under a melody note that is still held well past this point is accompaniment: drop it. */
            if (active.size() + keep.size() > maxPoly) {
                int topActive = -1;
                for (PlayNote a : active)
                    if (a.off - start > LEGATO)
                        topActive = Math.max(topActive, a.key);
                for (int k = keep.size() - 1; k >= 0 && active.size() + keep.size() > maxPoly; k--) {
                    if (keep.get(k).key < topActive) {
                        keep.remove(k);
                        dropped++;
                    }
                }
            }

            /* Same key again: release it first. Then make room by releasing the oldest notes. */
            for (PlayNote n : keep)
                for (PlayNote a : active)
                    if (a.key == n.key)
                        a.off = Math.min(a.off, start);
            active.removeIf(a -> a.off <= start);
            active.sort(Comparator.comparingDouble(a -> a.on));
            while (!active.isEmpty() && active.size() + keep.size() > maxPoly) {
                PlayNote a = active.remove(0);
                if (a.off > start) {
                    /* Still sounding when the next note starts: legato. */
                    a.off = start;
                    a.tieNext = true;
                }
            }
            for (PlayNote n : keep) {
                out.add(n);
                active.add(n);
            }
        }

        /* Transpose by what is left to play, then fold the rest onto the keyboard. */
        List<Song.Note> kept = new ArrayList<>(out.size());
        for (PlayNote n : out)
            kept.add(new Song.Note(n.key, n.on, n.off));
        int transpose = opt.transpose != null ? opt.transpose : bestTranspose(kept);
        for (PlayNote n : out) {
            int key = n.key + transpose - LOW_PITCH;
            while (key < 0) { key += 12; n.folded = true; }
            while (key >= KEYS) { key -= 12; n.folded = true; }
            n.key = key;
            if (n.folded)
                folded++;
        }

        int[] drop = {dropped};
        List<PlayNote> notes = finish(out, drop);
        return build(notes, transpose, folded, drop[0], maxPoly);
    }

    /** An arrangement of exactly these notes, as they are: the sequencer's bars, whose ties must stay exact. */
    public static Arrangement exact(List<PlayNote> source, int maxPoly) {
        List<PlayNote> notes = new ArrayList<>(source.size());
        for (PlayNote n : source)
            if (n.key >= 0 && n.key < KEYS && n.off > n.on)
                notes.add(n.copy());
        notes.sort(Comparator.comparingDouble(n -> n.on));
        return build(notes, 0, 0, 0, maxPoly);
    }

    /** Gaps before a repeated key, then drops what got too short. {@code dropped[0]} counts the drops. */
    private static List<PlayNote> finish(List<PlayNote> out, int[] dropped) {
        Map<Integer, PlayNote> lastOnKey = new HashMap<>();
        for (PlayNote n : out) {
            PlayNote prev = lastOnKey.put(n.key, n);
            if (prev != null && prev.off > n.on - GAP)
                prev.off = n.on - GAP;
        }
        List<PlayNote> notes = new ArrayList<>(out.size());
        for (PlayNote n : out) {
            if (n.off - n.on < MIN_LENGTH)
                dropped[0]++;
            else
                notes.add(n);
        }
        notes.sort(Comparator.comparingDouble(n -> n.on));
        return notes;
    }

    private static Arrangement build(List<PlayNote> notes, int transpose, int folded, int dropped, int maxPoly) {
        List<Event> events = new ArrayList<>(notes.size() * 2);
        double length = 0;
        for (PlayNote n : notes) {
            events.add(new Event(n.on, true, n.key, n.accent, false));
            events.add(new Event(n.off, false, n.key, false, n.tieNext));
            length = Math.max(length, n.off);
        }
        events.sort((a, b) -> a.t != b.t ? Double.compare(a.t, b.t) : Boolean.compare(a.play, b.play));
        return new Arrangement(notes, events, transpose, folded, dropped, maxPoly, length);
    }
}

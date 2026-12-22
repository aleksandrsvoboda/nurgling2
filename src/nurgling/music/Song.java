package nurgling.music;

import java.util.Collections;
import java.util.List;

/** A song read from a file: its parts, each a list of notes timed in seconds at the song's own tempo. */
public final class Song {
    public final String name;
    public final List<Part> parts;
    /** A text event the file carries, such as acid knobs written by the Acid Sequencer; null when none. */
    public final String text;
    /** Where the song ends for looping, in seconds: its loop-end marker, else its last note rounded up to a whole bar. */
    public final double length;

    public Song(String name, List<Part> parts) {
        this(name, parts, null, -1);
    }

    public Song(String name, List<Part> parts, String text, double loopEnd) {
        this.name = name;
        this.parts = Collections.unmodifiableList(parts);
        this.text = text;
        this.length = loopEnd > 0 ? loopEnd : guessLength(parts);
    }

    /**
     * The last note rounded up to a whole bar of the song's own step: the most common gap between note starts, taken
     * as a sixteenth. A loop of a pattern whose last step is a rest then keeps its rest.
     */
    static double guessLength(List<Part> parts) {
        double last = 0;
        java.util.List<Double> all = new java.util.ArrayList<>();
        java.util.Map<Long, Integer> gaps = new java.util.HashMap<>();
        for (Part p : parts) {
            Note prev = null;
            for (Note n : p.notes) {
                last = Math.max(last, n.off);
                if (prev != null && n.on - prev.on > 0.02) {
                    all.add(n.on - prev.on);
                    gaps.merge(Math.round((n.on - prev.on) * 1000), 1, Integer::sum);
                }
                prev = n;
            }
        }
        long mode = 0;
        int most = 0;
        for (java.util.Map.Entry<Long, Integer> e : gaps.entrySet())
            if (e.getValue() > most || (e.getValue() == most && e.getKey() < mode)) {
                most = e.getValue();
                mode = e.getKey();
            }
        /* The exact step is the mean of the gaps near the most common one: rounding it to a millisecond would add up
         * over a long song. */
        double sum = 0;
        int n = 0;
        for (double g : all)
            if (Math.abs(g * 1000 - mode) <= 1.0) {
                sum += g;
                n++;
            }
        double bar = n == 0 ? 0 : sum / n * 16;
        if (bar < 0.8 || bar > 6)
            return last;
        return Math.ceil(last / bar - 0.02) * bar;
    }

    /** One MIDI channel of one MIDI track. */
    public static final class Part {
        public final String label;
        /** General MIDI program (0-127) the part starts with. */
        public final int program;
        /** MIDI channel 10: the notes pick drum sounds, they are not pitches. */
        public final boolean drums;
        public final List<Note> notes;

        public Part(String label, int program, boolean drums, List<Note> notes) {
            this.label = label;
            this.program = program;
            this.drums = drums;
            this.notes = Collections.unmodifiableList(notes);
        }

        public double averagePitch() {
            double sum = 0;
            for (Note n : notes)
                sum += n.pitch;
            return notes.isEmpty() ? 0 : sum / notes.size();
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /** A sounding note: MIDI pitch (60 = middle C), start and end in seconds. */
    public static final class Note {
        public final int pitch;
        public final double on, off;
        /** MIDI velocity, 1-127; 100 and up counts as an accent, as on a 303's MIDI input. */
        public final int velocity;

        public Note(int pitch, double on, double off) {
            this(pitch, on, off, 90);
        }

        public Note(int pitch, double on, double off, int velocity) {
            this.pitch = pitch;
            this.on = on;
            this.off = off;
            this.velocity = velocity;
        }
    }
}

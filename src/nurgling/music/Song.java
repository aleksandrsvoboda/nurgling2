package nurgling.music;

import java.util.Collections;
import java.util.List;

/** A song read from a file: its parts, each a list of notes timed in seconds at the song's own tempo. */
public final class Song {
    public final String name;
    public final List<Part> parts;
    /** A text event the file carries, such as acid knobs written by the Acid Sequencer; null when none. */
    public final String text;

    public Song(String name, List<Part> parts) {
        this(name, parts, null);
    }

    public Song(String name, List<Part> parts, String text) {
        this.name = name;
        this.parts = Collections.unmodifiableList(parts);
        this.text = text;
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

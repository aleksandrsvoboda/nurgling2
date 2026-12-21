package nurgling.music;

import javax.sound.midi.InvalidMidiDataException;
import javax.sound.midi.MetaMessage;
import javax.sound.midi.MidiEvent;
import javax.sound.midi.MidiSystem;
import javax.sound.midi.Sequence;
import javax.sound.midi.ShortMessage;
import javax.sound.midi.Track;
import java.io.File;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Public-domain tunes written into an empty songs folder, so Bard has something to play out of the box.
 *
 * Each tune is a list of {@code note:beats} tokens: a note is a letter, an optional {@code #} or {@code b}, and an
 * octave (C4 = middle C); {@code r} is a rest; beats are quarter notes (0.5 = an eighth).
 */
final class StarterSongs {
    private static final int PPQ = 480;
    /** Notes sound for this share of their length, so repeated notes are heard apart. */
    private static final double LEGATO = 0.9;

    private StarterSongs() {
    }

    private static final class Tune {
        final int bpm;
        final String notes;

        Tune(int bpm, String notes) {
            this.bpm = bpm;
            this.notes = notes;
        }
    }

    private static Map<String, Tune> tunes() {
        Map<String, Tune> t = new LinkedHashMap<>();
        String odeA = "E4:1 E4:1 F4:1 G4:1 G4:1 F4:1 E4:1 D4:1 C4:1 C4:1 D4:1 E4:1 ";
        t.put("Ode to Joy", new Tune(120,
                odeA + "E4:1.5 D4:0.5 D4:2 "
                        + odeA + "D4:1.5 C4:0.5 C4:2 "
                        + "D4:1 D4:1 E4:1 C4:1 D4:1 E4:0.5 F4:0.5 E4:1 C4:1 D4:1 E4:0.5 F4:0.5 E4:1 D4:1 C4:1 D4:1 G3:2 "
                        + odeA + "D4:1.5 C4:0.5 C4:2"));
        String gsVerse = "C5:2 D5:1 E5:1.5 F5:0.5 E5:1 D5:2 B4:1 G4:1.5 A4:0.5 B4:1 ";
        String gsChorus = "G5:3 G5:1.5 F#5:0.5 E5:1 D5:2 B4:1 G4:1.5 A4:0.5 B4:1 ";
        t.put("Greensleeves", new Tune(150,
                "A4:1 " + gsVerse + "C5:2 A4:1 A4:1.5 G#4:0.5 A4:1 B4:2 G#4:1 E4:2 A4:1 "
                        + gsVerse + "C5:1.5 B4:0.5 A4:1 G#4:1.5 F#4:0.5 G#4:1 A4:3 A4:3 "
                        + gsChorus + "C5:2 A4:1 A4:1.5 G#4:0.5 A4:1 B4:2 G#4:1 E4:3 "
                        + gsChorus + "C5:1.5 B4:0.5 A4:1 G#4:1.5 F#4:0.5 G#4:1 A4:3"));
        t.put("Frere Jacques", new Tune(120,
                "C4:1 D4:1 E4:1 C4:1 C4:1 D4:1 E4:1 C4:1 E4:1 F4:1 G4:2 E4:1 F4:1 G4:2 "
                        + "G4:0.5 A4:0.5 G4:0.5 F4:0.5 E4:1 C4:1 G4:0.5 A4:0.5 G4:0.5 F4:0.5 E4:1 C4:1 "
                        + "C4:1 G3:1 C4:2 C4:1 G3:1 C4:2"));
        String twA = "C4:1 C4:1 G4:1 G4:1 A4:1 A4:1 G4:2 F4:1 F4:1 E4:1 E4:1 D4:1 D4:1 C4:2 ";
        String twB = "G4:1 G4:1 F4:1 F4:1 E4:1 E4:1 D4:2 ";
        t.put("Twinkle Twinkle Little Star", new Tune(110, twA + twB + twB + twA));
        String agA = "D4:1 G4:2 B4:0.5 G4:0.5 B4:2 A4:1 ";
        t.put("Amazing Grace", new Tune(90,
                agA + "G4:2 E4:1 D4:2 "
                        + agA + "D5:3 D5:2 B4:1 "
                        + "D5:1.5 B4:0.5 D5:0.5 B4:0.5 G4:2 D4:1 E4:1.5 G4:0.5 G4:0.5 E4:0.5 D4:2 "
                        + agA + "G4:3 G4:2"));
        String dsA = "A4:1 A4:0.5 A4:0.5 A4:1 A4:0.5 A4:0.5 A4:1 D4:1 F4:1 A4:1 "
                + "G4:1 G4:0.5 G4:0.5 G4:1 G4:0.5 G4:0.5 G4:1 C4:1 E4:1 G4:1 "
                + "A4:1 A4:0.5 A4:0.5 A4:1 A4:0.5 A4:0.5 A4:1 B4:1 C5:1 D5:1 "
                + "C5:1 A4:1 G4:1 E4:1 D4:2 D4:2 ";
        String dsChorus = "A4:2 A4:2 A4:1 D4:1 F4:1 A4:1 G4:2 G4:2 G4:1 C4:1 E4:1 G4:1 "
                + "A4:2 A4:2 A4:1 B4:1 C5:1 D5:1 C5:1 A4:1 G4:1 E4:1 D4:2 D4:2";
        t.put("Drunken Sailor", new Tune(140, dsA + dsChorus));
        String alsEnd = "C5:1.5 A4:0.5 A4:1 F4:1 G4:1.5 F4:0.5 G4:1 A4:1 F4:1.5 D4:0.5 D4:1 C4:1 F4:3 ";
        t.put("Auld Lang Syne", new Tune(90,
                "C4:1 F4:1.5 F4:0.5 F4:1 A4:1 G4:1.5 F4:0.5 G4:1 A4:1 F4:1.5 F4:0.5 A4:1 C5:1 D5:3 D5:1 " + alsEnd
                        + "D5:1 C5:1.5 A4:0.5 A4:1 F4:1 G4:1.5 F4:0.5 G4:1 D5:1 C5:1.5 A4:0.5 A4:1 C5:1 D5:3 D5:1 " + alsEnd));
        return t;
    }

    /** Writes every starter tune that is not in {@code dir} yet. */
    static void write(File dir) {
        for (Map.Entry<String, Tune> e : tunes().entrySet()) {
            File f = new File(dir, e.getKey() + ".mid");
            if (f.exists())
                continue;
            try {
                MidiSystem.write(sequence(e.getKey(), e.getValue()), 0, f);
            } catch (InvalidMidiDataException | IOException | IllegalArgumentException ex) {
                System.out.println("[Bard] could not write " + f.getName() + ": " + ex);
            }
        }
    }

    static Sequence sequence(String name, Tune tune) throws InvalidMidiDataException {
        Sequence seq = new Sequence(Sequence.PPQ, PPQ);
        Track t = seq.createTrack();
        byte[] title = name.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
        t.add(new MidiEvent(new MetaMessage(0x03, title, title.length), 0));
        int uspq = 60_000_000 / tune.bpm;
        t.add(new MidiEvent(new MetaMessage(0x51, new byte[]{(byte) (uspq >> 16), (byte) (uspq >> 8), (byte) uspq}, 3), 0));
        long tick = 0;
        for (String tok : tune.notes.trim().split("\\s+")) {
            int colon = tok.indexOf(':');
            String note = tok.substring(0, colon);
            long len = Math.round(Double.parseDouble(tok.substring(colon + 1)) * PPQ);
            if (!note.equals("r")) {
                int pitch = pitch(note);
                t.add(new MidiEvent(new ShortMessage(ShortMessage.NOTE_ON, 0, pitch, 90), tick));
                t.add(new MidiEvent(new ShortMessage(ShortMessage.NOTE_OFF, 0, pitch, 0), tick + Math.round(len * LEGATO)));
            }
            tick += len;
        }
        return seq;
    }

    /** "C4" = 60, "F#5" = 78, "Bb3" = 58. */
    static int pitch(String note) {
        int base = "C D EF G A B".indexOf(note.charAt(0));
        if (base < 0)
            throw new IllegalArgumentException("bad note " + note);
        int i = 1;
        if (note.charAt(i) == '#') { base++; i++; }
        else if (note.charAt(i) == 'b') { base--; i++; }
        int octave = Integer.parseInt(note.substring(i));
        return (octave + 1) * 12 + base;
    }
}

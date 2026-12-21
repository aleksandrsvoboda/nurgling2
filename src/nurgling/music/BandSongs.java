package nurgling.music;

import javax.sound.midi.InvalidMidiDataException;
import javax.sound.midi.MetaMessage;
import javax.sound.midi.MidiEvent;
import javax.sound.midi.Sequence;
import javax.sound.midi.ShortMessage;
import javax.sound.midi.Track;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Starter songs in several parts, for the Band: a public-domain tune with an arrangement made here. The harmony,
 * chords and bass come from the tune's chord chart, so they always fit the melody.
 */
final class BandSongs {
    private static final int PPQ = 480;
    private static final double LEGATO = 0.9;

    private BandSongs() {
    }

    /** A part: its name (shown in the part list), the GM program for the preview, and its notes. */
    static final class Part {
        final String name;
        final int program;
        final List<double[]> notes = new ArrayList<>(); // {pitch, beat, beats}

        Part(String name, int program) {
            this.name = name;
            this.program = program;
        }

        void add(int pitch, double beat, double beats) {
            notes.add(new double[]{pitch, beat, beats});
        }
    }

    static Map<String, Sequence> songs() throws InvalidMidiDataException {
        Map<String, Sequence> out = new LinkedHashMap<>();
        out.put("Jingle Bells (band)", jingleBells());
        return out;
    }

    /* ---- Jingle Bells (James Lord Pierpont, 1857), in G major, 4/4 ---- */

    private static final String JB_VERSE =
            "D4:1 B4:1 A4:1 G4:1 | D4:3 D4:0.5 D4:0.5 | D4:1 B4:1 A4:1 G4:1 | E4:4 | "
            + "E4:1 C5:1 B4:1 A4:1 | F#4:4 | D5:1 D5:1 C5:1 A4:1 | B4:4 | "
            + "D4:1 B4:1 A4:1 G4:1 | D4:4 | D4:1 B4:1 A4:1 G4:1 | E4:3 E4:1 | "
            + "E4:1 C5:1 B4:1 A4:1 | D5:1 D5:1 D5:1 D5:1 | E5:1 D5:1 C5:1 A4:1 | G4:2 D5:2 |";
    private static final String JB_VERSE_CHORDS = "G G G C Am D D G G G G C Am D D G";

    private static final String JB_CHORUS_A =
            "B4:1 B4:1 B4:2 | B4:1 B4:1 B4:2 | B4:1 D5:1 G4:1.5 A4:0.5 | B4:4 | "
            + "C5:1 C5:1 C5:1.5 C5:0.5 | C5:1 B4:1 B4:1 B4:0.5 B4:0.5 | ";
    private static final String JB_CHORUS =
            JB_CHORUS_A + "B4:1 A4:1 A4:1 B4:1 | A4:2 D5:2 | "
            + JB_CHORUS_A + "D5:1 D5:1 C5:1 A4:1 | G4:4 |";
    private static final String JB_CHORUS_CHORDS = "G G G G C G A D G G G G C G D G";

    private static Sequence jingleBells() throws InvalidMidiDataException {
        String melody = JB_VERSE + " " + JB_CHORUS + " " + JB_CHORUS;
        String[] chords = (JB_VERSE_CHORDS + " " + JB_CHORUS_CHORDS + " " + JB_CHORUS_CHORDS).split(" ");

        Part mel = new Part("Melody (Flute)", 73);
        Part harm = new Part("Harmony (Fiddle)", 40);
        Part chd = new Part("Chords (Lute)", 24);
        Part bass = new Part("Bass (Bagpipe or Lur)", 109);
        Part beat = new Part("Rhythm (Drum)", 116);

        double t = 0;
        for (String tok : melody.trim().split("\\s+")) {
            if (tok.equals("|"))
                continue;
            int c = tok.indexOf(':');
            int p = StarterSongs.pitch(tok.substring(0, c));
            double len = Double.parseDouble(tok.substring(c + 1));
            mel.add(p, t, len);
            harm.add(thirdBelow(p), t, len);
            t += len;
        }
        for (int bar = 0; bar < chords.length; bar++) {
            double b = bar * 4;
            int[] tri = triad(chords[bar]);
            for (int half = 0; half < 2; half++)
                for (int p : tri)
                    chd.add(p, b + half * 2, 2);
            int root = bassRoot(chords[bar]);
            bass.add(root, b, 2);
            bass.add(root + 7 > 52 ? root - 5 : root + 7, b + 2, 2);
            beat.add(StarterSongs.pitch("G3"), b, 1);
            beat.add(StarterSongs.pitch("D4"), b + 1, 1);
            beat.add(StarterSongs.pitch("G3"), b + 2, 1);
            beat.add(StarterSongs.pitch("D4"), b + 3, 1);
        }
        return sequence("Jingle Bells", 160, List.of(mel, harm, chd, bass, beat));
    }

    /** G major scale, for the diatonic third under a melody note. */
    private static final int[] G_MAJOR = {7, 9, 11, 0, 2, 4, 6};

    static int thirdBelow(int pitch) {
        int pc = Math.floorMod(pitch, 12);
        for (int i = 0; i < G_MAJOR.length; i++) {
            if (G_MAJOR[i] == pc) {
                int below = G_MAJOR[Math.floorMod(i - 2, 7)];
                int d = Math.floorMod(pc - below, 12);
                return pitch - d;
            }
        }
        return pitch - 4;
    }

    /** Close voicings around G3-E4, where a lute sits. */
    static int[] triad(String chord) {
        switch (chord) {
            case "C": return notes("G3", "C4", "E4");
            case "D": return notes("F#3", "A3", "D4");
            case "Am": return notes("A3", "C4", "E4");
            case "A": return notes("A3", "C#4", "E4");
            default: return notes("G3", "B3", "D4");
        }
    }

    static int bassRoot(String chord) {
        switch (chord) {
            case "C": return StarterSongs.pitch("C3");
            case "D": return StarterSongs.pitch("D3");
            case "Am":
            case "A": return StarterSongs.pitch("A2");
            default: return StarterSongs.pitch("G2");
        }
    }

    private static int[] notes(String... n) {
        int[] r = new int[n.length];
        for (int i = 0; i < n.length; i++)
            r[i] = StarterSongs.pitch(n[i]);
        return r;
    }

    /** A format-1 file: tempo in the first track, then one track per part, each on its own channel. */
    static Sequence sequence(String title, int bpm, List<Part> parts) throws InvalidMidiDataException {
        Sequence seq = new Sequence(Sequence.PPQ, PPQ);
        Track meta = seq.createTrack();
        byte[] tb = title.getBytes(StandardCharsets.ISO_8859_1);
        meta.add(new MidiEvent(new MetaMessage(0x03, tb, tb.length), 0));
        int uspq = 60_000_000 / bpm;
        meta.add(new MidiEvent(new MetaMessage(0x51, new byte[]{(byte) (uspq >> 16), (byte) (uspq >> 8), (byte) uspq}, 3), 0));
        int ch = 0;
        for (Part p : parts) {
            Track t = seq.createTrack();
            byte[] nb = p.name.getBytes(StandardCharsets.ISO_8859_1);
            t.add(new MidiEvent(new MetaMessage(0x03, nb, nb.length), 0));
            t.add(new MidiEvent(new ShortMessage(ShortMessage.PROGRAM_CHANGE, ch, p.program, 0), 0));
            for (double[] n : p.notes) {
                long on = Math.round(n[1] * PPQ), len = Math.round(n[2] * PPQ * LEGATO);
                t.add(new MidiEvent(new ShortMessage(ShortMessage.NOTE_ON, ch, (int) n[0], 90), on));
                t.add(new MidiEvent(new ShortMessage(ShortMessage.NOTE_OFF, ch, (int) n[0], 0), on + len));
            }
            ch++;
        }
        return seq;
    }
}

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
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/** Writes notes (seconds, MIDI pitch) as a one-part MIDI file into the songs folder. */
public final class MidiWriter {
    /** At the default 120 bpm, 500 ticks a beat is one tick a millisecond. */
    private static final int PPQ = 500;

    private MidiWriter() {
    }

    /** A free file name in the songs folder: "base.mid", else "base 2.mid", ... */
    public static File freeName(String base) {
        String clean = base.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
        File dir = SongLibrary.folder();
        File f = new File(dir, clean + ".mid");
        for (int i = 2; f.exists(); i++)
            f = new File(dir, clean + " " + i + ".mid");
        return f;
    }

    public static String stamp() {
        return LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH-mm"));
    }

    /** Writes the notes, shifted so the first starts at 0 (a recording's lead-in is dropped). */
    public static void write(File f, String trackName, List<Song.Note> notes) throws IOException {
        write(f, trackName, notes, null, -1, true);
    }

    /**
     * Several parts in one file (a format-1 MIDI file, one track per part, each on its own channel), at their own
     * times, with a "loop end" marker at {@code loopEnd} when it is > 0.
     */
    public static void writeParts(File f, List<String> names, List<List<Song.Note>> parts, String text, double loopEnd) throws IOException {
        writeParts(f, names, parts, null, text, loopEnd);
    }

    /** As above; parts flagged in {@code drums} go on the MIDI drum channel (10), so they read back as drums. */
    public static void writeParts(File f, List<String> names, List<List<Song.Note>> parts, List<Boolean> drums, String text, double loopEnd) throws IOException {
        try {
            Sequence seq = new Sequence(Sequence.PPQ, PPQ);
            /* Times are kept as they are, so each song's lead-in rest stays: shifting would pull parts apart. */
            double first = 0;
            int ch = 0;
            for (int i = 0; i < parts.size(); i++) {
                Track t = seq.createTrack();
                byte[] nm = names.get(i).getBytes(StandardCharsets.ISO_8859_1);
                t.add(new MidiEvent(new MetaMessage(0x03, nm, nm.length), 0));
                if (i == 0 && text != null) {
                    byte[] tx = text.getBytes(StandardCharsets.ISO_8859_1);
                    t.add(new MidiEvent(new MetaMessage(0x01, tx, tx.length), 0));
                }
                if (i == 0 && loopEnd > 0)
                    loopMarker(t, loopEnd);
                boolean drum = drums != null && i < drums.size() && Boolean.TRUE.equals(drums.get(i));
                int c = drum ? 9 : ch;
                for (Song.Note n : parts.get(i)) {
                    long on = Math.round((n.on - first) * 1000), off = Math.max(on + 1, Math.round((n.off - first) * 1000));
                    int pitch = Math.max(0, Math.min(127, n.pitch));
                    t.add(new MidiEvent(new ShortMessage(ShortMessage.NOTE_ON, c, pitch, Math.max(1, Math.min(127, n.velocity))), on));
                    t.add(new MidiEvent(new ShortMessage(ShortMessage.NOTE_OFF, c, pitch, 0), off));
                }
                if (drum)
                    continue;
                /* Channel 10 (9) means drums in MIDI: pitched parts skip it. */
                ch = (ch + 1) % 16;
                if (ch == 9)
                    ch++;
            }
            MidiSystem.write(seq, 1, f);
        } catch (InvalidMidiDataException e) {
            throw new IOException(e);
        }
    }

    /**
     * Writes the notes with a text event (such as the acid knobs; null for none) and, when {@code loopEnd} > 0, a
     * "loop end" marker there, so a loop keeps its trailing rest. {@code shift} moves the first note to 0.
     */
    public static void write(File f, String trackName, List<Song.Note> notes, String text, double loopEnd, boolean shift) throws IOException {
        try {
            Sequence seq = new Sequence(Sequence.PPQ, PPQ);
            Track t = seq.createTrack();
            byte[] nm = trackName.getBytes(StandardCharsets.ISO_8859_1);
            t.add(new MidiEvent(new MetaMessage(0x03, nm, nm.length), 0));
            if (text != null) {
                byte[] tx = text.getBytes(StandardCharsets.ISO_8859_1);
                t.add(new MidiEvent(new MetaMessage(0x01, tx, tx.length), 0));
            }
            double first = Double.MAX_VALUE;
            for (Song.Note n : notes)
                first = Math.min(first, n.on);
            if (!shift || notes.isEmpty())
                first = 0;
            if (loopEnd > 0)
                loopMarker(t, loopEnd - first);
            for (Song.Note n : notes) {
                long on = Math.round((n.on - first) * 1000), off = Math.max(on + 1, Math.round((n.off - first) * 1000));
                int pitch = Math.max(0, Math.min(127, n.pitch));
                t.add(new MidiEvent(new ShortMessage(ShortMessage.NOTE_ON, 0, pitch, Math.max(1, Math.min(127, n.velocity))), on));
                t.add(new MidiEvent(new ShortMessage(ShortMessage.NOTE_OFF, 0, pitch, 0), off));
            }
            MidiSystem.write(seq, 0, f);
        } catch (InvalidMidiDataException e) {
            throw new IOException(e);
        }
    }
    /** At 120 bpm and 500 ticks a beat, a tick is a millisecond. */
    private static void loopMarker(Track t, double seconds) throws InvalidMidiDataException {
        byte[] m = MidiSongReader.LOOP_END.getBytes(StandardCharsets.ISO_8859_1);
        t.add(new MidiEvent(new MetaMessage(0x06, m, m.length), Math.round(seconds * 1000)));
    }
}

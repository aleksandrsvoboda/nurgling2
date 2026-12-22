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

    /** Writes the notes, shifted so the first starts at 0. */
    public static void write(File f, String trackName, List<Song.Note> notes) throws IOException {
        write(f, trackName, notes, null);
    }

    /** As {@link #write(File, String, List)}, with a text event (such as the acid knobs) at the start; null for none. */
    public static void write(File f, String trackName, List<Song.Note> notes, String text) throws IOException {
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
}

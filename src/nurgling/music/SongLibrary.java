package nurgling.music;

import nurgling.NUtils;

import javax.sound.midi.InvalidMidiDataException;
import javax.sound.midi.MidiEvent;
import javax.sound.midi.MidiSystem;
import javax.sound.midi.Sequence;
import javax.sound.midi.ShortMessage;
import javax.sound.midi.Track;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** The songs folder: {@code <Haven and Hearth>/songs}, holding .mid files and ABC tunes (.abc). */
public final class SongLibrary {
    public static final String TEST_SONG = "Bard test - every key.mid";

    private SongLibrary() {
    }

    public static File folder() {
        File dir = NUtils.getDataFilePath("songs").toFile();
        if (!dir.isDirectory() && !dir.mkdirs())
            System.out.println("[Bard] could not make the songs folder " + dir);
        return dir;
    }

    /** Lists the starter songs already written into the folder, one name a line, so deleted ones don't come back. */
    static final String STARTERS_MARKER = ".bard-starter-songs";

    /** Song file names, sorted. Starter songs not written before (the test song included) are written first. */
    public static List<String> list() {
        File dir = folder();
        writeStarters(dir);
        List<String> out = new ArrayList<>(Arrays.asList(songFiles(dir)));
        out.sort(String.CASE_INSENSITIVE_ORDER);
        return out;
    }

    private static void writeStarters(File dir) {
        Path marker = new File(dir, STARTERS_MARKER).toPath();
        Set<String> done = new HashSet<>();
        try {
            if (Files.exists(marker))
                done.addAll(Files.readAllLines(marker, StandardCharsets.UTF_8));
        } catch (IOException e) {
            System.out.println("[Bard] could not read " + marker + ": " + e);
            return;
        }
        List<String> written = new ArrayList<>();
        if (!done.contains(TEST_SONG)) {
            File f = new File(dir, TEST_SONG);
            if (!f.exists())
                writeTestSong(f);
            written.add(TEST_SONG);
        }
        try {
            for (Map.Entry<String, Sequence> e : StarterSongs.all().entrySet()) {
                String file = e.getKey() + ".mid";
                if (done.contains(file))
                    continue;
                File f = new File(dir, file);
                if (!f.exists())
                    MidiSystem.write(e.getValue(), e.getValue().getTracks().length > 1 ? 1 : 0, f);
                written.add(file);
            }
        } catch (InvalidMidiDataException | IOException e) {
            System.out.println("[Bard] could not write the starter songs: " + e);
        }
        if (written.isEmpty())
            return;
        try {
            Files.write(marker, written, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            System.out.println("[Bard] could not write " + marker + ": " + e);
        }
    }

    /**
     * Combines songs from the songs folder into a new one, as written: every part of every song becomes a part of the
     * new song, named "song: part" (or just the song when it had one part), with its timing kept. Acid knobs come from
     * the first song that carries them. @return the new file's name.
     */
    public static String combine(List<String> files, String name) throws IOException, InvalidMidiDataException {
        List<String> names = new ArrayList<>();
        List<List<Song.Note>> parts = new ArrayList<>();
        List<Boolean> drums = new ArrayList<>();
        String text = null;
        double length = 0;
        for (String file : files) {
            Song s = load(file);
            if (text == null)
                text = s.text;
            length = Math.max(length, s.length);
            for (Song.Part p : s.parts) {
                if (p.notes.isEmpty())
                    continue;
                names.add(s.parts.size() == 1 ? s.name : s.name + ": " + p.label);
                parts.add(p.notes);
                drums.add(p.drums);
            }
        }
        if (parts.isEmpty())
            throw new IOException("those songs have no notes");
        File f = MidiWriter.freeName(name);
        MidiWriter.writeParts(f, names, parts, drums, text, length);
        return f.getName();
    }

    private static String[] songFiles(File dir) {
        String[] names = dir.list((d, n) -> {
            String l = n.toLowerCase(Locale.ROOT);
            return l.endsWith(".mid") || l.endsWith(".midi") || l.endsWith(".abc");
        });
        return names == null ? new String[0] : names;
    }

    public static Song load(String fileName) throws IOException, InvalidMidiDataException {
        File f = new File(folder(), fileName);
        if (fileName.toLowerCase(Locale.ROOT).endsWith(".abc"))
            return AbcReader.read(f);
        return MidiSongReader.read(f);
    }

    /**
     * All 36 keys bottom to top, then a C major scale and arpeggio in the middle octave. Played in game it shows the
     * range, and by ear whether key 12 really is middle C.
     */
    static void writeTestSong(File f) {
        try {
            Sequence seq = new Sequence(Sequence.PPQ, 480);
            Track t = seq.createTrack();
            long tick = 0;
            for (int k = 0; k < Arranger.KEYS; k++, tick += 240)
                note(t, Arranger.LOW_PITCH + k, tick, 200);
            tick += 480;
            int[] tune = {60, 62, 64, 65, 67, 69, 71, 72, 67, 64, 60};
            for (int p : tune) {
                note(t, p, tick, 400);
                tick += 480;
            }
            MidiSystem.write(seq, 0, f);
        } catch (InvalidMidiDataException | IOException e) {
            System.out.println("[Bard] could not write the test song: " + e);
        }
    }

    private static void note(Track t, int pitch, long tick, long len) throws InvalidMidiDataException {
        t.add(new MidiEvent(new ShortMessage(ShortMessage.NOTE_ON, 0, pitch, 90), tick));
        t.add(new MidiEvent(new ShortMessage(ShortMessage.NOTE_OFF, 0, pitch, 0), tick + len));
    }
}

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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** The songs folder: {@code <Haven and Hearth>/songs}, holding .mid files. */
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

    /** Written once the starter songs are in the folder, so deleted ones don't come back. */
    static final String STARTERS_MARKER = ".bard-starter-songs";

    /** Song file names, sorted. The test song and the starter tunes are written once, the first time the folder is used. */
    public static List<String> list() {
        File dir = folder();
        File marker = new File(dir, STARTERS_MARKER);
        if (!marker.exists()) {
            if (!new File(dir, TEST_SONG).exists())
                writeTestSong(new File(dir, TEST_SONG));
            StarterSongs.write(dir);
            try {
                if (!marker.createNewFile())
                    System.out.println("[Bard] starter marker already there: " + marker);
            } catch (IOException e) {
                System.out.println("[Bard] could not write " + marker + ": " + e);
            }
        }
        List<String> out = new ArrayList<>(Arrays.asList(songFiles(dir)));
        out.sort(String.CASE_INSENSITIVE_ORDER);
        return out;
    }

    private static String[] songFiles(File dir) {
        String[] names = dir.list((d, n) -> {
            String l = n.toLowerCase(Locale.ROOT);
            return l.endsWith(".mid") || l.endsWith(".midi");
        });
        return names == null ? new String[0] : names;
    }

    public static Song load(String fileName) throws IOException, InvalidMidiDataException {
        return MidiSongReader.read(new File(folder(), fileName));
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

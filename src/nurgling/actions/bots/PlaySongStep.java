package nurgling.actions.bots;

import nurgling.NGameUI;
import nurgling.actions.Action;
import nurgling.actions.Results;
import nurgling.music.Arranger;
import nurgling.music.BardSettings;
import nurgling.music.OpenKeyboard;
import nurgling.music.Performer;
import nurgling.music.Song;
import nurgling.music.SongLibrary;

import javax.sound.midi.InvalidMidiDataException;
import java.io.IOException;
import java.util.Map;

/** Scenario step: play one song from the songs folder, a set number of times, then close the keyboard. */
public class PlaySongStep implements Action {
    private final BardSettings set = new BardSettings();
    private final int times;

    public PlaySongStep(Map<String, Object> settings) {
        set.song = str(settings.get("song"), "");
        set.part = str(settings.get("part"), BardSettings.PART_AUTO);
        set.instrument = str(settings.get("instrument"), set.instrument);
        set.tempo = BardSettings.clampTempo(num(settings.get("tempo"), 100));
        times = Math.max(1, Math.min(50, num(settings.get("times"), 1)));
    }

    private static String str(Object o, String def) {
        return o instanceof String ? (String) o : def;
    }

    private static int num(Object o, int def) {
        return o instanceof Number ? ((Number) o).intValue() : def;
    }

    @Override
    public Results run(NGameUI gui) throws InterruptedException {
        if (set.song.isEmpty())
            return Results.ERROR("Play song: no song picked in the step's settings.");
        Song song;
        try {
            song = SongLibrary.load(set.song);
        } catch (IOException | InvalidMidiDataException e) {
            return Results.ERROR("Play song: can't read " + set.song + ": " + e.getMessage());
        }
        OpenKeyboard open = new OpenKeyboard(set.instrument);
        Results r = open.run(gui);
        if (!r.IsSuccess())
            return r;
        nurgling.music.acid.AcidKnobs knobs = nurgling.music.acid.AcidKnobs.fromText(song.text);
        if (knobs != null)
            knobs.save();
        Song.Part part = set.partOf(song);
        Arranger.Arrangement arr = open.keyboard.title().toLowerCase(java.util.Locale.ROOT).contains("drum")
                ? nurgling.music.acid.DrumMap.arrange(set.notesOf(song), part != null && part.drums, set.tempo / 100.0, open.keyboard.maxPoly)
                : Arranger.arrange(set.notesOf(song), set.options(open.keyboard.maxPoly));
        for (int i = 0; i < times; i++)
            if (!Performer.perform(open.keyboard, arr))
                return Results.ERROR("The keyboard was closed.");
        open.keyboard.close();
        return Results.SUCCESS();
    }
}

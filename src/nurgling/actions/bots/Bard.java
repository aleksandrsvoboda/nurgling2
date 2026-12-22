package nurgling.actions.bots;

import haven.UI;
import nurgling.NGameUI;
import nurgling.NUtils;
import nurgling.actions.Action;
import nurgling.actions.Results;
import nurgling.music.Arranger;
import nurgling.music.BardSettings;
import nurgling.music.Keyboard;
import nurgling.music.OpenKeyboard;
import nurgling.music.Performer;
import nurgling.music.Song;
import nurgling.music.SongLibrary;
import nurgling.tasks.WaitCheckable;
import nurgling.widgets.bots.BardWnd;

import javax.sound.midi.InvalidMidiDataException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Plays songs from the songs folder on an instrument: pick in the Bard window, then the character performs. */
public class Bard implements Action {
    @Override
    public Results run(NGameUI gui) throws InterruptedException {
        BardWnd w = null;
        BardSettings set;
        try {
            NUtils.addTask(new WaitCheckable(gui.add((w = new BardWnd()), UI.scale(200, 200))));
            set = w.result;
        } finally {
            if (w != null)
                w.destroy();
        }
        if (set == null)
            return Results.SUCCESS();

        List<String> queue = new ArrayList<>();
        if (set.playAll) {
            List<String> all = SongLibrary.list();
            int start = Math.max(0, all.indexOf(set.song));
            for (int i = 0; i < all.size(); i++)
                queue.add(all.get((start + i) % all.size()));
        } else {
            queue.add(set.song);
        }

        OpenKeyboard open = new OpenKeyboard(set.instrument);
        Results r = open.run(gui);
        if (!r.IsSuccess())
            return r;
        Keyboard kb = open.keyboard;

        do {
            int played = 0;
            for (String file : queue) {
                Song song;
                try {
                    song = SongLibrary.load(file);
                } catch (IOException | InvalidMidiDataException e) {
                    gui.error("Bard: can't read " + file + ": " + e.getMessage());
                    continue;
                }
                /* The part and transpose picked in the window belong to the song picked there; others go automatic. */
                BardSettings s = set;
                if (!file.equals(set.song)) {
                    s = new BardSettings();
                    s.tempo = set.tempo;
                }
                /* A song saved by the Acid Sequencer carries its knobs: play it the way it was made. */
                nurgling.music.acid.AcidKnobs knobs = nurgling.music.acid.AcidKnobs.fromText(song.text);
                if (knobs != null)
                    knobs.save();
                Arranger.Arrangement arr = Arranger.arrange(s.notesOf(song), s.options(kb.maxPoly));
                if (arr.notes.isEmpty())
                    continue;
                System.out.println("[Bard] " + song.name + " on " + kb.title() + ": " + arr.summary());
                NUtils.getGameUI().msg("Bard: " + song.name);
                if (!Performer.perform(kb, arr))
                    return Results.ERROR("The keyboard was closed.");
                played++;
            }
            if (played == 0)
                return Results.ERROR("Bard: nothing to play.");
        } while (set.loop);
        kb.close();
        return Results.SUCCESS();
    }
}

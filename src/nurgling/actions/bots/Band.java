package nurgling.actions.bots;

import haven.UI;
import nurgling.NGameUI;
import nurgling.NUtils;
import nurgling.actions.Action;
import nurgling.actions.Results;
import nurgling.music.Arranger;
import nurgling.music.BandConductor;
import nurgling.music.BandMember;
import nurgling.music.Song;
import nurgling.music.SongLibrary;
import nurgling.sessions.BotExecutor;
import nurgling.tasks.WaitCheckable;
import nurgling.tasks.WaitCondition;
import nurgling.widgets.bots.BandWnd;

import javax.sound.midi.InvalidMidiDataException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Your logged-in characters play one song together, each its own part. Every character runs a {@link BandMember} in
 * its own session; a shared {@link BandConductor} starts them all at one moment.
 */
public class Band implements Action {
    @Override
    public Results run(NGameUI gui) throws InterruptedException {
        BandWnd w = null;
        BandWnd.Plan plan;
        try {
            NUtils.addTask(new WaitCheckable(gui.add((w = new BandWnd()), UI.scale(200, 200))));
            plan = w.result;
        } finally {
            if (w != null)
                w.destroy();
        }
        if (plan == null)
            return Results.SUCCESS();

        Song song;
        try {
            song = SongLibrary.load(plan.song);
        } catch (IOException | InvalidMidiDataException e) {
            return Results.ERROR("Band: can't read " + plan.song + ": " + e.getMessage());
        }
        /* One key for the whole band, picked from every part that plays. */
        int transpose;
        if (plan.transpose != null) {
            transpose = plan.transpose;
        } else {
            List<Song.Note> all = new ArrayList<>();
            for (BandWnd.Seat seat : plan.seats)
                all.addAll(seat.play.notesOf(song));
            transpose = Arranger.bestTranspose(all);
        }

        BandConductor conductor = new BandConductor(plan.seats.size());
        List<Thread> threads = new ArrayList<>();
        try {
            for (BandWnd.Seat seat : plan.seats) {
                seat.play.transpose = transpose;
                BandMember member = new BandMember(conductor, seat.who, plan.song, seat.play, plan.repeat);
                Thread t;
                /* As a bot menu click does: hold that session's UI while its bot strip takes the thread. */
                synchronized (seat.ctx.ui) {
                    t = BotExecutor.runOn(seat.ctx, "Band", member);
                }
                if (t == null)
                    conductor.failed(seat.who, "no game window");
                else
                    threads.add(t);
            }
            System.out.println("[Band] " + plan.song + ", " + plan.seats.size() + " player(s), transpose " + transpose);
            NUtils.addTask(new WaitCondition(conductor::allDone));
        } finally {
            if (!conductor.allDone()) {
                conductor.cancel();
                for (Thread t : threads)
                    t.interrupt();
            }
        }
        List<String> problems = conductor.problems();
        if (!problems.isEmpty())
            return Results.ERROR("Band: " + String.join("; ", problems));
        return Results.SUCCESS();
    }
}

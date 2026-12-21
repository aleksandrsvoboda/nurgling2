package nurgling.music;

import nurgling.NGameUI;
import nurgling.NUtils;
import nurgling.actions.Action;
import nurgling.actions.Results;
import nurgling.tasks.WaitCondition;

import javax.sound.midi.InvalidMidiDataException;
import java.io.IOException;

/** One character's part in a band, run in that character's session; the {@link BandConductor} starts them together. */
public class BandMember implements Action {
    private final BandConductor conductor;
    private final String who;
    private final String songFile;
    private final BardSettings part;

    /** {@code part} picks the part, instrument, transpose and tempo; the transpose must be the band's shared one. */
    public BandMember(BandConductor conductor, String who, String songFile, BardSettings part) {
        this.conductor = conductor;
        this.who = who;
        this.songFile = songFile;
        this.part = part;
    }

    @Override
    public Results run(NGameUI gui) throws InterruptedException {
        boolean answered = false;
        boolean finished = false;
        try {
            Song song;
            try {
                song = SongLibrary.load(songFile);
            } catch (IOException | InvalidMidiDataException e) {
                conductor.failed(who, e.getMessage());
                answered = finished = true;
                return Results.ERROR(e.getMessage());
            }
            OpenKeyboard open = new OpenKeyboard(part.instrument);
            Results r = open.run(gui);
            if (!r.IsSuccess()) {
                conductor.failed(who, "no keyboard");
                answered = finished = true;
                return r;
            }
            Keyboard kb = open.keyboard;
            Arranger.Arrangement arr = Arranger.arrange(part.notesOf(song), part.options(kb.maxPoly));
            conductor.ready();
            answered = true;
            NUtils.addTask(new WaitCondition(conductor::released));
            Double start = conductor.start();
            if (conductor.cancelled() || start == null)
                return Results.SUCCESS();
            System.out.println("[Band] " + who + " plays on " + kb.title() + ": " + arr.summary());
            boolean done = Performer.performInBand(kb, arr, start);
            kb.close();
            return done ? Results.SUCCESS() : Results.ERROR("The keyboard was closed.");
        } finally {
            if (!answered)
                conductor.failed(who, "stopped");
            else if (!finished)
                conductor.finished();
        }
    }
}

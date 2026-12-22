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
    private final boolean repeat;
    /** How long before a loop pass starts to start sending it. */
    private static final double PREPARE = 0.35;

    /**
     * {@code part} picks the part, instrument, transpose and tempo; the transpose must be the band's shared one.
     * {@code repeat} loops the song until the band is stopped, every member on the same clock.
     */
    public BandMember(BandConductor conductor, String who, String songFile, BardSettings part, boolean repeat) {
        this.conductor = conductor;
        this.who = who;
        this.songFile = songFile;
        this.part = part;
        this.repeat = repeat;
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
            System.out.println("[Band] " + who + " plays on " + kb.title() + ": " + arr.summary() + (repeat ? ", repeating" : ""));
            boolean done;
            if (!repeat) {
                done = Performer.performInBand(kb, arr, start);
            } else {
                /* Pass k starts at start + k * loop length: every member counts the same passes from the same start,
                 * so the parts stay together however long they loop. */
                double loop = song.length / (part.tempo / 100.0);
                double t0 = start;
                done = true;
                while (!conductor.cancelled()) {
                    if (!Performer.performBar(kb, arr, t0)) {
                        done = false;
                        break;
                    }
                    t0 += loop;
                    double next = t0;
                    NUtils.addTask(new nurgling.tasks.WaitUntilTime(next - PREPARE, () -> !conductor.cancelled() && kb.isOpen()));
                }
            }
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

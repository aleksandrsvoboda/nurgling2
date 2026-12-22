package nurgling.music;

import nurgling.NGameUI;
import nurgling.NUtils;
import nurgling.actions.Action;
import nurgling.actions.Results;
import nurgling.tasks.WaitCondition;
import nurgling.tasks.WaitUntilTime;

import java.util.function.Consumer;

/**
 * One character's part in a band (a solo being a band of one), run in that character's session. The
 * {@link BandConductor} starts everyone together and hands out the passes; this member plays its part of each pass on
 * its keyboard and reports how it is doing.
 */
public class BandMember implements Action {
    /** How long before a pass starts to start sending it. */
    private static final double PREPARE = 0.35;

    private final BandConductor conductor;
    private final String who;
    private final BardSettings part;
    private final Consumer<String> status;

    /**
     * @param part   picks the part, instrument, transpose (the band's shared one) and tempo
     * @param status told what this member is doing: "getting ready", "ready", "playing", "done", or what went wrong
     */
    public BandMember(BandConductor conductor, String who, BardSettings part, Consumer<String> status) {
        this.conductor = conductor;
        this.who = who;
        this.part = part;
        this.status = status != null ? status : s -> { };
    }

    @Override
    public Results run(NGameUI gui) throws InterruptedException {
        boolean answered = false;
        boolean finished = false;
        try {
            status.accept("getting ready");
            OpenKeyboard open = new OpenKeyboard(part.instrument);
            Results r = open.run(gui);
            if (!r.IsSuccess()) {
                String why = open.problem != null ? open.problem : "no keyboard";
                conductor.failed(who, why);
                status.accept(why);
                answered = finished = true;
                return r;
            }
            Keyboard kb = open.keyboard;
            conductor.ready();
            answered = true;
            status.accept("ready");
            NUtils.addTask(new WaitCondition(conductor::released));
            if (conductor.cancelled() || conductor.start() == null) {
                status.accept("stopped");
                return Results.SUCCESS();
            }
            status.accept("playing");
            Song arranged = null;
            Arranger.Arrangement arr = null;
            boolean done = true;
            for (int k = 0; ; k++) {
                BandConductor.Pass p = conductor.pass(k);
                if (p == null)
                    break;
                if (p.song != arranged) {
                    arr = arrange(p.song, kb);
                    arranged = p.song;
                    if (k == 0)
                        System.out.println("[Music] " + who + " plays on " + kb.title() + ": " + arr.summary());
                }
                if (!conductor.repeating()) {
                    done = Performer.performInBand(kb, arr, p.start);
                    break;
                }
                if (!Performer.performBar(kb, arr, p.start)) {
                    done = false;
                    break;
                }
                double next = p.start + p.length;
                NUtils.addTask(new WaitUntilTime(next - PREPARE, () -> !conductor.cancelled() && kb.isOpen()));
                if (conductor.cancelled())
                    break;
            }
            kb.close();
            status.accept(done ? "done" : "keyboard closed");
            return done ? Results.SUCCESS() : Results.ERROR("The keyboard was closed.");
        } finally {
            if (!answered) {
                conductor.failed(who, "stopped");
                status.accept("stopped");
            } else if (!finished) {
                conductor.finished();
            }
        }
    }

    /**
     * This member's part of the song. On a Drum it plays the drum machine: every hit a voice, same-moment hits as a
     * burst (see {@link nurgling.music.acid.DrumMap}). A drum part on another instrument keeps its notes untransposed.
     */
    private Arranger.Arrangement arrange(Song song, Keyboard kb) {
        Song.Part p = part.partOf(song);
        if (isDrum(kb) || part.instrument.toLowerCase(java.util.Locale.ROOT).contains("drum"))
            return nurgling.music.acid.DrumMap.arrange(part.notesOf(song), p != null && p.drums, part.tempo / 100.0, kb.maxPoly);
        Arranger.Options o = part.options(kb.maxPoly);
        if (p != null && p.drums)
            o.transpose = 0;
        return Arranger.arrange(part.notesOf(song), o);
    }

    static boolean isDrum(Keyboard kb) {
        return kb.title().toLowerCase(java.util.Locale.ROOT).contains("drum");
    }
}

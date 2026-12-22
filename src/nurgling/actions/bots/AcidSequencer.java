package nurgling.actions.bots;

import haven.UI;
import nurgling.NGameUI;
import nurgling.NUtils;
import nurgling.actions.Action;
import nurgling.actions.Results;
import nurgling.music.Arranger;
import nurgling.music.Keyboard;
import nurgling.music.OpenKeyboard;
import nurgling.music.Performer;
import nurgling.music.acid.AcidPattern;
import nurgling.tasks.WaitUntilTime;
import nurgling.widgets.bots.AcidSequencerWnd;

/**
 * Loops the Acid Sequencer's pattern on your instrument, bar after bar, while its window is open. Each bar is built
 * from the pattern as it is when the bar starts, so edits are heard one bar later; the bars follow each other on one
 * clock, so the loop never drifts.
 */
public class AcidSequencer implements Action {
    /** How long before a bar starts to build and start sending it. */
    private static final double PREPARE = 0.35;

    @Override
    public Results run(NGameUI gui) throws InterruptedException {
        AcidSequencerWnd w = gui.add(new AcidSequencerWnd(), UI.scale(200, 120));
        Keyboard kb = null;
        double t0 = -1;
        try {
            while (!w.closed) {
                if (!w.playing) {
                    t0 = -1;
                    NUtils.addTask(new WaitUntilTime(Keyboard.now() + 0.1, () -> !w.closed && !w.playing));
                    continue;
                }
                if (kb == null || !kb.isOpen()) {
                    OpenKeyboard open = new OpenKeyboard(w.instrument());
                    if (!open.run(gui).IsSuccess()) {
                        w.stopped(null);
                        continue;
                    }
                    kb = open.keyboard;
                    t0 = -1;
                }
                if (t0 < 0)
                    t0 = Keyboard.now() + Performer.START_DELAY;
                AcidPattern p = w.pattern();
                int bpm = w.bpm();
                Arranger.Arrangement bar = Arranger.exact(p.bar(bpm), kb.maxPoly);
                w.barStarted(t0, bpm);
                if (!Performer.performBar(kb, bar, t0)) {
                    kb = null;
                    continue;
                }
                t0 += p.barLength(bpm);
                double next = t0;
                NUtils.addTask(new WaitUntilTime(next - PREPARE, () -> !w.closed && w.playing));
            }
        } finally {
            w.destroy();
            if (kb != null)
                kb.close();
        }
        return Results.SUCCESS();
    }
}

package nurgling.actions.bots;

import haven.UI;
import haven.Widget;
import nurgling.NGameUI;
import nurgling.actions.Action;
import nurgling.actions.Results;
import nurgling.widgets.bots.AcidSequencerWnd;

/**
 * Opens the Acid Sequencer and is done: the window is a tool of its own, and its Play button starts the background
 * player only while it plays. A second click brings the open window back instead of opening another.
 */
public class AcidSequencer implements Action {
    @Override
    public Results run(NGameUI gui) throws InterruptedException {
        synchronized (gui.ui) {
            for (Widget w = gui.child; w != null; w = w.next) {
                if (w instanceof AcidSequencerWnd) {
                    w.show();
                    w.raise();
                    return Results.SUCCESS();
                }
            }
            gui.add(new AcidSequencerWnd(), UI.scale(200, 120));
        }
        return Results.SUCCESS();
    }
}

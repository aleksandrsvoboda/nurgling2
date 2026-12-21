package nurgling.actions.bots;

import haven.UI;
import nurgling.NGameUI;
import nurgling.NUtils;
import nurgling.actions.Action;
import nurgling.actions.Results;
import nurgling.music.Keyboard;
import nurgling.tasks.WaitUntilTime;
import nurgling.widgets.bots.EarWnd;

/** Listens to everyone playing nearby, you included, while its window is open; takes can be saved as songs. */
public class Ear implements Action {
    private static final double SCAN_EVERY = 0.05;

    @Override
    public Results run(NGameUI gui) throws InterruptedException {
        EarWnd w = gui.add(new EarWnd(), UI.scale(200, 200));
        try {
            while (!w.closed) {
                w.listener.scan(gui);
                NUtils.addTask(new WaitUntilTime(Keyboard.now() + SCAN_EVERY, () -> !w.closed));
            }
        } finally {
            w.destroy();
        }
        return Results.SUCCESS();
    }
}

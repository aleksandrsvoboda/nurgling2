package nurgling.actions.bots;

import haven.UI;
import haven.Widget;
import nurgling.NGameUI;
import nurgling.actions.Action;
import nurgling.actions.Results;
import nurgling.widgets.music.MusicStudioWnd;

/**
 * Opens the Music window (or brings it back) and is done: the window plays in the background on its own, so the bot
 * slot stays free. Making music lives in Settings, Music.
 */
public class MusicBot implements Action {
    @Override
    public Results run(NGameUI gui) throws InterruptedException {
        synchronized (gui.ui) {
            for (Widget w = gui.child; w != null; w = w.next) {
                if (w instanceof MusicStudioWnd) {
                    w.show();
                    w.raise();
                    return Results.SUCCESS();
                }
            }
            gui.add(new MusicStudioWnd(gui), UI.scale(180, 100));
        }
        return Results.SUCCESS();
    }
}

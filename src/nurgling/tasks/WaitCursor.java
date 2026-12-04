package nurgling.tasks;

import nurgling.NGameUI;
import nurgling.tools.NParser;

/**
 * Waits until the cursor of this session matches a name, or until a wall-clock limit passes.
 * Unlike {@link GetCurs} it never waits forever and never aborts the bot: {@link #found()}
 * says which of the two happened.
 */
public class WaitCursor extends NTask {
    private final NGameUI gui;
    private final String name;
    private final long deadline;
    private boolean found = false;

    public WaitCursor(NGameUI gui, String name, long timeoutMs) {
        this.gui = gui;
        this.name = name;
        this.deadline = System.currentTimeMillis() + timeoutMs;
    }

    @Override
    public boolean check() {
        String curs = gui.ui.root.cursorRes;
        if (curs != null && NParser.checkName(curs, name)) {
            found = true;
            return true;
        }
        return System.currentTimeMillis() >= deadline;
    }

    public boolean found() {
        return found;
    }
}

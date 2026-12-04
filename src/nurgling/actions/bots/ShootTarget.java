package nurgling.actions.bots;

import haven.Coord;
import haven.Fightview;
import haven.Gob;
import haven.OCache;
import nurgling.NGameUI;
import nurgling.NUtils;
import nurgling.actions.Action;
import nurgling.actions.Results;
import nurgling.i18n.L10n;
import nurgling.tasks.WaitCursor;
import nurgling.tasks.WaitDuration;

import java.awt.Color;
import java.util.ArrayList;

/**
 * Shoots one arrow at the fight's current target: the same two steps as pressing Shoot
 * ("act shoot" on the menu grid, which turns the cursor into the shoot cursor) and then
 * clicking the target's portrait. The server leaves the cursor in shoot mode after the
 * shot, so the action right-clicks the map to put it back, as a player does.
 * <p>
 * The bot menu reuses one instance for every press, so all state stays in locals.
 */
public class ShootTarget implements Action {
    private static final long CURSOR_TIMEOUT_MS = 2000;
    /** Lets the shot go out before shoot mode is left. */
    private static final long SHOT_SETTLE_MS = 250;

    @Override
    public Results run(NGameUI gui) throws InterruptedException {
        Fightview fv = gui.fv;
        Fightview.Relation target = (fv != null) ? fv.current : null;
        if (gui.fsess == null || gui.fsess.parent == null || target == null) {
            say(gui, "bot.shoottarget.notarget");
            return Results.FAIL();
        }
        long gobid = target.gobid;

        gui.menu.wdgmsg("act", "shoot", 0);
        WaitCursor shootCursor = new WaitCursor(gui, "shoot", CURSOR_TIMEOUT_MS);
        NUtils.addTask(shootCursor);
        if (!shootCursor.found()) {
            say(gui, "bot.shoottarget.nostart");
            return Results.FAIL();
        }

        if (!inFight(fv, gobid)) {
            leaveShootMode(gui);
            say(gui, "bot.shoottarget.gone");
            return Results.FAIL();
        }

        fv.wdgmsg("click", (int) gobid, 1);
        NUtils.addTask(new WaitDuration(SHOT_SETTLE_MS));
        leaveShootMode(gui);
        return Results.SUCCESS();
    }

    private static boolean inFight(Fightview fv, long gobid) {
        /* lsrel is changed on the UI thread; walk a copy, as Reagro does. */
        for (Fightview.Relation rel : new ArrayList<>(fv.lsrel)) {
            if (rel.gobid == gobid)
                return true;
        }
        return false;
    }

    /** A right-click on the map at the player's feet, then a bounded wait for the normal cursor. */
    private static void leaveShootMode(NGameUI gui) throws InterruptedException {
        Gob player = gui.map.player();
        if (player == null)
            return;
        gui.map.wdgmsg("click", Coord.z, player.rc.floor(OCache.posres), 3, 0);
        NUtils.addTask(new WaitCursor(gui, "arw", CURSOR_TIMEOUT_MS));
    }

    private static void say(NGameUI gui, String key) {
        gui.msg(L10n.get(key), Color.YELLOW);
    }
}

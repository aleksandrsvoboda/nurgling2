package nurgling.actions.bots.blueprint;

import haven.*;
import haven.res.gfx.terobjs.consobj.Consobj;
import nurgling.NGameUI;
import nurgling.NISBox;
import nurgling.NUtils;
import nurgling.actions.PathFinder;
import nurgling.actions.RestoreResources;
import nurgling.i18n.L10n;
import nurgling.tasks.NTask;
import nurgling.tasks.WaitBuildState;
import nurgling.widgets.NBasePlannerWidget;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Feeds one construction sign until what it builds stands: open its window, fetch what is missing,
 * press Build, drink when needed, give up when nothing progresses. Shared by the building path
 * ({@link GhostConstruction}) and the wall path ({@link WallConstruction}); moved out of
 * GhostConstruction.finish unchanged so the two can't drift apart.
 */
final class SignFeeder
{
    /** Where the sign is, and how to get back there after a trip for materials or water. */
    interface Spot
    {
        /** The sign's world position now, or null when its grid isn't loaded. */
        Coord2d pos();

        /** Walk back near the sign; false when that failed. */
        boolean goBack() throws InterruptedException;
    }

    /** How feeding ended: built, or skipped with a reason. */
    static final class Outcome
    {
        final boolean built;
        final String reason;

        private Outcome(boolean built, String reason)
        {
            this.built = built;
            this.reason = reason;
        }

        static Outcome built() { return new Outcome(true, null); }

        static Outcome skip(String reason) { return new Outcome(false, reason); }
    }

    private static final long WINDOW_TIMEOUT_MS = 5000;
    private static final long PROG_TIMEOUT_MS = 2000;
    private static final int MAX_STALLS = 3;

    private final NGameUI gui;
    private final MaterialFetcher fetcher;
    /** What the last construction window read asked for in total (in the sign + still needed). */
    private Map<String, Integer> lastRequired = new LinkedHashMap<>();

    SignFeeder(NGameUI gui, MaterialFetcher fetcher)
    {
        this.gui = gui;
        this.fetcher = fetcher;
    }

    /**
     * Feeds the sign at {@code spot}. {@code expectRes} is what must stand there once the sign is
     * gone; null when any outcome of a vanished sign counts as built (wall runs, whose pieces stand
     * on other tiles). {@code recipeKey} names the window's materials for {@link BuildRecipes}.
     */
    Outcome feed(Spot spot, String expectRes, String recipeKey) throws InterruptedException, GhostConstruction.FatalException
    {
        String lastProgress = null;
        int stalls = 0;
        int gone = 0;
        while (true)
        {
            // Re-resolved every pass: trips for materials or water can move the map origin.
            Coord2d pos = spot.pos();
            if (pos == null)
                return Outcome.skip(L10n.get("bbuilder.reason.not_loaded"));
            Gob sign = GhostConstruction.realGobAt(gui, pos);
            if (sign == null)
                sign = waitAnyGobAt(pos);
            if (sign == null || !GhostConstruction.isSign(sign))
            {
                if (expectRes == null || (sign != null && expectRes.equals(sign.ngob.name)))
                    return Outcome.built();
                return Outcome.skip(L10n.get("bbuilder.reason.sign_gone"));
            }
            Window wnd = openWindow(sign);
            if (wnd == null)
            {
                // The sign left while we walked to it: the next pass says whether it was built.
                Gob now = GhostConstruction.realGobAt(gui, pos);
                if ((now == null || !GhostConstruction.isSign(now)) && gone++ < 1)
                    continue;
                return Outcome.skip(L10n.get("bbuilder.reason.cant_open"));
            }
            Map<String, int[]> slots = readSlots(wnd);
            if (slots == null)
                return Outcome.skip(L10n.get("bbuilder.reason.cant_read"));
            Map<String, Integer> required = new LinkedHashMap<>();
            Map<String, Integer> missing = new LinkedHashMap<>();
            boolean carrying = false;
            for (Map.Entry<String, int[]> e : slots.entrySet())
            {
                int in = e.getValue()[0], free = e.getValue()[1];
                if (in < 0 || free < 0) continue;
                required.put(e.getKey(), in + free);
                if (free > 0)
                {
                    missing.put(e.getKey(), free);
                    if (MaterialFetcher.countInInventory(gui, e.getKey()) > 0) carrying = true;
                }
            }
            lastRequired = new LinkedHashMap<>(required);
            if (recipeKey != null)
                BuildRecipes.rememberFromWindow(recipeKey, required);

            if (!missing.isEmpty() && !carrying)
            {
                List<String> empty = fetcher.fetch(gui, missing);
                if (empty.size() == missing.size())
                {
                    return Outcome.skip(gui.getInventory().getFreeSpace() == 0 || fetcher.noRoom().containsAll(empty)
                            ? L10n.get("bbuilder.reason.inventory_full")
                            : L10n.get("bbuilder.reason.no_material", String.join(", ", empty)));
                }
                if (!spot.goBack())
                    return Outcome.skip(L10n.get("bbuilder.reason.unreachable_after"));
                continue;
            }

            StringBuilder progress = new StringBuilder();
            for (Map.Entry<String, int[]> e : slots.entrySet())
                progress.append(e.getKey()).append('=').append(e.getValue()[0]).append('/').append(e.getValue()[1]).append(';');
            progress.append(signDone(sign));
            if (progress.toString().equals(lastProgress))
            {
                if (++stalls >= MAX_STALLS)
                    return Outcome.skip(L10n.get("bbuilder.reason.no_progress"));
            } else
            {
                stalls = 0;
                lastProgress = progress.toString();
            }

            NUtils.startBuild(wnd);
            long deadline = System.currentTimeMillis() + PROG_TIMEOUT_MS;
            NUtils.addTask(new NTask()
            {
                @Override
                public boolean check()
                {
                    return gui.prog != null || System.currentTimeMillis() > deadline;
                }
            });
            WaitBuildState wbs = new WaitBuildState();
            NUtils.addTask(wbs);
            if (wbs.getState() == WaitBuildState.State.TIMEFORDRINK || wbs.getState() == WaitBuildState.State.DANGER)
            {
                if (!new RestoreResources().run(gui).IsSuccess())
                    throw new GhostConstruction.FatalException(L10n.get("bbuilder.fatal.restore"));
                if (!spot.goBack())
                    return Outcome.skip(L10n.get("bbuilder.reason.unreachable_after"));
            }
        }
    }

    /** The sign is removed and the building added in separate updates: wait for the second. */
    private Gob waitAnyGobAt(Coord2d pos) throws InterruptedException
    {
        long deadline = System.currentTimeMillis() + WINDOW_TIMEOUT_MS;
        NUtils.addTask(new NTask()
        {
            @Override
            public boolean check()
            {
                return GhostConstruction.realGobAt(gui, pos) != null || System.currentTimeMillis() > deadline;
            }
        });
        return GhostConstruction.realGobAt(gui, pos);
    }

    /** The totals the last construction window asked for; empty before any was read. */
    Map<String, Integer> lastRequired()
    {
        return lastRequired;
    }

    void closeConstructionWindow()
    {
        Window wnd = constructionWindow();
        if (wnd != null)
            wnd.wdgmsg("close");
    }

    private boolean approach(Gob target) throws InterruptedException
    {
        // PathFinder looks the gob up by id and fails hard when it has left the object cache.
        if (nurgling.tools.Finder.findGob(target.id) == null)
            return false;
        PathFinder pf = new PathFinder(target);
        pf.isHardMode = true;
        return pf.run(gui).IsSuccess();
    }

    /**
     * Waits up to {@code ms} for a construction window to open by itself: after a placement the
     * server walks the character to the sign and opens it. Walking off instead loses an empty sign.
     */
    Window waitWindow(long ms) throws InterruptedException
    {
        long deadline = System.currentTimeMillis() + ms;
        NUtils.addTask(new NTask()
        {
            @Override
            public boolean check()
            {
                return constructionWindow() != null || System.currentTimeMillis() > deadline;
            }
        });
        return constructionWindow();
    }

    /** The construction window for {@code sign}, opening it when needed. */
    private Window openWindow(Gob sign) throws InterruptedException
    {
        Window wnd = constructionWindow();
        if (wnd != null)
            return wnd;
        if (!approach(sign))
            return null;
        NUtils.rclickGob(sign);
        long deadline = System.currentTimeMillis() + WINDOW_TIMEOUT_MS;
        NUtils.addTask(new NTask()
        {
            @Override
            public boolean check()
            {
                return constructionWindow() != null || System.currentTimeMillis() > deadline;
            }
        });
        return constructionWindow();
    }

    /** An open window with a "Build" button and material boxes. */
    private Window constructionWindow()
    {
        for (Widget w = gui.lchild; w != null; w = w.prev)
        {
            if (!(w instanceof Window)) continue;
            boolean build = false;
            for (Widget c = w.lchild; c != null; c = c.prev)
                if (c instanceof Button && ((Button) c).text != null && "Build".equals(((Button) c).text.text)) build = true;
            if (build && !boxes(w).isEmpty()) return (Window) w;
        }
        return null;
    }

    private static List<NISBox> boxes(Widget root)
    {
        List<NISBox> out = new ArrayList<>();
        for (Widget c = root.child; c != null; c = c.next)
        {
            if (c instanceof NISBox) out.add((NISBox) c);
            else out.addAll(boxes(c));
        }
        return out;
    }

    /** Material name to {in sign, still needed}; -1 where unreadable. Null while resources load. */
    private Map<String, int[]> readSlots(Window wnd) throws InterruptedException
    {
        final Map<String, int[]> out = new LinkedHashMap<>();
        long deadline = System.currentTimeMillis() + WINDOW_TIMEOUT_MS;
        final boolean[] ok = {false};
        NUtils.addTask(new NTask()
        {
            @Override
            public boolean check()
            {
                out.clear();
                try
                {
                    for (NISBox box : boxes(wnd))
                    {
                        Resource res = box.itemres.get();
                        Resource.Tooltip tt = res.layer(Resource.tooltip);
                        String name = (tt != null) ? tt.t : NBasePlannerWidget.shortName(res.name);
                        out.put(name, new int[]{box.calcCount(), box.calcFreeSpace()});
                    }
                    ok[0] = true;
                    return true;
                } catch (Loading l)
                {
                    return System.currentTimeMillis() > deadline;
                }
            }
        });
        return ok[0] ? out : null;
    }

    private static float signDone(Gob sign)
    {
        ResDrawable rd = sign.getattr(ResDrawable.class);
        return (rd != null && rd.spr instanceof Consobj) ? ((Consobj) rd.spr).done : -1;
    }
}

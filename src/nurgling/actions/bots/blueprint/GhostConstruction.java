package nurgling.actions.bots.blueprint;

import haven.*;
import haven.res.gfx.terobjs.consobj.Consobj;
import nurgling.GhostAlpha;
import nurgling.NGameUI;
import nurgling.NGob;
import nurgling.NHitBox;
import nurgling.NMapView;
import nurgling.NUtils;
import nurgling.i18n.L10n;
import nurgling.actions.PathFinder;
import nurgling.navigation.ChunkNavManager;
import nurgling.navigation.ChunkPath;
import nurgling.pf.NHitBoxD;
import nurgling.planning.PlanningGhost;
import nurgling.planning.PlanningLayerManager;
import nurgling.tasks.NTask;
import nurgling.widgets.NBasePlannerWidget;

import java.util.List;

import static haven.OCache.posres;

/**
 * Builds one planner ghost: walk there, look at the spot, place the sign with the verified menu
 * button, then feed the construction window until the building stands.
 * <p>
 * Derived from {@link nurgling.actions.Build} (plob race guard; the finish-sign loop, Build/drink
 * cycle, lives in {@link SignFeeder}) but keyed by the ghost instead of a hand-written recipe: the button comes from
 * {@link BuildPaginae}, the materials from the construction window itself. Unlike Build it
 * never waits blindly: a refused placement, a missing material or a sign that stops progressing
 * becomes a skip with a reason.
 */
final class GhostConstruction
{
    /** The run cannot continue (no water, no food). */
    static final class FatalException extends Exception
    {
        FatalException(String msg) { super(msg); }
    }

    private static final double SPOT_TOLERANCE = 1.5;
    /** One map grid: farther than this, the player is somewhere else (a house, a mine) or far off. */
    private static final double NEAR = MCache.cmaps.x * MCache.tilesz.x;
    private static final long PLOB_TIMEOUT_MS = 5000;
    private static final long PLACE_TIMEOUT_MS = 10000;
    private static final long WINDOW_TIMEOUT_MS = 5000;

    private final NGameUI gui;
    private final PlanningLayerManager plan;
    private final SignFeeder feeder;

    GhostConstruction(NGameUI gui, PlanningLayerManager plan, MaterialFetcher fetcher)
    {
        this.gui = gui;
        this.plan = plan;
        this.feeder = new SignFeeder(gui, fetcher);
    }

    void build(GhostJob job) throws InterruptedException, FatalException
    {
        PlanningGhost g = job.ghost;
        feeder.closeConstructionWindow();
        // A building already standing on a loaded ghost needs no walk.
        Coord2d pos = plan.worldPosOf(g);
        Gob there = (pos == null) ? null : realGobAt(pos);
        if (there != null && g.resName.equals(there.ngob.name))
        {
            job.status = GhostJob.Status.ALREADY_BUILT;
            return;
        }
        if (!goTo(g))
        {
            job.skip(L10n.get("bbuilder.reason.unreachable"));
            return;
        }
        pos = plan.worldPosOf(g);
        if (pos == null)
        {
            job.skip(L10n.get("bbuilder.reason.not_loaded"));
            return;
        }

        there = realGobAt(pos);
        if (there != null && g.resName.equals(there.ngob.name))
        {
            job.status = GhostJob.Status.ALREADY_BUILT;
            return;
        }
        if (there != null && isSign(there))
        {
            if (!g.resName.equals(waitSignTarget(there)))
            {
                job.skip(L10n.get("bbuilder.reason.other_sign"));
                return;
            }
        } else if (!place(job, pos))
        {
            return;
        }
        finish(job);
    }

    /* ---------------- navigation ---------------- */

    /**
     * Walk until the ghost's grid is loaded and its spot locally reachable. A spot already
     * holding a sign counts as reached: the sign is approached by its own path later.
     */
    boolean goTo(PlanningGhost g) throws InterruptedException
    {
        Coord2d wp = plan.worldPosOf(g);
        if (near(wp) && (PathFinder.isAvailable(wp) || realGobAt(wp) != null))
            return true;
        ChunkNavManager nav = (gui.map instanceof NMapView) ? ((NMapView) gui.map).getChunkNavManager() : null;
        if (nav != null && nav.isInitialized())
        {
            ChunkPath path = planNear(nav, g);
            if (path != null)
                nav.navigateWithPath(path, null, gui);
            else
                System.out.println("[BlueprintBuilder] nav: no chunk path to " + g.resName + " (grid " + g.gridId + ")");
        } else
        {
            System.out.println("[BlueprintBuilder] nav: chunk navigation not ready");
        }
        return near(plan.worldPosOf(g));
    }

    /**
     * A chunk path to the ghost's tile or, once a sign covers it (a cabin's middle is several tiles
     * inside its footprint), to the nearest tile around it that has one.
     */
    private static ChunkPath planNear(ChunkNavManager nav, PlanningGhost g)
    {
        Coord mid = Coord2d.of(g.ox, g.oy).floor(MCache.tilesz);
        for (int r = 0; r <= 10; r += 2)
        {
            Coord[] ring = (r == 0) ? new Coord[] {Coord.z}
                    : new Coord[] {Coord.of(r, 0), Coord.of(-r, 0), Coord.of(0, r), Coord.of(0, -r)};
            for (Coord d : ring)
            {
                Coord t = mid.add(d);
                if (t.x < 0 || t.y < 0 || t.x >= MCache.cmaps.x || t.y >= MCache.cmaps.y) continue;
                ChunkPath path = nav.planToGridCoord(g.gridId, t);
                if (path != null) return path;
            }
        }
        return null;
    }

    /**
     * True when the player is out where the ghost is. Inside a house or a mine the ghost's grid can
     * still be in the map cache, so a known position alone does not mean the spot is near.
     */
    private static boolean near(Coord2d wp)
    {
        Gob player = NUtils.player();
        return wp != null && player != null && wp.dist(player.rc) < NEAR;
    }

    /* ---------------- placement ---------------- */

    private boolean place(GhostJob job, Coord2d pos) throws InterruptedException
    {
        PlanningGhost g = job.ghost;
        List<MenuGrid.Pagina> candidates = BuildPaginae.candidates(gui, g.resName);
        if (candidates.isEmpty())
        {
            job.skip(L10n.get("bbuilder.reason.no_button", g.resName));
            return false;
        }
        MapView.Plob plob = null;
        for (MenuGrid.Pagina pag : candidates)
        {
            cancelPlacing();
            pag.button().use(new MenuGrid.Interaction(1, 0));
            MapView.Plob p = waitPlob();
            if (p != null && g.resName.equals(plobRes(p)))
            {
                plob = p;
                job.buttonName = pag.button().name();
                BuildPaginae.learn(g.resName, BuildPaginae.paginaRes(pag));
                break;
            }
        }
        if (plob == null)
        {
            cancelPlacing();
            job.skip(L10n.get("bbuilder.reason.wrong_button", g.resName));
            return false;
        }
        double angle = normAngle(g.angleRadians());
        plob.a = angle;
        NHitBox hb = (plob.ngob != null && plob.ngob.hitBox != null) ? plob.ngob.hitBox : NHitBox.findCustom(g.resName);

        Gob blocker = blockerOf(hb, pos, angle);
        if (blocker != null)
        {
            cancelPlacing();
            job.skip(L10n.get("bbuilder.reason.blocked", NBasePlannerWidget.shortName(blocker.ngob.name)));
            return false;
        }

        PathFinder pf = new PathFinder(NGob.getDummy(pos, angle, hb), true);
        pf.isHardMode = true;
        if (!pf.run(gui).IsSuccess())
        {
            cancelPlacing();
            job.skip(L10n.get("bbuilder.reason.cant_walk"));
            return false;
        }

        gui.ui.dropLastError();
        gui.map.wdgmsg("place", pos.floor(posres), (int) Math.round(g.angleRadians() * 32768 / Math.PI), 1, 0);
        final String[] error = {null};
        long deadline = System.currentTimeMillis() + PLACE_TIMEOUT_MS;
        NUtils.addTask(new NTask()
        {
            @Override
            public boolean check()
            {
                String err = gui.ui.getLastError();
                if (err != null) error[0] = err;
                Gob s = realGobAt(pos);
                return error[0] != null || (s != null && isSign(s)) || System.currentTimeMillis() > deadline;
            }
        });
        Gob sign = realGobAt(pos);
        if ((sign == null || !isSign(sign)) && error[0] != null)
        {
            cancelPlacing();
            job.skip(L10n.get("bbuilder.reason.refused", error[0]));
            return false;
        }
        if (sign == null || !isSign(sign))
        {
            cancelPlacing();
            job.skip(L10n.get("bbuilder.reason.no_sign"));
            return false;
        }
        return true;
    }

    MapView.Plob waitPlob() throws InterruptedException
    {
        long deadline = System.currentTimeMillis() + PLOB_TIMEOUT_MS;
        for (int attempt = 0; attempt < 3; attempt++)
        {
            NUtils.addTask(new NTask()
            {
                @Override
                public boolean check()
                {
                    Loader.Future<MapView.Plob> p = gui.map.placing;
                    return (p != null && p.ready()) || System.currentTimeMillis() > deadline;
                }
            });
            // Snapshot: placing can be reassigned between the wait and the get (see Build.waitAndGetPlob).
            Loader.Future<MapView.Plob> snapshot = gui.map.placing;
            if (snapshot != null && snapshot.ready())
                return snapshot.get();
            if (System.currentTimeMillis() > deadline)
                return null;
        }
        return null;
    }

    /** The placement cursor's resource name, or null while it loads. */
    static String plobResName(MapView.Plob p)
    {
        return plobRes(p);
    }

    private static String plobRes(MapView.Plob p)
    {
        ResDrawable rd = p.getattr(ResDrawable.class);
        try
        {
            return (rd != null && rd.res != null) ? rd.res.get().name : null;
        } catch (Loading l)
        {
            return null;
        }
    }

    void cancelPlacing()
    {
        if (gui.map.placing != null)
            gui.map.uimsg("unplace");
    }

    /* ---------------- construction ---------------- */

    private void finish(GhostJob job) throws InterruptedException, FatalException
    {
        PlanningGhost g = job.ghost;
        SignFeeder.Outcome o = feeder.feed(new SignFeeder.Spot()
        {
            @Override
            public Coord2d pos()
            {
                return plan.worldPosOf(g);
            }

            @Override
            public boolean goBack() throws InterruptedException
            {
                return goTo(g);
            }
        }, g.resName, g.resName);
        if (o.built)
            job.status = GhostJob.Status.BUILT;
        else
            job.skip(o.reason);
    }

    /** {@link #signTarget}, waiting while the sign's sprite or target resource is still loading. */
    private String waitSignTarget(Gob sign) throws InterruptedException
    {
        long deadline = System.currentTimeMillis() + WINDOW_TIMEOUT_MS;
        NUtils.addTask(new NTask()
        {
            @Override
            public boolean check()
            {
                return signTarget(sign) != null || System.currentTimeMillis() > deadline;
            }
        });
        return signTarget(sign);
    }

    /* ---------------- spot inspection ---------------- */

    /** The real (non-ghost, non-cursor) gob standing on {@code pos}, if any. */
    private Gob realGobAt(Coord2d pos)
    {
        return realGobAt(gui, pos);
    }

    static Gob realGobAt(NGameUI gui, Coord2d pos)
    {
        Gob best = null;
        double bestDist = SPOT_TOLERANCE;
        synchronized (gui.ui.sess.glob.oc)
        {
            for (Gob gob : gui.ui.sess.glob.oc)
            {
                if (gob instanceof OCache.Virtual || gob instanceof MapView.Plob || gob.id <= 0) continue;
                if (gob.id == NUtils.playerID()) continue;
                if (gob.getattr(GhostAlpha.class) != null || gob.ngob == null || gob.ngob.name == null) continue;
                double d = gob.rc.dist(pos);
                if (d < bestDist)
                {
                    bestDist = d;
                    best = gob;
                }
            }
        }
        return best;
    }

    /** A real gob whose hitbox overlaps the building's footprint, or null. */
    private Gob blockerOf(NHitBox hb, Coord2d pos, double angle)
    {
        if (hb == null) return null;
        NHitBoxD box = new NHitBoxD(hb.begin, hb.end, pos, angle);
        Gob player = NUtils.player();
        synchronized (gui.ui.sess.glob.oc)
        {
            for (Gob gob : gui.ui.sess.glob.oc)
            {
                if (gob instanceof OCache.Virtual || gob instanceof MapView.Plob || gob.id <= 0) continue;
                if (player != null && gob.id == player.id) continue;
                if (gob.getattr(GhostAlpha.class) != null || gob.getattr(Following.class) != null) continue;
                if (gob.ngob == null || gob.ngob.hitBox == null) continue;
                if (new NHitBoxD(gob).intersects(box, false)) return gob;
            }
        }
        return null;
    }

    static boolean isSign(Gob gob)
    {
        return gob.ngob != null && "gfx/terobjs/consobj".equals(gob.ngob.name);
    }

    /** What the construction sign will become, or null while unknown. */
    static String signTarget(Gob sign)
    {
        ResDrawable rd = sign.getattr(ResDrawable.class);
        if (rd == null || !(rd.spr instanceof Consobj)) return null;
        Consobj c = (Consobj) rd.spr;
        try
        {
            return (c.built != null) ? c.built.res.get().name : null;
        } catch (Loading l)
        {
            return null;
        }
    }

    /** NHitBoxD.move_ortho switches on quarter turns; a negative angle hits no case. */
    static double normAngle(double a)
    {
        a %= 2 * Math.PI;
        return (a < 0) ? a + 2 * Math.PI : a;
    }
}

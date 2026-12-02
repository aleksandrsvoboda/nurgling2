package nurgling.actions.bots.blueprint;

import haven.*;
import nurgling.GhostAlpha;
import nurgling.NFlowerMenu;
import nurgling.NGameUI;
import nurgling.NUtils;
import nurgling.actions.PathFinder;
import nurgling.i18n.L10n;
import nurgling.pf.NHitBoxD;
import nurgling.planning.PlanningGhost;
import nurgling.planning.PlanningLayerManager;
import nurgling.planning.walls.WallKinds;
import nurgling.planning.walls.WallKinds.Kind;
import nurgling.planning.walls.WallKinds.Piece;
import nurgling.planning.walls.WallTopology;
import nurgling.tasks.NFlowerMenuIsClosed;
import nurgling.tasks.NTask;
import nurgling.widgets.NBasePlannerWidget;

import java.lang.reflect.Field;
import java.util.*;
import java.util.function.Consumer;

import static haven.OCache.posres;

/**
 * Builds planned walls, palisades and fences. A wall isn't placed like a building: one first
 * cornerpost comes from the Build button, and every further run is placed from a standing
 * cornerpost (right-click it, extend, the server's {@code gfx/terobjs/arch/wallext} cursor). So the
 * bot grows each wall outward from its standing posts, run by run, reading the plan's shape from
 * {@link WallTopology} again after every step: a rerun picks up exactly where the last one stopped.
 * <p>
 * The extend cursor's rules (open directions, longest run) are read from the live cursor every
 * time. Flower-menu labels and the cursor are logged ("[WallBuilder]") so a mismatch is easy to see.
 */
final class WallConstruction
{
    private static final String WALLEXT = "Wallext";
    /** The cursor for a cornerpost some tiles off another one (Prepare for gate): gfx/terobjs/arch/cpext. */
    private static final String CORNEREXT = "Cornerext";
    /** "Build gate": the gate's facing only, at a fixed spot: ui/plob-dir. */
    private static final String DIRPLOB = "Dirplob";
    private static final long MENU_TIMEOUT_MS = 3000;
    private static final long CURSOR_TIMEOUT_MS = 5000;
    private static final long PLACE_TIMEOUT_MS = 10000;
    /** How long a finished run's pieces may take to show up after its sign goes. */
    private static final long STANDING_MS = 5000;
    /** The longest run the extend cursor allowed last time; runs are planned with it. */
    private int lastMax = Integer.MAX_VALUE;
    /** Where the last run's far post went and how many tiles it covered. */
    private Coord2d placedAt = null;
    private int placedTiles = 0;
    /** How long the server may take to walk the character to a new sign and open it. */
    private static final long SELF_OPEN_MS = 15000;
    /** A whole wall that takes more steps than this is going in circles. */
    private static final int MAX_STEPS = 2000;
    /** Tries at one run (or first post) that leave it unfinished before it is given up. */
    private static final int MAX_TRIES = 4;
    /** Petals the bot never picks, whatever else they say. */
    private static final String[] NEVER = {"seal", "destroy", "demolish", "remove", "repair", "inspect"};

    private final NGameUI gui;
    private final PlanningLayerManager plan;
    private final GhostConstruction buildings;
    private final SignFeeder feeder;
    private final MaterialFetcher fetcher;
    /** Totals read from construction windows, per step, for kinds whose costs the wiki doesn't give. */
    private final Map<String, Map<String, Integer>> learned = new HashMap<>();
    /** Stop at the first run or first post that can't be built (the builder window's option). */
    private final boolean stopOnProblem;
    private boolean stopped = false;

    WallConstruction(NGameUI gui, PlanningLayerManager plan, MaterialFetcher fetcher, GhostConstruction buildings,
                     boolean stopOnProblem)
    {
        this.gui = gui;
        this.plan = plan;
        this.buildings = buildings;
        this.feeder = new SignFeeder(gui, fetcher);
        this.fetcher = fetcher;
        this.stopOnProblem = stopOnProblem;
    }

    /**
     * Builds every wall job (all wall kinds mixed). {@code finished} is called once per job as soon
     * as its status is settled; jobs still pending when nothing more can be done get a reason.
     */
    void build(List<GhostJob> jobs, Consumer<GhostJob> finished) throws InterruptedException, GhostConstruction.FatalException
    {
        Map<Kind, List<GhostJob>> byKind = new LinkedHashMap<>();
        for (GhostJob j : jobs)
            byKind.computeIfAbsent(WallKinds.kindOf(j.ghost.resName), k -> new ArrayList<>()).add(j);
        for (Map.Entry<Kind, List<GhostJob>> e : byKind.entrySet())
        {
            // Stopped at a problem: the other kinds stay pending ("not reached" in the report).
            if (stopped) break;
            buildKind(e.getKey(), e.getValue(), finished);
        }
    }

    private void buildKind(Kind kind, List<GhostJob> jobs, Consumer<GhostJob> finished)
            throws InterruptedException, GhostConstruction.FatalException
    {
        for (GhostJob j : jobs)
            j.buttonName = kind.name;
        Set<String> skipped = new HashSet<>();
        Map<String, String> reasons = new HashMap<>();
        Map<String, Integer> tries = new HashMap<>();
        boolean first = true;
        int steps = 0, runsBuilt = 0;
        WallTopology topo = null;
        while (steps++ < MAX_STEPS && !stopped)
        {
            List<GhostJob> pending = pending(jobs, finished);
            if (pending.isEmpty()) break;
            if (!anyLoadedNear(pending) && !buildings.goTo(nearest(pending).ghost))
            {
                for (GhostJob j : pending) settle(j, L10n.get("bbuilder.reason.unreachable"), finished);
                break;
            }
            topo = topology(kind, pending);
            markDone(topo, pending, first, finished);
            first = false;
            Gob player = NUtils.player();
            Coord at = (player == null) ? Coord.z : WallTopology.tileOf(player.rc);
            WallTopology.Step step = topo.next(at, skipped);
            if (step == null) break;
            String key = step.isSeed() ? step.component.key() : step.run.key();
            if (tries.merge(key, 1, Integer::sum) > MAX_TRIES)
            {
                skipped.add(key);
                reasons.putIfAbsent(key, L10n.get("bbuilder.reason.no_progress"));
                stopped = stopOnProblem;
                continue;
            }
            if (step.isSeed())
            {
                GhostJob seed = jobAt(topo, step.seedPost, pending);
                if (seed == null)
                {
                    skipped.add(step.component.key());
                    continue;
                }
                gui.msg(L10n.get("wall.progress.first", kind.name));
                System.out.println("[WallBuilder] step: first post at tile " + step.seedPost + " (player tile " + at + ")");
                // A wall sign with nothing in it vanishes once the player walks off: bring the
                // materials first, so the first Build puts something in it.
                Map<String, Integer> need = BuildRecipes.readFromWindow(kind.post);
                String short_ = stockUp((need != null) ? need : kind.firstPostCost, topo.remainingCost(), seed.ghost);
                if (short_ != null)
                    seed.skip(short_);
                else
                    buildings.build(seed);
                if (seed.status == GhostJob.Status.BUILT || seed.status == GhostJob.Status.ALREADY_BUILT)
                {
                    finished.accept(seed);
                } else if (short_ == null && need == null && BuildRecipes.readFromWindow(kind.post) != null)
                {
                    // Costs unknown before: now read from the window, so the next try brings them.
                    seed.status = GhostJob.Status.PENDING;
                } else
                {
                    skipped.add(step.component.key());
                    reasons.put(step.component.key(), L10n.get("wall.reason.first_post", seed.reason));
                    seed.status = GhostJob.Status.PENDING;
                    stopped = stopOnProblem;
                }
                continue;
            }
            gui.msg(L10n.get("wall.progress.run", kind.name, step.run.len, ++runsBuilt));
            logStep(topo, step, at);
            String why = buildRun(kind, topo, step);
            if (why != null && why.equals(L10n.get("wall.reason.closed_way")))
            {
                // Usually the run already stands and the pieces just haven't shown up yet: look again
                // (MAX_TRIES ends it if it really is blocked).
                System.out.println("[WallBuilder] run " + step.run.key() + ": " + why + "; will look again");
                reasons.put(step.run.key(), why);
            } else if (why != null)
            {
                System.out.println("[WallBuilder] run " + step.run.key() + " skipped: " + why);
                skipped.add(step.run.key());
                reasons.put(step.run.key(), why);
                stopped = stopOnProblem;
            }
        }
        // What is left could not be built: give each ghost the reason of the part it belongs to.
        List<GhostJob> left = pending(jobs, finished);
        if (left.isEmpty()) return;
        topo = topology(kind, left);
        markDone(topo, left, false, finished);
        for (GhostJob j : pending(jobs, finished))
            settle(j, reasonFor(topo, j, reasons), finished);
    }

    /* ---------------- plan state ---------------- */

    private List<GhostJob> pending(List<GhostJob> jobs, Consumer<GhostJob> finished)
    {
        List<GhostJob> out = new ArrayList<>();
        for (GhostJob j : jobs)
        {
            if (j.status != GhostJob.Status.PENDING) continue;
            if (!plan.hasGhostById(j.ghost.id))
            {
                settle(j, L10n.get("bbuilder.reason.removed"), finished);
                continue;
            }
            out.add(j);
        }
        return out;
    }

    private void settle(GhostJob j, String reason, Consumer<GhostJob> finished)
    {
        j.skip(reason);
        finished.accept(j);
    }

    private boolean anyLoadedNear(List<GhostJob> jobs)
    {
        Gob player = NUtils.player();
        if (player == null) return false;
        for (GhostJob j : jobs)
        {
            Coord2d wp = plan.worldPosOf(j.ghost);
            if (wp != null && wp.dist(player.rc) < MCache.cmaps.x * MCache.tilesz.x) return true;
        }
        return false;
    }

    private GhostJob nearest(List<GhostJob> jobs)
    {
        Gob player = NUtils.player();
        GhostJob best = jobs.get(0);
        double bd = Double.MAX_VALUE;
        for (GhostJob j : jobs)
        {
            Coord2d wp = plan.worldPosOf(j.ghost);
            if (wp == null || player == null) continue;
            if (wp.dist(player.rc) < bd)
            {
                bd = wp.dist(player.rc);
                best = j;
            }
        }
        return best;
    }

    /** The kind's planned pieces still to build, plus every standing piece of that kind in view. */
    private WallTopology topology(Kind kind, List<GhostJob> pending)
    {
        List<WallTopology.Part> parts = new ArrayList<>();
        for (GhostJob j : pending)
        {
            Coord2d wp = plan.worldPosOf(j.ghost);
            if (wp == null) continue;
            parts.add(new WallTopology.Part(WallKinds.pieceOf(j.ghost.resName), wp, j.ghost.angleRadians(), false, j));
        }
        for (Gob gob : standing(kind))
            parts.add(new WallTopology.Part(WallKinds.pieceOf(gob.ngob.name), gob.rc, gob.a, true, gob));
        return new WallTopology(kind, parts);
    }

    private List<Gob> standing(Kind kind)
    {
        List<Gob> out = new ArrayList<>();
        synchronized (gui.ui.sess.glob.oc)
        {
            for (Gob gob : gui.ui.sess.glob.oc)
            {
                if (gob instanceof OCache.Virtual || gob instanceof MapView.Plob || gob.id <= 0) continue;
                if (gob.getattr(GhostAlpha.class) != null || gob.ngob == null || gob.ngob.name == null) continue;
                if (WallKinds.kindOf(gob.ngob.name) == kind) out.add(gob);
            }
        }
        return out;
    }

    private void markDone(WallTopology topo, List<GhostJob> pending, boolean first, Consumer<GhostJob> finished)
    {
        for (WallTopology.Cell c : topo.cells.values())
        {
            for (WallTopology.Part p : c.ghosts)
            {
                GhostJob j = (GhostJob) p.ref;
                if (j.status != GhostJob.Status.PENDING || !pending.contains(j) || !topo.isDone(p)) continue;
                j.status = first ? GhostJob.Status.ALREADY_BUILT : GhostJob.Status.BUILT;
                finished.accept(j);
            }
        }
    }

    private static GhostJob jobAt(WallTopology topo, Coord tile, List<GhostJob> pending)
    {
        WallTopology.Cell c = topo.cells.get(tile);
        if (c == null) return null;
        for (WallTopology.Part p : c.ghosts)
            if (p.piece == Piece.POST && pending.contains((GhostJob) p.ref)) return (GhostJob) p.ref;
        return null;
    }

    private String reasonFor(WallTopology topo, GhostJob j, Map<String, String> reasons)
    {
        Coord2d wp = plan.worldPosOf(j.ghost);
        if (wp == null) return L10n.get("bbuilder.reason.not_loaded");
        WallTopology.Part part = null;
        for (WallTopology.Cell c : topo.cells.values())
            for (WallTopology.Part p : c.ghosts)
                if (p.ref == j) part = p;
        if (part == null) return L10n.get("bbuilder.reason.not_loaded");
        if (topo.isCovered(part)) return L10n.get("wall.reason.covered");
        if (topo.stray.contains(part)) return L10n.get("wall.reason.stray");
        Set<Coord> mine = new HashSet<>(part.tiles());
        for (WallTopology.Run r : topo.runs)
        {
            boolean ends = mine.contains(r.a) || mine.contains(r.b);
            boolean inside = !Collections.disjoint(mine, r.inside);
            if (!ends && !inside) continue;
            if (inside && r.problem != null) return r.problem;
            String why = reasons.get(r.key());
            if (why != null && (inside || !ends)) return why;
        }
        for (WallTopology.Component comp : topo.components)
        {
            if (!Collections.disjoint(comp.posts, mine) || comp.runs.stream().anyMatch(r -> !Collections.disjoint(r.inside, mine)))
            {
                String why = reasons.get(comp.key());
                if (why != null) return why;
            }
        }
        for (WallTopology.Run r : topo.runs)
        {
            String why = reasons.get(r.key());
            if (why != null && (mine.contains(r.a) || mine.contains(r.b))) return why;
        }
        return L10n.get("wall.reason.waits");
    }

    /* ---------------- one run ---------------- */

    /**
     * Builds one step of a run; null when it went fine, else why not. The game's way (measured):
     * Extend, from a cornerpost or from the last segment of a line, lays up to {@code max} segments
     * and no post; "Place cornerpost" on the last segment then puts the post beyond it. So a run
     * grows from its furthest standing piece: segments up to the tile before the far post, then the
     * post. A gate's far post comes from "Prepare for gate" on the near post, then "Build gate".
     */
    private String buildRun(Kind kind, WallTopology topo, WallTopology.Step step) throws InterruptedException, GhostConstruction.FatalException
    {
        WallTopology.Run run = step.run;
        placedAt = null;
        PlanningGhost anchor = anchorOf(topo, run);
        if (anchor == null) return L10n.get("bbuilder.reason.not_loaded");
        Coord2d anchorAt = plan.worldPosOf(anchor);
        if (anchorAt == null) return L10n.get("bbuilder.reason.not_loaded");
        Coord2d fromC = WallTopology.centre(step.from);
        Coord2d toC = WallTopology.centre(step.to());

        // A sign left from an earlier attempt: finish it before placing anything new.
        List<Gob> signs = signsIn(kind, fromC, toC);
        if (!signs.isEmpty())
            return feedAll(kind, signs, anchor, anchorAt);

        boolean gate = run.type == WallTopology.RunType.GATE;
        boolean buildGate = gate && run.aBuilt && run.bBuilt;
        Coord d = step.step();
        // The furthest standing piece along the run, short of the far post.
        int k = 0;
        if (!gate)
            while (k + 1 < run.len && builtAt(topo, step.from.add(d.mul(k + 1)))) k++;
        boolean farBuilt = builtAt(topo, step.to());
        String want;
        int tiles;
        if (buildGate)
        {
            want = "build gate";
            tiles = run.inside.size();
        } else if (gate)
        {
            want = "prepare gate";
            tiles = run.len;
        } else if (k < run.len - 1)
        {
            want = "extend";
            tiles = Math.min(run.len - 1 - k, lastMax);
        } else if (!farBuilt)
        {
            want = "place post";
            tiles = 1;
        } else
        {
            return null;    // everything stands: the next look at the wall says so
        }
        Coord srcTile = step.from.add(d.mul(k));
        Coord2d srcC = WallTopology.centre(srcTile);
        Gob src = GhostConstruction.realGobAt(gui, srcC);
        if (src == null || src.ngob == null || WallKinds.kindOf(src.ngob.name) != kind)
            return L10n.get("wall.reason.no_post");
        System.out.println("[WallBuilder] action: " + want + " from " + src.ngob.name + " at tile " + srcTile
                + ", " + tiles + " tile(s) toward " + step.to());

        Gob blocker = blocker(kind, run, buildGate);
        if (blocker != null)
            return L10n.get("bbuilder.reason.blocked", NBasePlannerWidget.shortName(blocker.ngob.name));

        String stepKey = kind.id + "/" + want + "/" + tiles;
        String short_ = stockUp(needFor(kind, run, want, stepKey, tiles), topo.remainingCost(), anchor);
        if (short_ != null) return short_;
        src = GhostConstruction.realGobAt(gui, srcC);
        if (src == null) return L10n.get("wall.reason.no_post");

        // "Place cornerpost" walks the character to the post's cell by itself and snags on the wall:
        // stand on that cell first. Everything else is used from next to its source piece.
        boolean onCell = want.equals("place post");
        // Extend and Prepare for gate: the server walks the character from where it stands to the new
        // sign; starting on the far side of the post it snags on the post, and standing on the run
        // makes "That site is occupied". Stand beside the run's first cell, either side.
        // Build gate too: beside the gap's middle, on the inside, out of the gate's swing.
        boolean beside = want.equals("extend") || want.equals("prepare gate") || buildGate;
        Coord2d outward = outward(topo, run, fromC.add(toC).div(2));
        boolean walked;
        Coord2d goal;
        if (onCell)
        {
            // Walking, the menu and the placing are tried from several cells: placePostFromAround.
            goal = toC;
            walked = true;
        } else if (beside)
        {
            Coord first = buildGate ? run.inside.get(run.inside.size() / 2) : srcTile.add(d);
            Coord side = Coord.of(-d.y, d.x);
            if (buildGate && side.x * outward.x + side.y * outward.y > 0)
                side = side.inv();
            goal = WallTopology.centre(first.add(side));
            walked = new PathFinder(goal).run(gui).IsSuccess();
            if (!walked)
            {
                goal = WallTopology.centre(first.sub(side));
                walked = new PathFinder(goal).run(gui).IsSuccess();
            }
        } else
        {
            goal = src.rc;
            PathFinder pf = new PathFinder(src);
            // Hard mode looks the target gob up by id: only for a gob, never for a bare cell.
            pf.isHardMode = true;
            walked = pf.run(gui).IsSuccess();
        }
        System.out.println("[WallBuilder] nav: to " + (onCell ? "the post's cell " : beside ? "beside the run's first cell " : src.ngob.name + " ") + goal + " "
                + (walked ? "ok" : "FAILED") + ", player at " + playerAt() + " (" + String.format("%.1f", goal.dist(playerAt())) + " away)");
        if (!walked)
            return L10n.get("bbuilder.reason.cant_walk");

        String placed;
        if (onCell)
        {
            placed = placePostFromAround(kind, step, d, srcC, toC);
        } else
        {
            String err = openCursor(src, want);
            if (err != null) return err;
            placed = buildGate ? placeGate(run, fromC, toC, outward) : placeLine(run, step, srcC, d, tiles, want);
        }
        if (placed != null)
        {
            buildings.cancelPlacing();
            return placed;
        }
        signs = waitSigns(kind, srcC, toC);
        if (signs.isEmpty())
            return null;    // nothing to feed: the server built it outright, or the next pass sees why not
        // The server walks over and opens the sign itself; walking off first loses the empty sign.
        boolean opened = feeder.waitWindow(SELF_OPEN_MS) != null;
        System.out.println("[WallBuilder] " + signs.size() + " sign(s); window opened by itself: " + opened);
        String why = feedAll(kind, signs, anchor, anchorAt);
        if (feeder.lastRequired() != null && !feeder.lastRequired().isEmpty())
            learned.put(kind.id + "/" + want + "/" + (buildGate ? tiles : placedTiles), new LinkedHashMap<>(feeder.lastRequired()));
        if (why == null && placedAt != null)
            waitStanding(kind, placedAt, srcC, toC, onCell ? kind.post : null);
        return why;
    }

    private static boolean builtAt(WallTopology topo, Coord tile)
    {
        WallTopology.Cell c = topo.cells.get(tile);
        return c != null && c.built;
    }

    private static Coord2d playerAt()
    {
        Gob p = NUtils.player();
        return (p == null) ? Coord2d.z : p.rc;
    }

    /**
     * One line per step: the run's tiles from its start, P/s/G = post/segment/gate, upper case
     * standing, lower case planned only, '.' nothing; plus what stands of the kind near the run.
     */
    private void logStep(WallTopology topo, WallTopology.Step step, Coord at)
    {
        WallTopology.Run run = step.run;
        StringBuilder b = new StringBuilder();
        Coord d = step.step();
        for (int i = 0; i <= run.len; i++)
        {
            WallTopology.Cell c = topo.cells.get(step.from.add(d.mul(i)));
            char ch = '.';
            if (c != null)
            {
                ch = (c.piece == Piece.POST) ? 'p' : (c.piece == Piece.SEG) ? 's' : 'g';
                if (c.built) ch = Character.toUpperCase(ch);
            }
            b.append(ch);
        }
        Map<String, Integer> standing = new TreeMap<>();
        for (WallTopology.Cell c : topo.cells.values())
            if (c.built) standing.merge(c.piece.name(), 1, Integer::sum);
        System.out.println("[WallBuilder] step: " + run.type + " run " + run.key() + " from " + step.from + " dir " + d
                + " len " + run.len + " [" + b + "] built ends " + run.aBuilt + "/" + run.bBuilt
                + "; standing tiles " + standing + "; player tile " + at);
    }

    /**
     * Probe for the game's rules: right-clicks the last standing piece along the run (where the
     * wall ends) and logs what its menu offers, then closes the menu without choosing.
     */
    private void probeRunEnd(WallTopology.Run run, WallTopology.Step step) throws InterruptedException
    {
        Coord d = step.step();
        Gob last = null;
        for (int i = 1; i <= run.len; i++)
        {
            Gob g = GhostConstruction.realGobAt(gui, WallTopology.centre(step.from.add(d.mul(i))));
            if (g == null || WallKinds.kindOf(g.ngob.name) == null) break;
            last = g;
        }
        // Also what stands on each tile of the run, to see the names and positions the game uses.
        StringBuilder b = new StringBuilder();
        for (int i = 0; i <= run.len; i++)
        {
            Coord2d c = WallTopology.centre(step.from.add(d.mul(i)));
            Gob g = nearestWallGob(c);
            b.append(i).append('=').append((g == null) ? "-" : g.ngob.name.substring(g.ngob.name.lastIndexOf('/') + 1)
                    + String.format("@%.1f", g.rc.dist(c))).append(' ');
        }
        System.out.println("[WallBuilder] probe: along the run: " + b);
        if (last == null)
        {
            System.out.println("[WallBuilder] probe: nothing standing on the run's tiles");
            return;
        }
        System.out.println("[WallBuilder] probe: last standing piece " + last.ngob.name + " at " + last.rc);
        PathFinder pf = new PathFinder(last);
        pf.isHardMode = true;
        System.out.println("[WallBuilder] probe: walk to it " + (pf.run(gui).IsSuccess() ? "ok" : "FAILED"));
        closeMenu();
        NUtils.rclickGob(last);
        long deadline = System.currentTimeMillis() + MENU_TIMEOUT_MS;
        NUtils.addTask(new NTask()
        {
            @Override
            public boolean check()
            {
                return menu() != null || gui.map.placing != null || System.currentTimeMillis() > deadline;
            }
        });
        NFlowerMenu fm = menu();
        if (fm != null)
        {
            List<String> names = new ArrayList<>();
            for (NFlowerMenu.NPetal p : fm.nopts) names.add(p.name);
            System.out.println("[WallBuilder] probe: " + last.ngob.name + " menu: " + names);
            closeMenu();
        } else if (gui.map.placing != null)
        {
            System.out.println("[WallBuilder] probe: right-click gave a placement cursor directly");
            buildings.cancelPlacing();
        } else
        {
            System.out.println("[WallBuilder] probe: right-click gave no menu");
        }
    }

    /** The nearest standing wall piece within a tile of {@code c}, or null. */
    private Gob nearestWallGob(Coord2d c)
    {
        Gob best = null;
        double bd = WallTopology.TILE;
        synchronized (gui.ui.sess.glob.oc)
        {
            for (Gob gob : gui.ui.sess.glob.oc)
            {
                if (gob.id <= 0 || gob.ngob == null || gob.ngob.name == null || gob.getattr(GhostAlpha.class) != null) continue;
                if (WallKinds.kindOf(gob.ngob.name) == null && !GhostConstruction.isSign(gob)) continue;
                double dd = gob.rc.dist(c);
                if (dd < bd)
                {
                    bd = dd;
                    best = gob;
                }
            }
        }
        return best;
    }

    /** What one step takes: read from its window before, else the wiki's costs; null when unknown. */
    private Map<String, Integer> needFor(Kind kind, WallTopology.Run run, String want, String stepKey, int tiles)
    {
        Map<String, Integer> seen = learned.get(stepKey);
        if (seen != null) return seen;
        switch (want)
        {
            case "build gate":
                return kind.costOf(run.gatePiece);
            case "extend":
                if (kind.segCost == null) return null;
                Map<String, Integer> out = new LinkedHashMap<>();
                kind.segCost.forEach((k, v) -> out.put(k, v * tiles));
                return out;
            default:    // a post: placed from a segment, or a gate's far post
                return kind.postCost;
        }
    }

    /**
     * After a run's sign is done, waits for its far post to show up, so the next look at the wall
     * sees the run standing (the sign goes before the pieces arrive). Logs what stands there.
     */
    private void waitStanding(Kind kind, Coord2d far, Coord2d fromC, Coord2d toC, String wantRes) throws InterruptedException
    {
        long deadline = System.currentTimeMillis() + STANDING_MS;
        NUtils.addTask(new NTask()
        {
            @Override
            public boolean check()
            {
                Gob g = GhostConstruction.realGobAt(gui, far);
                boolean there = g != null && ((wantRes != null) ? wantRes.equals(g.ngob.name) : WallKinds.kindOf(g.ngob.name) == kind);
                return there || System.currentTimeMillis() > deadline;
            }
        });
        Map<String, Integer> seen = new TreeMap<>();
        for (Gob g : standing(kind))
        {
            double minX = Math.min(fromC.x, toC.x) - WallTopology.TILE, maxX = Math.max(fromC.x, toC.x) + WallTopology.TILE;
            double minY = Math.min(fromC.y, toC.y) - WallTopology.TILE, maxY = Math.max(fromC.y, toC.y) + WallTopology.TILE;
            if (g.rc.x >= minX && g.rc.x <= maxX && g.rc.y >= minY && g.rc.y <= maxY)
                seen.merge(g.ngob.name.substring(g.ngob.name.lastIndexOf('/') + 1), 1, Integer::sum);
        }
        Gob at = GhostConstruction.realGobAt(gui, far);
        System.out.println("[WallBuilder] standing along the run: " + seen + "; at far end " + far + ": "
                + ((at == null) ? "nothing" : at.ngob.name + " " + at.rc));
    }

    /**
     * Brings what a step takes (as much as fits) before its sign is placed: a wall sign that has
     * nothing in it disappears as soon as the player walks off for materials. Null when something
     * is carried (or the cost is unknown, so the window will say), else why not.
     */
    private String stockUp(Map<String, Integer> need, Map<String, Integer> wholeWall, PlanningGhost back) throws InterruptedException
    {
        if (need == null || need.isEmpty()) return null;
        boolean short_ = false;
        for (Map.Entry<String, Integer> e : need.entrySet())
            if (MaterialFetcher.countInInventory(gui, e.getKey()) < e.getValue()) short_ = true;
        if (short_)
        {
            // A trip anyway: bring what the rest of the wall takes, as much as fits, not just this step.
            Map<String, Integer> want = new LinkedHashMap<>();
            Map<String, Integer> target = new LinkedHashMap<>(need);
            if (wholeWall != null)
                wholeWall.forEach((k, v) -> target.merge(k, v, Math::max));
            for (Map.Entry<String, Integer> e : target.entrySet())
            {
                int miss = e.getValue() - MaterialFetcher.countInInventory(gui, e.getKey());
                if (miss > 0) want.put(e.getKey(), miss);
            }
            List<String> empty = fetcher.fetch(gui, want);
            System.out.println("[WallBuilder] stocked up for " + need + " (rest of the wall " + wholeWall + "), carrying "
                    + carried(target.keySet()) + (empty.isEmpty() ? "" : ", none found: " + empty));
            boolean back_ = buildings.goTo(back);
            System.out.println("[WallBuilder] nav: back to the wall " + (back_ ? "ok" : "FAILED") + ", player at " + playerAt()
                    + ", ghost at " + plan.worldPosOf(back));
            if (!back_)
                return L10n.get("bbuilder.reason.unreachable_after");
        }
        for (String m : need.keySet())
            if (MaterialFetcher.countInInventory(gui, m) > 0) return null;
        return gui.getInventory().getFreeSpace() == 0
                ? L10n.get("bbuilder.reason.inventory_full")
                : L10n.get("bbuilder.reason.no_material", String.join(", ", need.keySet()));
    }

    private String carried(Collection<String> materials) throws InterruptedException
    {
        StringBuilder b = new StringBuilder();
        for (String m : materials)
            b.append(b.length() > 0 ? ", " : "").append(MaterialFetcher.countInInventory(gui, m)).append(' ').append(m);
        return b.toString();
    }

    /** A planner ghost of the run, to find its signs again after the map origin moves. */
    private static PlanningGhost anchorOf(WallTopology topo, WallTopology.Run run)
    {
        List<Coord> tiles = new ArrayList<>(run.inside);
        tiles.add(run.a);
        tiles.add(run.b);
        for (Coord t : tiles)
        {
            WallTopology.Cell c = topo.cells.get(t);
            if (c != null && !c.ghosts.isEmpty()) return ((GhostJob) c.ghosts.get(0).ref).ghost;
        }
        return null;
    }

    /** Right-click the post and pick {@code want} from its menu, until a placement cursor is up. */
    private String openCursor(Gob post, String want) throws InterruptedException
    {
        buildings.cancelPlacing();
        closeMenu();
        NUtils.rclickGob(post);
        long deadline = System.currentTimeMillis() + MENU_TIMEOUT_MS;
        NUtils.addTask(new NTask()
        {
            @Override
            public boolean check()
            {
                return menu() != null || gui.map.placing != null || System.currentTimeMillis() > deadline;
            }
        });
        NFlowerMenu fm = menu();
        if (fm != null)
        {
            List<String> names = new ArrayList<>();
            for (NFlowerMenu.NPetal p : fm.nopts) names.add(p.name);
            System.out.println("[WallBuilder] cornerpost menu: " + names);
            NFlowerMenu.NPetal pick = pick(fm, want);
            if (pick == null)
            {
                fm.nchoose(null);
                NUtils.addTask(new NFlowerMenuIsClosed());
                return L10n.get("wall.reason.no_option", want, String.join(", ", names));
            }
            System.out.println("[WallBuilder] picked: " + pick.name);
            fm.nchoose(pick);
            NUtils.addTask(new NFlowerMenuIsClosed());
        } else if (gui.map.placing == null)
        {
            return L10n.get("wall.reason.no_menu");
        }
        return null;
    }

    /** The petal for {@code want} ("extend", "prepare gate", "build gate"); null when none fits. */
    static NFlowerMenu.NPetal pick(NFlowerMenu fm, String want)
    {
        List<String> names = new ArrayList<>();
        for (NFlowerMenu.NPetal p : fm.nopts) names.add(p.name);
        int i = pickIndex(names, want);
        return (i < 0) ? null : fm.nopts[i];
    }

    /** Index of the menu entry for {@code want}, or -1. Package-visible for tests. */
    static int pickIndex(List<String> names, String want)
    {
        for (int pass = 0; pass < 2; pass++)
        {
            for (int i = 0; i < names.size(); i++)
            {
                String n = names.get(i).toLowerCase(Locale.ROOT);
                boolean never = false;
                for (String bad : NEVER) if (n.contains(bad)) never = true;
                if (never) continue;
                boolean gate = n.contains("gate");
                switch (want)
                {
                    case "place post":
                        if (!gate && n.contains("cornerpost")) return i;
                        break;
                    case "prepare gate":
                        if (gate && n.contains("prepare")) return i;
                        break;
                    case "build gate":
                        if (gate && !n.contains("prepare") && (pass == 1 || n.contains("build") || n.contains("make") || n.contains("construct")))
                            return i;
                        break;
                    default:
                        if (gate || n.contains("cornerpost")) break;
                        if (n.contains("extend") || (pass == 1 && (n.contains("wall") || n.contains("fence") || n.contains("continue"))))
                            return i;
                }
            }
        }
        return -1;
    }

    private NFlowerMenu menu()
    {
        return (NFlowerMenu) NUtils.getUI().findInRoot(NFlowerMenu.class);
    }

    private void closeMenu() throws InterruptedException
    {
        NFlowerMenu fm = menu();
        if (fm != null)
        {
            fm.nchoose(null);
            NUtils.addTask(new NFlowerMenuIsClosed());
        }
    }

    /** The extend cursor's rules, read from the live {@code gfx/terobjs/arch/wallext} sprite. */
    private static final class Ext
    {
        Coord2d sc;
        int dirs, max, ang;

        @Override
        public String toString()
        {
            return "sc=" + sc + " dirs=" + dirs + " max=" + max + " ang=" + ang;
        }
    }

    /** Waits for a placement cursor driven by Wallext; null when none comes. */
    private MapView.Plob waitWallCursor() throws InterruptedException
    {
        MapView.Plob plob = buildings.waitPlob();
        if (plob == null) return null;
        long deadline = System.currentTimeMillis() + CURSOR_TIMEOUT_MS;
        NUtils.addTask(new NTask()
        {
            @Override
            public boolean check()
            {
                return isWallext(plob.adjust) || System.currentTimeMillis() > deadline;
            }
        });
        return plob;
    }

    private static boolean isWallext(Object adjust)
    {
        return adjust != null && adjust.getClass().getSimpleName().equals(WALLEXT);
    }

    private static Ext readExt(Object adjust)
    {
        try
        {
            Class<?> c = adjust.getClass();
            Ext e = new Ext();
            e.sc = (Coord2d) field(c, "sc").get(adjust);
            e.dirs = ((Number) field(c, "dirs").get(adjust)).intValue();
            e.max = ((Number) field(c, "max").get(adjust)).intValue();
            e.ang = ((Number) field(c, "ang").get(adjust)).intValue();
            return e;
        } catch (ReflectiveOperationException | ClassCastException ex)
        {
            return null;
        }
    }

    private static Field field(Class<?> c, String name) throws NoSuchFieldException
    {
        Field f = c.getField(name);
        f.setAccessible(true);
        return f;
    }

    /** Wallext's direction bit for a unit step: 1 north, 2 east, 4 south, 8 west. */
    static int dirBit(Coord step)
    {
        if (step.y < 0) return 1;
        if (step.x > 0) return 2;
        if (step.y > 0) return 4;
        return 8;
    }

    /**
     * "Place cornerpost" from the last segment, standing first on the post's cell, then beside it
     * (either side), then beyond it, until a sign goes up: where the game wants the character
     * depends on the walls around the spot (a wall on the other side made the cell itself fail).
     * Null when a sign is up, else the last reason.
     */
    private String placePostFromAround(Kind kind, WallTopology.Step step, Coord d, Coord2d segC, Coord2d postC)
            throws InterruptedException
    {
        Coord side = Coord.of(-d.y, d.x);
        Coord post = step.to();
        Coord[] tries = {post, post.add(side), post.sub(side), post.add(d)};
        String why = L10n.get("bbuilder.reason.cant_walk");
        for (Coord t : tries)
        {
            Coord2d at = WallTopology.centre(t);
            if (!new PathFinder(at).run(gui).IsSuccess())
            {
                System.out.println("[WallBuilder] place post: cell " + t + " unreachable, player at " + playerAt());
                continue;
            }
            Gob seg = GhostConstruction.realGobAt(gui, segC);
            if (seg == null) return L10n.get("wall.reason.no_post");
            String err = openCursor(seg, "place post");
            if (err != null) return err;
            why = placePost(kind, segC, postC);
            System.out.println("[WallBuilder] place post standing on " + t + (t.equals(post) ? " (the post's cell)" : "")
                    + ": " + ((why == null) ? "sign up" : why));
            if (why == null) return null;
        }
        return why;
    }

    /**
     * "Place cornerpost" was picked on the last segment: the server walks the character to the post's
     * cell and puts the sign there, no cursor. Waits for that sign (or the post, or a cursor after
     * all, which is then placed on the cell). Null when it is up.
     */
    private String placePost(Kind kind, Coord2d segC, Coord2d postC) throws InterruptedException
    {
        long deadline = System.currentTimeMillis() + PLACE_TIMEOUT_MS;
        NUtils.addTask(new NTask()
        {
            @Override
            public boolean check()
            {
                Gob g = GhostConstruction.realGobAt(gui, postC);
                return gui.map.placing != null || !signsIn(kind, segC, postC).isEmpty()
                        || (g != null && kind.post.equals(g.ngob.name)) || System.currentTimeMillis() > deadline;
            }
        });
        placedAt = postC;
        placedTiles = 1;
        List<Gob> signs = signsIn(kind, segC, postC);
        if (!signs.isEmpty())
        {
            System.out.println("[WallBuilder] place post: sign at " + signs.get(0).rc + " (post cell " + postC + ")");
            return null;
        }
        Gob there = GhostConstruction.realGobAt(gui, postC);
        if (there != null && kind.post.equals(there.ngob.name))
            return null;
        if (gui.map.placing == null)
        {
            System.out.println("[WallBuilder] place post: nothing appeared; player at " + playerAt() + ", post cell " + postC
                    + (gui.ui.getLastError() != null ? ", error: " + gui.ui.getLastError() : ""));
            return L10n.get("wall.reason.no_post_sign");
        }
        MapView.Plob plob = buildings.waitPlob();
        if (plob == null) return L10n.get("wall.reason.no_post_sign");
        Object adj = plob.adjust;
        System.out.println("[WallBuilder] place post cursor: " + adj.getClass().getName() + " res " + GhostConstruction.plobResName(plob)
                + (isWallext(adj) ? " " + readExt(adj) : "") + ", placing at " + postC);
        plob.move(postC, 0);
        gui.ui.dropLastError();
        gui.map.wdgmsg("place", postC.floor(posres), 0, 1, 0);
        return null;
    }

    /**
     * Places {@code tiles} tiles from {@code srcC} along {@code d} with the cursor the menu gave:
     * segments (Extend, cut to the cursor's max), a cornerpost beyond a segment, or a gate's far
     * post. Null when sent.
     */
    private String placeLine(WallTopology.Run run, WallTopology.Step step, Coord2d srcC, Coord d, int tiles, String want)
            throws InterruptedException
    {
        MapView.Plob plob = waitWallCursor();
        if (plob == null) return L10n.get("wall.reason.no_cursor");
        Coord2d exact = srcC.add(d.x * tiles * WallTopology.TILE, d.y * tiles * WallTopology.TILE);
        double angle = run.type == WallTopology.RunType.GATE ? run.gatePart.angle : run.angle();
        if (plob.adjust != null && plob.adjust.getClass().getSimpleName().equals(CORNEREXT))
            return placeCornerext(plob, srcC, d, tiles, want);
        if (!isWallext(plob.adjust))
        {
            System.out.println("[WallBuilder] " + want + " cursor: " + plob.adjust.getClass().getName()
                    + " (res " + GhostConstruction.plobResName(plob) + "), placing at " + exact);
            if (!want.equals("place post"))
                return L10n.get("wall.reason.odd_cursor", plob.adjust.getClass().getSimpleName());
            placedAt = exact;
            placedTiles = tiles;
            double a = GhostConstruction.normAngle(angle);
            plob.move(exact, a);
            gui.ui.dropLastError();
            gui.map.wdgmsg("place", exact.floor(posres), (int) Math.round(a * 32768 / Math.PI), 1, 0);
            return null;
        }
        Ext ext = readExt(plob.adjust);
        if (ext == null) return L10n.get("wall.reason.odd_cursor", WALLEXT);
        System.out.println("[WallBuilder] " + want + " wallext " + ext + " (from " + srcC + ", " + tiles + " tiles, res "
                + GhostConstruction.plobResName(plob) + ")");
        if (want.equals("extend")) lastMax = ext.max;
        if ((ext.dirs & dirBit(d)) == 0)
        {
            buildings.cancelPlacing();
            probeRunEnd(run, step);
            return L10n.get("wall.reason.closed_way");
        }
        int n = tiles;
        if (n > ext.max)
        {
            if (!want.equals("extend")) return L10n.get("wall.reason.too_long", ext.max);
            n = ext.max;    // too long for one go: the next pass extends from the new end
        }
        Coord2d start = (ext.sc.dist(srcC) < 2) ? ext.sc : srcC;
        Coord2d target = start.add(d.x * n * WallTopology.TILE, d.y * n * WallTopology.TILE);
        placedAt = target;
        placedTiles = n;
        return aimAndPlace(plob, ext, start, target, angle);
    }

    /**
     * Places a cornerpost {@code tiles} tiles from {@code srcC} with the server's
     * {@code gfx/terobjs/arch/cpext} cursor (Prepare for gate). Its sprite data: the start post
     * {@code sc}, open directions {@code dirs} (bit k = angle (k-1)·90°, the same bits as Wallext) and
     * allowed distances {@code gaps} (bit g = g+1 tiles). It always faces 0.
     */
    private String placeCornerext(MapView.Plob plob, Coord2d srcC, Coord d, int tiles, String want)
    {
        Coord2d sc;
        int dirs, gaps;
        try
        {
            Class<?> c = plob.adjust.getClass();
            sc = (Coord2d) field(c, "sc").get(plob.adjust);
            dirs = ((Number) field(c, "dirs").get(plob.adjust)).intValue();
            gaps = ((Number) field(c, "gaps").get(plob.adjust)).intValue();
        } catch (ReflectiveOperationException | ClassCastException ex)
        {
            return L10n.get("wall.reason.odd_cursor", CORNEREXT);
        }
        System.out.println("[WallBuilder] " + want + " cornerext sc=" + sc + " dirs=" + dirs + " gaps=" + Integer.toBinaryString(gaps)
                + " (from " + srcC + ", " + tiles + " tiles)");
        if ((dirs & dirBit(d)) == 0)
            return L10n.get("wall.reason.closed_way");
        if (tiles < 1 || tiles > 8 || (gaps & (1 << (tiles - 1))) == 0)
            return L10n.get("wall.reason.gap_not_allowed", tiles);
        Coord2d start = (sc.dist(srcC) < 2) ? sc : srcC;
        Coord2d target = start.add(d.x * tiles * WallTopology.TILE, d.y * tiles * WallTopology.TILE);
        placedAt = target;
        placedTiles = tiles;
        plob.move(target, 0);
        gui.ui.dropLastError();
        gui.map.wdgmsg("place", target.floor(posres), 0, 1, 0);
        return null;
    }

    /**
     * Places the cursor at {@code target} with the facing Wallext would give it there (its own rule:
     * a fixed quarter turn, or ±90° off the run by the mouse's side), the one nearest {@code want}.
     * Computed here rather than by calling the cursor's adjust, which touches the render tree.
     */
    private String aimAndPlace(MapView.Plob plob, Ext ext, Coord2d start, Coord2d target, double want)
    {
        double a;
        if (ext.ang >= 0)
        {
            a = ext.ang * Math.PI / 2;
        } else
        {
            double dir = start.angle(target);
            double a1 = dir + Math.PI / 2, a2 = dir - Math.PI / 2;
            a = (Math.abs(Utils.cangle(a1 - want)) <= Math.abs(Utils.cangle(a2 - want))) ? a1 : a2;
        }
        a = GhostConstruction.normAngle(a);
        plob.move(target, a);
        gui.ui.dropLastError();
        gui.map.wdgmsg("place", target.floor(posres), (int) Math.round(a * 32768 / Math.PI), 1, 0);
        return null;
    }

    /** "Build gate" was picked: place its cursor in the gap if the server sends one. Null when fine. */
    private String placeGate(WallTopology.Run run, Coord2d fromC, Coord2d toC, Coord2d outward) throws InterruptedException
    {
        Coord2d gap = fromC.add(toC).div(2);
        if (gui.map.placing == null)
        {
            // No cursor straight away: the gate's sign may simply appear.
            long deadline = System.currentTimeMillis() + MENU_TIMEOUT_MS;
            NUtils.addTask(new NTask()
            {
                @Override
                public boolean check()
                {
                    return gui.map.placing != null || System.currentTimeMillis() > deadline;
                }
            });
            if (gui.map.placing == null) return null;
        }
        MapView.Plob plob = buildings.waitPlob();
        if (plob == null) return null;
        System.out.println("[WallBuilder] gate cursor adjust: " + plob.adjust.getClass().getName());
        if (plob.adjust.getClass().getSimpleName().equals(DIRPLOB))
            return placeDirplob(plob, outward, run.gatePart.angle);
        if (isWallext(plob.adjust))
        {
            Ext ext = readExt(plob.adjust);
            System.out.println("[WallBuilder] gate wallext " + ext);
            if (ext == null) return L10n.get("wall.reason.odd_cursor", WALLEXT);
            return aimAndPlace(plob, ext, (ext.sc.dist(fromC) < 2) ? ext.sc : fromC, gap, run.gatePart.angle);
        }
        double a = GhostConstruction.normAngle(run.gatePart.angle);
        gui.ui.dropLastError();
        gui.map.wdgmsg("place", gap.floor(posres), (int) Math.round(a * 32768 / Math.PI), 1, 0);
        return null;
    }

    /**
     * "Build gate" hands out {@code ui/plob-dir} (Dirplob): the position is fixed at its {@code sc}
     * (the gap), and only the facing is picked, from {@code dirs} (bit k = angle (k-1)·90°). The bot
     * picks the facing nearest {@code outward} (gates should swing out), else the planned angle.
     */
    private String placeDirplob(MapView.Plob plob, Coord2d outward, double planned)
    {
        Coord2d sc;
        int dirs;
        try
        {
            Class<?> c = plob.adjust.getClass();
            sc = (Coord2d) field(c, "sc").get(plob.adjust);
            dirs = ((Number) field(c, "dirs").get(plob.adjust)).intValue();
        } catch (ReflectiveOperationException | ClassCastException ex)
        {
            return L10n.get("wall.reason.odd_cursor", DIRPLOB);
        }
        double want = (outward.x == 0 && outward.y == 0) ? planned : Math.atan2(outward.y, outward.x);
        double best = Double.NaN, bestD = Double.MAX_VALUE;
        for (int k = 0; k < 4; k++)
        {
            if ((dirs & (1 << k)) == 0) continue;
            double a = (k - 1) * Math.PI / 2;
            double dd = Math.abs(Utils.cangle(a - want));
            if (dd < bestD)
            {
                bestD = dd;
                best = a;
            }
        }
        if (Double.isNaN(best)) return L10n.get("wall.reason.closed_way");
        double a = GhostConstruction.normAngle(best);
        System.out.println("[WallBuilder] gate dirplob sc=" + sc + " dirs=" + dirs + ", outward " + outward + " -> facing "
                + String.format("%.0f", Math.toDegrees(a)) + "°");
        placedAt = sc;
        plob.move(sc, a);
        gui.ui.dropLastError();
        gui.map.wdgmsg("place", sc.floor(posres), (int) Math.round(a * 32768 / Math.PI), 1, 0);
        return null;
    }

    /**
     * Unit vector from the middle of the wall's posts to {@code at}, snapped to N/S/E/W: which way
     * is out of the enclosure there. Zero when it can't tell.
     */
    private static Coord2d outward(WallTopology topo, WallTopology.Run run, Coord2d at)
    {
        // This wall's posts only: other fences of the kind may stand nearby.
        Set<Coord> posts = new HashSet<>();
        for (WallTopology.Component comp : topo.components)
            if (comp.posts.contains(run.a)) posts.addAll(comp.posts);
        double sx = 0, sy = 0;
        int n = 0;
        for (Coord t : posts)
        {
            Coord2d p = WallTopology.centre(t);
            sx += p.x;
            sy += p.y;
            n++;
        }
        if (n < 3) return Coord2d.z;
        double dx = at.x - sx / n, dy = at.y - sy / n;
        if (Math.abs(dx) < 1e-6 && Math.abs(dy) < 1e-6) return Coord2d.z;
        return (Math.abs(dx) > Math.abs(dy)) ? Coord2d.of(Math.signum(dx), 0) : Coord2d.of(0, Math.signum(dy));
    }

    /** Waits until a sign of this wall shows up in the run (or the server says no). */
    private List<Gob> waitSigns(Kind kind, Coord2d fromC, Coord2d toC) throws InterruptedException
    {
        final String[] error = {null};
        long deadline = System.currentTimeMillis() + PLACE_TIMEOUT_MS;
        NUtils.addTask(new NTask()
        {
            @Override
            public boolean check()
            {
                String err = gui.ui.getLastError();
                if (err != null) error[0] = err;
                return error[0] != null || !signsIn(kind, fromC, toC).isEmpty() || System.currentTimeMillis() > deadline;
            }
        });
        List<Gob> signs = signsIn(kind, fromC, toC);
        if (signs.isEmpty())
        {
            buildings.cancelPlacing();
            System.out.println("[WallBuilder] no sign after placing" + (error[0] != null ? ": " + error[0] : ""));
        }
        return signs;
    }

    /** Construction signs of this wall kind inside the run's box, nearest the player first. */
    private List<Gob> signsIn(Kind kind, Coord2d fromC, Coord2d toC)
    {
        double pad = WallTopology.TILE * 0.75;
        double x0 = Math.min(fromC.x, toC.x) - pad, x1 = Math.max(fromC.x, toC.x) + pad;
        double y0 = Math.min(fromC.y, toC.y) - pad, y1 = Math.max(fromC.y, toC.y) + pad;
        List<Gob> out = new ArrayList<>();
        synchronized (gui.ui.sess.glob.oc)
        {
            for (Gob gob : gui.ui.sess.glob.oc)
            {
                if (gob.id <= 0 || !GhostConstruction.isSign(gob)) continue;
                if (gob.rc.x < x0 || gob.rc.x > x1 || gob.rc.y < y0 || gob.rc.y > y1) continue;
                String target = GhostConstruction.signTarget(gob);
                if (target != null && WallKinds.kindOf(target) != kind) continue;
                out.add(gob);
            }
        }
        Gob player = NUtils.player();
        if (player != null) out.sort(Comparator.comparingDouble(g -> g.rc.dist(player.rc)));
        return out;
    }

    /** Feeds every sign until it stands; null when all did, else why one didn't. */
    private String feedAll(Kind kind, List<Gob> signs, PlanningGhost anchor, Coord2d anchorAt)
            throws InterruptedException, GhostConstruction.FatalException
    {
        for (Gob sign : signs)
        {
            String target = GhostConstruction.signTarget(sign);
            System.out.println("[WallBuilder] feeding sign at " + sign.rc + " -> " + target);
            Coord2d off = sign.rc.sub(anchorAt);
            SignFeeder.Outcome o = feeder.feed(new SignFeeder.Spot()
            {
                @Override
                public Coord2d pos()
                {
                    Coord2d a = plan.worldPosOf(anchor);
                    return (a == null) ? null : a.add(off);
                }

                @Override
                public boolean goBack() throws InterruptedException
                {
                    return buildings.goTo(anchor);
                }
            }, null, null);
            if (!o.built) return o.reason;
        }
        return null;
    }

    /** A real object (not this wall, not the player) on a tile the step will build. */
    private Gob blocker(Kind kind, WallTopology.Run run, boolean gateOnly)
    {
        List<Coord> tiles = new ArrayList<>(run.inside);
        if (!gateOnly)
        {
            if (!run.aBuilt) tiles.add(run.a);
            if (!run.bBuilt) tiles.add(run.b);
        }
        Gob player = NUtils.player();
        synchronized (gui.ui.sess.glob.oc)
        {
            for (Gob gob : gui.ui.sess.glob.oc)
            {
                if (gob instanceof OCache.Virtual || gob instanceof MapView.Plob || gob.id <= 0) continue;
                if (player != null && gob.id == player.id) continue;
                if (gob.getattr(GhostAlpha.class) != null || gob.getattr(Following.class) != null) continue;
                if (gob.ngob == null || gob.ngob.hitBox == null || gob.ngob.name == null) continue;
                if (WallKinds.kindOf(gob.ngob.name) == kind || GhostConstruction.isSign(gob)) continue;
                NHitBoxD box = new NHitBoxD(gob);
                for (Coord t : tiles)
                {
                    Coord2d c = WallTopology.centre(t);
                    NHitBoxD tile = new NHitBoxD(c.sub(4, 4), c.add(4, 4));
                    if (box.intersects(tile, false)) return gob;
                }
            }
        }
        return null;
    }
}

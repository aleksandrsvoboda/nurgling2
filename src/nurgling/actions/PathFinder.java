package nurgling.actions;

import haven.*;
import nurgling.*;
import nurgling.pf.*;
import nurgling.pf.Utils;
import nurgling.tools.Finder;
import nurgling.tools.NAlias;
import nurgling.tools.NParser;

import java.util.*;
import java.util.concurrent.atomic.*;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import static nurgling.pf.Graph.getPath;

public class PathFinder implements Action {
    private final int VISIBLE_AREA = 41;
    public static double pfmdelta = 1.5;
    NPFMap pfmap = null;
    Coord start_pos = null;
    Coord end_pos = null;
    ArrayList<Coord> end_poses = null;
    public boolean isHardMode = false;
    public boolean waterMode = false;
    public boolean gatesAlwaysClosed = false;
    Coord2d begin;
    Coord2d end;
    long target_id = -2;
    public boolean isDynamic = false;
    // Which search construct() uses: null = the pfFast setting, true = FastSearch, false = the classic Graph. The bench sets it.
    public Boolean fastSearch = null;
    // Also run the other search and compare (null = the pfShadow setting). The bench sets it to verify.
    public Boolean shadowSearch = null;
    // Where the last construct() spent its time.
    public final PfStats stats = new PfStats();
    // Fast mode only: construct() just answers whether a path exists (a non-null, empty list), without searching or
    // smoothing one - isAvailable(). Planning a walk never sets it.
    public boolean reachOnly = false;
    // Fast mode only: stop growing the grid once the start is walled in (FastSearch.enclosed). Off where a caller reads
    // the last grid's end cells afterwards (getNearestHardPoints).
    public boolean earlyStop = true;
    private FastSearch lastFast = null;
    // The last fast search had one fixed goal cell (the target's own cell, free): its closed pocket ends the growing too.
    private boolean lastGoalFixed = false;
    Gob dummy;
    boolean dn = false;
    Mode mode = Mode.NEAREST;
    Gob gobInStartPos = null;
    double badDir = Double.MAX_VALUE;

    // Opt-in, null for every bot but Forager: live no-walk zones this walk plans around, and abandons a step for
    // when one moves onto the rest of the path (see zoneAbort). Read on the task thread too, so it must not block.
    public Supplier<List<AvoidZone>> avoidZones = null;
    // Set when the walk failed only because of avoidZones - no way around them, or they kept moving onto every new path.
    public boolean blockedByAvoidZones = false;
    // Opt-in, null for every caller that doesn't set it: polled while walking (on the task thread too, so it must
    // not block). While it reads true the current step is abandoned, the character is stopped where it stands and
    // run() returns FAIL instead of re-planning - the Route Walker's pause. Null = unchanged behaviour.
    public BooleanSupplier abort = null;
    // Set when this walk returned because `abort` fired, so the caller can tell "you told me to stop"
    // from "I couldn't get there" - a pause that is lifted again before the caller looks at the flag
    // would otherwise read as a genuine pathing failure.
    public boolean abortedByCaller = false;
    // The zones the last construct() planned against, already cleared of its start (see clearOf).
    private List<AvoidZone> plannedZones = Collections.emptyList();
    // construct() plans as if avoidZones were null - pathExistsWithoutZones()'s one check.
    private boolean ignoreZones = false;
    // Written by run() on the bot thread, read by zoneAbort() on the task thread.
    private volatile long lastZoneReplanMs = 0;
    private final ArrayDeque<Long> zoneReplanTimes = new ArrayDeque<>();

    // How often a walking step re-reads the zones, and the least time between two zone re-plans.
    private static final long ZONE_CHECK_MS = 200;
    private static final long ZONE_REPLAN_MIN_MS = 1000;
    // More zone re-plans than this within ZONE_STORM_WINDOW_MS means no safe path - an animal pacing across every new one.
    private static final int ZONE_STORM_MAX = 8;
    private static final long ZONE_STORM_WINDOW_MS = 15000;
    // A zone the walk starts inside is cut this far short of the start, so the start cell stays free and a path can only lead away.
    private static final double ZONE_START_CLEARANCE = MCache.tilesz.x;
    // A step is only abandoned once a zone reaches this far into the rest of the path - planned paths skim zone edges at cell precision.
    private static final double ZONE_ABORT_SLACK = MCache.tilesz.x;

    // Opt-in (Forager): spots walks sharing this list stalled at - blocked like a small obstacle the grid can't see (a young
    // tree with no client hitbox), and appended to on every new stall (see noteStall).
    public List<Coord2d> learnedBlocks = null;
    // Opt-in: >= 0 treats cliffs and this many tiles around them as walls; -1 (the default) leaves cliffs walkable.
    public int blockCliffBuffer = -1;
    // With learnedBlocks: stalls allowed in one run() before giving up, instead of bumping the same obstacle until a guard fires.
    public int maxStalls = 3;
    private int stalls = 0;
    // A stall spot is blocked this far ahead of where the character stopped (capped at the rest of that step), this wide.
    private static final double STALL_BLOCK_AHEAD = 7;
    private static final double STALL_BLOCK_R = MCache.tilesz.x / 2;

    // Cart towing (see nurgling.actions.cart.CartTow). Read at run() start - the hauler's tow, or a towed cart trailing
    // the character when carts are allowed; null whenever there is neither, and then none of the cart code below runs:
    // the walk is exactly what it always was.
    private nurgling.actions.cart.CartTow cartTow = null;
    // Riding a horse (see nurgling.actions.mount.HorseRide), read at run() start; null on foot.
    private nurgling.actions.mount.HorseRide horseRide = null;
    // Riding: the placement ghost as given, while `dummy` is the grown one the approach is planned around.
    private Gob horseDummyOriginal = null;
    // Riding: the approach is planned around a grown ghost (of something being placed, or of the object walked to).
    private boolean horseGrown = false;
    // How much clearance (cart or horse) this run plans with: steps down when a level finds no path (see AgentClearance).
    private int cartLevel = 0;
    private int cartSnags = 0;
    private static final int MAX_CART_SNAGS = 3;
    // Steps whose click was swallowed (the character never moved), re-clicked by re-planning; see CartTow.SnagWatch.stuck().
    private int cartStuck = 0;
    private static final int MAX_CART_STUCK = 5;
    // Re-plans in a row that started where the last one did; see the check at the top of run()'s loop.
    private int cartNoProgress = 0;
    private Coord2d cartLastStart = null;
    private static final int MAX_CART_NO_PROGRESS = 6;

    /** A no-walk capsule: every point within r of the segment a-b (a plain circle when a == b); label names it in logs. */
    public static final class AvoidZone {
        public final Coord2d a, b;
        public final double r;
        public final String label;

        public AvoidZone(Coord2d a, Coord2d b, double r, String label) {
            this.a = a;
            this.b = b;
            this.r = r;
            this.label = label;
        }

        public boolean contains(Coord2d p) {
            return dist(p) < r;
        }

        public static boolean anyContains(List<AvoidZone> zones, Coord2d p) {
            for (AvoidZone z : zones) {
                if (z.contains(p)) return true;
            }
            return false;
        }

        /** Distance from p to the zone's core segment. */
        public double dist(Coord2d p) {
            return pointToSegment(p, a, b);
        }

        /** Closest approach between segment p-q and the zone's core segment. */
        public double dist(Coord2d p, Coord2d q) {
            if (segmentsCross(p, q, a, b)) return 0;
            return Math.min(Math.min(pointToSegment(p, a, b), pointToSegment(q, a, b)),
                    Math.min(pointToSegment(a, p, q), pointToSegment(b, p, q)));
        }

        /** p moved straight away from the zone's core to margin outside its edge (sideways across the core's heading if p sits on it). */
        public Coord2d pushOut(Coord2d p, double margin) {
            Coord2d c = closestOnSegment(p, a, b);
            Coord2d away = p.sub(c);
            if (away.abs() < 0.01) {
                Coord2d ab = b.sub(a);
                away = (ab.abs() < 0.01) ? new Coord2d(1, 0) : new Coord2d(-ab.y, ab.x);
            }
            return c.add(away.norm(r + margin));
        }

        private static Coord2d closestOnSegment(Coord2d p, Coord2d s, Coord2d e) {
            Coord2d se = e.sub(s);
            double lenSq = se.x * se.x + se.y * se.y;
            if (lenSq < 1e-9) return s;
            double t = Math.max(0, Math.min(1, ((p.x - s.x) * se.x + (p.y - s.y) * se.y) / lenSq));
            return s.add(se.mul(t));
        }

        private static double pointToSegment(Coord2d p, Coord2d s, Coord2d e) {
            return p.dist(closestOnSegment(p, s, e));
        }

        private static boolean segmentsCross(Coord2d p, Coord2d q, Coord2d s, Coord2d e) {
            double d1 = cross(s, e, p), d2 = cross(s, e, q), d3 = cross(p, q, s), d4 = cross(p, q, e);
            return ((d1 > 0) != (d2 > 0)) && ((d3 > 0) != (d4 > 0));
        }

        private static double cross(Coord2d o, Coord2d u, Coord2d v) {
            return (u.x - o.x) * (v.y - o.y) - (u.y - o.y) * (v.x - o.x);
        }
    }



    public enum Mode
    {
        NEAREST,
        Y_MAX,
        Y_MIN,
        X_MAX,
        X_MIN,
    }

    public PathFinder(Coord2d begin, Coord2d end) {
        this.begin = begin;
        this.end = end;
    }

    public PathFinder(Coord2d begin, Gob target) {
        this(target);
        this.begin = begin;
    }

    public PathFinder(Coord2d end) {
        this(NUtils.getGameUI().map.player().rc, end);
    }

    public PathFinder(Gob target) {
        this(target.rc);
        target_id = target.id;
        Gob targetg;
        if((targetg = Finder.findGob(target_id))!=null)
        {
            if(NParser.checkName(targetg.ngob.name,new NAlias("pow")))
            {
                badDir = targetg.a;
            }
        }
    }

    public void setMode(Mode mode) {
        this.mode = mode;
    }

    @Override
    public Results run(NGameUI gui) throws InterruptedException {
        blockedByAvoidZones = false;
        abortedByCaller = false;
        zoneReplanTimes.clear();
        stalls = 0;
        horseRide = nurgling.actions.mount.HorseRide.of(gui);
        // Riding to place something (the dummy is a ghost of it): plan the approach around the ghost grown by the
        // horse's extra length, so the horse stops with its body clear of the spot whichever way it faces.
        if (horseRide != null && dummy != null && !horseGrown && dummy.ngob != null && dummy.ngob.hitBox != null) {
            horseDummyOriginal = dummy;
            horseGrown = true;
            NHitBox hb = dummy.ngob.hitBox;
            double grow = nurgling.actions.mount.HorseRide.HALF_LENGTH - nurgling.pf.AgentClearance.BARE_HALF_WIDTH;
            dummy = NGob.getDummy(dummy.rc, dummy.a, new NHitBox(hb.begin.sub(grow, grow), hb.end.add(grow, grow)));
        }
        // Riding up to an object to use it: stop a little further off than on foot (HorseRide.APPROACH_GAP) and let the
        // click bring the horse in - a horse pressed right against a stockpile can't open it. Planned around the object
        // grown by that gap.
        if (horseRide != null && dummy == null && !horseGrown && target_id >= 0) {
            Gob t = Finder.findGob(target_id);
            if (t != null && t.ngob != null && t.ngob.hitBox != null) {
                horseGrown = true;
                NHitBox hb = t.ngob.hitBox;
                double grow = nurgling.actions.mount.HorseRide.APPROACH_GAP;
                dummy = NGob.getDummy(t.rc, t.a, new NHitBox(hb.begin.sub(grow, grow), hb.end.add(grow, grow)));
            }
        }
        cartTow = nurgling.actions.cart.CartTow.of(gui);
        if (cartTow == null)
            cartTow = nurgling.actions.cart.CartTow.detect(gui);
        cartLevel = 0;
        cartSnags = 0;
        cartStuck = 0;
        cartNoProgress = 0;
        cartLastStart = null;
        while (true) {
            if (aborted()) {
                return abortWalk(gui);
            }
            // Towing or riding: re-planning again and again without the character getting anywhere is a loop, not a walk.
            if (cartTow != null || horseRide != null) {
                Gob me = gui.map.player();
                if (me != null && cartLastStart != null && me.rc.dist(cartLastStart) < 1) {
                    if (++cartNoProgress > MAX_CART_NO_PROGRESS) {
                        System.out.println(agentTag() + " " + cartNoProgress + " re-plans from " + fmt(me.rc) + " without moving - giving up");
                        return Results.ERROR("Cart walk made no progress");
                    }
                } else {
                    cartNoProgress = 0;
                }
                cartLastStart = (me != null) ? me.rc : null;
            }
            LinkedList<Graph.Vertex> path = construct();

            if (path != null) {
                boolean needRestart = false;
                // Every corner in world coordinates, so each step's zone check can see the rest of the path.
                List<Coord2d> corners = new ArrayList<>();
                for (Graph.Vertex v : path)
                    corners.add(Utils.pfGridToWorld(v.pos));
                logPlan(corners);
                // Towing: corners to carry on past before turning, so the trailing cart clears them (see CartTow.planOvershoots).
                nurgling.actions.cart.CartTow.Overshoots cartOvershoots = (cartTow != null) ? cartTow.planOvershoots(gui, pfmap, begin, corners) : null;
                int step = 0;
//                NUtils.getGameUI().msg(Utils.pfGridToWorld(path.getLast().pos).toString());
                //TODO syntetic points
                for (Graph.Vertex vert : path) {
                    if (cartTow != null && cartTow.cameOff(gui))
                        return cartLost(gui);
                    Coord2d targetCoord = Utils.pfGridToWorld(vert.pos);
                    // Towing: after an overshoot, this corner moves over so the turn runs parallel (never the last one).
                    if (cartOvershoots != null && cartOvershoots.shifted.containsKey(step))
                        targetCoord = cartOvershoots.shifted.get(step);

                    if(vert == path.getLast() && isHardMode || dummy!=null) {
                        Coord2d tcord = dummy != null ? dummy.rc : Finder.findGob(target_id).rc;
                        if (Math.abs(targetCoord.x - tcord.x) < 4) {
                            targetCoord.x = tcord.x;
                            targetCoord.y += tcord.y - targetCoord.y > 0 ? -2 : 2;
                        }
                        if (Math.abs(targetCoord.y - tcord.y) < 4) {
                            targetCoord.y = tcord.y;
                            targetCoord.x += tcord.x - targetCoord.x > 0 ? -2 : 2;
                        }
                    }

                    BooleanSupplier stepAbort = both(abort,
                            (avoidZones != null) ? zoneAbort(gui, corners.subList(step, corners.size())) : null);
                    nurgling.actions.cart.CartTow.SnagWatch cartSnag = null;
                    if (cartTow != null) {
                        cartSnag = cartTow.snagWatcher(gui, cartSnags < MAX_CART_SNAGS);
                        stepAbort = both(stepAbort, cartSnag);
                    }
                    nurgling.actions.mount.StepStuckWatch horseStuck = null;
                    if (horseRide != null && cartTow == null) {
                        horseStuck = new nurgling.actions.mount.StepStuckWatch(gui);
                        stepAbort = both(stepAbort, horseStuck);
                    }
                    GoTo go = (stepAbort != null) ? new GoTo(targetCoord, stepAbort) : new GoTo(targetCoord);
                    step++;
                    if (!go.run(gui).IsSuccess()) {
                        // Asked to stop (paused/cancelled): halt here instead of re-planning and walking on.
                        if (aborted()) {
                            return abortWalk(gui);
                        }
                        // Riding: the horse's body can't always put the rider on the exact point (next to a wall or a
                        // chest). Within its half-length counts as there; otherwise say where it stopped, and re-plan.
                        if (horseRide != null) {
                            Gob me = gui.map.player();
                            boolean stuck = horseStuck != null && horseStuck.stuck();
                            if (me != null && (!go.aborted() || stuck) && me.rc.dist(targetCoord) <= nurgling.actions.mount.HorseRide.REACH)
                                continue;
                            if (stuck) {
                                if (++cartStuck > MAX_CART_STUCK)
                                    return Results.ERROR("Horse won't move");
                                stopHere(gui);
                                this.begin = me != null ? me.rc : this.begin;
                                needRestart = true;
                                break;
                            }
                        }
                        // Towing: the hauler's cart came off, or a cart is about to (stop before the rope breaks, re-plan around it).
                        if (cartTow != null) {
                            if (cartTow.cameOff(gui))
                                return cartLost(gui);
                            if (cartSnag != null && cartSnag.fired()) {
                                cartSnags++;
                                stopHere(gui);
                                this.begin = gui.map.player().rc;
                                needRestart = true;
                                break;
                            }
                            if (cartSnag != null && cartSnag.stuck()) {
                                if (++cartStuck > MAX_CART_STUCK)
                                    return Results.ERROR("Character won't move");
                                this.begin = gui.map.player().rc;
                                needRestart = true;
                                break;
                            }
                        }
                        // A zone moved onto the path: re-plan from here, unless that keeps happening.
                        if (go.aborted() && zoneReplanStorm())
                            return zoneBlocked(gui, "Dangerous animals keep crossing the path");
                        // Otherwise the character stopped short on something: learn the spot and re-plan around it, up to a point.
                        if (!go.aborted() && learnedBlocks != null && noteStall(gui, targetCoord)) {
                            stopHere(gui);
                            System.out.println("[PathFinder stall] giving up on this walk after " + stalls + " stalls");
                            return Results.ERROR("Stuck: gave up after " + stalls + " stalls");
                        }
                        this.begin = gui.map.player().rc;
                        needRestart = true;
                        break;
                    }
                    // Towing: carry on past this corner before turning, so the cart has left the gap behind it first.
                    Coord2d cartOver = (cartOvershoots != null) ? cartOvershoots.past.get(step - 1) : null;
                    if (cartOver != null) {
                        System.out.println("[Cart] carrying on past " + fmt(targetCoord) + " to " + fmt(cartOver));
                        nurgling.actions.cart.CartTow.SnagWatch overSnag = cartTow.snagWatcher(gui, cartSnags < MAX_CART_SNAGS);
                        if (!new GoTo(cartOver, both(abort, overSnag)).run(gui).IsSuccess()) {
                            if (aborted())
                                return abortWalk(gui);
                            if (cartTow.cameOff(gui))
                                return cartLost(gui);
                            if (overSnag.fired()) {
                                cartSnags++;
                                stopHere(gui);
                                this.begin = gui.map.player().rc;
                                needRestart = true;
                                break;
                            }
                            // Couldn't get past the corner after all (the map said there was room): just turn here.
                            // Re-planning would plan the same overshoot again and loop.
                            System.out.println("[Cart] couldn't carry on past " + fmt(targetCoord) + ", turning here");
                        }
                    }
                }
                if (!needRestart && cartTow != null && cartTow.cameOff(gui))
                    return cartLost(gui);
                if (!needRestart)
                    return Results.SUCCESS();
            } else {
                if (dn) {
//                    if(start_pos == end_poses.get(0) && NUtils.player().rc.dist(Utils.pfGridToWorld(pfmap.cells[start_pos]))
                    return Results.SUCCESS();
                }
                // Towing or riding: no path with this much clearance - plan again with less (the last level is a bare character).
                if ((cartTow != null || horseRide != null) && cartLevel < nurgling.pf.AgentClearance.LEVELS - 1) {
                    cartLevel++;
                    pfmap = null;
                    System.out.println(agentTag() + " no path at clearance level " + (cartLevel - 1) + " " + fmt(begin) + " -> " + fmt(end)
                            + ", trying level " + cartLevel);
                    continue;
                }
                // Riding: no way to stand clear of the spot - approach it as on foot instead (no ghost for an object).
                if (horseGrown && dummy != horseDummyOriginal) {
                    dummy = horseDummyOriginal;
                    cartLevel = 0;
                    pfmap = null;
                    continue;
                }
                if (!plannedZones.isEmpty() && pathExistsWithoutZones())
                    return zoneBlocked(gui, "No safe path around dangerous animals");
                if (waterMode && pfmap != null && start_pos != null && end_pos != null) {
                    NPFMap.Cell[][] cells = pfmap.getCells();
                    StringBuilder msg = new StringBuilder("Forager debug: water-mode path failed - size=" + pfmap.size + " lastMul=" + pfmap.lastMul + " ");
                    if (start_pos.x >= 0 && start_pos.x < pfmap.size && start_pos.y >= 0 && start_pos.y < pfmap.size) {
                        msg.append("start val=").append(cells[start_pos.x][start_pos.y].val)
                           .append(" content=").append(cells[start_pos.x][start_pos.y].content).append(" ");
                    } else {
                        msg.append("start OOB(").append(start_pos).append(") ");
                    }
                    if (end_pos.x >= 0 && end_pos.x < pfmap.size && end_pos.y >= 0 && end_pos.y < pfmap.size) {
                        msg.append("end val=").append(cells[end_pos.x][end_pos.y].val)
                           .append(" content=").append(cells[end_pos.x][end_pos.y].content);
                    } else {
                        msg.append("end OOB(").append(end_pos).append(")");
                    }
                    if (NUtils.getGameUI() != null) {
                        NUtils.getGameUI().msg(msg.toString());
                    }
                }
                return
                        Results.ERROR("Can't find path");

            }
        }
    }

    /** Log tag for the agent this walk plans for: a towed cart or a ridden horse. */
    private String agentTag() {
        return (cartTow != null) ? "[Cart]" : "[Horse]";
    }

    /** Hauler tow only: the tow bit cleared mid-walk. Stop rather than walk on alone; the hauler goes back for the cart. */
    private Results cartLost(NGameUI gui) {
        cartTow.lost = true;
        stopHere(gui);
        System.out.println("[Cart] cart came off while walking " + fmt(begin) + " -> " + fmt(end));
        return Results.ERROR("Cart came off");
    }

    /** Stops the character and ends the walk because {@link #abort} fired. */
    private Results abortWalk(NGameUI gui) {
        abortedByCaller = true;
        stopHere(gui);
        return Results.FAIL();
    }

    /** True while this walk's caller (if any) is asking it to stop - see {@link #abort}. */
    private boolean aborted() {
        return (abort != null) && abort.getAsBoolean();
    }

    /** Either check, whichever are present; null when neither is. */
    private static BooleanSupplier both(BooleanSupplier a, BooleanSupplier b) {
        if (a == null) return b;
        if (b == null) return a;
        return () -> a.getAsBoolean() || b.getAsBoolean();
    }

    /** A GoTo abort check: true once a freshly read zone reaches into the rest of the path (the player through `rest`) - polled
     *  every ZONE_CHECK_MS, and never within ZONE_REPLAN_MIN_MS of the last zone re-plan. Runs on the task thread. */
    private BooleanSupplier zoneAbort(NGameUI gui, List<Coord2d> rest) {
        long[] nextCheck = {0};
        return () -> {
            long now = System.currentTimeMillis();
            if (now < nextCheck[0] || now - lastZoneReplanMs < ZONE_REPLAN_MIN_MS)
                return false;
            nextCheck[0] = now + ZONE_CHECK_MS;
            Gob player = gui.map.player();
            if (player == null)
                return false;
            List<AvoidZone> zones = clearOf(avoidZones.get(), player.rc, false);
            Coord2d from = player.rc;
            for (Coord2d to : rest) {
                for (AvoidZone z : zones) {
                    double into = z.r - z.dist(from, to);
                    if (into > ZONE_ABORT_SLACK) {
                        System.out.println(String.format("[PathFinder zones] step abandoned at %s: %s (r=%.0f) now %.0f into the path",
                                fmt(player.rc), z.label, z.r, into));
                        return true;
                    }
                }
                from = to;
            }
            return false;
        };
    }

    /** Records one zone re-plan; true once there have been more than ZONE_STORM_MAX within ZONE_STORM_WINDOW_MS. */
    private boolean zoneReplanStorm() {
        long now = System.currentTimeMillis();
        lastZoneReplanMs = now;
        zoneReplanTimes.addLast(now);
        while (now - zoneReplanTimes.peekFirst() > ZONE_STORM_WINDOW_MS)
            zoneReplanTimes.removeFirst();
        return zoneReplanTimes.size() > ZONE_STORM_MAX;
    }

    /** Gives up on a walk avoidZones made impossible: stops the character where it is (it may still be heading for an abandoned step) and flags why. */
    private Results zoneBlocked(NGameUI gui, String why) {
        blockedByAvoidZones = true;
        stopHere(gui);
        Gob player = gui.map.player();
        System.out.println("[PathFinder zones] giving up" + (player != null ? " at " + fmt(player.rc) : "") + ": " + why);
        return Results.ERROR(why);
    }

    /** Whether this walk would have a path at all without avoidZones - tells "blocked by the zones" apart from an ordinary no-path. */
    private boolean pathExistsWithoutZones() throws InterruptedException {
        ignoreZones = true;
        try {
            pfmap = null;
            dn = false;
            boolean exists = construct(true) != null || dn;
            System.out.println("[PathFinder zones] no path " + fmt(begin) + " -> " + fmt(end) + " with zones; without them: "
                    + (exists ? "path exists" : "no path either"));
            return exists;
        } finally {
            ignoreZones = false;
        }
    }

    /** zones as seen from `from`: one `from` is already inside shrinks to ZONE_START_CLEARANCE short of it (or drops out), so a walk from there can only lead away. */
    private static List<AvoidZone> clearOf(List<AvoidZone> zones, Coord2d from, boolean log) {
        List<AvoidZone> res = new ArrayList<>(zones.size());
        for (AvoidZone z : zones) {
            double d = z.dist(from);
            if (d >= z.r) {
                res.add(z);
                continue;
            }
            if (log)
                System.out.println(String.format("[PathFinder zones] start %s is inside %s (dist %.0f of r=%.0f) - planning keeps >= %.0f from it",
                        fmt(from), z.label, d, z.r, Math.max(0, d - ZONE_START_CLEARANCE)));
            if (d > ZONE_START_CLEARANCE)
                res.add(new AvoidZone(z.a, z.b, d - ZONE_START_CLEARANCE, z.label));
        }
        return res;
    }

    /** Testing aid: one line per planned walk with zones - how close the path comes to each zone's edge (negative = it cuts in). */
    private void logPlan(List<Coord2d> corners) {
        if (plannedZones.isEmpty())
            return;
        StringBuilder sb = new StringBuilder(String.format("[PathFinder zones] plan %s -> %s, %d corners:", fmt(begin), fmt(end), corners.size()));
        for (AvoidZone z : plannedZones) {
            double closest = Double.MAX_VALUE;
            Coord2d from = begin;
            for (Coord2d to : corners) {
                closest = Math.min(closest, z.dist(from, to));
                from = to;
            }
            sb.append(String.format(" %s r=%.0f clearance=%+.0f", z.label, z.r, closest - z.r));
        }
        System.out.println(sb);
    }

    private static String fmt(Coord2d c) {
        return String.format("(%.0f,%.0f)", c.x, c.y);
    }

    /** Blocks every free grid cell inside a planned zone or within STALL_BLOCK_R of a learned stall spot, so the graph search routes around them. */
    private void blockAvoided() {
        boolean zones = !plannedZones.isEmpty();
        boolean learned = learnedBlocks != null && !learnedBlocks.isEmpty();
        if (!zones && !learned)
            return;
        NPFMap.Cell[][] cells = pfmap.getCells();
        for (int i = 0; i < pfmap.size; i++) {
            for (int j = 0; j < pfmap.size; j++) {
                NPFMap.Cell cell = cells[i][j];
                if (cell.val != 0)
                    continue;
                Coord2d w = Utils.pfGridToWorld(cell.pos);
                if ((zones && AvoidZone.anyContains(plannedZones, w)) || (learned && nearLearnedBlock(w)))
                    cell.val = 1;
            }
        }
    }

    private boolean nearLearnedBlock(Coord2d w) {
        for (Coord2d spot : learnedBlocks) {
            if (w.dist(spot) < STALL_BLOCK_R)
                return true;
        }
        return false;
    }

    /** A step that stopped short without a zone abort ran into something the grid can't see (e.g. a young tree with no client
     *  hitbox): block a spot just ahead, for this and every later walk sharing learnedBlocks. True once maxStalls is reached. */
    private boolean noteStall(NGameUI gui, Coord2d stepTarget) {
        Gob player = gui.map.player();
        if (player == null)
            return false;
        double shortfall = player.rc.dist(stepTarget);
        Coord2d spot = (shortfall > 0.01)
                ? player.rc.add(stepTarget.sub(player.rc).norm(Math.min(STALL_BLOCK_AHEAD, shortfall)))
                : player.rc;
        learnedBlocks.add(spot);
        stalls++;
        System.out.println(String.format("[PathFinder stall] %d/%d: stopped at %s, %.0f short of %s - blocking %s. Nearby: %s",
                stalls, maxStalls, fmt(player.rc), shortfall, fmt(stepTarget), fmt(spot), describeGobsNear(gui, spot)));
        return stalls >= maxStalls;
    }

    /** Testing aid: what's within a tile and a half of p - resource name, distance, and whether the client gave it a hitbox. */
    private static String describeGobsNear(NGameUI gui, Coord2d p) {
        StringBuilder sb = new StringBuilder();
        synchronized (gui.ui.sess.glob.oc) {
            for (Gob g : gui.ui.sess.glob.oc) {
                if (g.id == gui.map.plgob || g instanceof OCache.Virtual || g.ngob == null || g.ngob.name == null)
                    continue;
                double d = g.rc.dist(p);
                if (d <= MCache.tilesz.x * 1.5)
                    sb.append(String.format("%s#%d d=%.0f hitbox=%s; ", g.ngob.name, g.id, d, g.ngob.hitBox != null ? "yes" : "NO"));
            }
        }
        return sb.length() > 0 ? sb.toString() : "nothing";
    }

    /** Stops the character where it stands - it may still be heading for an abandoned step. */
    public static void stopHere(NGameUI gui) {
        Gob player = gui.map.player();
        if (player != null)
            gui.map.wdgmsg("click", Coord.z, player.rc.floor(OCache.posres), 1, 0);
    }

    public LinkedList<Graph.Vertex> construct() throws InterruptedException {
        return construct(false);
    }

    public LinkedList<Graph.Vertex> construct(boolean test) throws InterruptedException {
        stats.reset();
        stats.fast = (fastSearch != null) ? fastSearch : Boolean.TRUE.equals(NConfig.get(NConfig.Key.pfFast));
        stats.shadow = (shadowSearch != null) ? shadowSearch : Boolean.TRUE.equals(NConfig.get(NConfig.Key.pfShadow));
        long t0 = System.nanoTime();
        LinkedList<Graph.Vertex> res = constructTimed(test);
        stats.totalNs = System.nanoTime() - t0;
        stats.found = res != null;
        boolean differs = stats.different + stats.gridsDifferent + stats.smoothDifferent > 0;
        if (stats.compared > 0 && (shadowSearch == null || differs))
            System.out.println(String.format("[PF shadow] %s  search classic %.2f ms, fast %.2f ms  grid %dx%d  ends %d  mul %d  (session: %d compared, %d searches, %d grids, %d smoothings different)",
                    differs ? "DIFFERENT" : "same", PfStats.ms(stats.classicNs), PfStats.ms(stats.fastNs), stats.side, stats.side,
                    stats.ends, stats.muls, PfStats.shadowCompared.get(), PfStats.shadowDifferent.get(),
                    PfStats.shadowGridsDifferent.get(), PfStats.shadowSmoothDifferent.get()));
        return res;
    }

    private LinkedList<Graph.Vertex> constructTimed(boolean test) throws InterruptedException {
        LinkedList<Graph.Vertex> path = new LinkedList<>();
        plannedZones = (avoidZones != null && !ignoreZones) ? clearOf(avoidZones.get(), begin, true) : Collections.emptyList();
        // A target inside a zone can't be reached without entering it - nothing to plan.
        for (AvoidZone z : plannedZones) {
            if (z.contains(end)) {
                System.out.println(String.format("[PathFinder zones] target %s is inside %s (dist %.0f of r=%.0f) - no path",
                        fmt(end), z.label, z.dist(end), z.r));
                return null;
            }
        }
        int mul = 1;
        while (path.isEmpty() && mul < 200) {
            if(pfmap!=null && pfmap.lastMul)
                return null;
            long tBuild = System.nanoTime();
            stats.muls = mul;
            pfmap = new NPFMap(begin, end, mul);
            stats.allocNs += System.nanoTime() - tBuild;
            pfmap.getBegin();
            pfmap.getEnd();
            if(pfmap.bad) {
                // With zones in play, a grid too big to build means no way around them - not a reason to kill the bot.
                if (test || !plannedZones.isEmpty()) {
                    if (!plannedZones.isEmpty())
                        System.out.println("[PathFinder zones] grid too big to plan around the zones (mul=" + mul + ")");
                    return null;
                } else {
                    NUtils.getGameUI().error("Unable to build grid of required size");
                    throw new InterruptedException();
                }
            }
            pfmap.waterMode = waterMode;
            pfmap.gatesAlwaysClosed = gatesAlwaysClosed;
            pfmap.cliffBuffer = blockCliffBuffer;
            pfmap.fastBuild = stats.fast;
            pfmap.build();
            stats.gobNs += pfmap.gobNs;
            stats.tileNs += pfmap.tileNs;
            if (stats.shadow)
                compareGrids(mul);
            blockAvoided();
            CellsArray dca = null;
            if (dummy != null)
                dca = pfmap.addGob(dummy);
            stats.buildNs += System.nanoTime() - tBuild;
            long tPrep = System.nanoTime();

            start_pos = Utils.toPfGrid(begin).sub(pfmap.getBegin());
            end_pos = Utils.toPfGrid(end).sub(pfmap.getBegin());
            // Находим свободные начальные и конечные точки

            if (!fixStartEnd(test)) {
//                dn = true; //start == end
                return null;
            }

            // Towing: grow obstacles by the cart's extra clearance (after the approach cells are marked, so they stay).
            if (cartTow != null)
                cartTow.dilate(pfmap, start_pos, end_pos, cartLevel);
            else if (horseRide != null)
                horseRide.dilate(pfmap, start_pos, end_pos, cartLevel);

            if (dca != null)
                pfmap.setCellArray(dca);
            if(!test)
                NPFMap.print(pfmap.getSize(), pfmap.getCells());
            stats.prepNs += System.nanoTime() - tPrep;
            stats.side = pfmap.getSize();
            stats.ends = (pfmap.getCells()[end_pos.x][end_pos.y].val == 7) ? 1 : (end_poses != null ? end_poses.size() : 0);

            // isAvailable in fast mode: whether a path exists is all it asks
            if (stats.fast && reachOnly && !stats.shadow) {
                long tReach = System.nanoTime();
                boolean ok = goalReachable();
                stats.searchNs += System.nanoTime() - tReach;
                if (ok)
                    return path;
                if (stopGrowing())
                    return null;
                mul++;
                continue;
            }

            // The classic search (Graph), the fast one (FastSearch, same paths), or both compared (shadow).
            long tSearch = System.nanoTime();
            LinkedList<Graph.Vertex> classicPath = null;
            int classicLen = Integer.MAX_VALUE;
            if (!stats.fast || stats.shadow) {
                Graph res = null;
                if (pfmap.getCells()[end_pos.x][end_pos.y].val == 7) {
                    Thread th = new Thread(res = new Graph(pfmap, start_pos, end_pos));
                    th.start();
                    th.join();
                } else {
                    switch (mode) {
                        case NEAREST:
                        {
                            LinkedList<Graph> graphs = new LinkedList<>();
                            for (Coord ep : end_poses) {
                                graphs.add(new Graph(pfmap, start_pos, ep));
                            }
                            LinkedList<Thread> threads = new LinkedList<>();
                            for (Graph graph : graphs) {
                                Thread th;
                                threads.add(th = new Thread(graph));
                                th.start();
                            }
                            for (Thread t : threads) {
                                t.join();
                            }

                            graphs.sort(new Comparator<Graph>() {
                                @Override
                                public int compare(Graph o1, Graph o2) {
                                    return (Integer.compare(o1.getPathLen(), o2.getPathLen()));
                                }
                            });
                            if (!graphs.isEmpty())
                                res = graphs.get(0);
                            break;
                        }
                        case Y_MAX:
                        case Y_MIN:
                        case X_MAX:
                        case X_MIN:
                        {

                            Comparator comp = new Comparator<Coord>() {
                                @Override
                                public int compare(Coord o1, Coord o2) {
                                    Coord2d t01 = Utils.pfGridToWorld(pfmap.cells[o1.x][o1.y].pos);
                                    Coord2d t02 = Utils.pfGridToWorld(pfmap.cells[o2.x][o2.y].pos);
                                    switch (mode)
                                    {
                                        case Y_MAX:
                                            return Double.compare(t02.y, t01.y);
                                        case Y_MIN:
                                            return Double.compare(t01.y, t02.y);
                                        case X_MAX:
                                            return Double.compare(t02.x, t01.x);
                                        case X_MIN:
                                            return Double.compare(t01.x, t02.x);
                                    }
                                    return 0;
                                }
                            };

                            end_poses.sort(comp);
                            Thread th = new Thread(res = new Graph(pfmap, start_pos, end_poses.get(0)));
                            th.start();
                            th.join();
                        }
                    }
                }
    //                for (Graph g: graphs)
    //                {
    //                    NPFMap.print(pfmap.getSize(), g.getVert());
    //                }


                if (res != null) {
                    classicPath = res.path;
                    classicLen = res.getPathLen();
                }
                stats.classicNs += System.nanoTime() - tSearch;
            }
            FastSearch.Result fastRes = null;
            if (stats.fast || stats.shadow) {
                long tFast = System.nanoTime();
                fastRes = fastSearch();
                stats.fastNs += System.nanoTime() - tFast;
            }
            if (stats.shadow)
                compareSearches(classicPath, classicLen, fastRes);
            LinkedList<Graph.Vertex> found = stats.fast ? ((fastRes != null) ? fastRes.path : null) : classicPath;
            stats.searchNs += System.nanoTime() - tSearch;

            if (found != null) {
                long tSmooth = System.nanoTime();
                if (!isDynamic) {
                    LinkedList<Graph.Vertex> copy = stats.shadow ? new LinkedList<>(found) : null;
                    path = stats.fast ? FastSmooth.getPath(pfmap, found) : getPath(pfmap, found);
                    if (stats.shadow)
                        compareSmoothing(path, stats.fast ? getPath(pfmap, copy) : FastSmooth.getPath(pfmap, copy));
                } else
                    path = found;
                stats.smoothNs += System.nanoTime() - tSmooth;
//                NPFMap.print(pfmap.getSize(), res.getVert());
                if (!path.isEmpty()) {
                    return path;
                }
            }
            if (stats.fast && stopGrowing())
                return null;
            mul++;
        }
        return null;
    }

    /** FastSearch over the map as the classic search would see it: the same goal (or goals) chosen the same way. */
    private FastSearch.Result fastSearch() throws InterruptedException {
        FastSearch fs = lastFast = new FastSearch(pfmap, start_pos);
        FastSearch.Result r;
        lastGoalFixed = pfmap.getCells()[end_pos.x][end_pos.y].val == 7;
        if (lastGoalFixed) {
            r = fs.single(end_pos);
        } else if (mode == Mode.NEAREST) {
            r = fs.nearest(end_poses);
        } else {
            sortAxis();
            r = fs.single(end_poses.get(0));
        }
        stats.explored += fs.explored;
        stats.searches += fs.searches;
        return r;
    }

    /** Whether fastSearch() would find a path, without searching: the goal it would search for is reachable. */
    private boolean goalReachable() throws InterruptedException {
        FastSearch fs = lastFast = new FastSearch(pfmap, start_pos);
        boolean ok;
        lastGoalFixed = pfmap.getCells()[end_pos.x][end_pos.y].val == 7;
        if (lastGoalFixed) {
            ok = fs.anyReachable(Collections.singletonList(end_pos));
        } else if (mode == Mode.NEAREST) {
            ok = fs.anyReachable(end_poses);
        } else {
            sortAxis();
            ok = fs.anyReachable(Collections.singletonList(end_poses.get(0)));
        }
        stats.explored += fs.explored;
        stats.searches += fs.searches;
        return ok;
    }

    /**
     * After a grid found no path: whether a bigger one can't either, because the start is walled in away from the
     * grid's edge, or the one goal cell is. Not with a cart or a horse, whose clearance grows from the grid's border
     * ring too.
     */
    private boolean stopGrowing() {
        if (!earlyStop || cartTow != null || horseRide != null || lastFast == null)
            return false;
        if (!(lastGoalFixed && lastFast.goalEnclosed()) && !lastFast.enclosed())
            return false;
        stats.earlyStop = true;
        return true;
    }

    /** Shadow mode: builds this grid again the other way (fast or classic build) and counts the cells that differ. */
    private void compareGrids(int mul) {
        NPFMap other = new NPFMap(begin, end, mul);
        other.waterMode = waterMode;
        other.gatesAlwaysClosed = gatesAlwaysClosed;
        other.cliffBuffer = blockCliffBuffer;
        other.fastBuild = !pfmap.fastBuild;
        other.build();
        stats.gridsCompared++;
        int diff = 0;
        String first = null;
        if (other.getSize() != pfmap.getSize() || !other.getBegin().equals(pfmap.getBegin())) {
            diff = -1;
            first = "grid " + other.getSize() + " at " + other.getBegin() + " vs " + pfmap.getSize() + " at " + pfmap.getBegin();
        } else {
            NPFMap.Cell[][] a = pfmap.getCells(), b = other.getCells();
            for (int i = 0; i < a.length; i++)
                for (int j = 0; j < a.length; j++)
                    if (a[i][j].val != b[i][j].val || !a[i][j].content.equals(b[i][j].content)) {
                        if (diff++ == 0)
                            first = "cell " + i + "," + j + ": " + a[i][j].val + " " + a[i][j].content + " vs " + b[i][j].val + " " + b[i][j].content;
                    }
        }
        if (diff != 0) {
            stats.gridsDifferent++;
            PfStats.shadowGridsDifferent.incrementAndGet();
            System.out.println("[PF shadow] grid DIFFERENT (" + (pfmap.fastBuild ? "fast" : "classic") + " build vs the other): "
                    + (diff < 0 ? "" : diff + " cells, first ") + first);
        }
    }

    /** The classic search's order of the end cells for the axis modes (a stable sort: sorting again changes nothing). */
    private void sortAxis() {
        end_poses.sort((Coord o1, Coord o2) -> {
                Coord2d t01 = Utils.pfGridToWorld(pfmap.cells[o1.x][o1.y].pos);
                Coord2d t02 = Utils.pfGridToWorld(pfmap.cells[o2.x][o2.y].pos);
                switch (mode) {
                    case Y_MAX:
                        return Double.compare(t02.y, t01.y);
                    case Y_MIN:
                        return Double.compare(t01.y, t02.y);
                    case X_MAX:
                        return Double.compare(t02.x, t01.x);
                    case X_MIN:
                        return Double.compare(t01.x, t02.x);
                }
                return 0;
            });
    }

    /** Shadow mode: whether both smoothers kept the same corners. */
    private void compareSmoothing(List<Graph.Vertex> used, List<Graph.Vertex> other) {
        stats.smoothCompared++;
        boolean same = used.size() == other.size();
        for (int k = 0; same && k < used.size(); k++)
            same = used.get(k) == other.get(k);
        if (!same) {
            stats.smoothDifferent++;
            PfStats.shadowSmoothDifferent.incrementAndGet();
            System.out.println("[PF shadow] smoothing DIFFERENT from " + fmt(begin) + " to " + fmt(end)
                    + "\n  used:  " + cellsOf(used) + "\n  other: " + cellsOf(other));
        }
    }

    /** Shadow mode: whether both searches chose the same path; a difference is logged with both paths. */
    private void compareSearches(LinkedList<Graph.Vertex> classic, int classicLen, FastSearch.Result fast) {
        LinkedList<Graph.Vertex> fp = (fast != null) ? fast.path : null;
        int fl = (fast != null) ? fast.len : Integer.MAX_VALUE;
        boolean same = cellsOf(classic).equals(cellsOf(fp)) && (cellsOf(classic).isEmpty() || classicLen == fl);
        stats.compared++;
        PfStats.shadowCompared.incrementAndGet();
        if (!same) {
            stats.different++;
            PfStats.shadowDifferent.incrementAndGet();
            System.out.println("[PF shadow] DIFFERENT path from " + fmt(begin) + " to " + fmt(end) + " mode " + mode
                    + "\n  classic len " + classicLen + ": " + cellsOf(classic) + "\n  fast    len " + fl + ": " + cellsOf(fp));
        }
    }

    private static List<Coord> cellsOf(List<Graph.Vertex> path) {
        List<Coord> ret = new ArrayList<>();
        if (path != null)
            for (Graph.Vertex v : path)
                ret.add(Coord.of(v.i, v.j));
        return ret;
    }

    private boolean fixStartEnd(boolean test) {
        NPFMap.Cell[][] cells = pfmap.getCells();
        if(start_pos.x < pfmap.size && start_pos.y<pfmap.size && start_pos.x>=0 && start_pos.y>=0) {
            if (cells[start_pos.x][start_pos.y].val != 0) {
                // Already there only when the target is all that blocks the start cell. A cell the target shares with
                // other objects is a pocket between them (after opening the chest next door): the target can sit
                // diagonally behind a corner, and not walking hands the approach to the server's straight-line walk.
                if (target_id >= 0 && onlyGob(cells[start_pos.x][start_pos.y].content, target_id) && !test) {
                    dn = true;
                    return false;
                }
                ArrayList<Coord> st_poses = findFreeNear(start_pos, true);
                if (st_poses.isEmpty())
                    return false;
                if (cells[start_pos.x][start_pos.y].content.size() == 1 || (cells[start_pos.x][start_pos.y].content.size() == 2 && cells[start_pos.x][start_pos.y].content.contains((long) -1)))
                    for (Long id : cells[start_pos.x][start_pos.y].content) {
                        if (id != -1) {
                            gobInStartPos = Finder.findGob(id);
                        }
                    }
                start_pos = st_poses.get(0);
            }
            if (start_pos.equals(end_pos) && dummy == null) {
                dn = true;
                return false;
            }
            if (end_pos.x < pfmap.size && end_pos.y < pfmap.size && end_pos.x >= 0 && end_pos.y >= 0) {
                if (cells[end_pos.x][end_pos.y].val != 0) {
                    end_poses = findFreeNear(end_pos, false);
                    /* null, not empty: the target gob is no longer in the object cache, so there
                     * is nothing to stand next to. Callers already treat "no path" as a miss;
                     * falling through instead NPEs below and kills the whole bot thread. */
                    if (end_poses == null)
                        return false;
                    if (dummy != null || (isHardMode && target_id != -2 && Finder.findGob(target_id) != null)) {
                        Coord2d tcoord = (dummy != null) ? dummy.rc : Finder.findGob(target_id).rc;
                        ArrayList<Coord> best_poses = new ArrayList<>();
                        for (Coord coord : end_poses) {
                            Coord2d coord2d = Utils.pfGridToWorld(cells[coord.x][coord.y].pos);
                            if (coord2d.x + MCache.tileqsz.x > tcoord.x && coord2d.x - MCache.tileqsz.x < tcoord.x ||
                                    coord2d.y + MCache.tileqsz.y > tcoord.y && coord2d.y - MCache.tileqsz.y < tcoord.y)
                                best_poses.add(coord);
                        }
                        if (!best_poses.isEmpty())
                            end_poses = best_poses;
                    }

                    if (badDir != Double.MAX_VALUE && target_id > 0) {
                        Coord2d orientation = new Coord2d(1, 0).rot(badDir);
                        Coord2d tcoord = Finder.findGob(target_id).rc;
                        ArrayList<Coord> best_poses = new ArrayList<>();
                        for (Coord coord : end_poses) {
                            Coord2d coord2d = Utils.pfGridToWorld(cells[coord.x][coord.y].pos).sub(tcoord).norm();
                            if (coord2d.dot(orientation) >= -0.2)
                                best_poses.add(coord);
                            else
                                cells[coord.x][coord.y].val = 0;
                        }
                        end_poses = best_poses;
                    }
                    for (Coord coord : end_poses) {
                        if (start_pos.equals(coord) && dummy == null) {
                            dn = true;
                            return false;
                        }
                        cells[coord.x][coord.y].val = 7;
                    }

                } else {
                    cells[end_pos.x][end_pos.y].val = 7;
                }
            } else {
                return false;
            }
            return true;
        }
        return false;
    }

    private ArrayList<Coord> findFreeNear(Coord pos, boolean start) {
        if (!start) {
            if (target_id != -2) {
                Gob target = dummy;
                if (target == null) {
                    target = Finder.findGob(target_id);
                }
                if(target == null)
                    return null;
                CellsArray ca = target.ngob.getCA();
                ArrayList<Coord> res = findFreeNearByHB(ca, target_id, dummy, start);
                if (res == null || res.isEmpty()) {
                    // Target has no collision box of its own (e.g. a pick-gob like a mushroom
                    // rendered attached to a tree) - findFreeNearByHB only ever searches around a
                    // real hitbox, so with none it always comes back empty even though free tiles
                    // exist nearby (just outside whatever else - the tree - is actually blocking
                    // this cell). Fall back to scanning directly around the target's own position.
                    res = findFreeNearByPos(pos);
                }
                return res;
            }
        } else {
            if (pfmap.cells[pos.x][pos.y].val!=0 && pfmap.cells[pos.x][pos.y].val!=7) {
                ArrayList<Coord> targets = null;
                // Blocked by the terrain, not a gob (a coracle beached on a shore tile in water mode): no hitbox to step off, so start from the nearest free cell.
                if (pfmap.cells[pos.x][pos.y].content.isEmpty()) {
                    return nearestFreeCells(pos);
                }
                if(pfmap.cells[pos.x][pos.y].content.contains((long)-1)) {
                    CellsArray ca = dummy.ngob.getCA();
                    return findFreeNearByHB(ca, target_id, dummy, start);
                }
                else {
                    for (Long cand : pfmap.cells[pos.x][pos.y].content) {
                        CellsArray ca;
                        if (cand <= 0) {
                            ca = dummy.ngob.getCA();
                        } else {
                            Gob gcand = Finder.findGob(cand);
                            ca = gcand.ngob.getCA();
                        }
                        ArrayList<Coord> cords = findFreeNearByHB(ca, cand, dummy, start);
                        if (targets == null) {
                            targets = cords;
                        } else {
                            ArrayList<Coord> forRemove = new ArrayList<>();
                            for (Coord cord1 : targets) {
                                boolean found = false;
                                for (Coord coord2 : cords) {
                                    if (cord1.equals(coord2.x, coord2.y)) {
                                        found = true;
                                        break;
                                    }
                                }
                                if (!found)
                                    forRemove.add(cord1);
                            }
                            targets.removeAll(forRemove);
                        }
                    }
                }
                // No free cell borders every object around the start (wedged between three): step off to the free cell
                // nearest where the character stands instead of giving up with nothing walked.
                if (targets == null || targets.isEmpty()) {
                    ArrayList<Coord> near = nearestFreeCells(pos);
                    Coord2d at = begin;
                    near.sort(Comparator.comparingDouble(c -> Utils.pfGridToWorld(pfmap.cells[c.x][c.y].pos).dist(at)));
                    return near;
                }
                return targets;
            }
        }
        return new ArrayList<>(Arrays.asList(pos));
    }

    /** Whether every object in a cell's content is the gob with this id. */
    private static boolean onlyGob(List<Long> content, long id) {
        if (content.isEmpty())
            return false;
        for (long c : content)
            if (c != id)
                return false;
        return true;
    }

    private void checkAndAdd(Coord pos, ArrayList<Coord> coords, AtomicBoolean check) {
        //debug method
        if (pfmap.getCells()[pos.x][pos.y].val == 0) {
            pfmap.getCells()[pos.x][pos.y].val = 7;
            coords.add(pos);
        } else if (target_id != -2 && check != null) {
            if (!pfmap.getCells()[pos.x][pos.y].content.contains(target_id))
                check.set(false);
        }
    }

    public static ArrayList<Coord2d> getNearestHardPoints(Gob target) throws InterruptedException  {
        PathFinder pf = new PathFinder(target);
        pf.isHardMode = true;
        pf.earlyStop = false;
        pf.construct(true);
        ArrayList<Coord2d> res = new ArrayList<>();
        for(Coord ep : pf.end_poses)
        {
            Coord2d coord2d = Utils.pfGridToWorld(pf.pfmap.cells[ep.x][ep.y].pos);
            if(Math.abs(coord2d.x-target.rc.x)>Math.abs(coord2d.y-target.rc.y))
            {
                coord2d.y = target.rc.y;
            }
            else
            {
                coord2d.x = target.rc.x;
            }
            res.add(coord2d);
        }
        return res;
    }

    public static boolean isAvailable(Gob target) throws InterruptedException {
        if(NUtils.player() == null || target == null)
            return false;
        PathFinder pf = new PathFinder(target);
        pf.reachOnly = true;
        LinkedList<Graph.Vertex> res = pf.construct(true);
        return res != null || pf.dn;
    }

    /**
     * How far the player would walk to reach the target: 0 when already there, infinity when there
     * is no path. Never less than the straight-line distance, so callers can stop searching once
     * a candidate's straight line is longer than the best walk found so far.
     */
    public static double walkLength(Gob target) throws InterruptedException {
        Gob player = NUtils.player();
        if(player == null || target == null)
            return Double.POSITIVE_INFINITY;
        PathFinder pf = new PathFinder(target);
        LinkedList<Graph.Vertex> path = pf.construct(true);
        if(path == null)
            return pf.dn ? 0 : Double.POSITIVE_INFINITY;
        double len = 0;
        Coord2d at = player.rc;
        for(Graph.Vertex v : path) {
            Coord2d next = Utils.pfGridToWorld(v.pos);
            len += at.dist(next);
            at = next;
        }
        return len;
    }

    public static boolean isAvailable(Coord2d target) throws InterruptedException {
        if(NUtils.player() == null)
            return false;
        PathFinder pf = new PathFinder(target);
        pf.reachOnly = true;
        LinkedList<Graph.Vertex> res = pf.construct(true);
        return res != null || pf.dn;
    }

    public static boolean isAvailable(Gob target, boolean hardMode) throws InterruptedException {
        if(NUtils.player() == null || target == null)
            return false;
        PathFinder pf = new PathFinder(target);
        pf.reachOnly = true;
        pf.isHardMode = true;
        return pf.construct(true) != null;
    }

    public static boolean isAvailable(Coord2d begin, Coord2d target, boolean gatesAlwaysClosed) throws InterruptedException {
        if(NUtils.player() == null)
            return false;
        PathFinder pf = new PathFinder(begin, target);
        pf.reachOnly = true;
        pf.gatesAlwaysClosed = gatesAlwaysClosed;
        LinkedList<Graph.Vertex> res = pf.construct(true);
        return res != null || pf.dn;
    }

    public static boolean isAvailable(Coord2d begin, Gob target, boolean gatesAlwaysClosed) throws InterruptedException {
        if(NUtils.player() == null)
            return false;
        PathFinder pf = new PathFinder(begin, target);
        pf.reachOnly = true;
        pf.gatesAlwaysClosed = gatesAlwaysClosed;
        LinkedList<Graph.Vertex> res = pf.construct(true);
        return res != null || pf.dn;
    }

    /**
     * Get the cost (length) of path to the target coordinate.
     * @param target target coordinate
     * @return path cost, or -1 if unreachable
     */
    public static int getPathCost(Coord2d target) throws InterruptedException {
        if(NUtils.player() == null)
            return -1;
        PathFinder pf = new PathFinder(target);
        LinkedList<Graph.Vertex> res = pf.construct(true);
        if (res != null) {
            return res.size();
        }
        return pf.dn ? 0 : -1;
    }

    public PathFinder(Gob dummy, boolean virtual) {
        this(dummy);
        this.dummy = dummy;
        assert virtual;
    }


    private ArrayList<Coord> findFreeNearByHB(CellsArray ca, long target_id, Gob dummy, boolean isStart) {
        ArrayList<Coord> res = new ArrayList<>();
        if (ca != null) {
            for (int i = 0; i < ca.x_len; i++)
                for (int j = 0; j < ca.y_len; j++) {
                    int ii = i + ca.begin.x - pfmap.begin.x;
                    int jj = j + ca.begin.y - pfmap.begin.y;
                    Coord npfpos = new Coord(ii, jj);
                    if (ii > 0 && ii < pfmap.size && jj > 0 && jj < pfmap.size) {
                        if (ca.cells[i][j] != 0) {
                            for (int d = 0; d < 4; d++) {
                                Coord test_coord = npfpos.add(Coord.uecw[d]);
                                if (test_coord.x < pfmap.size && test_coord.x >= 0 && test_coord.y < pfmap.size && test_coord.y >= 0)
                                    if (pfmap.cells[test_coord.x][test_coord.y].val == 0 || pfmap.cells[test_coord.x][test_coord.y].val == 7) {
                                        if (isStart || pfmap.cells[npfpos.x][npfpos.y].content.size() == 1) {
                                            pfmap.getCells()[test_coord.x][test_coord.y].val = 7;
                                            res.add(test_coord);
                                        } else if (pfmap.cells[npfpos.x][npfpos.y].content.size() > 1) {
                                            // Multiple gobs share this tile - decide the nearest only after scanning all of them.
                                            Coord2d test2d_coord = Utils.pfGridToWorld(pfmap.cells[test_coord.x][test_coord.y].pos);
                                            double dst = 9000, testdst;
                                            long res_id = -2;
                                            for (long id : pfmap.cells[npfpos.x][npfpos.y].content) {
                                                if (id >= 0) {
                                                    Gob candGob = Finder.findGob(id);
                                                    if (candGob == null)
                                                        continue;
                                                    if ((testdst = candGob.rc.dist(test2d_coord)) < dst) {
                                                        res_id = id;
                                                        dst = testdst;
                                                    }
                                                } else {
                                                    if ((testdst = dummy.rc.dist(test2d_coord)) < dst) {
                                                        res_id = id;
                                                        dst = testdst;
                                                    }
                                                }
                                            }
                                            if (res_id == target_id) {
                                                pfmap.getCells()[test_coord.x][test_coord.y].val = 7;
                                                res.add(test_coord);
                                            }
                                        }
                                    }
                            }
                        }
                    }
                }
        }

        if(isStart) {
            Coord2d player = NUtils.player().rc;
            if(Finder.findGob(target_id)!=null) {
                Coord2d targerc = Finder.findGob(target_id).rc;
                Coord2d playerdir = player.sub(targerc).norm();


                Comparator comp = new Comparator<Coord>() {
                    @Override
                    public int compare(Coord o1, Coord o2) {
                        Coord2d t01 = Utils.pfGridToWorld(pfmap.cells[o1.x][o1.y].pos).sub(targerc).norm();
                        Coord2d t02 = Utils.pfGridToWorld(pfmap.cells[o2.x][o2.y].pos).sub(targerc).norm();

                        return Double.compare(t02.dot(playerdir), t01.dot(playerdir));
                    }
                };

                res.sort(comp);
            }
//            Gob target = (dummy==null|| target_id!=-1)?Finder.findGob(target_id):dummy;
//            System.out.println("+++++++++++++++++++++++");
//            System.out.println("Target" + ((target!=dummy)?target.ngob.name:"") + "rc" + target.rc.toString() + " id " + target.id);
//            System.out.println("targetrc " + targerc);
//            System.out.println("Player" + " rc " + player.toString());
//            for(Coord coord: res)
//            {
//                Coord2d pos = Utils.pfGridToWorld(pfmap.cells[coord.x][coord.y].pos);
//                System.out.println(pos.toString() + "|" + " cos " + pos.sub(targerc).norm().dot(playerdir));
//            }
        }

        return res;
    }

    /** Expanding-ring scan for the nearest free pfmap cell around pos, used as a fallback when the
     *  target has no collision box of its own for findFreeNearByHB to search around. */
    private ArrayList<Coord> findFreeNearByPos(Coord pos) {
        ArrayList<Coord> res = new ArrayList<>();
        for (int radius = 1; radius <= 20 && res.isEmpty(); radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dy = -radius; dy <= radius; dy++) {
                    if (Math.max(Math.abs(dx), Math.abs(dy)) != radius) continue;
                    Coord test = pos.add(dx, dy);
                    if (test.x >= 0 && test.x < pfmap.size && test.y >= 0 && test.y < pfmap.size) {
                        if (pfmap.cells[test.x][test.y].val == 0) {
                            pfmap.getCells()[test.x][test.y].val = 7;
                            res.add(test);
                        }
                    }
                }
            }
        }
        return res;
    }

    /** The free cells in the first ring around pos that has any - like findFreeNearByPos, but without marking them as end cells. */
    private ArrayList<Coord> nearestFreeCells(Coord pos) {
        ArrayList<Coord> res = new ArrayList<>();
        for (int radius = 1; radius <= 20 && res.isEmpty(); radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dy = -radius; dy <= radius; dy++) {
                    if (Math.max(Math.abs(dx), Math.abs(dy)) != radius) continue;
                    Coord test = pos.add(dx, dy);
                    if (test.x >= 0 && test.x < pfmap.size && test.y >= 0 && test.y < pfmap.size && pfmap.cells[test.x][test.y].val == 0) {
                        res.add(test);
                    }
                }
            }
        }
        return res;
    }

    public boolean getDNStatus() {
        return dn;
    }

    /**
     * Finds common approach points for two objects (e.g., workstation and barrel).
     * Returns approach points that are adjacent to BOTH objects.
     * 
     * @param gob1 First object (e.g., workstation)
     * @param gob2 Second object (e.g., barrel)
     * @return ArrayList of common approach points, or empty list if none found
     */
    public static ArrayList<Coord2d> findCommonApproachPoints(Gob gob1, Gob gob2) throws InterruptedException {
        ArrayList<Coord2d> result = new ArrayList<>();
        
        if (gob1 == null || gob2 == null) {
            NUtils.getGameUI().msg("findCommonApproachPoints: gob1 or gob2 is null");
            return result;
        }
        
        // Get approach points for both objects
        ArrayList<Coord2d> points1 = getNearestHardPoints(gob1);
        ArrayList<Coord2d> points2 = getNearestHardPoints(gob2);
        
        NUtils.getGameUI().msg("findCommonApproachPoints: gob1 has " + 
                (points1 != null ? points1.size() : 0) + " approach points, gob2 has " + 
                (points2 != null ? points2.size() : 0) + " approach points");
        
        if (points1 == null || points1.isEmpty() || points2 == null || points2.isEmpty()) {
            NUtils.getGameUI().msg("findCommonApproachPoints: One of the objects has no approach points");
            return result;
        }
        
        // Find common points (within tolerance)
        // Tolerance of 14 units to cover typical diagonal placement distances (~12-13 units)
        double tolerance = 14.0;
        for (Coord2d p1 : points1) {
            for (Coord2d p2 : points2) {
                double dist = p1.dist(p2);
                if (dist < tolerance) {
                    // Use the midpoint as the common point
                    Coord2d midpoint = new Coord2d((p1.x + p2.x) / 2, (p1.y + p2.y) / 2);
                    result.add(midpoint);
                    NUtils.getGameUI().msg("findCommonApproachPoints: Found common point at " + midpoint + 
                            " (p1=" + p1 + ", p2=" + p2 + ", dist=" + String.format("%.2f", dist) + ")");
                }
            }
        }
        
        if (result.isEmpty()) {
            NUtils.getGameUI().msg("findCommonApproachPoints: No common points found within tolerance " + tolerance);
            // Log some distances for debugging
            if (!points1.isEmpty() && !points2.isEmpty()) {
                double minDist = Double.MAX_VALUE;
                for (Coord2d p1 : points1) {
                    for (Coord2d p2 : points2) {
                        minDist = Math.min(minDist, p1.dist(p2));
                    }
                }
                NUtils.getGameUI().msg("findCommonApproachPoints: Minimum distance between approach points: " + 
                        String.format("%.2f", minDist));
            }
        }
        
        // Sort by distance to player
        Coord2d playerPos = NUtils.player().rc;
        result.sort((a, b) -> Double.compare(a.dist(playerPos), b.dist(playerPos)));
        
        return result;
    }
    
    /**
     * Finds the nearest common approach point for two objects.
     * This is useful when character needs to interact with both objects (e.g., crafting with barrel at workstation).
     * Applies hardMode alignment rule: aligns one coordinate (X or Y) with the workstation.
     * 
     * @param gob1 First object (workstation)
     * @param gob2 Second object (barrel)
     * @return Nearest common approach point with hardMode alignment applied, or null if none found
     */
    public static Coord2d findNearestCommonApproachPoint(Gob gob1, Gob gob2) throws InterruptedException {
        ArrayList<Coord2d> commonPoints = findCommonApproachPoints(gob1, gob2);
        if (commonPoints.isEmpty()) {
            return null;
        }
        
        // Use gob1 (workstation) as the reference for hardMode alignment
        Coord2d wsCoord = gob1.rc;
        
        for (Coord2d point : commonPoints) {
            // Apply hardMode rule: align one coordinate with workstation
            Coord2d alignedPoint = applyHardModeAlignment(point, wsCoord);
            
            NUtils.getGameUI().msg("findNearestCommonApproachPoint: Point " + point + 
                    " aligned to " + alignedPoint + " (hardMode rule applied)");
            
            return alignedPoint;
        }
        
        NUtils.getGameUI().msg("findNearestCommonApproachPoint: No common points found");
        return null;
    }
    
    /**
     * Apply hardMode alignment rule: replace one coordinate (X or Y) with the target's coordinate.
     * Replaces whichever coordinate is closer to the target.
     */
    private static Coord2d applyHardModeAlignment(Coord2d point, Coord2d targetCoord) {
        Coord2d result = new Coord2d(point.x, point.y);
        
        // Check which coordinate is closer to target - replace that one
        if (Math.abs(result.x - targetCoord.x) < Math.abs(result.y - targetCoord.y)) {
            // X is closer - replace X with target's X
            result.x = targetCoord.x;
        } else {
            // Y is closer - replace Y with target's Y
            result.y = targetCoord.y;
        }
        
        return result;
    }

//    boolean gridIsBiggerThanVisibleArea(NPFMap map) {
//            Utils.pfGridToWorld(map.getBegin())
//
//
//            int size = VISIBLE_AREA;
//            Coord2d a = new Coord2d(Math.min(begin.x, end.x), Math.min(begin.y, end.y));
//            Coord2d b = new Coord2d(Math.max(begin.x, end.x), Math.max(begin.y, end.y));
//            int dsize = Math.min(size, Math.max(8,((int) Math.ceil(b.dist(a) / MCache.tilehsz.x)) * mul));
//            return dsize == VISIBLE_AREA;
//    }
}

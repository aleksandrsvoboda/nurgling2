package nurgling.planning.walls;

import haven.Coord;
import haven.Coord2d;
import nurgling.planning.walls.WallKinds.Kind;
import nurgling.planning.walls.WallKinds.Piece;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * The shape of one wall kind's planned and standing pieces on the tile grid: the runs between
 * cornerposts, which of them are walls or gates, which are built, and what to build next.
 * <p>
 * A run is a straight N/S/E/W line of tiles between two posts. Its inside is either all segments
 * (a wall) or exactly one gate (2 or 3 tiles). Pure: knows tiles and flags, not the game.
 */
public final class WallTopology
{
    /** Tile edge in world units ({@code MCache.tilesz}); kept here so the class runs without the client. */
    public static final double TILE = 11.0;
    private static final Coord[] DIRS = {Coord.of(1, 0), Coord.of(0, 1), Coord.of(-1, 0), Coord.of(0, -1)};

    /** One piece: a planner ghost or a standing wall gob. */
    public static final class Part
    {
        public final Piece piece;
        public final Coord2d pos;
        public final double angle;
        public final boolean built;
        /** The ghost or gob this stands for. */
        public final Object ref;

        public Part(Piece piece, Coord2d pos, double angle, boolean built, Object ref)
        {
            this.piece = piece;
            this.pos = pos;
            this.angle = angle;
            this.built = built;
            this.ref = ref;
        }

        /** The tiles this piece covers: one, or a gate's 2 or 3 along its run. */
        public List<Coord> tiles()
        {
            List<Coord> out = new ArrayList<>();
            if (piece == Piece.POST || piece == Piece.SEG)
            {
                out.add(tileOf(pos));
                return out;
            }
            int w = WallKinds.gateWidth(piece);
            Coord2d axis = runAxis(angle);
            for (int k = 0; k < w; k++)
            {
                double off = (k - (w - 1) / 2.0) * TILE;
                out.add(tileOf(pos.add(axis.x * off, axis.y * off)));
            }
            return out;
        }
    }

    /** A wall tile: what stands or is planned there. A standing piece wins over the plan. */
    public static final class Cell
    {
        public final Coord tile;
        public Piece piece;
        public boolean built;
        /** The part that decides the cell (the standing one if any). */
        public Part part;
        public final List<Part> ghosts = new ArrayList<>();

        Cell(Coord tile) { this.tile = tile; }
    }

    public enum RunType { WALL, GATE }

    public static final class Run
    {
        public final Coord a, b;
        /** Unit step from a to b. */
        public final Coord dir;
        /** Tiles from a to b (1 = adjacent posts). */
        public final int len;
        public final List<Coord> inside = new ArrayList<>();
        public RunType type;
        /** GATE or BIGGATE for a gate run. */
        public Piece gatePiece;
        /** The gate part (planned or standing) of a gate run. */
        public Part gatePart;
        /** Why this run can't be built as planned, or null. */
        public String problem;
        public boolean aBuilt, bBuilt, insideBuilt;
        public boolean hasGhost;

        Run(Coord a, Coord b, Coord dir, int len)
        {
            this.a = a;
            this.b = b;
            this.dir = dir;
            this.len = len;
        }

        public boolean done() { return aBuilt && bBuilt && insideBuilt; }

        public String key() { return a + "-" + b; }

        /** Angle the run's pieces face (along local y, as the game's wall cursor turns them). */
        public double angle() { return Math.atan2(dir.y, dir.x) + Math.PI / 2; }
    }

    public static final class Component
    {
        public final Set<Coord> posts = new HashSet<>();
        public final List<Run> runs = new ArrayList<>();
        public boolean anyBuilt;
        public boolean hasGhost;

        public String key() { return "c" + posts.stream().min(Comparator.comparingInt((Coord c) -> c.x).thenComparingInt(c -> c.y)).orElse(Coord.z); }
    }

    /** What the builder should do next. */
    public static final class Step
    {
        /** Build {@code post} as the kind's first, stand-alone cornerpost. */
        public final Coord seedPost;
        public final Component component;
        /** Or extend from {@code from} along {@code run}. */
        public final Run run;
        public final Coord from;

        private Step(Coord seedPost, Component component, Run run, Coord from)
        {
            this.seedPost = seedPost;
            this.component = component;
            this.run = run;
            this.from = from;
        }

        public boolean isSeed() { return seedPost != null; }

        /** The post at the run's other end. */
        public Coord to() { return run.a.equals(from) ? run.b : run.a; }

        /** The step from {@code from} toward the other end. */
        public Coord step() { return run.a.equals(from) ? run.dir : run.dir.inv(); }
    }

    public final Kind kind;
    public final Map<Coord, Cell> cells = new LinkedHashMap<>();
    public final List<Run> runs = new ArrayList<>();
    public final List<Component> components = new ArrayList<>();
    /** Planned pieces not on any run and not a post: segments or gates with no posts around them. */
    public final List<Part> stray = new ArrayList<>();

    public WallTopology(Kind kind, Collection<Part> parts)
    {
        this.kind = kind;
        // Standing pieces first, so they decide their tiles.
        List<Part> ordered = new ArrayList<>(parts);
        ordered.sort(Comparator.comparing((Part p) -> !p.built));
        for (Part p : ordered)
        {
            for (Coord t : p.tiles())
            {
                Cell c = cells.computeIfAbsent(t, Cell::new);
                if (c.part == null)
                {
                    c.part = p;
                    c.piece = p.piece;
                    c.built = p.built;
                }
                if (!p.built) c.ghosts.add(p);
            }
        }
        findRuns();
        findComponents();
    }

    public static Coord tileOf(Coord2d pos)
    {
        return Coord.of((int) Math.floor(pos.x / TILE), (int) Math.floor(pos.y / TILE));
    }

    public static Coord2d centre(Coord tile)
    {
        return Coord2d.of((tile.x + 0.5) * TILE, (tile.y + 0.5) * TILE);
    }

    /** Unit world vector of a piece's local y axis: the direction its run goes. */
    public static Coord2d runAxis(double angle)
    {
        double x = -Math.sin(angle), y = Math.cos(angle);
        return Coord2d.of(Math.abs(x) > Math.abs(y) ? Math.signum(x) : 0, Math.abs(x) > Math.abs(y) ? 0 : Math.signum(y));
    }

    private boolean isPost(Coord t)
    {
        Cell c = cells.get(t);
        return c != null && c.piece == Piece.POST;
    }

    private void findRuns()
    {
        Set<Coord> covered = new HashSet<>();
        // Sorted for a stable order whatever order the parts came in.
        Map<Coord, Cell> sorted = new TreeMap<>(Comparator.comparingInt((Coord c) -> c.y).thenComparingInt(c -> c.x));
        sorted.putAll(cells);
        for (Cell pc : sorted.values())
        {
            if (pc.piece != Piece.POST) continue;
            for (Coord d : DIRS)
            {
                List<Coord> inside = new ArrayList<>();
                Coord t = pc.tile.add(d);
                while (cells.containsKey(t) && !isPost(t))
                {
                    inside.add(t);
                    t = t.add(d);
                }
                if (!isPost(t))
                    continue;           // nothing this way, or segments that end without a post (reported as stray)
                boolean forward = d.x > 0 || d.y > 0;
                if (!forward) continue; // each run once, from its west or north end
                Run r = new Run(pc.tile, t, d, inside.size() + 1);
                r.inside.addAll(inside);
                covered.addAll(inside);
                classify(r);
                runs.add(r);
            }
        }
        for (Cell c : cells.values())
            if (c.piece != Piece.POST && !covered.contains(c.tile))
                for (Part p : c.ghosts)
                    if (!stray.contains(p)) stray.add(p);
    }

    private void classify(Run r)
    {
        r.aBuilt = cells.get(r.a).built;
        r.bBuilt = cells.get(r.b).built;
        r.hasGhost = !cells.get(r.a).ghosts.isEmpty() || !cells.get(r.b).ghosts.isEmpty();
        boolean allBuilt = true, allSeg = true;
        Part gate = null;
        boolean oneGate = true;
        for (Coord t : r.inside)
        {
            Cell c = cells.get(t);
            if (!c.built) allBuilt = false;
            if (!c.ghosts.isEmpty()) r.hasGhost = true;
            if (c.piece != Piece.SEG) allSeg = false;
            if (c.piece == Piece.GATE || c.piece == Piece.BIGGATE)
            {
                if (gate == null) gate = c.part;
                else if (gate != c.part) oneGate = false;
            } else
            {
                oneGate = false;
            }
        }
        r.insideBuilt = allBuilt;
        if (allSeg)
        {
            r.type = RunType.WALL;
        } else if (oneGate && gate != null && r.inside.size() == WallKinds.gateWidth(gate.piece))
        {
            r.type = RunType.GATE;
            r.gatePiece = gate.piece;
            r.gatePart = gate;
            if (!kind.hasWidth(r.inside.size()))
                r.problem = "no " + r.inside.size() + "-wide gate for " + kind.name;
        } else
        {
            r.type = RunType.WALL;
            r.problem = "a gate must fill the whole gap between two posts";
        }
    }

    private void findComponents()
    {
        Map<Coord, Coord> parent = new HashMap<>();
        for (Cell c : cells.values())
            if (c.piece == Piece.POST) parent.put(c.tile, c.tile);
        for (Run r : runs)
            if (r.problem == null) union(parent, r.a, r.b);
        Map<Coord, Component> byRoot = new LinkedHashMap<>();
        for (Coord p : parent.keySet())
        {
            Component comp = byRoot.computeIfAbsent(find(parent, p), k -> new Component());
            comp.posts.add(p);
            Cell c = cells.get(p);
            if (c.built) comp.anyBuilt = true;
            if (!c.ghosts.isEmpty()) comp.hasGhost = true;
        }
        for (Run r : runs)
        {
            Component comp = byRoot.get(find(parent, r.a));
            comp.runs.add(r);
            if (r.hasGhost) comp.hasGhost = true;
        }
        components.addAll(byRoot.values());
    }

    private static Coord find(Map<Coord, Coord> parent, Coord c)
    {
        while (!parent.get(c).equals(c))
            c = parent.get(c);
        return c;
    }

    private static void union(Map<Coord, Coord> parent, Coord a, Coord b)
    {
        Coord ra = find(parent, a), rb = find(parent, b);
        if (!ra.equals(rb)) parent.put(ra, rb);
    }

    /**
     * The next thing to build, or null when nothing more can be. Runs that grow out from a standing
     * post come first (nearest to {@code at} first), then runs that close a gap between two standing
     * posts, then a first cornerpost for a wall that has none standing.
     */
    public Step next(Coord at, Set<String> skipped)
    {
        Step best = null;
        double bestD = Double.MAX_VALUE;
        for (Run r : runs)
        {
            if (r.problem != null || r.done() || !r.hasGhost || skipped.contains(r.key())) continue;
            if (r.aBuilt == r.bBuilt) continue;
            Coord from = r.aBuilt ? r.a : r.b;
            double d = from.dist(at);
            if (d < bestD)
            {
                bestD = d;
                best = new Step(null, null, r, from);
            }
        }
        if (best != null) return best;
        for (Run r : runs)
        {
            if (r.problem != null || r.done() || !r.hasGhost || skipped.contains(r.key())) continue;
            if (!r.aBuilt || !r.bBuilt) continue;
            Coord from = (r.a.dist(at) <= r.b.dist(at)) ? r.a : r.b;
            double d = from.dist(at);
            if (d < bestD)
            {
                bestD = d;
                best = new Step(null, null, r, from);
            }
        }
        if (best != null) return best;
        for (Component c : components)
        {
            if (c.anyBuilt || !c.hasGhost || skipped.contains(c.key())) continue;
            for (Coord p : c.posts)
            {
                if (cells.get(p).ghosts.isEmpty()) continue;
                double d = p.dist(at);
                if (d < bestD)
                {
                    bestD = d;
                    best = new Step(p, c, null, null);
                }
            }
        }
        return best;
    }

    /**
     * True when the planned part stands: every tile it covers holds a standing piece of the same
     * kind (a segment also counts as done under a cornerpost: the bot puts one there when a run is
     * longer than the game allows in one go).
     */
    public boolean isDone(Part ghost)
    {
        for (Coord t : ghost.tiles())
        {
            Cell c = cells.get(t);
            if (c == null || !c.built) return false;
            if (c.piece != ghost.piece && !(ghost.piece == Piece.SEG && c.piece == Piece.POST)) return false;
        }
        return true;
    }

    /** True when a different standing piece takes one of the tiles the planned part needs. */
    public boolean isCovered(Part ghost)
    {
        for (Coord t : ghost.tiles())
        {
            Cell c = cells.get(t);
            if (c != null && c.built && c.piece != ghost.piece && !(ghost.piece == Piece.SEG && c.piece == Piece.POST))
                return true;
        }
        return false;
    }

    /** Estimated materials still needed for the planned pieces; null when the kind's costs are unknown. */
    public Map<String, Integer> remainingCost()
    {
        if (kind.postCost == null) return null;
        Map<String, Integer> out = new LinkedHashMap<>();
        Set<Part> counted = new HashSet<>();
        for (Cell c : cells.values())
        {
            if (c.built) continue;
            for (Part g : c.ghosts)
            {
                if (!counted.add(g)) continue;
                Map<String, Integer> cost = kind.costOf(g.piece);
                if (cost != null) cost.forEach((k, v) -> out.merge(k, v, Integer::sum));
            }
        }
        for (Component comp : components)
        {
            if (comp.anyBuilt || !comp.hasGhost) continue;
            // One of its posts is the first one: that costs the first post's price instead.
            kind.firstPostCost.forEach((k, v) -> out.merge(k, v, Integer::sum));
            kind.postCost.forEach((k, v) -> out.merge(k, -v, Integer::sum));
        }
        out.values().removeIf(v -> v <= 0);
        return out;
    }

    /** How many first cornerposts the plan still needs. */
    public int firstPostsNeeded()
    {
        int n = 0;
        for (Component comp : components)
            if (!comp.anyBuilt && comp.hasGhost) n++;
        return n;
    }

    /** Planned pieces not yet standing, by piece. */
    public Map<Piece, Integer> remainingPieces()
    {
        Map<Piece, Integer> out = new LinkedHashMap<>();
        Set<Part> counted = new HashSet<>();
        for (Cell c : cells.values())
        {
            if (c.built) continue;
            for (Part g : c.ghosts)
                if (counted.add(g)) out.merge(g.piece, 1, Integer::sum);
        }
        return out;
    }
}

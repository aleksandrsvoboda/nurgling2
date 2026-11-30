package nurgling.minelevel;

import haven.Coord;

import java.util.*;

/**
 * How the map segments of different levels line up, from the recorded {@link MineLevelStore.Link}s.
 *
 * <p>Each level is a map segment of its own with its own coordinates. Measured on a real trip: a
 * minehole and its ladder stand on the same tile of grids one level apart, so all levels share one
 * grid lattice, and one trip tells exactly how far apart two segments' coordinates are. Following
 * the links from the segment on screen gives every segment lined up with it.
 */
public final class LevelLinks {
    /** A link, with where its two grids are in the map file. */
    public static final class Edge {
        public final MineLevelStore.Link link;
        /** The levels of the upper and lower grid when the link was looked at; null when not known. */
        final Integer upLevel, lowLevel;
        final long upSeg, lowSeg;
        final Coord upSc, lowSc;

        Edge(MineLevelStore.Link link, Integer upLevel, Integer lowLevel) {
            this(link, upLevel, lowLevel, 0, null, 0, null);
        }

        Edge(MineLevelStore.Link link, Integer upLevel, Integer lowLevel, long upSeg, Coord upSc, long lowSeg, Coord lowSc) {
            this.link = link; this.upLevel = upLevel; this.lowLevel = lowLevel;
            this.upSeg = upSeg; this.upSc = upSc; this.lowSeg = lowSeg; this.lowSc = lowSc;
        }

        Edge placed(long upSeg, Coord upSc, long lowSeg, Coord lowSc) {
            return(new Edge(link, upLevel, lowLevel, upSeg, upSc, lowSeg, lowSc));
        }

        /** The lower segment's coordinates are the upper's minus this, in grids. */
        Coord delta() {
            return(upSc.add(link.sx, link.sy).sub(lowSc));
        }
    }

    /** A segment lined up with the one on screen. */
    public static final class Node {
        public final long seg;
        /** Its coordinates are the shown segment's minus this, in grids. */
        public final Coord delta;
        /** How many levels below the shown segment it is; negative above. */
        public final int depth;
        /** Surface 0, mine levels 1 and down; null when the group's level is not known. */
        public final Integer level;

        Node(long seg, Coord delta, int depth, Integer level) {
            this.seg = seg; this.delta = delta; this.depth = depth; this.level = level;
        }
    }

    private final List<Edge> edges;
    private long cachedSeg;
    private Map<Long, Node> cached = null;

    public LevelLinks(List<Edge> edges) {
        this.edges = edges;
    }

    /** Every segment lined up with {@code seg}, that one included (depth 0, no shift). */
    public synchronized Map<Long, Node> around(long seg) {
        if((cached == null) || (cachedSeg != seg)) {
            cached = compute(seg, edges);
            cachedSeg = seg;
        }
        return(cached);
    }

    static Map<Long, Node> compute(long seg, List<Edge> edges) {
        Map<Long, List<Edge>> by = new HashMap<>();
        for(Edge e : edges) {
            if(e.upSeg == e.lowSeg)
                continue;
            by.computeIfAbsent(e.upSeg, k -> new ArrayList<>()).add(e);
            by.computeIfAbsent(e.lowSeg, k -> new ArrayList<>()).add(e);
        }
        Map<Long, Coord> delta = new LinkedHashMap<>();
        Map<Long, Integer> depth = new HashMap<>();
        Integer base = null;
        delta.put(seg, Coord.z);
        depth.put(seg, 0);
        Deque<Long> queue = new ArrayDeque<>();
        queue.add(seg);
        while(!queue.isEmpty()) {
            long cur = queue.poll();
            Coord dc = delta.get(cur);
            int dd = depth.get(cur);
            for(Edge e : by.getOrDefault(cur, Collections.emptyList())) {
                boolean up = (e.upSeg == cur);
                Integer known = up ? e.upLevel : e.lowLevel;
                if((known != null) && (base == null))
                    base = known - dd;
                long next = up ? e.lowSeg : e.upSeg;
                Coord nd = up ? dc.add(e.delta()) : dc.sub(e.delta());
                Coord had = delta.get(next);
                if(had == null) {
                    delta.put(next, nd);
                    depth.put(next, dd + (up ? 1 : -1));
                    queue.add(next);
                } else if(!had.equals(nd)) {
                    System.out.printf("[MineLevel] segment %x lines up two ways: %s and %s; keeping %s%n", next, had, nd, had);
                }
            }
        }
        Map<Long, Node> res = new LinkedHashMap<>();
        for(Map.Entry<Long, Coord> n : delta.entrySet()) {
            int d = depth.get(n.getKey());
            res.put(n.getKey(), new Node(n.getKey(), n.getValue(), d, (base == null) ? null : base + d));
        }
        return(res);
    }

    /**
     * Where the lower grid sits from the upper one, in whole grids, from where the character stood
     * in each (tiles from the grid's corner) just before and after a trip between them; null when
     * the two spots are not the same place, so the trip says nothing about lining up.
     */
    static Coord shift(double ux, double uy, double lx, double ly, double grid, double slack) {
        double dx = ux - lx, dy = uy - ly;
        long sx = Math.round(dx / grid), sy = Math.round(dy / grid);
        if((Math.abs(dx - sx * grid) > slack) || (Math.abs(dy - sy * grid) > slack))
            return(null);
        return(Coord.of((int)sx, (int)sy));
    }
}

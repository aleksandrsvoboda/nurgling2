package nurgling.widgets.chunknav;

import haven.*;
import nurgling.navigation.AreaGoalSet;
import nurgling.navigation.ChunkLayout;
import nurgling.navigation.NavChunk;

import java.awt.Color;
import java.awt.image.WritableRaster;
import java.util.*;

import static nurgling.navigation.ChunkNavConfig.*;

/**
 * How chunks are painted under each lens: per-tile overlay textures (cached per chunk and lens, rebuilt when the
 * chunk is re-recorded), whole-chunk tints, and the tile counts the inspector and the zoomed-out view use.
 */
final class ChunkPaint {
    enum Lens {
        WALK("chunknav.lens.walk"), SEEN("chunknav.lens.seen"), FRESH("chunknav.lens.fresh"), REACH("chunknav.lens.reach");
        final String key;
        Lens(String key) {this.key = key;}
    }

    static final Color BLOCKED = new Color(214, 66, 58);
    static final Color PARTIAL = new Color(232, 170, 70);
    static final Color FOG = new Color(12, 18, 20);
    static final Color CROSS = new Color(200, 245, 215);
    static final Color SEAM = new Color(224, 96, 90);
    static final Color PORTAL = new Color(95, 211, 214);
    static final Color PORTAL_UNLINKED = new Color(190, 200, 200);
    static final Color PORTAL_SUSPECT = new Color(224, 96, 90);
    static final Color ISLAND = new Color(70, 72, 78);

    /** Freshness bands: under 6 h, under 1.5 d, under 3 d, older. */
    static final Color[] AGE = {new Color(95, 211, 214), new Color(122, 209, 122), new Color(232, 201, 90), new Color(224, 96, 90)};
    static final double[] AGE_HOURS = {6, 36, 72};

    static Color ageColor(NavChunk c) {
        return ageColor(c.lastUpdated());
    }

    static Color ageColor(long when) {
        double h = (System.currentTimeMillis() - when) / 3_600_000.0;
        for (int i = 0; i < AGE_HOURS.length; i++)
            if (h < AGE_HOURS[i]) return AGE[i];
        return AGE[AGE.length - 1];
    }

    static final Color NEAR = new Color(233, 156, 84), FAR = new Color(80, 150, 215);

    /** Near chunks orange, far ones blue, over twelve hops. */
    static Color hopColor(int hops) {
        double t = Math.min(1.0, hops / 12.0);
        return new Color((int) (NEAR.getRed() + (FAR.getRed() - NEAR.getRed()) * t),
                (int) (NEAR.getGreen() + (FAR.getGreen() - NEAR.getGreen()) * t),
                (int) (NEAR.getBlue() + (FAR.getBlue() - NEAR.getBlue()) * t));
    }

    /** Tile counts of one chunk, as the planner sees them. */
    static final class Stats {
        final long stamp;
        final int seen, blocked, partial;
        Stats(long stamp, int seen, int blocked, int partial) {
            this.stamp = stamp; this.seen = seen; this.blocked = blocked; this.partial = partial;
        }
        int seenPct() {return seen * 100 / (CHUNK_SIZE * CHUNK_SIZE);}
        int blockedPct() {return seen == 0 ? 0 : blocked * 100 / seen;}
    }

    private final Map<Long, Stats> stats = new HashMap<>();

    Stats stats(NavChunk c) {
        Stats s = stats.get(c.gridId());
        if (s != null && s.stamp == c.lastUpdated()) return s;
        int seen = 0, blocked = 0, partial = 0;
        for (int y = 0; y < CHUNK_SIZE; y++) {
            for (int x = 0; x < CHUNK_SIZE; x++) {
                if (!tileSeen(c, x, y)) continue;
                seen++;
                if (!AreaGoalSet.isTileWalkable(c, x, y)) blocked++;
                else if (tilePartial(c, x, y)) partial++;
            }
        }
        s = new Stats(c.lastUpdated(), seen, blocked, partial);
        stats.put(c.gridId(), s);
        return s;
    }

    static boolean tileSeen(NavChunk c, int x, int y) {
        int cx = x * CELLS_PER_TILE, cy = y * CELLS_PER_TILE;
        return c.isObserved(cx, cy) || c.isObserved(cx + 1, cy) || c.isObserved(cx, cy + 1) || c.isObserved(cx + 1, cy + 1);
    }

    static boolean tilePartial(NavChunk c, int x, int y) {
        int cx = x * CELLS_PER_TILE, cy = y * CELLS_PER_TILE;
        byte[][] w = c.cells();
        return w[cx][cy] != 0 || w[cx + 1][cy] != 0 || w[cx][cy + 1] != 0 || w[cx + 1][cy + 1] != 0;
    }

    /* ---- crossings between neighbours ---- */

    /** Whether a is linked to b as its east (or south) neighbour, in either chunk's record. */
    static boolean linked(NavChunk a, NavChunk b, boolean east) {
        return east ? (a.neighborEast() == b.gridId() || b.neighborWest() == a.gridId())
                    : (a.neighborSouth() == b.gridId() || b.neighborNorth() == a.gridId());
    }

    /**
     * Per tile along the border between a and its east (or south) neighbour b: can the planner step across there?
     * The same rule as UnifiedTilePathfinder: linked neighbours of one layer and instance, walkable tiles on both sides.
     */
    static boolean[] crossings(NavChunk a, NavChunk b, boolean east) {
        boolean[] open = new boolean[CHUNK_SIZE];
        if (!linked(a, b, east) || !ChunkLayout.walkable(a, b)) return open;
        int last = CHUNK_SIZE - 1;
        for (int i = 0; i < CHUNK_SIZE; i++) {
            open[i] = east ? AreaGoalSet.isTileWalkable(a, last, i) && AreaGoalSet.isTileWalkable(b, 0, i)
                           : AreaGoalSet.isTileWalkable(a, i, last) && AreaGoalSet.isTileWalkable(b, i, 0);
        }
        return open;
    }

    static int countOpen(boolean[] open) {
        int n = 0;
        for (boolean o : open) if (o) n++;
        return n;
    }

    /** Why the planner can or can't cross the border a|b, in words. */
    static String crossingReason(NavChunk a, NavChunk b, boolean east) {
        if (!linked(a, b, east)) return ChunkNavText.get("chunknav.cross.unlinked");
        if (!ChunkLayout.walkable(a, b)) return ChunkNavText.get("chunknav.cross.instance");
        int n = countOpen(crossings(a, b, east));
        return n == 0 ? ChunkNavText.get("chunknav.cross.closed") : ChunkNavText.get("chunknav.cross.open", n);
    }

    /**
     * Hops from a chunk to every chunk the planner could reach from it: across neighbour borders with at least one
     * open crossing, and through linked portals. Null when the start chunk isn't recorded.
     */
    static Map<Long, Integer> reach(Map<Long, NavChunk> byId, long start) {
        if (!byId.containsKey(start)) return null;
        Map<Long, Integer> hops = new HashMap<>();
        ArrayDeque<Long> queue = new ArrayDeque<>();
        hops.put(start, 0);
        queue.add(start);
        while (!queue.isEmpty()) {
            long id = queue.poll();
            NavChunk c = byId.get(id);
            int next = hops.get(id) + 1;
            long[] nb = {c.neighborEast(), c.neighborSouth(), c.neighborWest(), c.neighborNorth()};
            for (int d = 0; d < 4; d++) {
                NavChunk o = nb[d] == -1 ? null : byId.get(nb[d]);
                if (o == null || hops.containsKey(o.gridId())) continue;
                boolean[] open = d == 0 ? crossings(c, o, true) : d == 1 ? crossings(c, o, false)
                               : d == 2 ? crossings(o, c, true) : crossings(o, c, false);
                if (countOpen(open) == 0) continue;
                hops.put(o.gridId(), next);
                queue.add(o.gridId());
            }
            for (nurgling.navigation.ChunkPortal p : c.portals()) {
                if (p.connectsToGridId == -1 || hops.containsKey(p.connectsToGridId) || !byId.containsKey(p.connectsToGridId)) continue;
                hops.put(p.connectsToGridId, next);
                queue.add(p.connectsToGridId);
            }
        }
        return hops;
    }

    /* ---- per-tile overlay textures ---- */

    private static final int MAXTEX = 400;
    private static final int BUILDS_PER_FRAME = 12;
    private int builds;

    private static final class Key {
        final long grid;
        final Lens lens;
        Key(long grid, Lens lens) {this.grid = grid; this.lens = lens;}
        public boolean equals(Object o) {
            return (o instanceof Key) && ((Key) o).grid == grid && ((Key) o).lens == lens;
        }
        public int hashCode() {return Long.hashCode(grid) * 31 + lens.ordinal();}
    }

    private static final class Entry {
        final long stamp;
        final Tex tex;
        Entry(long stamp, Tex tex) {this.stamp = stamp; this.tex = tex;}
    }

    private final LinkedHashMap<Key, Entry> texs = new LinkedHashMap<Key, Entry>(64, 0.75f, true) {
        protected boolean removeEldestEntry(Map.Entry<Key, Entry> e) {
            if (size() <= MAXTEX) return false;
            e.getValue().tex.dispose();
            return true;
        }
    };

    /** Call once per frame: textures not cached yet are built a few per frame, so a big world never stalls. */
    void frame() {
        builds = 0;
    }

    /** The lens texture of a chunk (WALK and SEEN only); null while it waits its turn to be built. */
    Tex tex(NavChunk c, Lens lens) {
        Key key = new Key(c.gridId(), lens);
        Entry e = texs.get(key);
        if (e != null && e.stamp == c.lastUpdated()) return e.tex;
        if (builds >= BUILDS_PER_FRAME) return e == null ? null : e.tex;
        builds++;
        Tex tex = build(c, lens);
        Entry old = texs.put(key, new Entry(c.lastUpdated(), tex));
        if (old != null) old.tex.dispose();
        return tex;
    }

    private static Tex build(NavChunk c, Lens lens) {
        int n = CHUNK_SIZE;
        int[] px = new int[n * n * 4];
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                int i = (y * n + x) * 4;
                boolean seen = tileSeen(c, x, y);
                if (lens == Lens.WALK) {
                    if (!seen) {
                        if ((x + y) % 6 == 0) put(px, i, 96, 110, 112, 140);
                        else put(px, i, 16, 22, 24, 105);
                    } else if (!AreaGoalSet.isTileWalkable(c, x, y)) {
                        put(px, i, BLOCKED.getRed(), BLOCKED.getGreen(), BLOCKED.getBlue(), 165);
                    } else if (tilePartial(c, x, y)) {
                        put(px, i, PARTIAL.getRed(), PARTIAL.getGreen(), PARTIAL.getBlue(), 110);
                    }
                } else if (!seen) {
                    if ((x + y) % 5 == 0) put(px, i, 122, 134, 136, 200);
                    else put(px, i, FOG.getRed(), FOG.getGreen(), FOG.getBlue(), 185);
                }
            }
        }
        WritableRaster r = PUtils.imgraster(new Coord(n, n));
        r.setPixels(0, 0, n, n, px);
        return new TexI(PUtils.rasterimg(r)).filter(haven.render.Texture.Filter.NEAREST);
    }

    private static void put(int[] px, int i, int r, int g, int b, int a) {
        px[i] = r; px[i + 1] = g; px[i + 2] = b; px[i + 3] = a;
    }

    /** Diagonal hatch laid over chunks you can't reach from where you stand. */
    private Tex hatch;

    Tex hatch() {
        if (hatch == null) {
            int n = CHUNK_SIZE;
            int[] px = new int[n * n * 4];
            for (int y = 0; y < n; y++)
                for (int x = 0; x < n; x++)
                    if (Math.floorMod(x - y, 7) < 2) put(px, (y * n + x) * 4, 150, 152, 156, 170);
            WritableRaster r = PUtils.imgraster(new Coord(n, n));
            r.setPixels(0, 0, n, n, px);
            hatch = new TexI(PUtils.rasterimg(r)).filter(haven.render.Texture.Filter.NEAREST);
        }
        return hatch;
    }

    /** Drops cached textures and counts of chunks that are gone. */
    void retain(Set<Long> ids) {
        stats.keySet().retainAll(ids);
        for (Iterator<Map.Entry<Key, Entry>> it = texs.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<Key, Entry> e = it.next();
            if (!ids.contains(e.getKey().grid)) {
                e.getValue().tex.dispose();
                it.remove();
            }
        }
    }

    void dispose() {
        for (Entry e : texs.values()) e.tex.dispose();
        texs.clear();
        if (hatch != null) hatch.dispose();
        hatch = null;
    }
}

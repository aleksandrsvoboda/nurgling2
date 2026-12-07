package nurgling.diagnostics;

import haven.Area;
import haven.Coord;
import nurgling.navigation.*;
import nurgling.navigation.navmap.NavMapStore;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Stream;

import static nurgling.navigation.ChunkNavConfig.CELLS_PER_EDGE;
import static nurgling.navigation.ChunkNavConfig.CHUNK_SIZE;

/**
 * Offline check that the new navigation map plans exactly like the classic one on real data. Needs no game.
 *
 * <p>Loads a world's classic chunks the way the client does, imports them into a new map in a temporary folder, reads
 * that back the way a session does (cells only when reached, with a small cell cache so chunks are dropped and read
 * again during the searches), then:
 * <ol>
 * <li>compares every chunk's cells, seen bits, layer, instance, links and portals;</li>
 * <li>plans the same start/area pairs on both and requires identical routes and costs, and the same pick for
 *     "nearest of several areas".</li>
 * </ol>
 * The classic folder is only read; nothing is written to the profile.
 *
 * <pre>java -cp build/classes;... nurgling.diagnostics.NavMapCheck &lt;genus&gt; [pairs] [seed] [cellCache]</pre>
 */
public final class NavMapCheck {
    public static void main(String[] args) throws IOException {
        if (args.length < 1) {
            System.err.println("usage: NavMapCheck <genus> [pairs=1000] [seed=1] [cellCache=60]");
            System.exit(2);
        }
        String genus = args[0];
        int pairs = args.length > 1 ? Integer.parseInt(args[1]) : 1000;
        long seed = args.length > 2 ? Long.parseLong(args[2]) : 1;
        int cache = args.length > 3 ? Integer.parseInt(args[3]) : 60;

        long t0 = System.nanoTime();
        ChunkNavGraph classic = ChunkNavManager.classicGraphForReading(genus);
        Path dir = Files.createTempDirectory("navmap-check");
        NavMapStore store = NavMapStore.importForCheck(classic, dir, cache);
        NavGraph v3 = store.graph;
        System.out.printf("classic: %d chunks; new map: %d chunks, %d cell files, %d KB on disk (%s); %.1f s%n",
                classic.getChunkCount(), v3.getChunkCount(), countCellFiles(dir), dirBytes(dir) / 1024, dir,
                (System.nanoTime() - t0) / 1e9);

        int bad = compareChunks(classic, v3);
        System.out.println(bad == 0 ? "chunks: identical" : "chunks: " + bad + " differ");

        int[] r = compareRoutes(classic, v3, pairs, seed);
        System.out.printf("routes: %d pairs, %d reachable, %d unreachable on both, %d differ%n", r[0], r[1], r[2], r[3]);
        int[] n = compareNearest(classic, v3, Math.max(1, pairs / 5), seed + 1);
        System.out.printf("nearest-of-4: %d sets, %d found, %d differ%n", n[0], n[1], n[2]);
        System.out.printf("cells loaded at the end: %d (cap %d); total %.1f s%n", store.loadedCount(), cache,
                (System.nanoTime() - t0) / 1e9);
        System.exit(bad == 0 && r[3] == 0 && n[2] == 0 ? 0 : 1);
    }

    private static int compareChunks(ChunkNavGraph classic, NavGraph v3) {
        int bad = 0;
        for (ChunkNavData a : classic.getAllChunks()) {
            NavChunk b = v3.getChunk(a.gridId);
            String why = b == null ? "missing" : diff(a, b);
            if (why != null) {
                if (bad < 10)
                    System.out.println("  chunk " + a.gridId + ": " + why);
                bad++;
            }
        }
        return bad;
    }

    private static String diff(ChunkNavData a, NavChunk b) {
        if (!Objects.equals(a.layer, b.layer())) return "layer";
        if (a.instanceId != b.instanceId()) return "instance";
        if (a.neighborNorth != b.neighborNorth() || a.neighborSouth != b.neighborSouth()
                || a.neighborEast != b.neighborEast() || a.neighborWest != b.neighborWest()) return "links";
        byte[][] bw = b.cells();
        for (int x = 0; x < CELLS_PER_EDGE; x++)
            for (int y = 0; y < CELLS_PER_EDGE; y++) {
                if (a.walkability[x][y] != bw[x][y]) return "cell " + x + "," + y;
                if (a.observed[x][y] != b.isObserved(x, y)) return "seen " + x + "," + y;
            }
        if (a.portals.size() != b.portals().size()) return "portal count";
        for (int i = 0; i < a.portals.size(); i++) {
            ChunkPortal p = a.portals.get(i), q = b.portals().get(i);
            if (!Objects.equals(p.gobHash, q.gobHash) || !Objects.equals(p.gobName, q.gobName) || p.type != q.type
                    || !Objects.equals(p.localCoord, q.localCoord) || p.connectsToGridId != q.connectsToGridId
                    || !Objects.equals(p.exitLocalCoord, q.exitLocalCoord) || p.usable() != q.usable())
                return "portal " + i;
        }
        return null;
    }

    /** {pairs, reachable, unreachable on both, differing}. */
    private static int[] compareRoutes(ChunkNavGraph classic, NavGraph v3, int pairs, long seed) {
        List<ChunkNavData> seen = withWalkable(classic);
        Random rnd = new Random(seed);
        ChunkNavPlanner pa = new ChunkNavPlanner(classic), pb = new ChunkNavPlanner(v3);
        int reach = 0, none = 0, differ = 0;
        long ta = 0, tb = 0;
        for (int i = 0; i < pairs; i++) {
            ChunkNavData s = seen.get(rnd.nextInt(seen.size()));
            Coord start = walkableTile(s, rnd);
            ChunkNavData g = rnd.nextBoolean() ? near(classic, s, rnd) : seen.get(rnd.nextInt(seen.size()));
            Map<Long, Area> pieces = Collections.singletonMap(g.gridId, around(walkableTile(g, rnd), rnd.nextInt(4)));
            long t = System.nanoTime();
            ChunkPath x = pa.planToArea(pieces, s.gridId, start);
            ta += System.nanoTime() - t;
            t = System.nanoTime();
            ChunkPath y = pb.planToArea(pieces, s.gridId, start);
            tb += System.nanoTime() - t;
            if (x == null && y == null) {
                none++;
            } else if (x != null && y != null && same(x, y)) {
                reach++;
            } else {
                if (differ < 10)
                    System.out.println("  route " + i + " from " + s.gridId + start + " to " + pieces + ": classic "
                            + describe(x) + ", new " + describe(y));
                differ++;
            }
        }
        System.out.printf("  planning time: classic %.0f ms, new %.0f ms (new includes reading cells from disk)%n", ta / 1e6, tb / 1e6);
        return new int[] {pairs, reach, none, differ};
    }

    /** {sets, found, differing}. */
    private static int[] compareNearest(ChunkNavGraph classic, NavGraph v3, int sets, long seed) {
        List<ChunkNavData> seen = withWalkable(classic);
        Random rnd = new Random(seed);
        ChunkNavPlanner pa = new ChunkNavPlanner(classic), pb = new ChunkNavPlanner(v3);
        int found = 0, differ = 0;
        for (int i = 0; i < sets; i++) {
            ChunkNavData s = seen.get(rnd.nextInt(seen.size()));
            Coord start = walkableTile(s, rnd);
            List<Map<Long, Area>> areas = new ArrayList<>();
            for (int k = 0; k < 4; k++) {
                ChunkNavData g = rnd.nextBoolean() ? near(classic, s, rnd) : seen.get(rnd.nextInt(seen.size()));
                areas.add(Collections.singletonMap(g.gridId, around(walkableTile(g, rnd), 1 + rnd.nextInt(3))));
            }
            ChunkNavPlanner.Nearest x = pa.nearestOf(areas, s.gridId, start);
            ChunkNavPlanner.Nearest y = pb.nearestOf(areas, s.gridId, start);
            boolean ok = (x == null && y == null) || (x != null && y != null && x.index == y.index && same(x.path, y.path));
            if (!ok)
                differ++;
            else if (x != null)
                found++;
        }
        return new int[] {sets, found, differ};
    }

    private static boolean same(ChunkPath a, ChunkPath b) {
        if (Float.compare(a.totalCost, b.totalCost) != 0 || a.segments.size() != b.segments.size())
            return false;
        for (int i = 0; i < a.segments.size(); i++) {
            ChunkPath.PathSegment p = a.segments.get(i), q = b.segments.get(i);
            if (p.gridId != q.gridId || p.type != q.type || p.steps.size() != q.steps.size())
                return false;
            for (int k = 0; k < p.steps.size(); k++)
                if (!p.steps.get(k).localCoord.equals(q.steps.get(k).localCoord))
                    return false;
        }
        return true;
    }

    private static String describe(ChunkPath p) {
        return p == null ? "none" : (p.segments.size() + " segments, cost " + p.totalCost);
    }

    private static List<ChunkNavData> withWalkable(ChunkNavGraph g) {
        List<ChunkNavData> res = new ArrayList<>();
        for (ChunkNavData c : g.getAllChunks())
            if (walkableTile(c, new Random(c.gridId)) != null)
                res.add(c);
        res.sort(Comparator.comparingLong(c -> c.gridId));   // deterministic order for the seed
        return res;
    }

    private static ChunkNavData near(ChunkNavGraph g, ChunkNavData s, Random rnd) {
        long[] nb = {s.gridId, s.neighborNorth, s.neighborSouth, s.neighborEast, s.neighborWest};
        for (int tries = 0; tries < 5; tries++) {
            ChunkNavData c = g.getChunk(nb[rnd.nextInt(nb.length)]);
            if (c != null && walkableTile(c, rnd) != null)
                return c;
        }
        return s;
    }

    private static Coord walkableTile(ChunkNavData c, Random rnd) {
        for (int tries = 0; tries < 400; tries++) {
            int x = rnd.nextInt(CHUNK_SIZE), y = rnd.nextInt(CHUNK_SIZE);
            if (AreaGoalSet.isTileWalkable(c, x, y))
                return new Coord(x, y);
        }
        for (int x = 0; x < CHUNK_SIZE; x++)
            for (int y = 0; y < CHUNK_SIZE; y++)
                if (AreaGoalSet.isTileWalkable(c, x, y))
                    return new Coord(x, y);
        return null;
    }

    private static Area around(Coord t, int r) {
        Coord ul = Coord.of(Math.max(0, t.x - r), Math.max(0, t.y - r));
        Coord br = Coord.of(Math.min(CHUNK_SIZE, t.x + r + 1), Math.min(CHUNK_SIZE, t.y + r + 1));
        return new Area(ul, br);
    }

    private static long countCellFiles(Path dir) throws IOException {
        Path cells = dir.resolve("cells");
        if (!Files.isDirectory(cells))
            return 0;
        try (Stream<Path> s = Files.list(cells)) {
            return s.count();
        }
    }

    private static long dirBytes(Path dir) throws IOException {
        try (Stream<Path> s = Files.walk(dir)) {
            return s.filter(Files::isRegularFile).mapToLong(p -> p.toFile().length()).sum();
        }
    }
}

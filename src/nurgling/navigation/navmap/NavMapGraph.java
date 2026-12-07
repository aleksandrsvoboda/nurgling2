package nurgling.navigation.navmap;

import haven.Gob;
import haven.Loading;
import haven.MCache;
import nurgling.NGameUI;
import nurgling.NUtils;
import nurgling.navigation.ChunkLayout;
import nurgling.navigation.ChunkPortal;
import nurgling.navigation.NavGraph;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The new map's chunks as the shared planner reads them. Chunk positions and walking components
 * ({@link ChunkLayout}) are built once and reused until a chunk, a link, a layer or an instance changes, instead of
 * once per search: at world scale that rebuild would cost more than the search.
 */
public final class NavMapGraph implements NavGraph {
    private final Map<Long, NavMapChunk> chunks = new ConcurrentHashMap<>();
    private final AtomicLong version = new AtomicLong();
    private volatile ChunkLayout layout;
    private volatile long layoutVersion = -1;

    @Override
    public NavMapChunk getChunk(long gridId) {
        return chunks.get(gridId);
    }

    @Override
    public boolean hasChunk(long gridId) {
        return chunks.containsKey(gridId);
    }

    @Override
    public Collection<NavMapChunk> getAllChunks() {
        return new ArrayList<>(chunks.values());
    }

    @Override
    public int getChunkCount() {
        return chunks.size();
    }

    void put(NavMapChunk c) {
        chunks.put(c.gridId, c);
        changed();
    }

    NavMapChunk remove(long gridId) {
        NavMapChunk c = chunks.remove(gridId);
        changed();
        return c;
    }

    void clear() {
        chunks.clear();
        changed();
    }

    /** Something the layout depends on (chunks, links, layers, instances) changed. */
    void changed() {
        version.incrementAndGet();
    }

    @Override
    public ChunkLayout layout() {
        long v = version.get();
        ChunkLayout l = layout;
        if (l != null && layoutVersion == v)
            return l;
        l = new ChunkLayout(this);
        layout = l;
        layoutVersion = v;
        return l;
    }

    @Override
    public long getPlayerChunkId() {
        try {
            Gob player = NUtils.player();
            if (player == null)
                return -1;
            NGameUI gui = NUtils.getGameUI();
            if (gui == null || gui.map == null || gui.map.glob == null || gui.map.glob.map == null)
                return -1;
            MCache.Grid grid = gui.map.glob.map.getgridt(player.rc.floor(MCache.tilesz));
            return grid != null ? grid.id : -1;
        } catch (Loading e) {
            return -1;   // the player's grid is not loaded yet
        }
    }

    /** Walking neighbours of a chunk the planner can actually cross to: linked, same layer and known instance. */
    public List<Long> walkNeighbours(NavMapChunk c) {
        List<Long> res = new ArrayList<>(4);
        for (long n : new long[] {c.north, c.south, c.east, c.west}) {
            NavMapChunk o = n == -1 ? null : chunks.get(n);
            if (o != null && ChunkLayout.walkable(c, o))
                res.add(n);
        }
        return res;
    }

    @Override
    public Set<Long> pieceWithMostAreas(Collection<? extends Collection<Long>> areaGrids) {
        // Links are recorded on one side only, so walk every link both ways.
        Map<Long, Set<Long>> links = new HashMap<>();
        for (NavMapChunk c : chunks.values()) {
            List<Long> out = new ArrayList<>(List.of(c.north, c.south, c.east, c.west));
            for (ChunkPortal p : c.portals)
                out.add(p.connectsToGridId);
            for (long other : out) {
                if (other != c.gridId && chunks.containsKey(other)) {
                    links.computeIfAbsent(c.gridId, k -> new HashSet<>()).add(other);
                    links.computeIfAbsent(other, k -> new HashSet<>()).add(c.gridId);
                }
            }
        }
        Map<Long, Integer> pieceOf = new HashMap<>();
        List<Set<Long>> pieces = new ArrayList<>();
        List<Integer> counts = new ArrayList<>();
        for (Collection<Long> grids : areaGrids) {
            Set<Integer> touched = new HashSet<>();
            for (long grid : grids) {
                if (!chunks.containsKey(grid))
                    continue;
                Integer piece = pieceOf.get(grid);
                if (piece == null) {
                    piece = pieces.size();
                    pieces.add(flood(grid, piece, links, pieceOf));
                    counts.add(0);
                }
                touched.add(piece);
            }
            for (int piece : touched)
                counts.set(piece, counts.get(piece) + 1);
        }
        int best = -1;
        for (int i = 0; i < pieces.size(); i++) {
            if (best < 0 || counts.get(i) > counts.get(best)
                    || (counts.get(i).equals(counts.get(best)) && pieces.get(i).size() > pieces.get(best).size()))
                best = i;
        }
        return best < 0 ? Collections.emptySet() : pieces.get(best);
    }

    private static Set<Long> flood(long start, int piece, Map<Long, Set<Long>> links, Map<Long, Integer> pieceOf) {
        Set<Long> members = new HashSet<>();
        Deque<Long> queue = new ArrayDeque<>();
        pieceOf.put(start, piece);
        members.add(start);
        queue.add(start);
        while (!queue.isEmpty()) {
            for (long next : links.getOrDefault(queue.poll(), Collections.emptySet())) {
                if (!pieceOf.containsKey(next)) {
                    pieceOf.put(next, piece);
                    members.add(next);
                    queue.add(next);
                }
            }
        }
        return members;
    }
}

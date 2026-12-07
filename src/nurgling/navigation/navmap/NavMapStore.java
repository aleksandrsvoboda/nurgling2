package nurgling.navigation.navmap;

import nurgling.navigation.ChunkNavData;
import nurgling.navigation.ChunkNavGraph;
import nurgling.navigation.ChunkNavManager;
import nurgling.navigation.ChunkPortal;
import nurgling.profiles.ProfileManager;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import static nurgling.navigation.ChunkNavConfig.CELLS_PER_EDGE;

/**
 * One world's new navigation map, shared by every session in that world (like the classic {@code ChunkNavStore}).
 * The first session in loads the index, or imports the classic map the first time; the last one out saves and drops
 * it. Saving is done here, by one thread per world, and only for what changed: a chunk's cells when its cells changed,
 * the index when a layer, link, instance or portal did. Cells stay loaded only while there is room
 * ({@link #MAX_LOADED} chunks); the least recently used saved, unpinned ones are dropped first.
 */
public final class NavMapStore {
    public static final String DIRNAME = "chunknav3";
    static final int MAX_LOADED = 800;
    private static final long SAVE_EVERY_S = 60;
    private static final Map<String, NavMapStore> stores = new HashMap<>();

    final String genus;
    public final NavMapGraph graph = new NavMapGraph();
    final NavMapFiles files;
    private int refs;
    /** Bumped for every plan and recording pass; chunks remember the epoch they were last read in. */
    volatile int epoch;
    private volatile boolean indexDirty;
    /** For the periodic health line: recording passes applied and dropped (a teleport came in between). */
    final java.util.concurrent.atomic.AtomicInteger passesApplied = new java.util.concurrent.atomic.AtomicInteger(),
            passesDropped = new java.util.concurrent.atomic.AtomicInteger();
    private int cellWrites, indexWrites;
    private static final long HEALTH_EVERY_S = 300;
    /** Loaded-cells cap; only the offline check sets another. */
    private int maxLoaded = MAX_LOADED;
    private final Set<NavMapChunk> loaded = Collections.synchronizedSet(new LinkedHashSet<>());
    private ScheduledExecutorService saver;
    private final java.util.concurrent.ExecutorService recorder = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "NavMap-Recorder");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });

    private NavMapStore(String genus) {
        this(genus, new ProfileManager(genus).getConfigPath(DIRNAME));
    }

    private NavMapStore(String genus, java.nio.file.Path dir) {
        this.genus = genus;
        this.files = new NavMapFiles(dir);
    }

    /**
     * For the offline check ({@code nurgling.diagnostics.NavMapCheck}) only: imports the given classic graph into
     * {@code dir}, saves it, then reads it back into a fresh store exactly as a session would (index now, cells when
     * reached), holding at most {@code maxLoaded} chunks' cells. Not registered, not saved again, no threads.
     */
    public static NavMapStore importForCheck(ChunkNavGraph classic, java.nio.file.Path dir, int maxLoaded) throws IOException {
        NavMapStore w = new NavMapStore("check", dir);
        w.files.deleteAll();
        for (ChunkNavData d : classic.getAllChunks())
            w.graph.put(fromClassic(w, d));
        w.indexDirty = true;
        w.save();
        NavMapStore r = new NavMapStore("check", dir);
        r.maxLoaded = maxLoaded;
        for (NavMapChunk c : r.files.readIndex(r))
            r.graph.put(c);
        return r;
    }

    /** The world's map, loading or importing it if no session holds it yet. */
    public static synchronized NavMapStore acquire(String genus) {
        NavMapStore s = stores.get(genus);
        if (s == null) {
            s = new NavMapStore(genus);
            s.load();
            s.startSaver();
            stores.put(genus, s);
        }
        s.refs++;
        return s;
    }

    /** The world's background thread for applying recording passes (cells are computed off the UI thread). */
    java.util.concurrent.Executor recorderThread() {
        return recorder;
    }

    /** A session is done with the map; the last one saves it and drops it. */
    public static synchronized void release(NavMapStore s) {
        if (--s.refs > 0)
            return;
        stores.remove(s.genus);
        if (s.saver != null)
            s.saver.shutdown();
        s.recorder.shutdown();
        s.save();
    }

    private void startSaver() {
        saver = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "NavMap-Saver");
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            return t;
        });
        saver.scheduleWithFixedDelay(this::save, SAVE_EVERY_S, SAVE_EVERY_S, TimeUnit.SECONDS);
        saver.scheduleWithFixedDelay(this::logHealth, HEALTH_EVERY_S, HEALTH_EVERY_S, TimeUnit.SECONDS);
    }

    // ---- load / import ----

    private void load() {
        files.cleanupTemp();
        if (files.hasIndex()) {
            try {
                for (NavMapChunk c : files.readIndex(this))
                    graph.put(c);
                System.out.println("[NavMap] loaded " + graph.getChunkCount() + " chunks for " + genus);
                return;
            } catch (IOException e) {
                // Never fall back to an empty map silently: say so, and keep the file for a look.
                System.err.println("[NavMap] could not read the index of " + files.dir + ": " + e
                        + " - starting from the classic map; the broken index is kept as index.bad");
                try {
                    java.nio.file.Files.move(files.dir.resolve("index.bin"), files.dir.resolve("index.bad"),
                            java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException ignored) {
                }
            }
        }
        importClassic();
    }

    /** One-time copy of the classic map, as the classic planner sees it after its load-time repairs. Lossless. */
    private void importClassic() {
        ChunkNavGraph classic = ChunkNavManager.classicGraphForReading(genus);
        int withCells = 0;
        for (ChunkNavData d : classic.getAllChunks()) {
            NavMapChunk c = fromClassic(this, d);
            graph.put(c);
            if (c.hasCells)
                withCells++;
        }
        indexDirty = true;
        System.out.println("[NavMap] imported " + graph.getChunkCount() + " chunks from the classic map ("
                + withCells + " with something seen) for " + genus);
        save();
    }

    /** A classic chunk as a new-map chunk: same layer, instance, links, portals and cells. */
    static NavMapChunk fromClassic(NavMapStore store, ChunkNavData d) {
        NavMapChunk c = new NavMapChunk(store, d.gridId);
        c.layer = d.layer;
        c.instanceId = d.instanceId;
        c.north = d.neighborNorth;
        c.south = d.neighborSouth;
        c.east = d.neighborEast;
        c.west = d.neighborWest;
        c.lastSeen = d.lastUpdated;
        for (ChunkPortal p : d.portals)
            c.portals.add(copy(p));
        NavMapChunk.Cells cells = new NavMapChunk.Cells();
        boolean any = false;
        for (int x = 0; x < CELLS_PER_EDGE; x++) {
            for (int y = 0; y < CELLS_PER_EDGE; y++) {
                byte w = d.walkability[x][y];
                cells.walk[x][y] = w;
                if (d.observed[x][y]) {
                    cells.markSeen(x, y);
                    any = true;
                } else if (w != 2) {
                    any = true;   // never happens in classic data, but then it must still be kept
                }
            }
        }
        if (any) {
            for (int s = 0; s < NavMapChunk.SECTIONS; s++)
                if (cells.seenPerSection[s] > 0)
                    cells.sectionSeen[s] = d.lastUpdated;
            if (store != null)
                c.adopt(cells);
        }
        return c;
    }

    static ChunkPortal copy(ChunkPortal p) {
        ChunkPortal c = new ChunkPortal(p.gobHash, p.gobName, p.type, p.localCoord);
        c.connectsToGridId = p.connectsToGridId;
        c.exitLocalCoord = p.exitLocalCoord;
        c.lastTraversed = p.lastTraversed;
        c.failures = p.failures;
        c.missing = p.missing;
        return c;
    }

    // ---- cells ----

    /** Reads a chunk's cells. A file that can't be read is logged loudly and reads as unseen until it is rewritten. */
    NavMapChunk.Cells loadCells(NavMapChunk c) {
        try {
            return files.readCells(c.gridId);
        } catch (IOException e) {
            System.err.println("[NavMap] could not read the cells of grid " + c.gridId + ": " + e
                    + " - the planner treats that chunk as unseen");
            return new NavMapChunk.Cells();
        }
    }

    void noteLoaded(NavMapChunk c) {
        loaded.add(c);
        if (loaded.size() > maxLoaded)
            makeRoom();
    }

    /** Drops the least recently used loaded cells that are saved and not pinned, down to 90% of the cap. */
    private void makeRoom() {
        List<NavMapChunk> list;
        synchronized (loaded) {
            list = new ArrayList<>(loaded);
        }
        list.sort(Comparator.comparingInt(c -> c.lastUse));
        long now = System.currentTimeMillis();
        int target = maxLoaded * 9 / 10;
        int size = list.size();
        for (NavMapChunk c : list) {
            if (size <= target)
                break;
            if (c.evict(now)) {
                loaded.remove(c);
                size--;
            } else if (!c.cellsLoaded()) {
                loaded.remove(c);
                size--;
            }
        }
    }

    // ---- changes and saving ----

    /** Taken by every writer of chunks (each session's recorder and tracker): the map is shared by the world. */
    final Object recordLock = new Object();

    /** A new chunk in the given place; the caller holds {@link #recordLock}. */
    NavMapChunk createChunk(long gridId, String layer, long instance) {
        NavMapChunk c = new NavMapChunk(this, gridId);
        c.layer = layer;
        c.instanceId = instance;
        graph.put(c);
        indexChanged();
        return c;
    }

    /** A layer, link, instance, portal or last-seen time changed: the index needs writing. */
    void indexChanged() {
        indexDirty = true;
    }

    /** Writes changed cells, then the index if it changed. Synchronized: one save at a time per world. */
    public synchronized void save() {
        int cellsWritten = 0;
        for (NavMapChunk c : graph.getAllChunks()) {
            if (!c.cellsDirty)
                continue;
            NavMapChunk.Cells cells = c.cellsIfLoaded();
            if (cells == null)
                continue;
            c.cellsDirty = false;   // a write racing this save sets it again and is saved next time
            try {
                files.writeCells(c.gridId, cells);
                cellsWritten++;
                cellWrites++;
            } catch (IOException e) {
                c.cellsDirty = true;
                System.err.println("[NavMap] could not save the cells of grid " + c.gridId + ": " + e);
            }
        }
        boolean indexWritten = false;
        if (indexDirty) {
            indexDirty = false;
            try {
                files.writeIndex(graph.getAllChunks());
                indexWritten = true;
                indexWrites++;
            } catch (IOException e) {
                indexDirty = true;
                System.err.println("[NavMap] could not save the index: " + e);
            }
        }
        if (cellsWritten > 0 || indexWritten)
            System.out.println("[NavMap] saved " + cellsWritten + " cell files" + (indexWritten ? " and the index" : ""));
        if (loaded.size() > maxLoaded)
            makeRoom();
    }

    /** Removes a chunk and every reference to it, on disk too. */
    public synchronized void deleteChunk(long gridId) {
        NavMapChunk gone = graph.remove(gridId);
        if (gone == null)
            return;
        loaded.remove(gone);
        for (NavMapChunk c : graph.getAllChunks()) {
            if (c.north == gridId) c.north = -1;
            if (c.south == gridId) c.south = -1;
            if (c.east == gridId) c.east = -1;
            if (c.west == gridId) c.west = -1;
            for (ChunkPortal p : c.portals) {
                if (p.connectsToGridId == gridId) {
                    p.connectsToGridId = -1;
                    p.exitLocalCoord = null;
                }
            }
        }
        graph.changed();
        files.deleteCells(gridId);
        indexDirty = true;
    }

    /** Empties the new map, on disk too. The classic map is not touched. */
    public synchronized int deleteAll() {
        int n = graph.getChunkCount();
        graph.clear();
        loaded.clear();
        files.deleteAll();
        indexDirty = true;
        return n;
    }

    /**
     * Every 5 minutes: the map's size, what is loaded, what was written, and the state of its doors, so a long run
     * can be checked from the log alone.
     */
    private synchronized void logHealth() {
        int chunks = 0, withCells = 0, linked = 0, spotted = 0, suspect = 0;
        for (NavMapChunk c : graph.getAllChunks()) {
            chunks++;
            if (c.hasCells)
                withCells++;
            for (ChunkPortal p : c.portals) {
                if (!p.usable() && p.connectsToGridId != -1)
                    suspect++;
                else if (p.connectsToGridId != -1)
                    linked++;
                else
                    spotted++;
            }
        }
        System.out.println("[NavMap] health " + genus + ": " + chunks + " chunks (" + withCells + " with something seen), "
                + loaded.size() + " loaded; passes " + passesApplied.get() + " applied, " + passesDropped.get()
                + " dropped after a teleport; written since start: " + cellWrites + " cell files, " + indexWrites
                + " index; doors " + linked + " linked, " + spotted + " spotted, " + suspect + " not used (failing or missing)");
    }

    public int loadedCount() {
        return loaded.size();
    }
}

package nurgling.navigation.navmap;

import haven.Coord;
import nurgling.navigation.ChunkPortal;
import nurgling.navigation.NavChunk;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static nurgling.navigation.ChunkNavConfig.CELLS_PER_EDGE;

/**
 * One grid of the new navigation map. What every plan needs (layer, instance, neighbour links, portals) is always in
 * memory; the cells are loaded from disk the first time a plan or the map reaches them, and dropped again when the
 * store runs out of room for them. A chunk where nothing was ever seen has no cell file at all: its cells read as all
 * blocked, exactly like the classic map's unseen cells.
 */
public final class NavMapChunk implements NavChunk {
    public static final int SECTIONS_PER_SIDE = 5;
    public static final int SECTIONS = SECTIONS_PER_SIDE * SECTIONS_PER_SIDE;
    static final int CELLS_PER_SECTION_SIDE = CELLS_PER_EDGE / SECTIONS_PER_SIDE;
    static final int CELLS_PER_SECTION = CELLS_PER_SECTION_SIDE * CELLS_PER_SECTION_SIDE;

    /** Shared, read-only cells of a chunk with nothing seen. Never handed to a writer. */
    static final byte[][] ALL_BLOCKED = new byte[CELLS_PER_EDGE][CELLS_PER_EDGE];
    static {
        for (byte[] col : ALL_BLOCKED)
            Arrays.fill(col, (byte) 2);
    }

    public final long gridId;
    volatile String layer = "outside";
    volatile long instanceId = 0;
    volatile long north = -1, south = -1, east = -1, west = -1;
    final List<ChunkPortal> portals = new CopyOnWriteArrayList<>();
    /** When anything in it was last seen (index copy of the newest section time). */
    volatile long lastSeen;
    /** There is a cell file (or cells waiting to be written to one). */
    volatile boolean hasCells;
    /** This session's world tile origin; not saved. */
    volatile Coord worldTileOrigin;

    private final NavMapStore store;
    private volatile Cells cells;
    volatile boolean cellsDirty;
    /** Store epoch of the last read; the least recently used loaded cells are dropped first. */
    volatile int lastUse;
    /** Until when a recorder holds this chunk's grid loaded; pinned cells are never dropped. */
    volatile long pinnedUntil;

    NavMapChunk(NavMapStore store, long gridId) {
        this.store = store;
        this.gridId = gridId;
    }

    /** Cells of one chunk: walkability ([x][y], 0 walkable, 2 blocked), seen bits, and per-section seen times. */
    static final class Cells {
        final byte[][] walk;
        final long[] seen = new long[(CELLS_PER_EDGE * CELLS_PER_EDGE + 63) / 64];
        final int[] seenPerSection = new int[SECTIONS];
        final long[] sectionSeen = new long[SECTIONS];

        Cells() {
            walk = new byte[CELLS_PER_EDGE][CELLS_PER_EDGE];
            for (byte[] col : walk)
                Arrays.fill(col, (byte) 2);
        }

        boolean isSeen(int cx, int cy) {
            int i = cx * CELLS_PER_EDGE + cy;
            return (seen[i >>> 6] & (1L << (i & 63))) != 0;
        }

        /** Marks a cell seen; true if it was not before. */
        boolean markSeen(int cx, int cy) {
            int i = cx * CELLS_PER_EDGE + cy;
            long bit = 1L << (i & 63);
            if ((seen[i >>> 6] & bit) != 0)
                return false;
            seen[i >>> 6] |= bit;
            seenPerSection[section(cx, cy)]++;
            return true;
        }

        void recount() {
            Arrays.fill(seenPerSection, 0);
            for (int x = 0; x < CELLS_PER_EDGE; x++)
                for (int y = 0; y < CELLS_PER_EDGE; y++)
                    if (isSeen(x, y))
                        seenPerSection[section(x, y)]++;
        }
    }

    static int section(int cx, int cy) {
        return (cy / CELLS_PER_SECTION_SIDE) * SECTIONS_PER_SIDE + cx / CELLS_PER_SECTION_SIDE;
    }

    /** The loaded cells, loading them if needed; null for a chunk with nothing seen. */
    Cells loaded() {
        lastUse = store.epoch;
        Cells c = cells;
        if (c != null || !hasCells)
            return c;
        boolean loadedNow = false;
        synchronized (this) {
            if (cells == null && hasCells) {
                cells = store.loadCells(this);
                loadedNow = true;
            }
            c = cells;
        }
        // Outside this chunk's lock: making room takes other chunks' locks.
        if (loadedNow)
            store.noteLoaded(this);
        return c;
    }

    /** Cells to record into, created on first use. */
    Cells writable() {
        Cells c = loaded();
        if (c != null)
            return c;
        boolean created = false;
        synchronized (this) {
            if (cells == null) {
                cells = new Cells();
                hasCells = true;
                created = true;
            }
            c = cells;
        }
        if (created)
            store.noteLoaded(this);
        return c;
    }

    /** Drops loaded cells that are saved and not pinned; true if dropped. */
    synchronized boolean evict(long now) {
        if (cells == null || cellsDirty || now < pinnedUntil)
            return false;
        cells = null;
        return true;
    }

    boolean cellsLoaded() {
        return cells != null;
    }

    /** Loaded cells without loading or touching the LRU, for saving. */
    Cells cellsIfLoaded() {
        return cells;
    }

    /** Puts cells read from the classic map in place, marked unsaved. */
    void adopt(Cells c) {
        synchronized (this) {
            cells = c;
            hasCells = true;
            cellsDirty = true;
        }
        store.noteLoaded(this);
    }

    // ---- NavChunk ----

    @Override public long gridId() { return gridId; }
    @Override public String layer() { return layer; }
    @Override public long instanceId() { return instanceId; }
    @Override public long neighborNorth() { return north; }
    @Override public long neighborSouth() { return south; }
    @Override public long neighborEast() { return east; }
    @Override public long neighborWest() { return west; }
    @Override public List<ChunkPortal> portals() { return portals; }
    @Override public Coord worldTileOrigin() { return worldTileOrigin; }
    @Override public long lastUpdated() { return lastSeen; }

    @Override
    public byte[][] cells() {
        Cells c = loaded();
        return c == null ? ALL_BLOCKED : c.walk;
    }

    @Override
    public boolean isObserved(int cx, int cy) {
        if (cx < 0 || cx >= CELLS_PER_EDGE || cy < 0 || cy >= CELLS_PER_EDGE)
            return false;
        Cells c = loaded();
        return c != null && c.isSeen(cx, cy);
    }

    @Override
    public boolean isSectionFullyObserved(int section) {
        if (section < 0 || section >= SECTIONS)
            return false;
        Cells c = loaded();
        return c != null && c.seenPerSection[section] >= CELLS_PER_SECTION;
    }

    @Override
    public long sectionSeen(int section) {
        Cells c = loaded();
        return (c == null || section < 0 || section >= SECTIONS) ? 0 : c.sectionSeen[section];
    }

    @Override
    public String toString() {
        return "NavMapChunk[" + gridId + ", " + layer + ", #" + instanceId + ", portals=" + portals.size() + "]";
    }
}

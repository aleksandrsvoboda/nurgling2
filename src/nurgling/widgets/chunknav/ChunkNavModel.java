package nurgling.widgets.chunknav;

import haven.Coord;
import haven.MapFile;
import nurgling.navigation.ChunkNavData;
import nurgling.navigation.ChunkNavManager;
import nurgling.minelevel.MineLevelStore;
import nurgling.navigation.ChunkPortal;

import java.util.*;

/**
 * One snapshot of the ChunkNav graph, placed on the map file: for every recorded chunk, the map segment and the
 * grid spot in it where the minimap draws that grid. Chunks the map file doesn't know are kept apart as unplaced.
 * Built off the UI thread; immutable once built.
 */
final class ChunkNavModel {
    final List<ChunkNavData> chunks;
    final Map<Long, ChunkNavData> byId;
    /** gridId -> where the map file has that grid; only placed chunks. */
    final Map<Long, MapFile.GridInfo> where;
    /** segment id -> grid coordinate in the segment -> chunk. */
    final Map<Long, Map<Coord, ChunkNavData>> bySeg;
    final List<ChunkNavData> unplaced;
    /** Hops from the player's chunk to each chunk the planner can reach; null when the player's chunk isn't recorded. */
    final Map<Long, Integer> hops;
    final int portals, linkedPortals;
    /** Places in display order: surface first, then mine levels, interiors, cellars, and chunks not on the map. */
    final List<Place> places;
    private final Map<Long, Place> placeOfSeg = new HashMap<>();
    private final Place unplacedPlace;

    enum Kind {SURFACE, MINE, INTERIOR, CELLAR, UNPLACED}

    /** One map segment's recorded chunks: a stretch of surface, a mine level, a building interior, a cellar. */
    static final class Place {
        final long seg;
        final Kind kind;
        final Integer level;
        final List<ChunkNavData> chunks = new ArrayList<>();
        String name;
        Place(long seg, Kind kind, Integer level) {this.seg = seg; this.kind = kind; this.level = level;}
    }

    private ChunkNavModel(List<ChunkNavData> chunks, Map<Long, MapFile.GridInfo> where, Map<Long, Integer> hops,
                          MineLevelStore mines) {
        this.chunks = chunks;
        this.where = where;
        this.hops = hops;
        Map<Long, ChunkNavData> byId = new HashMap<>(chunks.size() * 2);
        Map<Long, Map<Coord, ChunkNavData>> bySeg = new HashMap<>();
        List<ChunkNavData> unplaced = new ArrayList<>();
        int portals = 0, linked = 0;
        for (ChunkNavData c : chunks) {
            byId.put(c.gridId, c);
            MapFile.GridInfo info = where.get(c.gridId);
            if (info == null)
                unplaced.add(c);
            else
                bySeg.computeIfAbsent(info.seg, k -> new HashMap<>()).put(info.sc, c);
            for (ChunkPortal p : c.portals) {
                portals++;
                if (p.connectsToGridId != -1) linked++;
            }
        }
        this.byId = byId;
        this.bySeg = bySeg;
        this.unplaced = unplaced;
        this.portals = portals;
        this.linkedPortals = linked;
        this.unplacedPlace = new Place(0, Kind.UNPLACED, null);
        this.unplacedPlace.chunks.addAll(unplaced);
        this.unplacedPlace.name = ChunkNavText.get("chunknav.place.unplaced");
        this.places = buildPlaces(mines);
    }

    static final ChunkNavModel EMPTY = new ChunkNavModel(Collections.emptyList(), Collections.emptyMap(), null, null);

    private List<Place> buildPlaces(MineLevelStore mines) {
        for (Map.Entry<Long, Map<Coord, ChunkNavData>> e : bySeg.entrySet()) {
            Kind kind = Kind.SURFACE;
            Integer level = null;
            for (ChunkNavData c : e.getValue().values()) {
                String layer = ChunkNavText.layer(c);
                if (layer.equals("cellar")) {kind = Kind.CELLAR; break;}
                if (layer.equals("inside")) {kind = Kind.INTERIOR; break;}
                if (mines != null && mines.has(c.gridId)) {
                    kind = Kind.MINE;
                    Integer l = mines.level(c.gridId);
                    if (l != null) level = l;
                }
            }
            Place p = new Place(e.getKey(), kind, level);
            p.chunks.addAll(e.getValue().values());
            placeOfSeg.put(p.seg, p);
        }
        List<Place> res = new ArrayList<>(placeOfSeg.values());
        res.sort(Comparator.comparingInt((Place p) -> p.kind.ordinal())
                .thenComparingInt(p -> p.level == null ? Integer.MAX_VALUE : p.level)
                .thenComparingInt(p -> -p.chunks.size()));
        /* Names: the biggest surface piece is "Surface"; a building inside is named after the door that leads in,
         * a cellar after the building above it. */
        int surfaces = 0;
        Map<String, Integer> seen = new HashMap<>();
        for (Place p : res) {
            if (p.kind != Kind.SURFACE) continue;
            p.name = surfaces++ == 0 ? ChunkNavText.get("chunknav.place.surface") : ChunkNavText.get("chunknav.place.surface_piece", surfaces);
        }
        for (Kind k : new Kind[] {Kind.MINE, Kind.INTERIOR, Kind.CELLAR}) {
            for (Place p : res) {
                if (p.kind != k) continue;
                String base;
                if (k == Kind.MINE) {
                    base = p.level == null ? ChunkNavText.get("chunknav.place.mine_unknown") : ChunkNavText.get("chunknav.place.mine", p.level);
                } else {
                    ChunkPortal in = entrance(p);
                    if (k == Kind.INTERIOR) {
                        base = in == null ? ChunkNavText.get("chunknav.place.interior") : ChunkNavText.gobTitle(in.gobName);
                    } else {
                        Place above = in == null ? null : placeOf(sourceOf(in));
                        base = above == null || above.name == null ? ChunkNavText.get("chunknav.place.cellar")
                                : ChunkNavText.get("chunknav.place.cellar_of", above.name);
                    }
                }
                int n = seen.merge(base, 1, Integer::sum);
                p.name = n == 1 ? base : base + " #" + n;
            }
        }
        if (!unplacedPlace.chunks.isEmpty()) res.add(unplacedPlace);
        return Collections.unmodifiableList(res);
    }

    /** A linked portal in another place that leads into this one. */
    private ChunkPortal entrance(Place p) {
        Set<Long> ids = new HashSet<>();
        for (ChunkNavData c : p.chunks) ids.add(c.gridId);
        for (ChunkNavData c : chunks) {
            if (ids.contains(c.gridId)) continue;
            for (ChunkPortal portal : c.portals)
                if (ids.contains(portal.connectsToGridId)) return portal;
        }
        return null;
    }

    private ChunkNavData sourceOf(ChunkPortal portal) {
        for (ChunkNavData c : chunks)
            if (c.portals.contains(portal)) return c;
        return null;
    }

    /** The place a chunk belongs to (the unplaced pseudo-place for chunks not on the map). */
    Place placeOf(ChunkNavData c) {
        if (c == null) return null;
        MapFile.GridInfo info = where.get(c.gridId);
        Place p = info == null ? null : placeOfSeg.get(info.seg);
        return p == null ? unplacedPlace : p;
    }

    Place placeOfSeg(long seg) {
        return placeOfSeg.get(seg);
    }

    String placeName(ChunkNavData c) {
        Place p = placeOf(c);
        return p == null || p.name == null ? "?" : p.name;
    }

    /**
     * Cheap fingerprint of the graph, polled on the UI thread to see whether a rebuild is needed: it moves when a
     * chunk is added, removed or re-recorded, or a portal is added or linked.
     */
    static long signature(Collection<ChunkNavData> chunks) {
        long sig = chunks.size();
        for (ChunkNavData c : chunks) {
            long h = c.gridId * 31 + c.lastUpdated;
            for (ChunkPortal p : c.portals)
                h = h * 17 + (p.connectsToGridId == -1 ? 1 : p.connectsToGridId);
            sig += h * 0x9E3779B97F4A7C15L;
        }
        return sig;
    }

    /**
     * Build a snapshot. {@code known} caches map positions between builds (grid info is a disk read per grid);
     * {@code full} re-reads every position, which picks up segment merges.
     */
    static ChunkNavModel build(ChunkNavManager mgr, MapFile file, MineLevelStore mines, long playerChunk,
                               Map<Long, MapFile.GridInfo> known, boolean full) {
        List<ChunkNavData> chunks = new ArrayList<>(mgr.getGraph().getAllChunks());
        Map<Long, MapFile.GridInfo> where = new HashMap<>(chunks.size() * 2);
        List<Long> resolve = new ArrayList<>();
        for (ChunkNavData c : chunks) {
            MapFile.GridInfo info = full ? null : known.get(c.gridId);
            if (info != null)
                where.put(c.gridId, info);
            else
                resolve.add(c.gridId);
        }
        if (file != null && !resolve.isEmpty()) {
            file.lock.readLock().lock();
            try {
                for (long id : resolve) {
                    MapFile.GridInfo info = file.gridinfo.get(id);
                    if (info != null) {
                        where.put(id, info);
                        known.put(id, info);
                    } else {
                        known.remove(id);
                    }
                }
            } finally {
                file.lock.readLock().unlock();
            }
        }
        Map<Long, ChunkNavData> ids = new HashMap<>(chunks.size() * 2);
        for (ChunkNavData c : chunks) ids.put(c.gridId, c);
        return new ChunkNavModel(chunks, where, ChunkPaint.reach(ids, playerChunk), mines);
    }

    /** Where a chunk sits on the map, or null when it is unplaced. */
    MapFile.GridInfo at(long gridId) {
        return where.get(gridId);
    }

    /** The chunk at a grid spot of a segment, or null. */
    ChunkNavData chunkAt(long seg, Coord sc) {
        Map<Coord, ChunkNavData> g = bySeg.get(seg);
        return g == null ? null : g.get(sc);
    }
}

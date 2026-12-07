package nurgling.navigation.navmap;

import haven.*;
import nurgling.NGameUI;
import nurgling.NHitBox;
import nurgling.navigation.ChunkPortal;
import nurgling.pf.NHitBoxD;

import java.util.*;

import static nurgling.navigation.ChunkNavConfig.*;

/**
 * Records what a session sees into the new map. Cell rules (terrain names, hitbox to cell projection, passable
 * portals and open gates, the 50-cell window) are copied from the classic {@code ChunkNavRecorder}; what differs:
 * <ul>
 * <li><b>One moment per pass.</b> Grids, gobs, tiles and the player are captured together under the game's locks
 *     and tagged with {@link MCache#mapresetseq}. A pass is applied only if no teleport happened in between, so a
 *     door trip can no longer relabel or overwrite grids with what is seen on the other side.</li>
 * <li><b>No relabelling.</b> A grid's layer and instance are set when its chunk is created, from the teleport
 *     epoch's context ({@link NavMapPortals}); later passes only add cells, links and portals.</li>
 * <li><b>Animals, other players and vehicles are not walls.</b> They move; the local pathfinder walks around them.</li>
 * <li><b>Writes follow changes.</b> A chunk is marked for saving only when a cell or a section's (hourly) seen time
 *     actually changed.</li>
 * <li><b>Portals in view are spotted</b> (kept, not used by the planner until walked through), and a linked portal
 *     whose spot stays in plain view without it is marked missing.</li>
 * </ul>
 */
final class NavMapRecorder {
    private static final long PASS_EVERY_MS = 2_000;
    private static final int VISIBLE_RADIUS_CELLS = 50;
    private static final int VISIBLE_RADIUS_TILES = VISIBLE_RADIUS_CELLS / CELLS_PER_TILE + 1;
    private static final long HOUR = 3_600_000L;
    /** A portal whose spot is this close and in view three passes in a row without it is missing. */
    private static final int MISSING_RADIUS_TILES = 15;
    private static final int MISSING_STREAK = 3;
    /** Right after a teleport gobs are still arriving; no missing checks until then. */
    private static final long MISSING_SETTLE_MS = 5_000;
    private static final long PIN_MS = 15_000;

    private static final String[] BLOCKED_TILES = {"gfx/tiles/nil", "gfx/tiles/cave", "gfx/tiles/rocks",
            "gfx/tiles/deep", "gfx/tiles/odeep"};
    private static final String[] WALKABLE_CAVE_TILES = {"gfx/tiles/deepcave", "gfx/tiles/deeptangle"};
    private static final String[] PORTAL_PATTERNS = {"door", "cellar", "minehole", "ladder", "cavein", "caveout",
            "stairs", "stonemansion", "logcabin", "timberhouse", "stonestead", "greathall", "stonetower", "windmill",
            "primitivetent", "greenhouse", "thatchedhut"};

    private final NavMapStore store;
    private final NavMapPortals portals;
    private long lastPass;
    private volatile boolean passRunning;
    private final Map<String, Integer> missStreak = new HashMap<>();
    /** Grids already reported as seen from another layer this session: one warning each. */
    private final Set<Long> layerWarned = new HashSet<>();
    private int epochSeq = Integer.MIN_VALUE;
    private long epochStart;

    NavMapRecorder(NavMapStore store, NavMapPortals portals) {
        this.store = store;
        this.portals = portals;
    }

    /** Same names the classic tracker treats as portals; water gates are not. */
    static boolean isPortalName(String name) {
        if (name == null) return false;
        String n = name.toLowerCase();
        if (n.contains("water") || n.contains("floodgate")) return false;
        for (String p : PORTAL_PATTERNS)
            if (n.contains(p)) return true;
        return false;
    }

    /** A gob that is not a lasting obstacle: animals, people and vehicles move. */
    static boolean isTransient(String name) {
        return name.startsWith("gfx/kritter/") || name.startsWith("gfx/borka/") || name.startsWith("gfx/terobjs/vehicle/");
    }

    // ---- capture ----

    private static final class GridSnap {
        final long id;
        final Coord ul, gc;

        GridSnap(MCache.Grid g) {
            id = g.id;
            ul = g.ul;
            gc = g.gc;
        }
    }

    private static final class GobSnap {
        final Coord2d rc;
        final double a;
        final NHitBox box;
        final NHitBox[] parts;

        GobSnap(Gob g) {
            rc = g.rc;
            a = g.a;
            box = g.ngob.hitBox;
            parts = g.ngob.hitBoxParts;
        }
    }

    private static final class PortalSnap {
        final String name, hash;
        final Coord tile;

        PortalSnap(Gob g) {
            name = g.ngob.name;
            hash = NavMapPortals.portalHash(g);
            tile = g.rc.floor(MCache.tilesz);
        }
    }

    /** Everything one pass needs, captured at one moment. */
    private static final class Pass {
        MCache map;
        int seq;
        long when;
        Coord playerTile, playerCell;
        final List<GridSnap> grids = new ArrayList<>();
        final List<GobSnap> blocking = new ArrayList<>();
        final List<PortalSnap> portalGobs = new ArrayList<>();
        final Set<String> presentHashes = new HashSet<>();
        Coord tileOrigin;
        boolean[][] tileBlocked;
        NavMapPortals.Context ctx;
    }

    private Pass capture(NGameUI gui) {
        if (gui == null || gui.map == null || gui.map.glob == null || gui.map.glob.map == null)
            return null;
        Glob glob = gui.map.glob;
        MCache map = glob.map;
        Gob player = gui.map.player();
        if (player == null)
            return null;
        Pass p = new Pass();
        p.map = map;
        p.seq = map.mapresetseq;
        p.when = System.currentTimeMillis();
        p.ctx = portals.context(p.seq);
        p.playerTile = player.rc.floor(MCache.tilesz);
        p.playerCell = nurgling.pf.Utils.toPfGrid(player.rc);
        long riddenId = nurgling.actions.mount.HorseRide.riddenId(gui);
        synchronized (map.grids) {
            for (MCache.Grid g : map.grids.values())
                if (g != null && g.ul != null)
                    p.grids.add(new GridSnap(g));
        }
        synchronized (glob.oc) {
            for (Gob g : glob.oc) {
                if (g.ngob == null || g.ngob.name == null || g.id == player.id || g.id == riddenId)
                    continue;
                String name = g.ngob.name;
                if (isPortalName(name)) {
                    p.portalGobs.add(new PortalSnap(g));
                    p.presentHashes.add(NavMapPortals.portalHash(g));
                }
                if (g.ngob.hitBox == null || g.getattr(Following.class) != null || isTransient(name))
                    continue;
                if (isPassable(name, g.ngob.getModelAttribute()))
                    continue;
                p.blocking.add(new GobSnap(g));
            }
        }
        int r = VISIBLE_RADIUS_TILES;
        p.tileOrigin = p.playerTile.sub(r, r);
        p.tileBlocked = new boolean[2 * r + 1][2 * r + 1];
        for (int x = 0; x <= 2 * r; x++)
            for (int y = 0; y <= 2 * r; y++)
                p.tileBlocked[x][y] = isTileBlocked(map, p.tileOrigin.add(x, y));
        return p;
    }

    private static boolean isTileBlocked(MCache map, Coord tile) {
        try {
            String name = map.tilesetname(map.gettile(tile));
            if (name == null) return true;
            for (String w : WALKABLE_CAVE_TILES)
                if (name.startsWith(w)) return false;
            for (String b : BLOCKED_TILES)
                if (name.startsWith(b)) return true;
            return false;
        } catch (Loading e) {
            return true;   // not loaded: blocked, as in the classic recorder
        }
    }

    /** Portal gobs you walk through, and open gates (classic rules). */
    private static boolean isPassable(String name, long modelAttribute) {
        String n = name.toLowerCase();
        if (n.endsWith("-door")) return true;
        if (n.contains("/cellardoor") || n.contains("/cellarstairs")) return true;
        if (n.contains("/ladder")) return true;
        if (n.contains("/cavein") || n.contains("/caveout")) return true;
        if (n.contains("/polegate") || n.contains("/polebiggate") || n.contains("/palisadegate")
                || n.contains("/palisadebiggate") || n.contains("/drystonewallgate") || n.contains("/drystonewallbiggate"))
            return modelAttribute == 1L;
        return n.contains("/minehole");
    }

    // ---- ticking ----

    /** Every 2 s on the UI thread: capture now, apply on the store's recorder thread. */
    void uiTick(NGameUI gui) {
        long now = System.currentTimeMillis();
        if (passRunning || now - lastPass < PASS_EVERY_MS)
            return;
        lastPass = now;
        Pass p = capture(gui);
        if (p == null)
            return;
        passRunning = true;
        store.recorderThread().execute(() -> {
            try {
                apply(p);
            } finally {
                passRunning = false;
            }
        });
    }

    /** Before a plan or after a walk: capture and apply on the calling thread. */
    void recordNow(NGameUI gui) {
        Pass p = capture(gui);
        if (p != null)
            apply(p);
    }

    // ---- applying ----

    private void apply(Pass p) {
        if (p.map.mapresetseq != p.seq) {
            store.passesDropped.incrementAndGet();
            return;   // a teleport since the capture: what it saw belongs to the place the player left
        }
        store.passesApplied.incrementAndGet();
        store.epoch++;
        long hour = p.when - Math.floorMod(p.when, HOUR);
        boolean structural = false;
        synchronized (store.recordLock) {
            if (p.seq != epochSeq) {
                epochSeq = p.seq;
                epochStart = p.when;
                missStreak.clear();
            }
            Map<Long, NavMapChunk> inPass = new HashMap<>();
            for (GridSnap g : p.grids) {
                NavMapChunk c = store.graph.getChunk(g.id);
                if (c == null) {
                    if (p.ctx == null)
                        continue;   // where the player is isn't settled yet; next pass
                    c = store.createChunk(g.id, p.ctx.layer, p.ctx.instance);
                    structural = true;
                    System.out.println("[NavMap] new chunk " + g.id + ": " + p.ctx.layer + ", instance " + p.ctx.instance);
                } else if (c.instanceId == 0 && p.ctx != null) {
                    c.instanceId = p.ctx.instance;
                    structural = true;
                    store.indexChanged();
                }
                else if (p.ctx != null && !Objects.equals(c.layer, p.ctx.layer) && layerWarned.add(g.id))
                    System.out.println("[NavMap] LAYER MISMATCH: grid " + g.id + " is on the map as " + c.layer
                            + " but is in view from " + p.ctx.layer + " (kept as " + c.layer + ")");
                c.worldTileOrigin = g.ul;
                c.pinnedUntil = p.when + PIN_MS;
                inPass.put(g.id, c);
                recordCells(p, g, c, hour);
            }
            structural |= linkNeighbours(p, inPass);
            spotPortals(p, inPass);
            if (p.when - epochStart >= MISSING_SETTLE_MS)
                checkMissing(p, inPass);
        }
        if (structural)
            store.graph.changed();
    }

    private void recordCells(Pass p, GridSnap g, NavMapChunk c, long hour) {
        Coord cellOrigin = g.ul.mul(CELLS_PER_TILE);
        int x0 = Math.max(0, p.playerCell.x - VISIBLE_RADIUS_CELLS - cellOrigin.x);
        int x1 = Math.min(CELLS_PER_EDGE - 1, p.playerCell.x + VISIBLE_RADIUS_CELLS - cellOrigin.x);
        int y0 = Math.max(0, p.playerCell.y - VISIBLE_RADIUS_CELLS - cellOrigin.y);
        int y1 = Math.min(CELLS_PER_EDGE - 1, p.playerCell.y + VISIBLE_RADIUS_CELLS - cellOrigin.y);
        if (x0 > x1 || y0 > y1)
            return;   // nothing of this grid is in view
        Set<Long> gobCells = blockedCells(p, g);
        NavMapChunk.Cells cells = c.writable();
        boolean changed = false;
        boolean[] touched = new boolean[NavMapChunk.SECTIONS];
        for (int cx = x0; cx <= x1; cx++) {
            for (int cy = y0; cy <= y1; cy++) {
                int tx = Math.floorDiv(cellOrigin.x + cx, CELLS_PER_TILE) - p.tileOrigin.x;
                int ty = Math.floorDiv(cellOrigin.y + cy, CELLS_PER_TILE) - p.tileOrigin.y;
                boolean terrain = tx < 0 || ty < 0 || tx >= p.tileBlocked.length || ty >= p.tileBlocked.length
                        || p.tileBlocked[tx][ty];
                byte v = (terrain || gobCells.contains(((long) cx << 32) | cy)) ? (byte) 2 : (byte) 0;
                if (cells.walk[cx][cy] != v) {
                    cells.walk[cx][cy] = v;
                    changed = true;
                }
                changed |= cells.markSeen(cx, cy);
                touched[NavMapChunk.section(cx, cy)] = true;
            }
        }
        for (int s = 0; s < touched.length; s++) {
            if (touched[s] && cells.sectionSeen[s] != hour) {
                cells.sectionSeen[s] = hour;
                changed = true;
            }
        }
        if (changed)
            c.cellsDirty = true;
        if (hour > c.lastSeen) {
            c.lastSeen = hour;
            store.indexChanged();
        }
    }

    /** Cells of this grid covered by a blocking gob, as (x << 32) | y; the classic projection. */
    private static Set<Long> blockedCells(Pass p, GridSnap g) {
        Set<Long> res = new HashSet<>();
        Coord2d ul = g.ul.mul(MCache.tilesz);
        Coord2d br = g.ul.add(CHUNK_SIZE, CHUNK_SIZE).mul(MCache.tilesz);
        Coord origin = g.ul.mul(CELLS_PER_TILE);
        double h = MCache.tilehsz.x;
        for (GobSnap s : p.blocking) {
            if (s.rc.x < ul.x - 50 || s.rc.x > br.x + 50 || s.rc.y < ul.y - 50 || s.rc.y > br.y + 50)
                continue;
            if (s.parts != null) {
                // Parts of a gob walked through between them (tunnel posts) block only cells whose centre they cover.
                for (NHitBoxD part : NHitBoxD.parts(s.parts, s.rc, s.a)) {
                    Coord2d pu = part.getCircumscribedUL(), pb = part.getCircumscribedBR();
                    for (int px = (int) Math.floor(pu.x / h); px <= (int) Math.floor(pb.x / h); px++)
                        for (int py = (int) Math.floor(pu.y / h); py <= (int) Math.floor(pb.y / h); py++) {
                            double cx = (px + 0.5) * h, cy = (py + 0.5) * h;
                            if (cx >= pu.x && cx <= pb.x && cy >= pu.y && cy <= pb.y)
                                add(res, px - origin.x, py - origin.y);
                        }
                }
                continue;
            }
            NHitBoxD box = new NHitBoxD(s.box.begin, s.box.end, s.rc, s.a);
            Coord2d bu = box.getCircumscribedUL(), bb = box.getCircumscribedBR();
            int cx0 = (int) Math.floor(bu.x / MCache.tilehsz.x), cy0 = (int) Math.floor(bu.y / MCache.tilehsz.y);
            int cx1 = (int) Math.ceil(bb.x / MCache.tilehsz.x), cy1 = (int) Math.ceil(bb.y / MCache.tilehsz.y);
            for (int px = cx0; px <= cx1; px++) {
                for (int py = cy0; py <= cy1; py++) {
                    double minX = px * MCache.tilehsz.x, minY = py * MCache.tilehsz.y;
                    double maxX = (px + 1) * MCache.tilehsz.x, maxY = (py + 1) * MCache.tilehsz.y;
                    if (maxX >= bu.x && minX <= bb.x && maxY >= bu.y && minY <= bb.y)
                        add(res, px - origin.x, py - origin.y);
                }
            }
        }
        return res;
    }

    private static void add(Set<Long> res, int lx, int ly) {
        if (lx >= 0 && lx < CELLS_PER_EDGE && ly >= 0 && ly < CELLS_PER_EDGE)
            res.add(((long) lx << 32) | (ly & 0xFFFFFFFFL));
    }

    /**
     * Neighbour links between grids captured together. All grids of one pass belong to one teleport epoch, so they are
     * the same place; links are still only made between chunks of the same known instance (as the classic recorder).
     */
    private boolean linkNeighbours(Pass p, Map<Long, NavMapChunk> inPass) {
        boolean changed = false;
        for (GridSnap a : p.grids) {
            NavMapChunk ca = inPass.get(a.id);
            if (ca == null || ca.instanceId == 0)
                continue;
            for (GridSnap b : p.grids) {
                if (a == b)
                    continue;
                NavMapChunk cb = inPass.get(b.id);
                if (cb == null || cb.instanceId != ca.instanceId)
                    continue;
                int dx = b.gc.x - a.gc.x, dy = b.gc.y - a.gc.y;
                if (dx == 0 && dy == -1 && ca.north != b.id) { ca.north = b.id; changed = true; }
                else if (dx == 0 && dy == 1 && ca.south != b.id) { ca.south = b.id; changed = true; }
                else if (dx == 1 && dy == 0 && ca.east != b.id) { ca.east = b.id; changed = true; }
                else if (dx == -1 && dy == 0 && ca.west != b.id) { ca.west = b.id; changed = true; }
            }
        }
        if (changed)
            store.indexChanged();
        return changed;
    }

    /** Portals in view that the map doesn't have yet are kept as spotted: known, not linked, not planned through. */
    private void spotPortals(Pass p, Map<Long, NavMapChunk> inPass) {
        boolean changed = false;
        for (PortalSnap s : p.portalGobs) {
            GridSnap g = gridOf(p, s.tile);
            NavMapChunk c = g == null ? null : inPass.get(g.id);
            if (c == null)
                continue;
            Coord local = s.tile.sub(g.ul);
            ChunkPortal known = NavMapPortals.find(c, s.hash, s.name, local);
            if (known == null) {
                ChunkPortal.PortalType type = ChunkPortal.classifyPortal(s.name);
                c.portals.add(new ChunkPortal(s.hash, s.name, type == null ? ChunkPortal.PortalType.DOOR : type, local));
                changed = true;
            } else if (known.missing && s.hash.equals(known.gobHash)) {
                known.missing = false;
                changed = true;
            }
        }
        if (changed)
            store.indexChanged();
    }

    /** A portal whose spot is close and in view several passes in a row, with no gob of its hash there, is missing. */
    private void checkMissing(Pass p, Map<Long, NavMapChunk> inPass) {
        boolean changed = false;
        for (GridSnap g : p.grids) {
            NavMapChunk c = inPass.get(g.id);
            if (c == null)
                continue;
            for (ChunkPortal portal : c.portals) {
                // Hashes made up from a gob id (no stable hash) can't be matched later: never judged missing.
                if (portal.localCoord == null || portal.gobHash == null || portal.missing || portal.gobHash.startsWith("portal_"))
                    continue;
                Coord at = g.ul.add(portal.localCoord);
                if (Math.max(Math.abs(at.x - p.playerTile.x), Math.abs(at.y - p.playerTile.y)) > MISSING_RADIUS_TILES)
                    continue;
                if (p.presentHashes.contains(portal.gobHash)) {
                    missStreak.remove(portal.gobHash);
                    continue;
                }
                // Not under its hash, but one of its kind stands on its spot (a hash recorded by another client
                // version, say): it is there; take the hash it has now.
                PortalSnap same = sameKindNear(p, portal, at);
                if (same != null) {
                    missStreak.remove(portal.gobHash);
                    portal.gobHash = same.hash;
                    changed = true;
                    continue;
                }
                int n = missStreak.merge(portal.gobHash, 1, Integer::sum);
                if (n >= MISSING_STREAK) {
                    portal.missing = true;
                    missStreak.remove(portal.gobHash);
                    changed = true;
                    System.out.println("[NavMap] " + NavMapPortals.shortName(portal.gobName) + " in " + c.gridId
                            + " is gone from its spot; not planning through it until it is seen again");
                }
            }
        }
        if (changed)
            store.indexChanged();
    }

    /** A portal gob of the same resource within reach of a recorded spot (a building's door spot is off its centre). */
    private static PortalSnap sameKindNear(Pass p, ChunkPortal portal, Coord at) {
        int tol = 3 + (int) Math.ceil(NavMapPortals.doorOffset(portal.gobName));
        for (PortalSnap s : p.portalGobs)
            if (s.name.equals(portal.gobName) && Math.max(Math.abs(s.tile.x - at.x), Math.abs(s.tile.y - at.y)) <= tol)
                return s;
        return null;
    }

    private static GridSnap gridOf(Pass p, Coord tile) {
        for (GridSnap g : p.grids)
            if (tile.x >= g.ul.x && tile.x < g.ul.x + CHUNK_SIZE && tile.y >= g.ul.y && tile.y < g.ul.y + CHUNK_SIZE)
                return g;
        return null;
    }
}

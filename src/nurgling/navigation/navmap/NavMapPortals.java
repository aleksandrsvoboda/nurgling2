package nurgling.navigation.navmap;

import haven.Coord;
import haven.Coord2d;
import haven.Gob;
import haven.Loading;
import haven.MCache;
import nurgling.NGameUI;
import nurgling.navigation.ChunkNavManager;
import nurgling.navigation.ChunkPortal;
import nurgling.tasks.GateDetector;

import java.util.ArrayList;
import java.util.List;

/**
 * The new map's door tracker, one per session, ticked on the UI thread only (no sleeping, nothing caught).
 *
 * <p>Differences from the classic {@code PortalTraversalTracker}, from the building-door bug:
 * <ul>
 * <li>Which portal was used comes from the right-click itself, noted the moment it is sent ({@code NMapView.wdgmsg}),
 *     the player's and every bot's alike; not from {@code LastActions}, which bot clicks never set. So bots' trips
 *     link doors too.</li>
 * <li>A teleport is {@link MCache#mapresetseq} moving (every door, ladder, minehole and cellar sends one; a walk
 *     across a grid border does not), not "the player's grid id changed".</li>
 * <li>A click is used for one teleport only, and only if it came shortly before it.</li>
 * <li>Each teleport decides once where the player is: the layer and instance of the chunk they landed in if it is
 *     known, else from the exit portal, else from a look around. Chunks created in that epoch take it; existing chunks
 *     are never relabelled.</li>
 * </ul>
 */
final class NavMapPortals {
    /** A click this long before a teleport can still be what caused it (the walk to the door comes first). */
    private static final long CLICK_VALID_MS = 30_000;
    /** How long after a teleport to keep looking for the exit portal before deciding without it. */
    private static final long EXIT_WAIT_MS = 5_000;
    /** With no click to go by, how long gobs get to load before looking around. */
    private static final long SETTLE_MS = 1_500;
    /** The exit portal must be about where the player landed. */
    private static final double EXIT_MAX_DIST = 8 * MCache.tilesz.x;

    /** Where the player is: the layer and instance every chunk created in this teleport epoch gets. */
    static final class Context {
        final int seq;
        final String layer;
        final long instance;

        Context(int seq, String layer, long instance) {
            this.seq = seq;
            this.layer = layer;
            this.instance = instance;
        }
    }

    /** A portal the player or a bot right-clicked, as it was the last time it was seen before a teleport. */
    private static final class Click {
        long at;
        long gobId;
        String name;
        String hash;
        long gridId = -1;
        Coord local;
        Context ctx;
    }

    private final NavMapStore store;
    private volatile Context ctx;
    private int seq = Integer.MIN_VALUE;
    private long epochStart;
    private Context prevCtx;
    private Click click;
    private Click teleportClick;
    private long consumedClickAt;

    NavMapPortals(NavMapStore store) {
        this.store = store;
    }

    /** The context of the given teleport epoch, or null while it is not decided yet. */
    Context context(int forSeq) {
        Context c = ctx;
        return (c != null && c.seq == forSeq) ? c : null;
    }

    /**
     * A right-click on a gob was just sent, by the player or a bot (any thread; from NMapView.wdgmsg). If it is a
     * portal, it is noted now: a teleport can follow before the next UI tick, and then the gob is gone.
     */
    synchronized void noteClick(NGameUI gui, long gobId) {
        if (gui == null || gui.map == null || gui.map.glob == null || gui.map.glob.map == null)
            return;
        Gob g = gui.map.glob.oc.getgob(gobId);
        Gob player = gui.map.player();
        if (g == null || g.ngob == null || player == null || !NavMapRecorder.isPortalName(g.ngob.name))
            return;
        Click c = new Click();
        c.at = System.currentTimeMillis();
        c.gobId = gobId;
        fillClick(c, g, player, gui.map.glob.map);
        c.ctx = ctx;
        click = c;
    }

    synchronized void uiTick(NGameUI gui) {
        if (gui == null || gui.map == null || gui.map.glob == null || gui.map.glob.map == null)
            return;
        MCache map = gui.map.glob.map;
        Gob player = gui.map.player();
        if (player == null)
            return;
        long now = System.currentTimeMillis();

        // While the clicked portal is still in view, keep its spot up to date: the last update is taken when the player
        // stands at it, which is what puts a building's door on the side they walked up to.
        if (click != null) {
            Gob g = gui.map.glob.oc.getgob(click.gobId);
            if (g != null && g.ngob != null)
                fillClick(click, g, player, map);
        }

        int s = map.mapresetseq;
        if (s != seq) {
            prevCtx = ctx;
            ctx = null;
            seq = s;
            epochStart = now;
            teleportClick = (click != null && click.at > consumedClickAt && now - click.at < CLICK_VALID_MS) ? click : null;
            click = null;
        }
        if (ctx == null)
            resolve(gui, map, player, now);
    }

    private static void fillClick(Click c, Gob g, Gob player, MCache map) {
        c.name = g.ngob.name;
        c.hash = portalHash(g);
        Coord2d at = g.rc;
        double offset = doorOffset(c.name);
        if (offset > 0) {
            // A building is one gob; its door is on the side the player walks up to (as the classic tracker places it).
            Coord2d dir = player.rc.sub(g.rc);
            double d = dir.dist(Coord2d.z);
            if (d >= 1.0)
                at = g.rc.add(new Coord2d(dir.x / d, dir.y / d).mul(offset * MCache.tilesz.x));
        }
        Coord tile = at.floor(MCache.tilesz);
        MCache.Grid grid;
        try {
            grid = map.getgridt(tile);
        } catch (Loading l) {
            return;   // keeps the spot from the last tick it was known
        }
        if (grid != null) {
            c.gridId = grid.id;
            c.local = tile.sub(grid.ul);
        }
    }

    /** Decides where the player is after a teleport (or at session start), linking the portal used if there was one. */
    private void resolve(NGameUI gui, MCache map, Gob player, long now) {
        Coord ptile = player.rc.floor(MCache.tilesz);
        MCache.Grid pgrid;
        try {
            pgrid = map.getgridt(ptile);
        } catch (Loading l) {
            return;   // right after a teleport the grid is still on its way; try next tick
        }
        if (pgrid == null)
            return;
        long toGrid = pgrid.id;
        Coord toLocal = ptile.sub(pgrid.ul);
        NavMapChunk known = store.graph.getChunk(toGrid);

        Gob exit = null;
        String exitName = null;
        if (teleportClick != null && teleportClick.name != null && !onHearthfire(gui, player)) {
            exitName = GateDetector.getDoorPair(teleportClick.name);
            if (exitName != null)
                exit = findExit(gui, player, exitName);
            if (exit == null && now - epochStart < EXIT_WAIT_MS)
                return;   // keep looking for the exit for a few ticks
        }

        Context c;
        String how;
        if (known != null && known.instanceId != 0) {
            c = new Context(seq, known.layer, known.instanceId);
            how = "already on the map";
        } else if (exit != null) {
            String exitRes = exit.ngob.name;
            c = new Context(seq, layerFromExit(exitRes), instanceFromExit(toGrid, exitRes));
            how = "from the exit " + shortName(exitRes);
        } else {
            if (now - epochStart < SETTLE_MS)
                return;
            String layer = lookAround(gui);
            c = new Context(seq, layer, "outside".equals(layer) ? ChunkNavManager.SURFACE_INSTANCE : toGrid);
            how = "from a look around";
        }
        ctx = c;
        System.out.println("[NavMap] now in grid " + toGrid + ": " + c.layer + ", instance " + c.instance + " (" + how + ")"
                + (teleportClick != null && teleportClick.name != null ? " after " + shortName(teleportClick.name)
                        + (exit == null ? ", exit not found: not linked" : "") : ""));
        if (known != null && known.instanceId == 0) {
            known.instanceId = c.instance;
            store.graph.changed();
            store.indexChanged();
        }
        if (exit != null && teleportClick != null)
            link(teleportClick, exit, toGrid, toLocal, c);
        if (teleportClick != null)
            consumedClickAt = Math.max(consumedClickAt, teleportClick.at);
        teleportClick = null;
    }

    /** Records a verified walk-through: the clicked portal and the exit it came out of lead to each other. */
    private void link(Click in, Gob exit, long toGrid, Coord toLocal, Context here) {
        if (in.gridId == -1 || in.local == null || in.hash == null)
            return;
        String exitHash = portalHash(exit);
        String exitRes = exit.ngob.name;
        synchronized (store.recordLock) {
            NavMapChunk from = store.graph.getChunk(in.gridId);
            if (from == null) {
                Context there = in.ctx != null ? in.ctx : prevCtx;
                if (there == null)
                    return;
                from = store.createChunk(in.gridId, there.layer, there.instance);
            }
            NavMapChunk to = store.graph.getChunk(toGrid);
            if (to == null)
                to = store.createChunk(toGrid, here.layer, here.instance);

            ChunkPortal entry = upsert(from, in.hash, in.name, in.local);
            entry.connectsToGridId = toGrid;
            entry.exitLocalCoord = toLocal;
            entry.lastTraversed = System.currentTimeMillis();
            entry.failures = 0;
            entry.missing = false;

            ChunkPortal back = upsert(to, exitHash, exitRes, toLocal);
            back.connectsToGridId = in.gridId;
            back.exitLocalCoord = in.local;
            back.lastTraversed = entry.lastTraversed;
            back.failures = 0;
            back.missing = false;
        }
        store.indexChanged();
        System.out.println("[NavMap] linked " + shortName(in.name) + " in " + in.gridId + " <-> " + shortName(exitRes)
                + " in " + toGrid);
    }

    /** The portal with this hash in the chunk, else one of the same kind within 3 tiles, else a new one. */
    static ChunkPortal upsert(NavMapChunk c, String hash, String name, Coord local) {
        ChunkPortal p = find(c, hash, name, local);
        if (p == null) {
            ChunkPortal.PortalType type = ChunkPortal.classifyPortal(name);
            p = new ChunkPortal(hash, name, type == null ? ChunkPortal.PortalType.DOOR : type, local);
            c.portals.add(p);
        } else {
            p.gobHash = hash;
            p.localCoord = local;
        }
        return p;
    }

    static ChunkPortal find(NavMapChunk c, String hash, String name, Coord local) {
        for (ChunkPortal p : c.portals)
            if (hash != null && hash.equals(p.gobHash))
                return p;
        if (name == null || local == null)
            return null;
        // Small buildings stand side by side closer than the tolerance; each one is matched by its hash only.
        String lower = name.toLowerCase();
        if (lower.contains("greenhouse") || lower.contains("primitivetent") || lower.contains("thatchedhut"))
            return null;
        for (ChunkPortal p : c.portals) {
            if (p.localCoord != null && name.equals(p.gobName)
                    && Math.abs(p.localCoord.x - local.x) <= 3 && Math.abs(p.localCoord.y - local.y) <= 3)
                return p;
        }
        return null;
    }

    /** A failed traversal of a portal from this chunk toward that one; three in a row and the planner stops using it. */
    void failed(long fromGrid, long toGrid) {
        NavMapChunk c = store.graph.getChunk(fromGrid);
        if (c == null)
            return;
        boolean any = false;
        for (ChunkPortal p : c.portals) {
            if (p.connectsToGridId == toGrid) {
                p.failures++;
                any = true;
                if (p.failures == ChunkPortal.MAX_FAILURES)
                    System.out.println("[NavMap] " + shortName(p.gobName) + " in " + fromGrid + " failed "
                            + p.failures + " times in a row; not planning through it until it works again");
            }
        }
        if (any)
            store.indexChanged();
    }

    private static Gob findExit(NGameUI gui, Gob player, String exitName) {
        Gob best = null;
        double bestDist = EXIT_MAX_DIST;
        List<Gob> gobs = new ArrayList<>();
        synchronized (gui.map.glob.oc) {
            for (Gob g : gui.map.glob.oc)
                gobs.add(g);
        }
        for (Gob g : gobs) {
            if (g == player || g.ngob == null || g.ngob.name == null)
                continue;
            if (!g.ngob.name.equals(exitName) && !GateDetector.isSameDoor(g.ngob.name, exitName))
                continue;
            double d = g.rc.dist(player.rc);
            if (d < bestDist) {
                bestDist = d;
                best = g;
            }
        }
        return best;
    }

    private static boolean onHearthfire(NGameUI gui, Gob player) {
        synchronized (gui.map.glob.oc) {
            for (Gob g : gui.map.glob.oc) {
                if (g.ngob == null || g.ngob.name == null || !g.ngob.name.equals("gfx/terobjs/pow"))
                    continue;
                // Only model attribute 17 is a hearth fire; standing on one means a hearth teleport, not a portal.
                if (g.ngob.getModelAttribute() == 17 && player.rc.dist(g.rc) < 11.0)
                    return true;
            }
        }
        return false;
    }

    /** The classic map's guess, used once per teleport and only when nothing better is known. */
    private static String lookAround(NGameUI gui) {
        boolean cellar = false, insideHint = false, exterior = false;
        synchronized (gui.map.glob.oc) {
            for (Gob g : gui.map.glob.oc) {
                if (g.ngob == null || g.ngob.name == null)
                    continue;
                String n = g.ngob.name.toLowerCase();
                if (n.contains("cellarstairs"))
                    cellar = true;
                else if (n.endsWith("-door") || n.contains("downstairs"))
                    insideHint = true;
                else if (ChunkPortal.isBuildingExterior(n))
                    exterior = true;
            }
        }
        if (cellar)
            return "cellar";
        return (insideHint && !exterior) ? "inside" : "outside";
    }

    /** Layer of the place an exit portal stands in (same table as the classic tracker). */
    static String layerFromExit(String exitName) {
        String n = exitName.toLowerCase();
        if (n.contains("cellardoor")) return "inside";
        if (n.contains("cellarstairs")) return "cellar";
        if (n.contains("downstairs") || n.contains("upstairs")) return "inside";
        if (n.contains("-door")) return "inside";
        return "outside";
    }

    /** Instance of the place an exit portal stands in (same rules as the classic tracker). */
    static long instanceFromExit(long toGrid, String exitName) {
        String n = exitName.toLowerCase();
        if (ChunkPortal.isBuildingExterior(exitName)) return ChunkNavManager.SURFACE_INSTANCE;
        if (n.contains("minehole")) return ChunkNavManager.SURFACE_INSTANCE;
        if (n.contains("cavein")) return ChunkNavManager.SURFACE_INSTANCE;
        return toGrid;
    }

    /** Door offset from a building's centre, in tiles; 0 for portals that stand where their gob is. */
    static double doorOffset(String name) {
        if (name == null) return 0;
        String n = name.toLowerCase();
        if (n.contains("-door")) return 0;
        if (n.contains("stonemansion")) return 6;
        if (n.contains("logcabin")) return 3;
        if (n.contains("timberhouse")) return 3;
        if (n.contains("stonestead")) return 4;
        if (n.contains("greathall")) return 5;
        if (n.contains("stonetower")) return 3;
        if (n.contains("windmill")) return 3;
        if (n.contains("primitivetent")) return 3;
        if (n.contains("greenhouse")) return 3;
        if (n.contains("thatchedhut")) return 3;
        return 0;
    }

    static String portalHash(Gob g) {
        if (g.ngob != null && g.ngob.hash != null && !g.ngob.hash.isEmpty())
            return g.ngob.hash;
        return "portal_" + g.id + "_" + (int) g.rc.x + "_" + (int) g.rc.y;
    }

    static String shortName(String res) {
        if (res == null) return "?";
        int i = res.lastIndexOf('/');
        return i < 0 ? res : res.substring(i + 1);
    }
}

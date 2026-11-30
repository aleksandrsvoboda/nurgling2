package nurgling.minelevel;

import haven.*;
import nurgling.NGameUI;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Works out which mine level this session's character is on, and records it in the world's
 * {@link MineLevelStore}.
 *
 * <p>The server never says. What the client sees (measured on a real trip): every teleport drops
 * the whole map ({@link MCache#mapresetseq}), walking into the next grid does not; after a minehole
 * the character stands next to a ladder, after a ladder next to a minehole; and mines are the only
 * places with rock, cave or dug-out floor tiles and no void ("nil") tiles - cellars have dug-out
 * floor and void, houses boards and void. The surface leads only to level 1, so arriving in a mine from the
 * surface is level 1 whatever the entrance, and climbing out to the surface by a minehole or a
 * cave mouth means we were on level 1. Roads (milestones and roadsigns) never change level: Travel
 * takes the character's body away for the road-ball preview and brings it back at the road's end.
 */
public class MineLevelTracker {
    private static final double SAMPLE_S = 0.2;
    /** How long to wait after a teleport for the terrain and the portal we stand by to load. */
    private static final double ARRIVAL_S = 3.0;
    private static final double PORTAL_TILES = 2.0;
    private static final double JUMP_TILES = 3.0;
    /** How far apart (tiles) the spots before and after a trip may be and still count as one place. */
    private static final double LINK_SLACK_TILES = 3.0;
    /** How long after Travel is pressed the road-ball preview may take to start (the walk to the post, loading). */
    private static final double ROAD_WAIT_S = 20.0;

    enum Portal {NONE, LADDER, MINEHOLE, CAVE_SURFACE, CAVE_MINE}

    /** What the badge shows: a level, or a least level when the exact one is not known yet. */
    public static final class Status {
        public final int level;
        public final boolean exact;
        public Status(int level, boolean exact) {this.level = level; this.exact = exact;}
    }

    private static final class Arrival {
        final long from;
        /** Whether the grid we left is a mine; null when that was not known (logging in). */
        final Boolean fromMine;
        /** The grid we landed on. */
        final MCache.Grid to;
        /** Where the character stood in the grid it left and in the one it landed on, in tiles from the corner. */
        final Coord2d fromAt, toAt;
        final double deadline;
        Arrival(long from, Boolean fromMine, MCache.Grid to, Coord2d fromAt, Coord2d toAt, double deadline) {
            this.from = from; this.fromMine = fromMine; this.to = to;
            this.fromAt = fromAt; this.toAt = toAt; this.deadline = deadline;
        }
    }

    private final NGameUI gui;
    private final MineLevelStore store;
    private double next = 0;
    private boolean started = false;
    private long lastGrid;
    private Coord2d lastRc;
    /** Where the character stood in lastGrid, in tiles from its corner. */
    private Coord2d lastAt;
    private int lastReset;
    private Arrival arrival = null;
    /** Grid id -> whether it is a mine; only grids whose tiles have all loaded. */
    private final Map<Long, Boolean> kinds = new LinkedHashMap<Long, Boolean>(16, 0.75f, true) {
        protected boolean removeEldestEntry(Map.Entry<Long, Boolean> e) {return(size() > 64);}
    };
    private volatile Status status = null;
    private volatile long statusGrid = 0;
    private long statusRev = -1;
    /** When Travel was last pressed on a road, or -1; and whether its preview (no player body) has begun. */
    private double roadPressed = -1;
    private boolean roadPreview = false;

    public MineLevelTracker(NGameUI gui, MineLevelStore store) {
        this.gui = gui;
        this.store = store;
    }

    public MineLevelStore store() {return(store);}

    /** The level to show for the character, or null when it is not in a mine. */
    public Status status() {return(status);}

    /** Set the level of the grid the character stands on, when the player knows better. */
    public void setLevel(int level) {
        if(status != null)
            store.anchor(statusGrid, level);
    }

    /** Travel was pressed on a milestone or roadsign: if the character goes, it stays on this level. */
    public void roadTravel() {
        roadPressed = Utils.rtime();
        roadPreview = false;
    }

    public void tick() {
        double now = Utils.rtime();
        if(now < next)
            return;
        next = now + SAMPLE_S;
        if((gui.map == null) || (gui.ui == null) || (gui.ui.sess == null))
            return;
        Gob player = gui.map.player();
        if(player == null) {
            if(roadPressed >= 0)
                roadPreview = true;
            return;
        }
        Glob glob = gui.ui.sess.glob;
        MCache map = glob.map;
        MCache.Grid grid;
        synchronized(map.grids) {
            grid = map.grids.get(player.rc.floor(MCache.tilesz).div(MCache.cmaps));
        }
        if((grid == null) || grid.removed)
            return;
        int reset = map.mapresetseq;
        /* The body is back after a road preview: at the road's end, or at the post when the player stayed. */
        boolean road = false;
        if(roadPressed >= 0) {
            if(roadPreview) {
                road = true;
                roadPressed = -1;
                roadPreview = false;
            } else if(now - roadPressed > ROAD_WAIT_S) {
                roadPressed = -1;
            }
        }

        Coord2d at = player.rc.div(MCache.tilesz).sub(Coord2d.of(grid.ul));
        if(!started) {
            started = true;
            arrival = new Arrival(grid.id, null, grid, null, at, now + ARRIVAL_S);
        } else if(grid.id != lastGrid) {
            boolean teleport = (reset != lastReset) || (player.rc.dist(lastRc) > JUMP_TILES * MCache.tilesz.x);
            if(teleport && !road) {
                arrival = new Arrival(lastGrid, store.has(lastGrid) || Boolean.TRUE.equals(kinds.get(lastGrid)), grid, lastAt, at, now + ARRIVAL_S);
            } else {
                /* Walked, or travelled a road. A landing not worked out yet is settled with what we have, first. */
                if(arrival != null)
                    resolve(glob, player, map, now, true);
                if(store.has(lastGrid))
                    store.relate(lastGrid, grid.id, 0);
            }
        }
        lastGrid = grid.id;
        lastRc = player.rc;
        lastAt = at;
        lastReset = reset;

        if(arrival != null)
            resolve(glob, player, map, now, false);
        else if(Boolean.TRUE.equals(kind(map, grid)))
            store.begin(grid.id);
        updateStatus(grid.id);
    }

    /** Work out what the last teleport means, once the terrain (and the portal we stand by) is in. */
    private void resolve(Glob glob, Gob player, MCache map, double now, boolean force) {
        Arrival a = arrival;
        long grid = a.to.id;
        Boolean mine = kind(map, a.to);
        boolean late = force || (now >= a.deadline);
        if(mine == null) {
            if(late)
                arrival = null;
            return;
        }
        Portal portal = Portal.NONE;
        /* Which way we went only matters when we left a mine. */
        if(Boolean.TRUE.equals(a.fromMine)) {
            portal = portalBy(glob, player);
            if((portal == Portal.NONE) && !late)
                return;
        }
        arrival = null;
        if(a.fromMine == null) {
            if(mine)
                store.begin(grid);
        } else {
            arrive(store, a.from, a.fromMine, grid, mine, portal);
            link(store, a.from, a.fromAt, a.fromMine, grid, a.toAt, mine, portal);
        }
    }

    /**
     * Which way a trip went: 1 down, -1 up, 0 not a trip between levels (a door, a hearth). Entering
     * a mine from outside is always going down; a ladder stands where a minehole brought us down.
     */
    static int vertical(boolean fromMine, boolean toMine, Portal portal) {
        if(toMine) {
            if(!fromMine || (portal == Portal.LADDER))
                return(1);
            if(portal == Portal.MINEHOLE)
                return(-1);
            return(0);
        }
        if(fromMine && ((portal == Portal.MINEHOLE) || (portal == Portal.CAVE_SURFACE)))
            return(-1);
        return(0);
    }

    /** Record how the two levels of a trip line up, when the spots before and after it match. */
    static void link(MineLevelStore store, long from, Coord2d fromAt, boolean fromMine, long to, Coord2d toAt, boolean toMine, Portal portal) {
        int dir = vertical(fromMine, toMine, portal);
        if((dir == 0) || (fromAt == null) || (toAt == null))
            return;
        long upper = (dir > 0) ? from : to, lower = (dir > 0) ? to : from;
        Coord2d ua = (dir > 0) ? fromAt : toAt, la = (dir > 0) ? toAt : fromAt;
        Coord s = LevelLinks.shift(ua.x, ua.y, la.x, la.y, MCache.cmaps.x, LINK_SLACK_TILES);
        if(s == null) {
            System.out.printf("[MineLevel] trip %x -> %x does not line up (%.1f, %.1f) vs (%.1f, %.1f); not linked%n",
                              from, to, fromAt.x, fromAt.y, toAt.x, toAt.y);
            return;
        }
        store.link(upper, lower, s.x, s.y);
    }

    /** What one teleport tells about the levels of the grids on its two sides. */
    static void arrive(MineLevelStore store, long from, boolean fromMine, long to, boolean toMine, Portal portal) {
        if(toMine) {
            if(!fromMine)
                store.anchor(to, 1);
            else if(portal == Portal.LADDER)
                store.relate(from, to, 1);
            else if(portal == Portal.MINEHOLE)
                store.relate(from, to, -1);
            else
                store.begin(to);
        } else if(fromMine && ((portal == Portal.MINEHOLE) || (portal == Portal.CAVE_SURFACE))) {
            store.anchor(from, 1);
        }
    }

    private void updateStatus(long grid) {
        long rev = store.revision();
        if((grid == statusGrid) && (rev == statusRev))
            return;
        statusGrid = grid;
        statusRev = rev;
        if(!store.has(grid)) {
            status = null;
            return;
        }
        Integer l = store.level(grid);
        status = (l != null) ? new Status(l, true) : new Status(store.minLevel(grid), false);
    }

    /** Whether the grid is a mine, or null while some of its tiles are still loading. */
    private Boolean kind(MCache map, MCache.Grid grid) {
        Boolean k = kinds.get(grid.id);
        if(k != null)
            return(k);
        k = classify(map, grid);
        if(k != null)
            kinds.put(grid.id, k);
        return(k);
    }

    private static Boolean classify(MCache map, MCache.Grid grid) {
        boolean rock = false;
        boolean[] seen = new boolean[256];
        for(int t : grid.tiles) {
            if((t >= 0) && (t < seen.length)) {
                if(seen[t])
                    continue;
                seen[t] = true;
            }
            String name = map.tilesetname(t);
            if(name == null)
                return(null);
            if(name.equals("gfx/tiles/nil"))
                return(false);
            if(isMineTile(name))
                rock = true;
        }
        return(rock);
    }

    /** Rock walls, cave floor and dug-out floor; cellars have dug-out floor too, but also void. */
    static boolean isMineTile(String name) {
        return(name.startsWith("gfx/tiles/rocks/") || name.equals("gfx/tiles/cave") ||
               name.equals("gfx/tiles/deepcave") || name.equals("gfx/tiles/mine"));
    }

    /** The mine portal the character stands next to, the nearest one if several. */
    private static Portal portalBy(Glob glob, Gob player) {
        Portal best = Portal.NONE;
        double bestd = PORTAL_TILES * MCache.tilesz.x;
        synchronized(glob.oc) {
            for(Gob gob : glob.oc) {
                if((gob.ngob == null) || (gob.ngob.name == null))
                    continue;
                Portal p = portal(gob.ngob.name);
                if(p == Portal.NONE)
                    continue;
                double d = gob.rc.dist(player.rc);
                if(d <= bestd) {
                    best = p;
                    bestd = d;
                }
            }
        }
        return(best);
    }

    static Portal portal(String name) {
        if(name.equals("gfx/terobjs/ladder"))
            return(Portal.LADDER);
        if(name.equals("gfx/terobjs/minehole"))
            return(Portal.MINEHOLE);
        if(name.startsWith("gfx/tiles/ridges/cavein"))
            return(Portal.CAVE_SURFACE);
        if(name.startsWith("gfx/tiles/ridges/caveout"))
            return(Portal.CAVE_MINE);
        return(Portal.NONE);
    }
}

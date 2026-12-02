package nurgling.planning.walls;

import haven.*;
import nurgling.GhostAlpha;
import nurgling.NGameUI;
import nurgling.NUtils;
import nurgling.i18n.L10n;
import nurgling.overlays.FishNodes;
import nurgling.planning.PlanningGhost;
import nurgling.planning.PlanningLayerManager;
import nurgling.planning.walls.WallKinds.Kind;
import nurgling.planning.walls.WallKinds.Piece;

import java.util.*;

/**
 * Base planner wall mode. When the planner is open and the Build menu hands out a wall's cornerpost
 * cursor (Palisade, Brickwall, the fences), clicks draw a wall instead of dropping lone posts: the
 * first click is a cornerpost, then the cursor snaps along N/S/E/W from it (the same rule as the
 * game's own extend cursor, {@code gfx/terobjs/arch/wallext}) and each click adds the run, ending in
 * a new cornerpost. Gate mode makes the next run a 2- or 3-wide gate. Pieces are ordinary planner
 * ghosts, one per tile, so layers, presets and sync need nothing new.
 */
public final class WallDrawTool implements MapView.PlobAdjust
{
    public enum Mode { WALL, GATE }

    /** Palisades and brick walls refuse within this many tiles of water. */
    private static final int WATER_TILES = 6;
    /** Longest run the preview draws (the game splits longer ones at an extra post anyway). */
    private static final int MAX_RUN = 100;

    private final MapView mv;
    private Kind kind;
    private MapView.Plob plob;
    /** The cursor's own snapping, put back when wall mode ends. */
    private MapView.PlobAdjust before;
    private Coord from;
    private Mode mode = Mode.WALL;
    private int gateWidth = 2;
    private WallModeBar bar;

    private final List<Gob> previews = new ArrayList<>();
    /** Water check per tile: the scan is 13×13 tiles and the cursor moves every frame. */
    private final Map<Coord, Boolean> nearWater = new HashMap<>();
    private String previewKey = null;
    /** Preview of the run under the cursor: tile of the far post and its step, for the click. */
    private Coord hoverEnd = null;
    private String warning = null;

    public WallDrawTool(MapView mv)
    {
        this.mv = mv;
    }

    public boolean active()
    {
        return kind != null;
    }

    public Kind kind() { return kind; }

    public Mode mode() { return mode; }

    public int gateWidth() { return gateWidth; }

    public String warning() { return warning; }

    /** Takes over {@code plob} when it is a wall's cornerpost cursor. True when it did. */
    public boolean attach(MapView.Plob plob, String res)
    {
        Kind k = WallKinds.byPost(res);
        if (k == null) return false;
        if (this.plob == plob && kind == k) return true;
        detach();
        this.kind = k;
        this.plob = plob;
        this.before = plob.adjust;
        plob.adjust = this;
        NGameUI gui = NUtils.getGameUI();
        if (gui != null)
            bar = gui.add(new WallModeBar(this), UI.scale(new Coord(40, 120)));
        return true;
    }

    /** Leaves wall mode: previews and the bar go, the cursor (if any) stays as it is. */
    public void detach()
    {
        clearPreviews();
        if (bar != null)
        {
            bar.reqdestroy();
            bar = null;
        }
        if (plob != null && plob.adjust == this)
            plob.adjust = (before != null) ? before : new MapView.StdPlace();
        kind = null;
        plob = null;
        before = null;
        from = null;
        nearWater.clear();
        mode = Mode.WALL;
        warning = null;
        hoverEnd = null;
    }

    /** True while {@code plob} is still the cursor this tool drives. */
    boolean stillPlacing()
    {
        Loader.Future<MapView.Plob> p = mv.placing;
        return plob != null && p != null && p.done() && p.get() == plob;
    }

    public void setMode(Mode m, int width)
    {
        mode = m;
        gateWidth = width;
        previewKey = null;
    }

    /** Ends the chain being drawn; false when there was none (so the click cancels the cursor). */
    public boolean endChain()
    {
        if (from == null) return false;
        from = null;
        mode = Mode.WALL;
        clearPreviews();
        return true;
    }

    /* ---------------- cursor ---------------- */

    @Override
    public void adjust(MapView.Plob plob, Coord pc, Coord2d mc, int modflags)
    {
        if (from == null)
        {
            plob.move(WallTopology.centre(WallTopology.tileOf(mc)), 0);
            hoverEnd = null;
            warning = waterWarning(Collections.singletonList(WallTopology.tileOf(mc)));
            clearPreviews();
            return;
        }
        Coord2d fc = WallTopology.centre(from);
        Coord best = null;
        int bestN = 0;
        double bestD = Double.MAX_VALUE;
        for (Coord d : new Coord[]{Coord.of(0, -1), Coord.of(1, 0), Coord.of(0, 1), Coord.of(-1, 0)})
        {
            double along = (mc.x - fc.x) * d.x + (mc.y - fc.y) * d.y;
            int n = (mode == Mode.GATE) ? gateWidth + 1 : Math.min(Math.max((int) Math.round(along / WallTopology.TILE), 1), MAX_RUN);
            Coord2d end = fc.add(d.x * n * WallTopology.TILE, d.y * n * WallTopology.TILE);
            double dist = end.dist(mc);
            if (dist < bestD)
            {
                bestD = dist;
                best = d;
                bestN = n;
            }
        }
        Coord end = from.add(best.mul(bestN));
        double angle = Math.atan2(best.y, best.x) + Math.PI / 2;
        plob.move(WallTopology.centre(end), angle);
        hoverEnd = end;
        List<Coord> tiles = new ArrayList<>();
        for (int i = 1; i <= bestN; i++) tiles.add(from.add(best.mul(i)));
        warning = waterWarning(tiles);
        showPreview(best, bestN, angle);
    }

    /* ---------------- clicks ---------------- */

    /** A left click with the wall cursor: adds a post, or the run to the cursor. */
    public void click()
    {
        if (plob == null) return;
        PlanningLayerManager plm = NUtils.getUI().core.planningLayer;
        if (plm.getActiveLayer() == null)
        {
            NUtils.getGameUI().msg(L10n.get("planner.wall.no_layer"));
            return;
        }
        Coord tile = WallTopology.tileOf(plob.rc);
        if (from == null)
        {
            if (!postAt(plm, tile))
                plm.addGhost(kind.post, null, WallTopology.centre(tile), 0);
            from = tile;
            return;
        }
        if (hoverEnd == null || hoverEnd.equals(from)) return;
        Coord end = hoverEnd;
        Coord d = Coord.of(Integer.signum(end.x - from.x), Integer.signum(end.y - from.y));
        int n = Math.max(Math.abs(end.x - from.x), Math.abs(end.y - from.y));
        double angle = Math.atan2(d.y, d.x) + Math.PI / 2;
        boolean joined = postAt(plm, end);
        if (mode == Mode.GATE)
        {
            Piece gate = (gateWidth == 3) ? Piece.BIGGATE : Piece.GATE;
            Coord2d gap = WallTopology.centre(from).add(WallTopology.centre(end)).div(2);
            if (!occupied(plm, from.add(d)))
                plm.addGhost(kind.resOf(gate), null, gap, angle);
        } else
        {
            for (int i = 1; i < n; i++)
            {
                Coord t = from.add(d.mul(i));
                if (!occupied(plm, t))
                    plm.addGhost(kind.seg, null, WallTopology.centre(t), angle);
            }
        }
        if (!joined)
            plm.addGhost(kind.post, null, WallTopology.centre(end), 0);
        mode = Mode.WALL;
        from = joined ? null : end;
        previewKey = null;
        clearPreviews();
        if (NUtils.getGameUI().basePlanner != null)
            NUtils.getGameUI().basePlanner.refresh();
    }

    /** A cornerpost of this kind stands or is planned on the tile. */
    private boolean postAt(PlanningLayerManager plm, Coord tile)
    {
        for (PlanningGhost g : ghostsOn(plm, tile))
            if (kind.post.equals(g.resName)) return true;
        Gob real = realAt(WallTopology.centre(tile));
        return real != null && kind.post.equals(real.ngob.name);
    }

    /** Any piece of this wall stands or is planned on the tile. */
    private boolean occupied(PlanningLayerManager plm, Coord tile)
    {
        if (!ghostsOn(plm, tile).isEmpty()) return true;
        Gob real = realAt(WallTopology.centre(tile));
        return real != null && WallKinds.kindOf(real.ngob.name) == kind;
    }

    /** Every visible planned piece of this wall that covers the tile (a gate covers 2 or 3). */
    private List<PlanningGhost> ghostsOn(PlanningLayerManager plm, Coord tile)
    {
        List<PlanningGhost> out = new ArrayList<>();
        Coord2d c = WallTopology.centre(tile);
        double r = WallTopology.TILE * 2;
        for (PlanningGhost g : plm.visibleGhostsIn(c.sub(r, r), c.add(r, r)))
        {
            if (WallKinds.kindOf(g.resName) != kind) continue;
            Coord2d wp = plm.worldPosOf(g);
            if (wp == null) continue;
            WallTopology.Part p = new WallTopology.Part(WallKinds.pieceOf(g.resName), wp, g.angleRadians(), false, g);
            if (p.tiles().contains(tile)) out.add(g);
        }
        return out;
    }

    private Gob realAt(Coord2d c)
    {
        synchronized (mv.glob.oc)
        {
            for (Gob gob : mv.glob.oc)
            {
                if (gob instanceof OCache.Virtual || gob instanceof MapView.Plob || gob.id <= 0) continue;
                if (gob.getattr(GhostAlpha.class) != null || gob.ngob == null || gob.ngob.name == null) continue;
                if (WallKinds.kindOf(gob.ngob.name) == null) continue;
                // Gates sit between tiles: anything of the wall within half a tile counts.
                if (gob.rc.dist(c) < WallTopology.TILE * 0.75) return gob;
            }
        }
        return null;
    }

    /* ---------------- preview ---------------- */

    private void showPreview(Coord d, int n, double angle)
    {
        String key = from + "/" + d + "/" + n + "/" + mode + gateWidth;
        if (key.equals(previewKey)) return;
        clearPreviews();
        previewKey = key;
        if (mode == Mode.GATE)
        {
            Coord2d gap = WallTopology.centre(from).add(WallTopology.centre(from.add(d.mul(n)))).div(2);
            addPreview(kind.resOf(gateWidth == 3 ? Piece.BIGGATE : Piece.GATE), gap, angle);
            return;
        }
        for (int i = 1; i < n; i++)
            addPreview(kind.seg, WallTopology.centre(from.add(d.mul(i))), angle);
    }

    private void addPreview(String res, Coord2d at, double angle)
    {
        try
        {
            Gob g = new Gob(mv.glob, at);
            g.setattr(new GhostAlpha(g));
            g.setattr(new ResDrawable(g, Resource.remote().load(res), Message.nil));
            g.move(at, angle);
            mv.glob.oc.add(g);
            if (g.ngob != null) g.ngob.hitBox = null;
            previews.add(g);
        } catch (Loading l)
        {
            previewKey = null;
        }
    }

    private void clearPreviews()
    {
        for (Gob g : previews)
        {
            try
            {
                mv.glob.oc.remove(g);
            } catch (RuntimeException ignore)
            {
            }
        }
        previews.clear();
        previewKey = null;
    }

    /** "3 tiles within 6 of water" for palisades and brick walls, else null. */
    private String waterWarning(List<Coord> tiles)
    {
        if (kind == null || !kind.keepsFromWater) return null;
        int near = 0;
        for (Coord t : tiles)
            if (nearWater(t)) near++;
        return (near == 0) ? null : L10n.get("planner.wall.water", near, WATER_TILES);
    }

    private boolean nearWater(Coord tile)
    {
        Boolean known = nearWater.get(tile);
        if (known != null) return known;
        Boolean v = scanWater(tile);
        if (v == null) return false;    // map still loading: ask again next time
        nearWater.put(tile, v);
        return v;
    }

    /** Water within reach of the tile; null while part of the map is loading. */
    private Boolean scanWater(Coord tile)
    {
        MCache map = mv.glob.map;
        for (int dx = -WATER_TILES; dx <= WATER_TILES; dx++)
        {
            for (int dy = -WATER_TILES; dy <= WATER_TILES; dy++)
            {
                try
                {
                    if (FishNodes.isWater(map.tilesetname(map.gettile(tile.add(dx, dy))))) return true;
                } catch (Loading l)
                {
                    return null;
                }
            }
        }
        return false;
    }

    /* ---------------- totals for the bar ---------------- */

    /** "1 first post · 7 posts · 38 seg · 1 gate ≈ 454 Block of Wood, ..." for the active layer. */
    String totals()
    {
        PlanningLayerManager plm = NUtils.getUI().core.planningLayer;
        if (plm.getActiveLayer() == null || kind == null) return "";
        List<WallTopology.Part> parts = new ArrayList<>();
        for (PlanningGhost g : plm.ghostsOf(plm.getActiveLayerId()))
        {
            if (WallKinds.kindOf(g.resName) != kind) continue;
            Coord2d wp = plm.worldPosOf(g);
            if (wp != null) parts.add(new WallTopology.Part(WallKinds.pieceOf(g.resName), wp, g.angleRadians(), false, g));
        }
        synchronized (mv.glob.oc)
        {
            for (Gob gob : mv.glob.oc)
            {
                if (gob.id <= 0 || gob.ngob == null || gob.ngob.name == null || gob.getattr(GhostAlpha.class) != null) continue;
                if (WallKinds.kindOf(gob.ngob.name) == kind)
                    parts.add(new WallTopology.Part(WallKinds.pieceOf(gob.ngob.name), gob.rc, gob.a, true, gob));
            }
        }
        WallTopology t = new WallTopology(kind, parts);
        Map<Piece, Integer> pieces = t.remainingPieces();
        int gates = pieces.getOrDefault(Piece.GATE, 0) + pieces.getOrDefault(Piece.BIGGATE, 0);
        String head = L10n.get("planner.wall.totals", t.firstPostsNeeded(), pieces.getOrDefault(Piece.POST, 0),
                pieces.getOrDefault(Piece.SEG, 0), gates);
        if (!t.stray.isEmpty()) head += " · " + L10n.get("planner.wall.stray", t.stray.size());
        Map<String, Integer> cost = t.remainingCost();
        if (cost == null || cost.isEmpty()) return head;
        StringBuilder b = new StringBuilder(head).append(" ≈ ");
        boolean firstItem = true;
        for (Map.Entry<String, Integer> e : cost.entrySet())
        {
            if (!firstItem) b.append(", ");
            b.append(e.getValue()).append(' ').append(e.getKey());
            firstItem = false;
        }
        return b.toString();
    }
}

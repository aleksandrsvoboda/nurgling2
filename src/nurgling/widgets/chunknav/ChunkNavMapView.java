package nurgling.widgets.chunknav;

import haven.*;
import nurgling.navigation.ChunkNavData;
import nurgling.navigation.ChunkPortal;
import nurgling.styles.UITheme;

import java.awt.Color;
import java.util.*;

import static haven.MCache.cmaps;
import static nurgling.navigation.ChunkNavConfig.CHUNK_SIZE;

/**
 * The window's map: the stock minimap drawing of one map segment (terrain, zoom, drag to pan), with the recorded
 * ChunkNav data of the chunks in that segment laid over it at their real places.
 */
final class ChunkNavMapView extends MiniMap {
    private final ChunkNavWindow wnd;
    private final ChunkPaint paint = new ChunkPaint();
    ChunkPaint.Lens lens = ChunkPaint.Lens.WALK;
    boolean showPortals = true, showCross = true, showBorders = true;
    private Coord hover = null;

    ChunkNavMapView(ChunkNavWindow wnd, MapFile file) {
        super(Coord.z, file);
        this.wnd = wnd;
    }

    ChunkPaint paint() {
        return paint;
    }

    /* No gob icons: the stock icon scan walks every gob each tick and this map never shows them. */
    @Override
    public List<DisplayIcon> findicons(Collection<? extends DisplayIcon> prev) {
        return Collections.emptyList();
    }

    /* ---- geometry ---- */

    /** Screen pixels per map tile at the current zoom. */
    double tilepx() {
        return (double) dmag / (1 << dlvl);
    }

    /** Screen position of a tile corner of the shown segment, or null when nothing is shown. */
    Coord screen(Coord segtc) {
        Location d = dloc;
        if (d == null) return null;
        return xlate(new Location(d.seg, segtc));
    }

    /** Screen position of the centre of tile (x, y) of the chunk at grid spot sc. */
    Coord tileCentre(Coord sc, double x, double y) {
        Coord ul = screen(sc.mul(cmaps));
        if (ul == null) return null;
        double t = tilepx();
        return Coord.of((int) Math.round(ul.x + (x + 0.5) * t), (int) Math.round(ul.y + (y + 0.5) * t));
    }

    /** The chunk under a screen point, with the tile in it; null if none is recorded there. */
    Hit hitAt(Coord c) {
        ChunkNavModel m = wnd.model();
        Location loc = xlate(c);
        if (m == null || loc == null) return null;
        Coord sc = loc.tc.div(cmaps);
        ChunkNavData chunk = m.chunkAt(loc.seg.id, sc);
        if (chunk == null) return new Hit(null, sc, loc.tc.mod(cmaps), null);
        return new Hit(chunk, sc, loc.tc.mod(cmaps), portalAt(chunk, sc, c));
    }

    static final class Hit {
        final ChunkNavData chunk;
        final Coord sc, tile;
        final ChunkPortal portal;
        Hit(ChunkNavData chunk, Coord sc, Coord tile, ChunkPortal portal) {
            this.chunk = chunk; this.sc = sc; this.tile = tile; this.portal = portal;
        }
    }

    private int portalRadius() {
        double chunkpx = tilepx() * CHUNK_SIZE;
        return (int) Math.max(UI.scale(4), Math.min(UI.scale(8), chunkpx / 14));
    }

    private ChunkPortal portalAt(ChunkNavData chunk, Coord sc, Coord c) {
        if (!showPortals) return null;
        int r = portalRadius() + UI.scale(2);
        for (ChunkPortal p : chunk.portals) {
            if (p.localCoord == null) continue;
            Coord pc = tileCentre(sc, p.localCoord.x, p.localCoord.y);
            if (pc != null && pc.dist(c) <= r) return p;
        }
        return null;
    }

    /* ---- navigation ---- */

    void zoom(int dir) {
        if (dir < 0) {
            if (zoomlevel > 0) zoomlevel--;
            else maglevel = Math.min(maglevel << 1, 8);
        } else {
            if (maglevel > 1) maglevel >>= 1;
            else if (allowzoomout()) zoomlevel = Math.min(zoomlevel + 1, dlvl + 1);
        }
    }

    void centreOnMe() {
        if (ui != null && ui.gui != null && ui.gui.map != null)
            center(new MapLocator(ui.gui.map));
    }

    /** Show a chunk: centre on it, in its own segment. */
    void show(long gridId) {
        ChunkNavModel m = wnd.model();
        MapFile.GridInfo info = m == null ? null : m.at(gridId);
        if (info != null)
            center(new SpecLocator(info.seg, info.sc.mul(cmaps).add(cmaps.div(2))));
    }

    /* ---- input ---- */

    @Override
    public boolean clickloc(Location loc, int button, boolean press) {
        if (button != 1 || press) return false;
        Hit h = hitAt(xlate(loc));
        wnd.select(h == null || h.chunk == null ? -1 : h.chunk.gridId);
        return true;
    }

    @Override
    public void mousemove(MouseMoveEvent ev) {
        hover = ev.c;
        super.mousemove(ev);
    }

    @Override
    public Object tooltip(Coord c, Widget prev) {
        Hit h = hitAt(c);
        if (h == null) return null;
        if (h.chunk == null) return ChunkNavText.get("chunknav.tip.unrecorded");
        if (h.portal != null) return ChunkNavText.portalTip(wnd.model(), h.portal);
        String tip = ChunkNavText.tileTip(wnd.model(), h.chunk, h.tile.x, h.tile.y);
        String border = borderTip(h);
        return border == null ? tip : border + "\n" + tip;
    }

    /** On the edge tiles of a chunk: whether the planner can cross that border, and why not. */
    private String borderTip(Hit h) {
        if (!showCross) return null;
        ChunkNavModel m = wnd.model();
        int last = CHUNK_SIZE - 1;
        int dx = h.tile.x == 0 ? -1 : h.tile.x == last ? 1 : 0;
        int dy = h.tile.y == 0 ? -1 : h.tile.y == last ? 1 : 0;
        if (dx == 0 && dy == 0) return null;
        StringBuilder sb = new StringBuilder();
        for (int axis = 0; axis < 2; axis++) {
            int d = axis == 0 ? dx : dy;
            if (d == 0) continue;
            boolean east = axis == 0;
            ChunkNavData o = m.chunkAt(dloc.seg.id, h.sc.add(east ? d : 0, east ? 0 : d));
            if (o == null) continue;
            String r = d > 0 ? ChunkPaint.crossingReason(h.chunk, o, east) : ChunkPaint.crossingReason(o, h.chunk, east);
            if (sb.length() > 0) sb.append("\n");
            sb.append(r);
        }
        return sb.length() == 0 ? null : sb.toString();
    }

    /* ---- drawing ---- */

    @Override
    public void drawparts(GOut g) {
        drawmap(g);
        ChunkNavModel m = wnd.model();
        if (m != null && dloc != null) {
            paint.frame();
            Map<Coord, ChunkNavData> grid = m.bySeg.get(dloc.seg.id);
            if (grid == null) {
                Tex t = ChunkNavText.tex(ChunkNavText.get("chunknav.map.empty"), UITheme.TEXT);
                g.chcolor(0, 0, 0, 150);
                g.frect(Coord.of(sz.x / 2 - t.sz().x / 2 - UI.scale(8), UI.scale(8)), t.sz().add(UI.scale(16, 8)));
                g.chcolor();
                g.image(t, Coord.of(sz.x / 2 - t.sz().x / 2, UI.scale(12)));
            } else {
                drawLens(g, m, grid);
                if (showBorders) drawBorders(g, grid);
                if (showCross && tilepx() * CHUNK_SIZE >= UI.scale(40)) drawCrossings(g, grid);
                drawSelection(g, m);
                if (showPortals) drawPortals(g, grid);
            }
        }
        drawPlayer(g);
    }

    @Override
    public void draw(GOut g) {
        g.chcolor(UITheme.INPUT);
        g.frect(Coord.z, sz);
        g.chcolor();
        super.draw(g);
        if (dloc == null) {
            Tex t = ChunkNavText.tex(ChunkNavText.get("chunknav.map.loading"), UITheme.MUTED);
            g.aimage(t, sz.div(2), 0.5, 0.5);
        }
        frame(g, Coord.z, sz, UITheme.ACCENT);
    }

    /** A 1px square outline that stays inside the clip, unlike GOut.rect. */
    static void frame(GOut g, Coord ul, Coord sz, Color col) {
        g.chcolor(col);
        g.frect(ul, Coord.of(sz.x, 1));
        g.frect(ul.add(0, sz.y - 1), Coord.of(sz.x, 1));
        g.frect(ul, Coord.of(1, sz.y));
        g.frect(ul.add(sz.x - 1, 0), Coord.of(1, sz.y));
        g.chcolor();
    }

    private boolean onscreen(Coord ul, Coord csz) {
        return ul.x < sz.x && ul.y < sz.y && ul.x + csz.x > 0 && ul.y + csz.y > 0;
    }

    private Coord chunksz() {
        int px = (int) Math.round(tilepx() * CHUNK_SIZE);
        return Coord.of(px, px);
    }

    private void drawLens(GOut g, ChunkNavModel m, Map<Coord, ChunkNavData> grid) {
        Coord csz = chunksz();
        boolean detail = csz.x >= UI.scale(24);
        for (Map.Entry<Coord, ChunkNavData> e : grid.entrySet()) {
            Coord ul = screen(e.getKey().mul(cmaps));
            if (ul == null || !onscreen(ul, csz)) continue;
            ChunkNavData c = e.getValue();
            switch (lens) {
                case WALK:
                case SEEN:
                    if (detail) {
                        Tex t = paint.tex(c, lens);
                        if (t != null) g.image(t, ul, csz);
                    } else {
                        ChunkPaint.Stats s = paint.stats(c);
                        if (lens == ChunkPaint.Lens.WALK) {
                            tint(g, ul, csz, ChunkPaint.BLOCKED, 30 + s.blockedPct() * 160 / 100);
                        } else {
                            tint(g, ul, csz, ChunkPaint.FOG, 190 - s.seenPct() * 190 / 100);
                        }
                    }
                    break;
                case FRESH:
                    tint(g, ul, csz, ChunkPaint.ageColor(c), 100);
                    break;
                case REACH:
                    Integer hops = m.hops == null ? null : m.hops.get(c.gridId);
                    if (m.hops == null) {
                        tint(g, ul, csz, ChunkPaint.ISLAND, 60);
                    } else if (hops == null) {
                        tint(g, ul, csz, ChunkPaint.ISLAND, 150);
                        g.image(paint.hatch(), ul, csz);
                    } else {
                        tint(g, ul, csz, ChunkPaint.hopColor(hops), 80);
                        if (csz.x >= UI.scale(48)) {
                            Tex t = ChunkNavText.tex(ChunkNavText.small, String.valueOf(hops), UITheme.TEXT);
                            Coord mid = ul.add(csz.div(2));
                            g.chcolor(0, 0, 0, 140);
                            g.frect(mid.sub(t.sz().div(2)).sub(UI.scale(4, 1)), t.sz().add(UI.scale(8, 2)));
                            g.chcolor();
                            g.aimage(t, mid, 0.5, 0.5);
                        }
                    }
                    break;
            }
        }
    }

    private static void tint(GOut g, Coord ul, Coord sz, Color c, int alpha) {
        g.chcolor(c.getRed(), c.getGreen(), c.getBlue(), Math.max(0, Math.min(255, alpha)));
        g.frect(ul, sz);
        g.chcolor();
    }

    private void drawBorders(GOut g, Map<Coord, ChunkNavData> grid) {
        Coord csz = chunksz();
        if (csz.x < UI.scale(12)) return;
        Color col = new Color(255, 255, 255, 34);
        for (Coord sc : grid.keySet()) {
            Coord ul = screen(sc.mul(cmaps));
            if (ul != null && onscreen(ul, csz)) frame(g, ul, csz, col);
        }
    }

    /**
     * Where the planner can step from one chunk into its east and south neighbours: bright runs on the shared border
     * where the edge tiles on both sides are walkable, a red seam where it can't cross at all (no neighbour link,
     * different instance, or no walkable pair of edge tiles).
     */
    private void drawCrossings(GOut g, Map<Coord, ChunkNavData> grid) {
        Coord csz = chunksz();
        double t = tilepx();
        int w = Math.max(2, UI.scale(3));
        for (Map.Entry<Coord, ChunkNavData> e : grid.entrySet()) {
            Coord sc = e.getKey();
            ChunkNavData a = e.getValue();
            Coord ul = screen(sc.mul(cmaps));
            if (ul == null || !onscreen(ul, csz.add(csz))) continue;
            for (int dir = 0; dir < 2; dir++) {
                boolean east = dir == 0;
                ChunkNavData b = grid.get(sc.add(east ? 1 : 0, east ? 0 : 1));
                if (b == null) continue;
                boolean[] open = ChunkPaint.crossings(a, b, east);
                boolean any = false;
                for (boolean o : open) any |= o;
                if (!any) {
                    g.chcolor(ChunkPaint.SEAM.getRed(), ChunkPaint.SEAM.getGreen(), ChunkPaint.SEAM.getBlue(), 200);
                    int dash = Math.max(4, csz.x / 12);
                    for (int i = 0; i < csz.x; i += dash * 2) {
                        int len = Math.min(dash, csz.x - i);
                        if (east) g.frect(Coord.of(ul.x + csz.x - w / 2, ul.y + i), Coord.of(w, len));
                        else g.frect(Coord.of(ul.x + i, ul.y + csz.y - w / 2), Coord.of(len, w));
                    }
                    g.chcolor();
                    continue;
                }
                g.chcolor(ChunkPaint.CROSS.getRed(), ChunkPaint.CROSS.getGreen(), ChunkPaint.CROSS.getBlue(), 220);
                for (int i = 0; i < CHUNK_SIZE; ) {
                    if (!open[i]) {i++; continue;}
                    int j = i;
                    while (j < CHUNK_SIZE && open[j]) j++;
                    int from = (int) Math.round(i * t), len = Math.max(1, (int) Math.round(j * t) - from);
                    if (east) g.frect(Coord.of(ul.x + csz.x - w / 2, ul.y + from), Coord.of(w, len));
                    else g.frect(Coord.of(ul.x + from, ul.y + csz.y - w / 2), Coord.of(len, w));
                    i = j;
                }
                g.chcolor();
            }
        }
    }

    private void drawSelection(GOut g, ChunkNavModel m) {
        long sel = wnd.selected();
        MapFile.GridInfo info = sel == -1 ? null : m.at(sel);
        if (info == null || info.seg != dloc.seg.id) return;
        Coord csz = chunksz();
        Coord ul = screen(info.sc.mul(cmaps));
        if (ul == null || !onscreen(ul, csz)) return;
        int w = UI.scale(2);
        g.chcolor(UITheme.ACCENT);
        g.frect(ul, Coord.of(csz.x, w));
        g.frect(ul.add(0, csz.y - w), Coord.of(csz.x, w));
        g.frect(ul, Coord.of(w, csz.y));
        g.frect(ul.add(csz.x - w, 0), Coord.of(w, csz.y));
        g.chcolor();
    }

    private void drawPortals(GOut g, Map<Coord, ChunkNavData> grid) {
        int r = portalRadius();
        Coord rr = Coord.of(r, r);
        ChunkPortal hovered = null;
        if (hover != null) {
            Hit h = hitAt(hover);
            if (h != null) hovered = h.portal;
        }
        for (Map.Entry<Coord, ChunkNavData> e : grid.entrySet()) {
            for (ChunkPortal p : e.getValue().portals) {
                if (p.localCoord == null) continue;
                Coord c = tileCentre(e.getKey(), p.localCoord.x, p.localCoord.y);
                if (c == null || c.x - r - 1 < 0 || c.y - r - 1 < 0 || c.x + r + 1 >= sz.x || c.y + r + 1 >= sz.y)
                    continue;
                drawPortal(g, c, rr, p, p == hovered);
            }
        }
    }

    /** A ring with the portal's direction inside: a door, a down arrow or an up arrow. Hollow when unlinked. */
    static void drawPortal(GOut g, Coord c, Coord rr, ChunkPortal p, boolean hot) {
        boolean linked = p.connectsToGridId != -1;
        Color ring = hot ? UITheme.ACCENT : linked ? ChunkPaint.PORTAL : ChunkPaint.PORTAL_UNLINKED;
        g.chcolor(0, 0, 0, 170);
        g.fellipse(c, rr.add(2, 2));
        g.chcolor(ring);
        g.fellipse(c, rr.add(1, 1));
        g.chcolor(linked ? new Color(18, 60, 62) : new Color(28, 37, 38));
        g.fellipse(c, rr.sub(1, 1));
        g.chcolor(ring);
        int s = Math.max(2, rr.x / 2);
        switch (ChunkNavText.direction(p.type)) {
            case 1:  // down
                g.fquad(c.add(-s, -s / 2), c.add(s, -s / 2), c.add(0, s), c.add(0, s));
                break;
            case -1: // up
                g.fquad(c.add(-s, s / 2), c.add(s, s / 2), c.add(0, -s), c.add(0, -s));
                break;
            default: // door
                g.frect(c.add(-s / 2 - 1, -s + 1), Coord.of(s + 2, 2 * s - 1));
                break;
        }
        g.chcolor();
    }

    private void drawPlayer(GOut g) {
        if (sessloc == null || dloc == null || sessloc.seg.id != dloc.seg.id || ui.gui == null || ui.gui.map == null)
            return;
        Gob pl = ui.gui.map.player();
        if (pl == null) return;
        try {
            Coord c = p2c(pl.rc);
            g.chcolor(UITheme.ACCENT);
            g.rotimage(plp, c, plp.sz().div(2), -pl.a - (Math.PI / 2));
            g.chcolor();
        } catch (Loading ignored) {
        }
    }

    @Override
    public void dispose() {
        paint.dispose();
        super.dispose();
    }
}

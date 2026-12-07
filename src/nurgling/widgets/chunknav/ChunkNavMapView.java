package nurgling.widgets.chunknav;

import haven.*;
import nurgling.navigation.NavChunk;
import nurgling.navigation.ChunkPath;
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
    boolean showPortals = true, showCross = true, showBorders = true, showAreas = true, showRoute = true;
    private ChunkPortal lastPortalClick;
    private double lastPortalClickAt;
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
        NavChunk chunk = m.chunkAt(loc.seg.id, sc);
        if (chunk == null) return new Hit(null, sc, loc.tc.mod(cmaps), null);
        return new Hit(chunk, sc, loc.tc.mod(cmaps), portalAt(chunk, sc, c));
    }

    static final class Hit {
        final NavChunk chunk;
        final Coord sc, tile;
        final ChunkPortal portal;
        Hit(NavChunk chunk, Coord sc, Coord tile, ChunkPortal portal) {
            this.chunk = chunk; this.sc = sc; this.tile = tile; this.portal = portal;
        }
    }

    private int portalRadius() {
        double chunkpx = tilepx() * CHUNK_SIZE;
        return (int) Math.max(UI.scale(4), Math.min(UI.scale(8), chunkpx / 14));
    }

    private ChunkPortal portalAt(NavChunk chunk, Coord sc, Coord c) {
        if (!showPortals || tilepx() * CHUNK_SIZE < UI.scale(20)) return null;
        int r = portalRadius() + UI.scale(2);
        for (ChunkPortal p : chunk.portals()) {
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

    /** Frame a place: centre on its chunks and pick the zoom that fits them. */
    void fit(ChunkNavModel.Place p) {
        ChunkNavModel m = wnd.model();
        if (m == null || p.chunks.isEmpty()) return;
        int minx = Integer.MAX_VALUE, miny = Integer.MAX_VALUE, maxx = Integer.MIN_VALUE, maxy = Integer.MIN_VALUE;
        for (NavChunk c : p.chunks) {
            MapFile.GridInfo info = m.at(c.gridId());
            if (info == null) continue;
            minx = Math.min(minx, info.sc.x); miny = Math.min(miny, info.sc.y);
            maxx = Math.max(maxx, info.sc.x); maxy = Math.max(maxy, info.sc.y);
        }
        if (minx == Integer.MAX_VALUE) return;
        Coord span = Coord.of(maxx - minx + 1, maxy - miny + 1).mul(cmaps);
        double scale = 0.9 * Math.min((double) sz.x / span.x, (double) sz.y / span.y);
        if (scale >= 1) {
            zoomlevel = 0;
            maglevel = 1;
            while (maglevel < 8 && maglevel * 2 <= scale) maglevel <<= 1;
        } else {
            maglevel = 1;
            zoomlevel = Math.min(6, (int) Math.ceil(Math.log(1 / scale) / Math.log(2)));
        }
        Coord mid = Coord.of(minx + maxx + 1, miny + maxy + 1).mul(cmaps).div(2);
        center(new SpecLocator(p.seg, mid));
    }

    @Override
    public boolean clickloc(Location loc, int button, boolean press) {
        if (button != 1 || press) return false;
        Hit h = hitAt(xlate(loc));
        if (wnd.route().awaitingClick && h != null && h.chunk != null) {
            wnd.select(h.chunk.gridId());
            wnd.route().clicked(h.chunk.gridId(), h.tile);
            return true;
        }
        if (h != null && h.portal != null) {
            double now = Utils.rtime();
            if (h.portal == lastPortalClick && now - lastPortalClickAt < 0.45) {
                lastPortalClick = null;
                wnd.follow(h.portal);
                return true;
            }
            lastPortalClick = h.portal;
            lastPortalClickAt = now;
        }
        wnd.select(h == null || h.chunk == null ? -1 : h.chunk.gridId());
        return true;
    }

    @Override
    public void mousemove(MouseMoveEvent ev) {
        hover = ev.c;
        super.mousemove(ev);
    }

    @Override
    public boolean mousehover(MouseHoverEvent ev, boolean hovering) {
        if (!hovering) hover = null;
        return super.mousehover(ev, hovering);
    }

    /** Over a portal: where it leads. On a chunk's edge tiles: whether the planner can cross there. (Area names are drawn on hover.) */
    @Override
    public Object tooltip(Coord c, Widget prev) {
        Hit h = hitAt(c);
        if (h == null || h.chunk == null) return null;
        if (h.portal != null) return ChunkNavText.tip(ChunkNavText.portalTip(wnd.model(), h.portal));
        return ChunkNavText.tip(borderTip(h));
    }

    private List<nurgling.areas.NArea> areas() {
        if (ui == null || ui.sess == null) return Collections.emptyList();
        List<nurgling.areas.NArea> res = new ArrayList<>();
        for (nurgling.areas.NArea a : ui.sess.glob.map.areas.values())
            if (!a.hide) res.add(a);
        return res;
    }

    /** An area counts as reachable when the planner can reach a chunk it lies in. */
    private static boolean reachable(ChunkNavModel m, nurgling.areas.NArea a) {
        if (m.hops == null) return true;
        for (Long g : nurgling.navigation.ChunkNavPlanner.pieces(a).keySet())
            if (m.hops.containsKey(g)) return true;
        return false;
    }

    /**
     * Areas as outlines only; the name of an area shows while the pointer is over it (all names at once made a
     * dense base unreadable).
     */
    private void drawAreas(GOut g, ChunkNavModel m) {
        double t = tilepx();
        Hit h = hover == null || !hover.isect(Coord.z, sz) ? null : hitAt(hover);
        for (nurgling.areas.NArea a : areas()) {
            Map<Long, haven.Area> pieces = nurgling.navigation.ChunkNavPlanner.pieces(a);
            boolean ok = reachable(m, a);
            haven.Area under = h == null || h.chunk == null ? null : pieces.get(h.chunk.gridId());
            boolean hot = under != null && under.contains(h.tile);
            Color edge = ok ? UITheme.ACCENT : ChunkPaint.SEAM;
            Coord label = null;
            for (Map.Entry<Long, haven.Area> e : pieces.entrySet()) {
                MapFile.GridInfo info = m.at(e.getKey());
                if (info == null || info.seg != dloc.seg.id) continue;
                Coord ul = screen(info.sc.mul(cmaps).add(e.getValue().ul));
                if (ul == null) continue;
                Coord asz = Coord.of(Math.max(1, (int) Math.round(e.getValue().sz().x * t)), Math.max(1, (int) Math.round(e.getValue().sz().y * t)));
                if (!onscreen(ul, asz)) continue;
                g.chcolor(edge.getRed(), edge.getGreen(), edge.getBlue(), hot ? 90 : 40);
                g.frect(ul, asz);
                g.chcolor();
                frame(g, ul, asz, edge);
                if (label == null || ul.y < label.y || (ul.y == label.y && ul.x < label.x)) label = ul;
            }
            if (hot && label != null) {
                Tex tx = ChunkNavText.tex(ChunkNavText.small, ok ? a.name : ChunkNavText.get("chunknav.area.unreachable", a.name), ok ? UITheme.ACCENT : ChunkPaint.SEAM);
                Coord at = label.sub(0, tx.sz().y + UI.scale(1));
                if (at.x >= 0 && at.y >= 0 && at.x + tx.sz().x < sz.x) {
                    g.chcolor(13, 20, 21, 200);
                    g.frect(at.sub(UI.scale(2), 0), tx.sz().add(UI.scale(4), 0));
                    g.chcolor();
                    g.image(tx, at);
                }
            }
        }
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
            NavChunk o = m.chunkAt(dloc.seg.id, h.sc.add(east ? d : 0, east ? 0 : d));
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
            Map<Coord, NavChunk> grid = m.bySeg.get(dloc.seg.id);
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
                if (showAreas) drawAreas(g, m);
                drawSelection(g, m);
                if (showRoute) drawRoute(g, m);
                if (showPortals && tilepx() * CHUNK_SIZE >= UI.scale(20)) drawPortals(g, grid);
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

    private void drawLens(GOut g, ChunkNavModel m, Map<Coord, NavChunk> grid) {
        Coord csz = chunksz();
        boolean detail = csz.x >= UI.scale(24);
        for (Map.Entry<Coord, NavChunk> e : grid.entrySet()) {
            Coord ul = screen(e.getKey().mul(cmaps));
            if (ul == null || !onscreen(ul, csz)) continue;
            NavChunk c = e.getValue();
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
                    if (detail) {
                        // Per section (5x5): the new map keeps a seen time for each; the classic map has one per chunk.
                        int n = nurgling.navigation.ChunkNavData.SECTIONS_PER_SIDE;
                        for (int sy = 0; sy < n; sy++) {
                            for (int sx = 0; sx < n; sx++) {
                                long t = c.sectionSeen(sy * n + sx);
                                if (t <= 0) continue;
                                Coord sul = ul.add(csz.x * sx / n, csz.y * sy / n);
                                Coord ssz = Coord.of(csz.x * (sx + 1) / n - csz.x * sx / n, csz.y * (sy + 1) / n - csz.y * sy / n);
                                tint(g, sul, ssz, ChunkPaint.ageColor(t), 100);
                            }
                        }
                    } else {
                        tint(g, ul, csz, ChunkPaint.ageColor(c), 100);
                    }
                    break;
                case REACH:
                    Integer hops = m.hops == null ? null : m.hops.get(c.gridId());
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

    private void drawBorders(GOut g, Map<Coord, NavChunk> grid) {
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
    private void drawCrossings(GOut g, Map<Coord, NavChunk> grid) {
        Coord csz = chunksz();
        double t = tilepx();
        int w = Math.max(2, UI.scale(3));
        for (Map.Entry<Coord, NavChunk> e : grid.entrySet()) {
            Coord sc = e.getKey();
            NavChunk a = e.getValue();
            Coord ul = screen(sc.mul(cmaps));
            if (ul == null || !onscreen(ul, csz.add(csz))) continue;
            for (int dir = 0; dir < 2; dir++) {
                boolean east = dir == 0;
                NavChunk b = grid.get(sc.add(east ? 1 : 0, east ? 0 : 1));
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

    /**
     * The tested route (orange), or the last route a bot planned (cyan): the stretches of it in the shown place, with
     * its start, end and the portals it goes through marked.
     */
    private void drawRoute(GOut g, ChunkNavModel m) {
        ChunkPath path = wnd.route().shownPath();
        if (path == null || path.segments.isEmpty()) return;
        Color col = wnd.route().shownIsBot() ? RouteBar.BOT : UITheme.ACCENT;
        List<List<Coord>> runs = new ArrayList<>();
        List<Coord> run = null;
        long seg = dloc.seg.id;
        Coord first = null, last = null;
        for (int i = 0; i < path.segments.size(); i++) {
            ChunkPath.PathSegment s = path.segments.get(i);
            MapFile.GridInfo info = m.at(s.gridId);
            if (info == null || info.seg != seg) {
                run = null;
                continue;
            }
            if (run == null) runs.add(run = new ArrayList<>());
            for (ChunkPath.TileStep st : s.steps) {
                Coord c = tileCentre(info.sc, st.localCoord.x, st.localCoord.y);
                if (c == null) continue;
                /* drop the middle of straight stretches */
                int n = run.size();
                if (n >= 2) {
                    Coord a = run.get(n - 2), b = run.get(n - 1);
                    if ((long) (b.x - a.x) * (c.y - b.y) == (long) (b.y - a.y) * (c.x - b.x)) run.remove(n - 1);
                }
                run.add(c);
                if (i == 0 && first == null) first = c;
                if (i == path.segments.size() - 1) last = c;
            }
            if (s.type == ChunkPath.SegmentType.PORTAL) run = null;
        }
        double w = Math.max(2, UI.scale(3));
        for (List<Coord> r : runs) {
            g.chcolor(0, 0, 0, 160);
            for (int i = 1; i < r.size(); i++) g.line(r.get(i - 1), r.get(i), w + 2);
            g.chcolor(col);
            for (int i = 1; i < r.size(); i++) g.line(r.get(i - 1), r.get(i), w);
            g.chcolor();
        }
        int rr = UI.scale(5);
        if (first != null && first.x > rr && first.y > rr && first.x < sz.x - rr && first.y < sz.y - rr) {
            g.chcolor(0, 0, 0, 200);
            g.fellipse(first, Coord.of(rr + 1, rr + 1));
            g.chcolor(Color.WHITE);
            g.fellipse(first, Coord.of(rr - 1, rr - 1));
            g.chcolor();
        }
        if (last != null && last.x > rr && last.y > rr && last.x < sz.x - rr && last.y < sz.y - rr) {
            g.chcolor(0, 0, 0, 200);
            g.fellipse(last, Coord.of(rr + 2, rr + 2));
            g.chcolor(col);
            g.fellipse(last, Coord.of(rr + 1, rr + 1));
            g.chcolor(0, 0, 0, 220);
            g.fellipse(last, Coord.of(rr / 2, rr / 2));
            g.chcolor();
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

    private void drawPortals(GOut g, Map<Coord, NavChunk> grid) {
        int r = portalRadius();
        Coord rr = Coord.of(r, r);
        ChunkPortal hovered = null;
        if (hover != null) {
            Hit h = hitAt(hover);
            if (h != null) hovered = h.portal;
        }
        for (Map.Entry<Coord, NavChunk> e : grid.entrySet()) {
            for (ChunkPortal p : e.getValue().portals()) {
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
        // Linked but given up on (failed in a row, or gone from its spot): the planner doesn't use it.
        boolean suspect = linked && !p.usable();
        Color ring = hot ? UITheme.ACCENT : suspect ? ChunkPaint.PORTAL_SUSPECT : linked ? ChunkPaint.PORTAL : ChunkPaint.PORTAL_UNLINKED;
        g.chcolor(0, 0, 0, 170);
        g.fellipse(c, rr.add(2, 2));
        g.chcolor(ring);
        g.fellipse(c, rr.add(1, 1));
        g.chcolor(linked && !suspect ? new Color(18, 60, 62) : new Color(28, 37, 38));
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

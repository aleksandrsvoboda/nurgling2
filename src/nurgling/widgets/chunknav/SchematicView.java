package nurgling.widgets.chunknav;

import haven.*;
import nurgling.navigation.ChunkNavData;
import nurgling.navigation.ChunkPortal;
import nurgling.styles.UITheme;

import java.util.*;

import static nurgling.navigation.ChunkNavConfig.CHUNK_SIZE;

/**
 * Chunks the map file has no position for, laid out from their own neighbour links (the old visualizer's layout,
 * kept only for these): each connected piece on its own, side by side. No terrain to draw under them.
 * Drag to pan, wheel to zoom, click to select.
 */
final class SchematicView extends Widget {
    private final ChunkNavWindow wnd;
    private ChunkNavModel built;
    private final Map<Long, Coord> pos = new HashMap<>();
    private final Map<Coord, ChunkNavData> at = new HashMap<>();
    private Coord extent = Coord.z;
    private int cell = UI.scale(64);
    private Coord pan = null;
    private UI.Grab grab;
    private Coord dragFrom, panFrom;
    private boolean dragged;

    SchematicView(ChunkNavWindow wnd) {
        super(Coord.z);
        this.wnd = wnd;
    }

    private void rebuild(ChunkNavModel m) {
        built = m;
        pos.clear();
        at.clear();
        Map<Long, ChunkNavData> ids = new HashMap<>();
        for (ChunkNavData c : m.unplaced) ids.put(c.gridId, c);
        /* Pieces fill shelves left to right, a new shelf when one is about as wide as the whole set is tall. */
        int shelfw = Math.max(8, (int) Math.ceil(Math.sqrt(m.unplaced.size()) * 1.6));
        int offx = 0, offy = 0, shelfh = 0, maxx = 0;
        for (ChunkNavData s : m.unplaced) {
            if (pos.containsKey(s.gridId)) continue;
            Map<Long, Coord> comp = new HashMap<>();
            ArrayDeque<ChunkNavData> q = new ArrayDeque<>();
            comp.put(s.gridId, Coord.z);
            q.add(s);
            while (!q.isEmpty()) {
                ChunkNavData c = q.poll();
                Coord p = comp.get(c.gridId);
                long[] nb = {c.neighborEast, c.neighborWest, c.neighborSouth, c.neighborNorth};
                int[][] d = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
                for (int i = 0; i < 4; i++) {
                    ChunkNavData o = nb[i] == -1 ? null : ids.get(nb[i]);
                    if (o == null || comp.containsKey(o.gridId) || pos.containsKey(o.gridId)) continue;
                    comp.put(o.gridId, p.add(d[i][0], d[i][1]));
                    q.add(o);
                }
            }
            int minx = Integer.MAX_VALUE, miny = Integer.MAX_VALUE, mx = Integer.MIN_VALUE, my = Integer.MIN_VALUE;
            for (Coord p : comp.values()) {
                minx = Math.min(minx, p.x); miny = Math.min(miny, p.y);
                mx = Math.max(mx, p.x); my = Math.max(my, p.y);
            }
            int w = mx - minx + 1, h = my - miny + 1;
            if (offx > 0 && offx + w > shelfw) {
                offx = 0;
                offy += shelfh + 1;
                shelfh = 0;
            }
            for (Map.Entry<Long, Coord> e : comp.entrySet()) {
                Coord p = e.getValue().sub(minx, miny).add(offx, offy);
                if (at.containsKey(p)) continue;  /* contradicting links: keep the first */
                pos.put(e.getKey(), p);
                at.put(p, ids.get(e.getKey()));
            }
            offx += w + 1;
            shelfh = Math.max(shelfh, h);
            maxx = Math.max(maxx, offx - 1);
        }
        extent = Coord.of(maxx, offy + shelfh);
        if (pan == null) pan = sz.sub(extent.mul(cell)).div(2);
    }

    /** Centre a chunk in view. */
    void show(long gridId) {
        Coord p = pos.get(gridId);
        if (p != null) pan = sz.div(2).sub(p.mul(cell)).sub(cell / 2, cell / 2);
    }

    @Override
    public void tick(double dt) {
        super.tick(dt);
        ChunkNavModel m = wnd.model();
        if (m != null && m != built) rebuild(m);
    }

    @Override
    public void draw(GOut g) {
        g.chcolor(UITheme.INPUT);
        g.frect(Coord.z, sz);
        g.chcolor();
        ChunkNavMapView map = wnd.map();
        ChunkNavModel m = built;
        if (m != null && pan != null) {
            map.paint().frame();
            Coord csz = Coord.of(cell, cell);
            for (Map.Entry<Coord, ChunkNavData> e : at.entrySet()) {
                Coord ul = pan.add(e.getKey().mul(cell));
                if (ul.x > sz.x || ul.y > sz.y || ul.x + cell < 0 || ul.y + cell < 0) continue;
                ChunkNavData c = e.getValue();
                g.chcolor(28, 37, 38, 255);
                g.frect(ul, csz);
                g.chcolor();
                switch (map.lens) {
                    case WALK: case SEEN: {
                        Tex t = map.paint().tex(c, map.lens);
                        if (t != null) g.image(t, ul, csz);
                        break;
                    }
                    case FRESH: {
                        java.awt.Color col = ChunkPaint.ageColor(c);
                        g.chcolor(col.getRed(), col.getGreen(), col.getBlue(), 110);
                        g.frect(ul, csz);
                        g.chcolor();
                        break;
                    }
                    default: {
                        Integer h = m.hops == null ? null : m.hops.get(c.gridId);
                        if (h == null) g.image(map.paint().hatch(), ul, csz);
                        else {
                            java.awt.Color col = ChunkPaint.hopColor(h);
                            g.chcolor(col.getRed(), col.getGreen(), col.getBlue(), 110);
                            g.frect(ul, csz);
                            g.chcolor();
                        }
                    }
                }
                ChunkNavMapView.frame(g, ul, csz, c.gridId == wnd.selected() ? UITheme.ACCENT : UITheme.LINE);
                if (map.showPortals) {
                    int r = Math.max(UI.scale(3), Math.min(UI.scale(7), cell / 14));
                    for (ChunkPortal p : c.portals) {
                        if (p.localCoord == null) continue;
                        Coord pc = ul.add(p.localCoord.mul(cell).div(CHUNK_SIZE));
                        if (pc.x - r < 0 || pc.y - r < 0 || pc.x + r >= sz.x || pc.y + r >= sz.y) continue;
                        ChunkNavMapView.drawPortal(g, pc, Coord.of(r, r), p, false);
                    }
                }
            }
        }
        Tex t = ChunkNavText.tex(ChunkNavText.small, ChunkNavText.get("chunknav.schematic.hint"), ChunkPaint.AGE[2]);
        g.chcolor(0, 0, 0, 150);
        g.frect(Coord.of(UI.scale(6), UI.scale(6)), t.sz().add(UI.scale(10, 6)));
        g.chcolor();
        g.image(t, UI.scale(11, 9));
        ChunkNavMapView.frame(g, Coord.z, sz, UITheme.ACCENT);
    }

    private ChunkNavData chunkAt(Coord c) {
        if (pan == null) return null;
        return at.get(c.sub(pan).div(cell));
    }

    @Override
    public boolean mousedown(MouseDownEvent ev) {
        if (ev.b == 1) {
            grab = ui.grabmouse(this);
            dragFrom = ev.c;
            panFrom = pan;
            dragged = false;
            return true;
        }
        return super.mousedown(ev);
    }

    @Override
    public void mousemove(MouseMoveEvent ev) {
        if (grab != null && panFrom != null) {
            if (!dragged && ev.c.dist(dragFrom) > UI.scale(4)) dragged = true;
            if (dragged) pan = panFrom.add(ev.c.sub(dragFrom));
        }
        super.mousemove(ev);
    }

    @Override
    public boolean mouseup(MouseUpEvent ev) {
        if (ev.b == 1 && grab != null) {
            grab.remove();
            grab = null;
            if (!dragged) {
                ChunkNavData c = chunkAt(ev.c);
                wnd.select(c == null ? -1 : c.gridId);
            }
            return true;
        }
        return super.mouseup(ev);
    }

    @Override
    public boolean mousewheel(MouseWheelEvent ev) {
        if (pan == null) return true;
        int old = cell;
        cell = Math.max(UI.scale(16), Math.min(UI.scale(256), ev.a < 0 ? cell * 2 : cell / 2));
        Coord rel = ev.c.sub(pan);
        pan = ev.c.sub(rel.mul(cell).div(old));
        return true;
    }

    @Override
    public Object tooltip(Coord c, Widget prev) {
        ChunkNavData ch = chunkAt(c);
        if (ch == null) return null;
        Coord in = c.sub(pan).mod(Coord.of(cell, cell)).mul(CHUNK_SIZE).div(cell);
        return ChunkNavText.tileTip(built, ch, in.x, in.y) + "\n" + ChunkNavText.layer(ch) + " · #" + ch.instanceId;
    }

    @Override
    public void resize(Coord sz) {
        super.resize(sz);
        pan = null;
        built = null;
    }
}

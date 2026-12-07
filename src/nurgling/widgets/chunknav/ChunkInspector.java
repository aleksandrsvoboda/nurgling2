package nurgling.widgets.chunknav;

import haven.*;
import nurgling.navigation.NavChunk;
import nurgling.navigation.ChunkPortal;
import nurgling.styles.UITheme;

import java.awt.Color;
import java.util.*;

import static nurgling.navigation.ChunkNavConfig.CHUNK_SIZE;

/** The right-hand panel: what is recorded about the selected chunk, or totals when none is selected. */
final class ChunkInspector extends Widget {
    private final ChunkNavWindow wnd;
    private final Button plan, rerecord, delete, deleteAll;
    private double deleteArmed = 0;
    /** Portal rows of the last draw, for clicks: row area -> portal. */
    private final List<Pair<Area, ChunkPortal>> portalRows = new ArrayList<>();
    private static final int PAD = UI.scale(8);

    ChunkInspector(ChunkNavWindow wnd, Coord sz) {
        super(sz);
        this.wnd = wnd;
        plan = add(new Button(sz.x - PAD * 2, ChunkNavText.get("chunknav.insp.plan"), () -> wnd.route().planToSelected()), Coord.z);
        plan.settip(ChunkNavText.get("chunknav.insp.plan_tip"));
        rerecord = add(new Button(sz.x - PAD * 2, ChunkNavText.get("chunknav.insp.rerecord"), wnd::rerecord), Coord.z);
        rerecord.settip(ChunkNavText.get("chunknav.insp.rerecord_tip"));
        delete = add(new Button(sz.x - PAD * 2, ChunkNavText.get("chunknav.insp.delete"), this::deleteClicked), Coord.z);
        deleteAll = add(new Button(sz.x - PAD * 2, ChunkNavText.get("chunknav.insp.delete_all"), wnd::askDeleteAll), Coord.z);
        layout();
    }

    @Override
    public void resize(Coord sz) {
        super.resize(sz);
        layout();
    }

    private void layout() {
        if (deleteAll == null) return;
        int w = sz.x - PAD * 2;
        for (Button b : new Button[] {plan, rerecord, delete, deleteAll}) b.resize(Coord.of(w, b.sz.y));
        delete.move(Coord.of(PAD, sz.y - PAD - delete.sz.y));
        rerecord.move(Coord.of(PAD, delete.c.y - UI.scale(4) - rerecord.sz.y));
        plan.move(Coord.of(PAD, rerecord.c.y - UI.scale(4) - plan.sz.y));
        deleteAll.move(Coord.of(PAD, sz.y - PAD - deleteAll.sz.y));
    }

    void selectionChanged() {
        deleteArmed = 0;
        delete.change(ChunkNavText.get("chunknav.insp.delete"));
    }

    private void deleteClicked() {
        double now = Utils.rtime();
        if (now - deleteArmed < 4) {
            deleteArmed = 0;
            delete.change(ChunkNavText.get("chunknav.insp.delete"));
            wnd.deleteSelected();
        } else {
            deleteArmed = now;
            delete.change(ChunkNavText.get("chunknav.insp.delete_confirm"));
        }
    }

    @Override
    public void tick(double dt) {
        super.tick(dt);
        if (deleteArmed != 0 && Utils.rtime() - deleteArmed >= 4) selectionChanged();
        NavChunk c = wnd.selectedChunk();
        plan.visible = rerecord.visible = delete.visible = c != null;
        rerecord.disable(c == null || !wnd.isLoaded(c.gridId()));
        deleteAll.visible = c == null;
    }

    @Override
    public void draw(GOut g) {
        g.chcolor(UITheme.PANEL);
        g.frect(Coord.z, sz);
        g.chcolor(UITheme.LINE);
        g.frect(Coord.z, Coord.of(1, sz.y));
        g.chcolor();
        portalRows.clear();
        ChunkNavModel m = wnd.model();
        NavChunk c = wnd.selectedChunk();
        int y = PAD;
        if (m == null) {
            g.image(ChunkNavText.tex(ChunkNavText.get("chunknav.status.loading"), UITheme.MUTED), Coord.of(PAD, y));
        } else if (c == null) {
            y = drawSummary(g, m, y);
        } else {
            y = drawChunk(g, m, c, y);
        }
        super.draw(g);
    }

    private int line(GOut g, Text.Foundry f, String s, Color col, int y) {
        Tex t = ChunkNavText.tex(f, s, col);
        g.image(t, Coord.of(PAD, y));
        return y + t.sz().y + UI.scale(2);
    }

    private int header(GOut g, String s, int y) {
        y += UI.scale(6);
        y = line(g, ChunkNavText.head, s.toUpperCase(), UITheme.MUTED, y);
        return y + UI.scale(1);
    }

    private int drawSummary(GOut g, ChunkNavModel m, int y) {
        y = line(g, ChunkNavText.title, ChunkNavText.get("chunknav.insp.none"), UITheme.TEXT, y);
        y += UI.scale(4);
        y = line(g, ChunkNavText.body, ChunkNavText.get("chunknav.insp.total_chunks", m.chunks.size()), UITheme.TEXT, y);
        y = line(g, ChunkNavText.body, ChunkNavText.get("chunknav.insp.total_places", m.places.size()), UITheme.TEXT, y);
        y = line(g, ChunkNavText.body, ChunkNavText.get("chunknav.insp.total_portals", m.portals, m.linkedPortals), UITheme.TEXT, y);
        if (!m.unplaced.isEmpty())
            y = line(g, ChunkNavText.body, ChunkNavText.get("chunknav.insp.total_unplaced", m.unplaced.size()), ChunkPaint.AGE[2], y);
        y += UI.scale(8);
        for (String hint : ChunkNavText.get("chunknav.insp.hint").split("\\|"))
            y = line(g, ChunkNavText.small, hint, UITheme.MUTED, y);
        return y;
    }

    private int drawChunk(GOut g, ChunkNavModel m, NavChunk c, int y) {
        Tex t1 = ChunkNavText.tex(ChunkNavText.title, ChunkNavText.get("chunknav.insp.chunk"), UITheme.TEXT);
        g.image(t1, Coord.of(PAD, y));
        g.image(ChunkNavText.tex(ChunkNavText.body, ChunkNavText.hex(c.gridId()), UITheme.ACCENT), Coord.of(PAD + t1.sz().x + UI.scale(6), y + UI.scale(1)));
        y += t1.sz().y + UI.scale(3);
        y = line(g, ChunkNavText.small, m.placeName(c) + " · " + ChunkNavText.layer(c) + " · #" + c.instanceId(), UITheme.MUTED, y);
        if (c.gridId() == wnd.playerChunk())
            y = line(g, ChunkNavText.small, ChunkNavText.get("chunknav.insp.here"), UITheme.ACCENT, y);

        ChunkPaint.Stats s = wnd.map().paint().stats(c);
        y += UI.scale(4);
        y = bar(g, ChunkNavText.get("chunknav.insp.explored", s.seenPct()), s.seenPct(), ChunkPaint.PORTAL, y);
        y = bar(g, ChunkNavText.get("chunknav.insp.blocked", s.blockedPct()), s.blockedPct(), ChunkPaint.BLOCKED, y);

        y += UI.scale(2);
        // The classic map keeps a confidence that decays; the new map keeps a time per section instead.
        String conf = c instanceof nurgling.navigation.ChunkNavData
                ? " · " + ChunkNavText.get("chunknav.insp.confidence", Math.round(((nurgling.navigation.ChunkNavData) c).getCurrentConfidence() * 100))
                : "";
        y = kv(g, ChunkNavText.get("chunknav.insp.updated"), ChunkNavText.age(c.lastUpdated()) + conf, y);
        Integer hops = m.hops == null ? null : m.hops.get(c.gridId());
        String reach = m.hops == null ? ChunkNavText.get("chunknav.reach.unknown")
                : hops == null ? ChunkNavText.get("chunknav.reach.island") : ChunkNavText.get("chunknav.reach.hops", hops);
        y = kv(g, ChunkNavText.get("chunknav.insp.from_you"), reach, y);

        y = header(g, ChunkNavText.get("chunknav.insp.borders"), y);
        y = drawBorders(g, m, c, y);

        y = header(g, ChunkNavText.get("chunknav.insp.portals", c.portals().size()), y);
        int limit = plan.c.y - UI.scale(6);
        if (c.portals().isEmpty())
            y = line(g, ChunkNavText.small, ChunkNavText.get("chunknav.insp.no_portals"), UITheme.MUTED, y);
        for (ChunkPortal p : c.portals()) {
            int rowh = UI.scale(30);
            if (y + rowh > limit) {
                line(g, ChunkNavText.small, "…", UITheme.MUTED, y);
                break;
            }
            Coord ic = Coord.of(PAD + UI.scale(7), y + UI.scale(8));
            ChunkNavMapView.drawPortal(g, ic, UI.scale(5, 5), p, false);
            int tx = PAD + UI.scale(18);
            g.image(ChunkNavText.tex(ChunkNavText.small, ChunkNavText.gobTitle(p.gobName) + " · " + ChunkNavText.typeName(p.type), UITheme.TEXT), Coord.of(tx, y));
            boolean linked = p.connectsToGridId != -1;
            Tex dest = ChunkNavText.tex(ChunkNavText.small, ChunkNavText.destination(m, p), linked ? ChunkPaint.PORTAL : UITheme.MUTED);
            g.image(dest, Coord.of(tx, y + UI.scale(14)));
            if (linked) portalRows.add(new Pair<>(Area.sized(Coord.of(0, y), Coord.of(sz.x, rowh)), p));
            y += rowh;
        }
        return y;
    }

    private int bar(GOut g, String label, int pct, Color col, int y) {
        y = line(g, ChunkNavText.small, label, UITheme.TEXT, y);
        int w = sz.x - PAD * 2, h = UI.scale(6);
        g.chcolor(UITheme.INPUT);
        g.frect(Coord.of(PAD, y), Coord.of(w, h));
        g.chcolor(col);
        g.frect(Coord.of(PAD, y), Coord.of(w * Math.max(0, Math.min(100, pct)) / 100, h));
        g.chcolor();
        ChunkNavMapView.frame(g, Coord.of(PAD, y), Coord.of(w, h), UITheme.LINE);
        return y + h + UI.scale(5);
    }

    private int kv(GOut g, String k, String v, int y) {
        Tex kt = ChunkNavText.tex(ChunkNavText.small, k, UITheme.MUTED);
        g.image(kt, Coord.of(PAD, y));
        Tex vt = ChunkNavText.tex(ChunkNavText.small, v, UITheme.TEXT);
        g.image(vt, Coord.of(PAD + UI.scale(70), y));
        return y + Math.max(kt.sz().y, vt.sz().y) + UI.scale(2);
    }

    /** A small square of the chunk with the planner's crossings to each neighbour drawn on its sides. */
    private int drawBorders(GOut g, ChunkNavModel m, NavChunk c, int y) {
        int box = UI.scale(60), x0 = PAD + UI.scale(4), y0 = y + UI.scale(4);
        g.chcolor(UITheme.INPUT);
        g.frect(Coord.of(x0, y0), Coord.of(box, box));
        g.chcolor();
        ChunkNavMapView.frame(g, Coord.of(x0, y0), Coord.of(box, box), UITheme.LINE);
        long[] nb = {c.neighborNorth(), c.neighborEast(), c.neighborSouth(), c.neighborWest()};
        String[] dirs = {"N", "E", "S", "W"};
        StringBuilder missing = new StringBuilder();
        for (int side = 0; side < 4; side++) {
            NavChunk o = nb[side] == -1 ? null : m.byId.get(nb[side]);
            if (o == null) {
                missing.append(missing.length() == 0 ? "" : " ").append(dirs[side]);
                continue;
            }
            boolean[] open;
            switch (side) {
                case 0: open = ChunkPaint.crossings(o, c, false); break;
                case 1: open = ChunkPaint.crossings(c, o, true); break;
                case 2: open = ChunkPaint.crossings(c, o, false); break;
                default: open = ChunkPaint.crossings(o, c, true); break;
            }
            boolean any = false;
            for (boolean b : open) any |= b;
            int th = UI.scale(3);
            g.chcolor(any ? ChunkPaint.CROSS : ChunkPaint.SEAM);
            for (int i = 0; i < CHUNK_SIZE; ) {
                if (any && !open[i]) {i++; continue;}
                int j = i;
                while (j < CHUNK_SIZE && (!any || open[j])) j++;
                int from = i * box / CHUNK_SIZE, len = Math.max(1, j * box / CHUNK_SIZE - from);
                switch (side) {
                    case 0: g.frect(Coord.of(x0 + from, y0 - th / 2), Coord.of(len, th)); break;
                    case 1: g.frect(Coord.of(x0 + box - th / 2 - 1, y0 + from), Coord.of(th, len)); break;
                    case 2: g.frect(Coord.of(x0 + from, y0 + box - th / 2 - 1), Coord.of(len, th)); break;
                    default: g.frect(Coord.of(x0 - th / 2, y0 + from), Coord.of(th, len)); break;
                }
                i = j;
            }
            g.chcolor();
        }
        int tx = x0 + box + UI.scale(10), ty = y0;
        for (String s : ChunkNavText.get("chunknav.insp.borders_legend").split("\\|")) {
            Tex t = ChunkNavText.tex(ChunkNavText.small, s, UITheme.MUTED);
            g.image(t, Coord.of(tx, ty));
            ty += t.sz().y + UI.scale(1);
        }
        if (missing.length() > 0) {
            Tex t = ChunkNavText.tex(ChunkNavText.small, ChunkNavText.get("chunknav.insp.no_neighbour", missing), UITheme.MUTED);
            g.image(t, Coord.of(tx, ty));
        }
        return y0 + box + UI.scale(6);
    }

    @Override
    public boolean mousedown(MouseDownEvent ev) {
        if (ev.b == 1) {
            for (Pair<Area, ChunkPortal> r : portalRows) {
                if (r.a.contains(ev.c)) {
                    wnd.follow(r.b);
                    return true;
                }
            }
        }
        return super.mousedown(ev);
    }

    @Override
    public Object tooltip(Coord c, Widget prev) {
        for (Pair<Area, ChunkPortal> r : portalRows)
            if (r.a.contains(c)) return ChunkNavText.get("chunknav.insp.follow_tip");
        return super.tooltip(c, prev);
    }
}

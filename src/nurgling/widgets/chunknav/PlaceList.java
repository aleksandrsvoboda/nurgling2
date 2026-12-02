package nurgling.widgets.chunknav;

import haven.*;
import nurgling.styles.UITheme;

import java.awt.Color;
import java.util.*;

/**
 * The places in the rail: surface, mine levels, interiors, cellars and chunks not on the map. Buildings of the same
 * kind fold into one row ("Log cabin ×4") that opens on a click. Scrolls with the wheel when it doesn't fit.
 */
final class PlaceList extends Widget {
    static final int ROWH = UI.scale(20);
    private final ChunkNavWindow wnd;
    private final Set<String> open = new HashSet<>();
    private final List<Row> rows = new ArrayList<>();
    private ChunkNavModel built;
    private int builtOpen = -1;
    private int scroll = 0;
    private Row hover;

    PlaceList(ChunkNavWindow wnd, Coord sz) {
        super(sz);
        this.wnd = wnd;
    }

    private static final class Row {
        final ChunkNavModel.Place place;   // null for a group row
        final String group;                // the group a row belongs to, or the group a group row opens
        final String label;
        final int count;
        final ChunkNavModel.Kind kind;
        final boolean indented;
        Row(ChunkNavModel.Place place, String group, String label, int count, ChunkNavModel.Kind kind, boolean indented) {
            this.place = place; this.group = group; this.label = label; this.count = count; this.kind = kind; this.indented = indented;
        }
    }

    static Color kindColor(ChunkNavModel.Kind k) {
        switch (k) {
            case SURFACE: return new Color(122, 209, 122);
            case MINE: return new Color(150, 152, 165);
            case INTERIOR: return new Color(196, 146, 96);
            case CELLAR: return new Color(165, 125, 205);
            default: return new Color(232, 201, 90);
        }
    }

    /** "Log cabin" for "Log cabin #3". */
    static String base(String name) {
        int i = name == null ? -1 : name.lastIndexOf(" #");
        return i < 0 ? name : name.substring(0, i);
    }

    private void rebuild(ChunkNavModel m) {
        rows.clear();
        built = m;
        builtOpen = open.hashCode();
        Map<String, List<ChunkNavModel.Place>> groups = new LinkedHashMap<>();
        for (ChunkNavModel.Place p : m.places) {
            if (p.kind == ChunkNavModel.Kind.INTERIOR || p.kind == ChunkNavModel.Kind.CELLAR)
                groups.computeIfAbsent(p.kind + "|" + base(p.name), k -> new ArrayList<>()).add(p);
        }
        Set<String> done = new HashSet<>();
        for (ChunkNavModel.Place p : m.places) {
            if (p.kind != ChunkNavModel.Kind.INTERIOR && p.kind != ChunkNavModel.Kind.CELLAR) {
                rows.add(new Row(p, null, p.name, p.chunks.size(), p.kind, false));
                continue;
            }
            String g = p.kind + "|" + base(p.name);
            List<ChunkNavModel.Place> members = groups.get(g);
            if (members.size() == 1) {
                rows.add(new Row(p, null, p.name, p.chunks.size(), p.kind, false));
                continue;
            }
            if (!done.add(g)) continue;
            int n = 0;
            for (ChunkNavModel.Place q : members) n += q.chunks.size();
            boolean isOpen = open.contains(g);
            rows.add(new Row(null, g, (isOpen ? "− " : "+ ") + base(p.name) + " ×" + members.size(), n, p.kind, false));
            if (isOpen)
                for (ChunkNavModel.Place q : members)
                    rows.add(new Row(q, g, q.name, q.chunks.size(), q.kind, true));
        }
    }

    int contentHeight() {
        return rows.size() * ROWH;
    }

    @Override
    public void tick(double dt) {
        super.tick(dt);
        ChunkNavModel m = wnd.model();
        if (m != null && (m != built || builtOpen != open.hashCode())) rebuild(m);
        scroll = Math.max(0, Math.min(scroll, contentHeight() - sz.y));
    }

    @Override
    public void draw(GOut g) {
        ChunkNavModel.Place shown = wnd.shownPlace();
        int y = -scroll;
        for (Row r : rows) {
            if (y + ROWH > 0 && y < sz.y) {
                boolean on = r.place != null && r.place == shown;
                if (on || r == hover) {
                    g.chcolor(on ? UITheme.SELECTED : UITheme.HOVER);
                    g.frect(Coord.of(0, y), Coord.of(sz.x, ROWH));
                    g.chcolor();
                    if (on) ChunkNavMapView.frame(g, Coord.of(0, y), Coord.of(sz.x, ROWH), UITheme.ACCENT);
                }
                int x = UI.scale(r.indented ? 16 : 5);
                g.chcolor(kindColor(r.kind));
                g.frect(Coord.of(x, y + ROWH / 2 - UI.scale(4)), UI.scale(8, 8));
                g.chcolor();
                if (r.place != null && r.place.seg != 0 && wnd.playerPlace() == r.place) {
                    g.chcolor(UITheme.ACCENT);
                    g.fellipse(Coord.of(x + UI.scale(4), y + ROWH / 2), UI.scale(2, 2));
                    g.chcolor();
                }
                Tex n = ChunkNavText.tex(ChunkNavText.small, String.valueOf(r.count), UITheme.MUTED);
                int nx = sz.x - UI.scale(5) - n.sz().x;
                g.image(n, Coord.of(nx, y + (ROWH - n.sz().y) / 2));
                Tex t = ChunkNavText.tex(ChunkNavText.small, r.label, on ? UITheme.TEXT : r.place == null ? UITheme.MUTED : UITheme.TEXT);
                int tx = x + UI.scale(13);
                Coord at = Coord.of(tx, y + (ROWH - t.sz().y) / 2);
                g.image(t, at, at, Coord.of(nx - UI.scale(4), at.y + t.sz().y));
            }
            y += ROWH;
        }
        if (contentHeight() > sz.y) {
            int h = Math.max(UI.scale(12), sz.y * sz.y / contentHeight());
            int top = (sz.y - h) * scroll / Math.max(1, contentHeight() - sz.y);
            g.chcolor(UITheme.LINE);
            g.frect(Coord.of(sz.x - UI.scale(2), top), Coord.of(UI.scale(2), h));
            g.chcolor();
        }
    }

    private Row rowAt(Coord c) {
        int i = (c.y + scroll) / ROWH;
        return c.x < 0 || c.x >= sz.x || c.y < 0 || i < 0 || i >= rows.size() ? null : rows.get(i);
    }

    @Override
    public void mousemove(MouseMoveEvent ev) {
        hover = rowAt(ev.c);
        super.mousemove(ev);
    }

    @Override
    public boolean mousedown(MouseDownEvent ev) {
        Row r = ev.b == 1 ? rowAt(ev.c) : null;
        if (r == null) return super.mousedown(ev);
        if (r.place == null) {
            if (!open.remove(r.group)) open.add(r.group);
        } else {
            wnd.showPlace(r.place);
        }
        return true;
    }

    @Override
    public boolean mousewheel(MouseWheelEvent ev) {
        scroll = Math.max(0, Math.min(scroll + ev.a * ROWH * 2, contentHeight() - sz.y));
        return true;
    }

    @Override
    public Object tooltip(Coord c, Widget prev) {
        Row r = rowAt(c);
        if (r == null) return null;
        if (r.place == null) return ChunkNavText.get("chunknav.places.group_tip");
        return ChunkNavText.get("chunknav.places.row_tip", r.place.name, r.count);
    }
}

package nurgling.widgets.chunknav;

import haven.*;
import nurgling.styles.UITheme;

import java.awt.Color;

/** The left-hand panel: places on top, then the lens, layer toggles and the lens legend. */
final class ChunkNavRail extends Widget {
    private static final int PAD = UI.scale(8);
    private final ChunkNavWindow wnd;
    private final PlaceList places;
    private final Controls controls;

    ChunkNavRail(ChunkNavWindow wnd, Coord sz) {
        super(sz);
        this.wnd = wnd;
        add(new Label(ChunkNavText.get("chunknav.rail.places").toUpperCase(), ChunkNavText.head), Coord.of(PAD, PAD));
        places = add(new PlaceList(wnd, Coord.of(sz.x - PAD * 2 + UI.scale(4), PlaceList.ROWH * 4)), Coord.of(PAD - UI.scale(4), PAD + UI.scale(16)));
        controls = add(new Controls(sz.x), Coord.z);
        layout();
    }

    @Override
    public void resize(Coord sz) {
        super.resize(sz);
        if (controls != null) layout();
    }

    @Override
    public void tick(double dt) {
        super.tick(dt);
        layout();
    }

    /** The places list takes what the controls leave, but no more than it needs. */
    private void layout() {
        int top = places.c.y;
        int room = sz.y - controls.sz.y - top - UI.scale(6);
        int h = Math.max(PlaceList.ROWH * 3, Math.min(room, Math.max(PlaceList.ROWH, places.contentHeight())));
        if (h != places.sz.y) places.resize(Coord.of(places.sz.x, h));
        controls.move(Coord.of(0, top + h + UI.scale(6)));
    }

    @Override
    public void draw(GOut g) {
        g.chcolor(UITheme.PANEL);
        g.frect(Coord.z, sz);
        g.chcolor(UITheme.LINE);
        g.frect(Coord.of(sz.x - 1, 0), Coord.of(1, sz.y));
        g.frect(Coord.of(PAD, controls.c.y - UI.scale(3)), Coord.of(sz.x - PAD * 2, 1));
        g.chcolor();
        super.draw(g);
    }

    /** Lens, legend and layer toggles. */
    private final class Controls extends Widget {
        private final int legendY;

        Controls(int w) {
            super(Coord.of(w, 10));
            ChunkNavMapView map = wnd.map();
            int y = UI.scale(4);
            add(new Label(ChunkNavText.get("chunknav.rail.lens").toUpperCase(), ChunkNavText.head), Coord.of(PAD, y));
            y += UI.scale(16);
            int bw = (w - PAD * 2 - UI.scale(3)) / 2, bh = UI.scale(22);
            ChunkPaint.Lens[] lenses = ChunkPaint.Lens.values();
            for (int i = 0; i < lenses.length; i++) {
                ChunkPaint.Lens l = lenses[i];
                add(new FlatButton(Coord.of(bw, bh), ChunkNavText.get(l.key), () -> map.lens == l, () -> map.lens = l) {
                    @Override
                    public Object tooltip(Coord c, Widget prev) {
                        return ChunkNavText.get(l.key + "_tip");
                    }
                }, Coord.of(PAD + (i % 2) * (bw + UI.scale(3)), y + (i / 2) * (bh + UI.scale(3))));
            }
            y += 2 * (bh + UI.scale(3)) + UI.scale(4);
            legendY = y;
            y += UI.scale(4 * 19 + 10);

            add(new Label(ChunkNavText.get("chunknav.rail.show").toUpperCase(), ChunkNavText.head), Coord.of(PAD, y));
            y += UI.scale(16);
            y = toggle(y, "chunknav.show.portals", map.showPortals, v -> map.showPortals = v);
            y = toggle(y, "chunknav.show.cross", map.showCross, v -> map.showCross = v);
            y = toggle(y, "chunknav.show.areas", map.showAreas, v -> map.showAreas = v);
            y = toggle(y, "chunknav.show.route", map.showRoute, v -> map.showRoute = v);
            y = toggle(y, "chunknav.show.borders", map.showBorders, v -> map.showBorders = v);
            resize(Coord.of(w, y + UI.scale(4)));
        }

        private int toggle(int y, String key, boolean init, java.util.function.Consumer<Boolean> set) {
            CheckBox cb = add(new CheckBox(ChunkNavText.get(key)) {
                @Override
                public void changed(boolean val) {
                    set.accept(val);
                }
            }, Coord.of(PAD, y));
            cb.a = init;
            cb.settip(ChunkNavText.get(key + "_tip"));
            return y + cb.sz.y + UI.scale(4);
        }

        @Override
        public void draw(GOut g) {
            drawLegend(g);
            super.draw(g);
        }

        private void drawLegend(GOut g) {
            int y = legendY;
            String[] keys;
            Color[] cols;
            switch (wnd.map().lens) {
                case WALK:
                    keys = new String[] {"blocked", "partial", "walkable", "unseen"};
                    cols = new Color[] {ChunkPaint.BLOCKED, ChunkPaint.PARTIAL, null, new Color(60, 72, 74)};
                    break;
                case SEEN:
                    keys = new String[] {"never_seen", "seen"};
                    cols = new Color[] {ChunkPaint.FOG, null};
                    break;
                case FRESH:
                    keys = new String[] {"fresh0", "fresh1", "fresh2", "fresh3"};
                    cols = ChunkPaint.AGE;
                    break;
                default:
                    keys = new String[] {"near", "far", "island"};
                    cols = new Color[] {ChunkPaint.NEAR, ChunkPaint.FAR, ChunkPaint.ISLAND};
                    break;
            }
            Coord sw = UI.scale(14, 10);
            for (int i = 0; i < keys.length; i++) {
                Coord at = Coord.of(PAD, y + UI.scale(3));
                if (cols[i] != null) {
                    g.chcolor(cols[i]);
                    g.frect(at, sw);
                    g.chcolor();
                }
                ChunkNavMapView.frame(g, at, sw, cols[i] == null ? UITheme.MUTED : new Color(0, 0, 0, 120));
                Tex t = ChunkNavText.tex(ChunkNavText.small, ChunkNavText.get("chunknav.legend." + keys[i]), UITheme.TEXT);
                g.image(t, Coord.of(PAD + sw.x + UI.scale(6), y));
                y += Math.max(t.sz().y, sw.y) + UI.scale(3);
            }
        }
    }
}

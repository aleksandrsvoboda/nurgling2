package nurgling.widgets.chunknav;

import haven.*;
import nurgling.NGameUI;
import nurgling.NMapView;
import nurgling.NWindowDeco;
import nurgling.minelevel.MineLevelStore;
import nurgling.navigation.NavChunk;
import nurgling.navigation.ChunkNavManager;
import nurgling.navigation.ChunkPortal;
import nurgling.styles.UITheme;

import java.awt.Color;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * ChunkNav: the recorded navigation data on the real map. Lenses answer one question each (what is solid, what was
 * seen, how old it is, what you can reach), the inspector shows one chunk, and it all follows the live graph.
 */
public class ChunkNavWindow extends Window {
    private static final String SZPREF = "wndsz-chunknav";
    private static final int PAD = UI.scale(6);
    private static final int RAIL_W = UI.scale(184), INSP_W = UI.scale(250), STATUS_H = UI.scale(24), TAB_H = UI.scale(24), ROUTE_H = UI.scale(30);

    private final ChunkNavMapView map;
    private final SchematicView schematic;
    private final PlacesGraph graph;
    private final FlatButton tabMap, tabGraph;
    private boolean graphView = false, schematicView = false;
    private final ChunkNavRail rail;
    private final ChunkInspector insp;
    private final StatusStrip status;
    private final RouteBar route;

    private volatile ChunkNavModel model;
    private long selected = -1;
    private long playerChunk = -1;

    /* Live refresh: the graph is fingerprinted once a second; a changed fingerprint rebuilds the model off the UI
     * thread. Map positions are cached between builds and all re-read once a minute, which picks up segment merges. */
    private final Map<Long, MapFile.GridInfo> known = new ConcurrentHashMap<>();
    private Defer.Future<ChunkNavModel> pending;
    private long lastSig = Long.MIN_VALUE;
    private double lastPoll = 0, lastFull = 0, builtAt = 0;
    private boolean placedView = false;
    private String problem = null;

    public ChunkNavWindow(MapFile file) {
        super(clamp(Utils.getprefc(SZPREF, UI.scale(1100, 680))), ChunkNavText.get("chunknav.title"));
        map = add(new ChunkNavMapView(this, file), Coord.z);
        schematic = add(new SchematicView(this), Coord.z);
        graph = add(new PlacesGraph(this), Coord.z);
        tabMap = add(new FlatButton(UI.scale(110, 22), ChunkNavText.get("chunknav.tab.map"), () -> !graphView, () -> setGraphView(false)), Coord.z);
        tabGraph = add(new FlatButton(UI.scale(110, 22), ChunkNavText.get("chunknav.tab.graph"), () -> graphView, () -> setGraphView(true)), Coord.z);
        rail = add(new ChunkNavRail(this, Coord.of(RAIL_W, UI.scale(100))), Coord.z);
        insp = add(new ChunkInspector(this, Coord.of(INSP_W, UI.scale(400))), Coord.z);
        status = add(new StatusStrip(), Coord.z);
        route = add(new RouteBar(this, Coord.of(UI.scale(600), ROUTE_H)), Coord.z);
        posmem("chunknav");
        reqclose(this::reqdestroy);
        arrange();
    }

    private static ChunkNavWindow find(GameUI gui) {
        if (gui == null) return null;
        for (Widget w = gui.child; w != null; w = w.next)
            if (w instanceof ChunkNavWindow) return (ChunkNavWindow) w;
        return null;
    }

    public static boolean isOpen(GameUI gui) {
        ChunkNavWindow w = find(gui);
        return w != null && w.visible;
    }

    /** The big map's toolbar button: open the window, or close it when it is open. */
    public static void toggle(GameUI gui) {
        ChunkNavWindow w = find(gui);
        if (w != null && w.visible) w.reqdestroy();
        else open(gui);
    }

    /** Opens the window, or brings an open one to the front. */
    public static void open(GameUI gui) {
        if (gui == null) return;
        ChunkNavWindow open = find(gui);
        if (open != null) {
            open.show();
            open.raise();
            return;
        }
        if (gui.mapfile == null || gui.mapfile.file == null) {
            gui.msg(ChunkNavText.get("chunknav.no_map"));
            return;
        }
        ChunkNavWindow w = new ChunkNavWindow(gui.mapfile.file);
        gui.add(w, gui.sz.sub(w.sz).div(2));
        w.map.centreOnMe();
    }

    @Override
    protected Deco makedeco() {
        return new NWindowDeco(false).dragsize(true);
    }

    private static Coord clamp(Coord sz) {
        return Coord.of(Math.max(UI.scale(820), sz.x), Math.max(UI.scale(480), sz.y));
    }

    @Override
    public void resize(Coord sz) {
        super.resize(clamp(sz));
        if (status != null) {
            arrange();
            Utils.setprefc(SZPREF, csz());
        }
    }

    private void arrange() {
        Coord cs = csz();
        rail.move(Coord.z);
        rail.resize(Coord.of(RAIL_W, cs.y));
        insp.move(Coord.of(cs.x - INSP_W, 0));
        insp.resize(Coord.of(INSP_W, cs.y));
        int mx = RAIL_W + PAD, mw = cs.x - RAIL_W - INSP_W - PAD * 2;
        tabMap.move(Coord.of(mx, 0));
        tabGraph.move(Coord.of(mx + tabMap.sz.x + UI.scale(3), 0));
        Coord vsz = Coord.of(mw, cs.y - STATUS_H - TAB_H - ROUTE_H - UI.scale(4));
        for (Widget v : new Widget[] {map, schematic, graph}) {
            v.move(Coord.of(mx, TAB_H + UI.scale(2)));
            v.resize(vsz);
        }
        showViews();
        route.move(Coord.of(mx, TAB_H + UI.scale(2) + vsz.y));
        route.resize(Coord.of(mw, ROUTE_H));
        status.move(Coord.of(mx, cs.y - STATUS_H));
        status.resize(Coord.of(mw, STATUS_H));
    }

    /* ---- state the parts read ---- */

    ChunkNavModel model() {
        return model;
    }

    ChunkNavMapView map() {
        return map;
    }

    RouteBar route() {
        return route;
    }

    long selected() {
        return selected;
    }

    NavChunk selectedChunk() {
        ChunkNavModel m = model;
        return m == null || selected == -1 ? null : m.byId.get(selected);
    }

    long playerChunk() {
        return playerChunk;
    }

    void select(long gridId) {
        if (gridId != selected) {
            selected = gridId;
            insp.selectionChanged();
        }
    }

    /** Select a chunk and show it: on the map, or in the schematic when the map file doesn't have it. */
    void reveal(long gridId) {
        select(gridId);
        ChunkNavModel m = model;
        if (m == null || !m.byId.containsKey(gridId)) return;
        graphView = false;
        schematicView = m.at(gridId) == null;
        if (schematicView) schematic.show(gridId);
        else map.show(gridId);
        showViews();
    }

    /** Open a place: the map framed on it, or the schematic for chunks not on the map. */
    void showPlace(ChunkNavModel.Place p) {
        graphView = false;
        schematicView = p.kind == ChunkNavModel.Kind.UNPLACED;
        if (!schematicView) map.fit(p);
        showViews();
    }

    /** The place on screen now (the one the map shows, under the graph too). */
    ChunkNavModel.Place shownPlace() {
        ChunkNavModel m = model;
        if (m == null) return null;
        if (schematicView) {
            for (ChunkNavModel.Place p : m.places)
                if (p.kind == ChunkNavModel.Kind.UNPLACED) return p;
            return null;
        }
        MiniMap.Location loc = map.dloc;
        return loc == null ? null : m.placeOfSeg(loc.seg.id);
    }

    /** The place you are standing in, when your chunk is recorded. */
    ChunkNavModel.Place playerPlace() {
        ChunkNavModel m = model;
        NavChunk c = m == null ? null : m.byId.get(playerChunk);
        return c == null ? null : m.placeOf(c);
    }

    private void setGraphView(boolean on) {
        graphView = on;
        showViews();
    }

    private void showViews() {
        graph.show(graphView);
        schematic.show(!graphView && schematicView);
        map.show(!graphView && !schematicView);
    }

    /** Go through a linked portal: show the chunk it leads to. */
    void follow(ChunkPortal p) {
        if (p == null || p.connectsToGridId == -1) return;
        ChunkNavModel m = model;
        if (m == null || !m.byId.containsKey(p.connectsToGridId)) return;
        reveal(p.connectsToGridId);
    }

    boolean isLoaded(long gridId) {
        if (ui == null || ui.sess == null) return false;
        MCache mc = ui.sess.glob.map;
        synchronized (mc.grids) {
            for (MCache.Grid g : mc.grids.values())
                if (g != null && g.id == gridId) return true;
        }
        return false;
    }

    ChunkNavManager manager() {
        if (ui == null || !(ui.gui instanceof NGameUI) || !(ui.gui.map instanceof NMapView)) return null;
        ChunkNavManager m = ((NMapView) ui.gui.map).getChunkNavManager();
        return m != null && m.isInitialized() ? m : null;
    }

    private MineLevelStore mines() {
        NGameUI gui = ui.gui instanceof NGameUI ? (NGameUI) ui.gui : null;
        return gui == null || gui.mineLevel == null ? null : gui.mineLevel.store();
    }

    /* ---- actions ---- */

    void rerecord() {
        ChunkNavManager mgr = manager();
        if (mgr == null) return;
        Defer.later(() -> {
            mgr.forceRecordVisibleGrids();
            return null;
        });
        lastPoll = 0;
    }

    void deleteSelected() {
        ChunkNavManager mgr = manager();
        if (mgr == null || selected == -1) return;
        if (mgr.deleteChunk(selected)) {
            select(-1);
            refreshNow();
        }
    }

    void askDeleteAll() {
        ChunkNavModel m = model;
        if (m == null || m.chunks.isEmpty()) return;
        parent.add(new DeleteAllDialog(m.chunks.size()), c.add(sz.div(2)).sub(UI.scale(160, 60)));
    }

    private void deleteAll() {
        ChunkNavManager mgr = manager();
        if (mgr == null) return;
        mgr.deleteAllChunks();
        select(-1);
        refreshNow();
    }

    private void refreshNow() {
        lastPoll = 0;
        lastSig = Long.MIN_VALUE;
    }

    /* ---- live refresh ---- */

    @Override
    public void tick(double dt) {
        super.tick(dt);
        double now = Utils.rtime();
        if (pending != null && pending.done()) {
            try {
                ChunkNavModel m = pending.get();
                model = m;
                builtAt = now;
                problem = null;
                Set<Long> ids = new HashSet<>(m.byId.keySet());
                map.paint().retain(ids);
                if (selected != -1 && !m.byId.containsKey(selected)) select(-1);
                if (!placedView) {
                    placedView = true;
                    showDefaultPlace(m);
                }
            } catch (Defer.DeferredException e) {
                problem = String.valueOf(e.getCause());
            }
            pending = null;
        }
        if (now - lastPoll < 1.0) return;
        lastPoll = now;
        ChunkNavManager mgr = manager();
        if (mgr == null) {
            problem = ChunkNavText.get("chunknav.status.off");
            return;
        }
        long pc = mgr.getGraph().getPlayerChunkId();
        long sig = ChunkNavModel.signature(mgr.getGraph().getAllChunks()) * 31 + pc;
        boolean full = now - lastFull > 60;
        playerChunk = pc;
        if (pending == null && (sig != lastSig || full)) {
            lastSig = sig;
            if (full) lastFull = now;
            MapFile file = map.file;
            MineLevelStore mines = mines();
            pending = Defer.later(() -> ChunkNavModel.build(mgr, file, mines, pc, known, full));
        }
    }

    /** On first load: stay on the player when their place has chunks, otherwise show the biggest place. */
    private void showDefaultPlace(ChunkNavModel m) {
        MiniMap.Location here = map.sessloc;
        if (here != null && m.bySeg.containsKey(here.seg.id)) return;
        for (ChunkNavModel.Place p : m.places) {
            if (p.kind != ChunkNavModel.Kind.UNPLACED && !p.chunks.isEmpty()) {
                showPlace(p);
                return;
            }
        }
    }

    /* ---- parts ---- */

    /** Under the map: live state on the left, zoom and centre-on-me on the right. */
    private final class StatusStrip extends Widget {
        StatusStrip() {
            super(Coord.of(UI.scale(400), STATUS_H));
            int b = STATUS_H - UI.scale(4);
            add(new FlatButton(Coord.of(b, b), "−", () -> false, () -> map.zoom(1)), Coord.z).settip(ChunkNavText.get("chunknav.zoom_out"));
            add(new FlatButton(Coord.of(b, b), "+", () -> false, () -> map.zoom(-1)), Coord.z).settip(ChunkNavText.get("chunknav.zoom_in"));
            add(new FlatButton(Coord.of(UI.scale(64), b), ChunkNavText.get("chunknav.me"), () -> false, () -> {
                graphView = schematicView = false;
                showViews();
                map.centreOnMe();
            }), Coord.z)
                    .settip(ChunkNavText.get("chunknav.me_tip"));
        }

        @Override
        public void resize(Coord sz) {
            super.resize(sz);
            int x = sz.x;
            List<Widget> kids = new ArrayList<>();
            for (Widget w = child; w != null; w = w.next) kids.add(w);
            Collections.reverse(kids);
            for (Widget w : kids) {
                x -= w.sz.x;
                w.move(Coord.of(x, (sz.y - w.sz.y) / 2));
                x -= UI.scale(3);
            }
        }

        @Override
        public void draw(GOut g) {
            ChunkNavModel m = model;
            String s;
            Color col = UITheme.MUTED;
            if (problem != null) {
                s = problem;
                col = ChunkPaint.SEAM;
            } else if (m == null) {
                s = ChunkNavText.get("chunknav.status.loading");
            } else {
                long ago = Math.round(Utils.rtime() - builtAt);
                s = ChunkNavText.get("chunknav.status.live", m.chunks.size(), m.portals, m.linkedPortals, ago);
                ChunkNavManager mgr = manager();
                if (mgr != null)
                    s = ChunkNavText.get(mgr.isNewMap() ? "chunknav.status.map_new" : "chunknav.status.map_classic") + " · " + s;
            }
            int x = 0;
            if (problem == null && m != null) {
                double pulse = 0.55 + 0.45 * Math.sin(Utils.rtime() * 4);
                g.chcolor(122, 209, 122, (int) (255 * pulse));
                g.fellipse(Coord.of(UI.scale(6), sz.y / 2), UI.scale(3, 3));
                g.chcolor();
                x = UI.scale(14);
            }
            Tex t = ChunkNavText.tex(ChunkNavText.small, s, col);
            g.image(t, Coord.of(x, (sz.y - t.sz().y) / 2));
            MiniMap.Location loc = map.dloc;
            if (loc != null || schematicView) {
                ChunkNavModel.Place p = shownPlace();
                String where = p == null ? ChunkNavText.get("chunknav.place.none") : p.name;
                Tex w = ChunkNavText.tex(ChunkNavText.small, where, UITheme.TEXT);
                int right = sz.x;
                for (Widget c = child; c != null; c = c.next) right = Math.min(right, c.c.x);
                int wx = right - UI.scale(10) - w.sz().x;
                if (wx > x + t.sz().x + UI.scale(10)) g.image(w, Coord.of(wx, (sz.y - w.sz().y) / 2));
            }
            super.draw(g);
        }
    }

    /** "Delete all N chunks": only goes through when the word is typed, so it can't be clicked by accident. */
    private final class DeleteAllDialog extends Window {
        DeleteAllDialog(int count) {
            super(UI.scale(320, 120), ChunkNavText.get("chunknav.delete_all.title"));
            String word = ChunkNavText.get("chunknav.delete_all.word");
            Widget prev = add(new Label(ChunkNavText.get("chunknav.delete_all.text", count)), UI.scale(10, 10));
            prev = add(new Label(ChunkNavText.get("chunknav.delete_all.type", word)), prev.pos("bl").adds(0, 6));
            TextEntry entry = add(new TextEntry(UI.scale(300), ""), prev.pos("bl").adds(0, 6));
            Button ok = add(new Button(UI.scale(145), ChunkNavText.get("chunknav.delete_all.ok"), () -> {
                if (entry.text().trim().equalsIgnoreCase(word)) {
                    deleteAll();
                    reqdestroy();
                }
            }), entry.pos("bl").adds(0, 10));
            add(new Button(UI.scale(145), ChunkNavText.get("chunknav.delete_all.cancel"), this::reqdestroy), ok.pos("ur").adds(10, 0));
            pack();
            reqclose(this::reqdestroy);
        }

        @Override
        protected Deco makedeco() {
            return new NWindowDeco(false);
        }
    }
}

package nurgling.widgets.chunknav;

import haven.*;
import nurgling.areas.NArea;
import nurgling.navigation.AreaGoalSet;
import nurgling.navigation.ChunkNavData;
import nurgling.navigation.ChunkNavManager;
import nurgling.navigation.ChunkNavPlanner;
import nurgling.navigation.ChunkPath;
import nurgling.navigation.ChunkPortal;
import nurgling.styles.UITheme;

import java.awt.Color;
import java.util.*;

import static nurgling.navigation.ChunkNavConfig.CHUNK_SIZE;

/**
 * The route tester under the map: pick an area, the selected chunk or a spot on the map, and the real planner plans
 * from where you stand, off the UI thread. It never walks. The route is drawn across places and listed as steps
 * (walk so far, go through that door, ...). With no test route, the last route a bot planned is shown instead.
 */
final class RouteBar extends Widget {
    static final Color BOT = new Color(95, 211, 214);
    private static final int PAD = UI.scale(6);

    private final ChunkNavWindow wnd;
    private final Dropbox<Dest> dest;
    private final FlatButton plan, clear;
    private final List<Dest> dests = new ArrayList<>();
    private double destsAt = -10;

    private Dest chosen;
    boolean awaitingClick = false;
    private Defer.Future<Result> pending;
    private Result result;
    private final List<Pair<Area, Long>> chipHits = new ArrayList<>();

    /* the last route any bot planned, from ChunkNavManager */
    private ChunkPath botPath;
    private double botAt;

    /** A destination in the list. */
    private static final class Dest {
        final String label;
        final NArea area;      // an area, or
        final int special;     // 1 = the selected chunk, 2 = a spot clicked on the map
        Dest(String label, NArea area, int special) {this.label = label; this.area = area; this.special = special;}
    }

    /** One planning outcome. */
    static final class Result {
        final ChunkPath path;
        final String target, why;
        final long targetGrid;
        final double ms;
        Result(ChunkPath path, String target, long targetGrid, String why, double ms) {
            this.path = path; this.target = target; this.targetGrid = targetGrid; this.why = why; this.ms = ms;
        }
    }

    RouteBar(ChunkNavWindow wnd, Coord sz) {
        super(sz);
        this.wnd = wnd;
        int h = sz.y - UI.scale(8);
        dest = add(new Dropbox<Dest>(UI.scale(190), 14, UI.scale(18)) {
            protected Dest listitem(int i) {return dests.get(i);}
            protected int listitems() {return dests.size();}
            protected void drawitem(GOut g, Dest item, int i) {
                g.image(ChunkNavText.tex(ChunkNavText.small, item.label, UITheme.TEXT), UI.scale(3, 1));
            }
            public void change(Dest item) {
                super.change(item);
                chosen = item;
                awaitingClick = false;
                if (item != null && item.special != 2) run();
                else if (item != null) awaitingClick = true;
            }
            public void draw(GOut g) {
                g.chcolor(UITheme.INPUT);
                g.frect(Coord.z, sz);
                g.chcolor();
                ChunkNavMapView.frame(g, Coord.z, sz, UITheme.LINE);
                String s = chosen == null ? ChunkNavText.get("chunknav.route.pick") : chosen.label;
                Tex t = ChunkNavText.tex(ChunkNavText.small, s, chosen == null ? UITheme.MUTED : UITheme.TEXT);
                Coord at = Coord.of(UI.scale(4), (sz.y - t.sz().y) / 2);
                g.image(t, at, at, Coord.of(sz.x - drop.sz().x - UI.scale(2), at.y + t.sz().y));
                g.image(drop, Coord.of(sz.x - drop.sz().x, (sz.y - drop.sz().y) / 2));
            }
        }, Coord.z);
        dest.settip(ChunkNavText.get("chunknav.route.dest_tip"));
        plan = add(new FlatButton(Coord.of(UI.scale(56), h), ChunkNavText.get("chunknav.route.plan"), () -> pending != null, this::run), Coord.z);
        plan.settip(ChunkNavText.get("chunknav.route.plan_tip"));
        clear = add(new FlatButton(Coord.of(h, h), "×", () -> false, this::clear), Coord.z);
        clear.settip(ChunkNavText.get("chunknav.route.clear"));
        layout();
    }

    @Override
    public void resize(Coord sz) {
        super.resize(sz);
        if (clear != null) layout();
    }

    private int textX;

    private void layout() {
        int y = (sz.y - dest.sz.y) / 2;
        Tex head = ChunkNavText.tex(ChunkNavText.head, ChunkNavText.get("chunknav.route.title").toUpperCase(), UITheme.MUTED);
        int x = PAD + head.sz().x + UI.scale(8);
        dest.move(Coord.of(x, y));
        x += dest.sz.x + UI.scale(4);
        plan.move(Coord.of(x, (sz.y - plan.sz.y) / 2));
        x += plan.sz.x + UI.scale(3);
        clear.move(Coord.of(x, (sz.y - clear.sz.y) / 2));
        textX = x + clear.sz.x + UI.scale(10);
    }

    /* ---- choosing and planning ---- */

    private void refreshDests() {
        dests.clear();
        dests.add(new Dest(ChunkNavText.get("chunknav.route.to_selected"), null, 1));
        dests.add(new Dest(ChunkNavText.get("chunknav.route.to_click"), null, 2));
        if (ui == null || ui.sess == null) return;
        List<NArea> areas = new ArrayList<>(ui.sess.glob.map.areas.values());
        areas.removeIf(a -> a.hide || a.name == null);
        areas.sort(Comparator.comparing(a -> a.name, String.CASE_INSENSITIVE_ORDER));
        for (NArea a : areas) dests.add(new Dest(ChunkNavText.get("chunknav.route.to_area", a.name), a, 0));
    }

    /** Plan to the selected chunk (the inspector's button). */
    void planToSelected() {
        if (dests.isEmpty()) refreshDests();
        chosen = dests.get(0);
        awaitingClick = false;
        run();
    }

    /** A spot clicked on the map while waiting for one. */
    void clicked(long gridId, Coord tile) {
        awaitingClick = false;
        start(gridId, tile, ChunkNavText.get("chunknav.route.spot", ChunkNavText.hex(gridId), tile.x, tile.y));
    }

    private void run() {
        if (chosen == null || pending != null) return;
        if (chosen.special == 2) {
            awaitingClick = true;
            return;
        }
        if (chosen.special == 1) {
            ChunkNavData c = wnd.selectedChunk();
            if (c == null) {
                result = new Result(null, chosen.label, -1, ChunkNavText.get("chunknav.route.no_selection"), 0);
                return;
            }
            start(c.gridId, centreTile(c), ChunkNavText.get("chunknav.route.chunk", ChunkNavText.hex(c.gridId)));
            return;
        }
        NArea area = chosen.area;
        ChunkNavManager mgr = wnd.manager();
        if (mgr == null) return;
        Set<Long> grids = ChunkNavPlanner.pieces(area).keySet();
        long target = grids.isEmpty() ? -1 : grids.iterator().next();
        pending = Defer.later(() -> {
            long t0 = System.nanoTime();
            ChunkPath p = mgr.planToArea(area);
            double ms = (System.nanoTime() - t0) / 1e6;
            return new Result(p, area.name, target, p == null ? whyNot(grids) : null, ms);
        });
    }

    private void start(long gridId, Coord tile, String label) {
        ChunkNavManager mgr = wnd.manager();
        if (mgr == null || pending != null) return;
        pending = Defer.later(() -> {
            long t0 = System.nanoTime();
            ChunkPath p = mgr.planToGridCoord(gridId, tile);
            double ms = (System.nanoTime() - t0) / 1e6;
            return new Result(p, label, gridId, p == null ? whyNot(Collections.singleton(gridId)) : null, ms);
        });
    }

    /** The walkable tile nearest the middle of a chunk, so "plan to this chunk" doesn't aim at a wall. */
    private static Coord centreTile(ChunkNavData c) {
        Coord best = Coord.of(CHUNK_SIZE / 2, CHUNK_SIZE / 2);
        int bd = Integer.MAX_VALUE;
        for (int y = 0; y < CHUNK_SIZE; y++)
            for (int x = 0; x < CHUNK_SIZE; x++) {
                if (!AreaGoalSet.isTileWalkable(c, x, y)) continue;
                int d = (x - 50) * (x - 50) + (y - 50) * (y - 50);
                if (d < bd) {bd = d; best = Coord.of(x, y);}
            }
        return best;
    }

    /** Why there's no route, from what the window knows about reach. */
    private String whyNot(Set<Long> targets) {
        ChunkNavModel m = wnd.model();
        if (m == null) return ChunkNavText.get("chunknav.route.none");
        boolean recorded = false;
        for (long g : targets) recorded |= m.byId.containsKey(g);
        if (!recorded) return ChunkNavText.get("chunknav.route.why_unrecorded");
        if (m.hops == null) return ChunkNavText.get("chunknav.route.why_you");
        for (long g : targets) if (m.hops.containsKey(g)) return ChunkNavText.get("chunknav.route.why_blocked");
        return ChunkNavText.get("chunknav.route.why_island");
    }

    private void clear() {
        result = null;
        chosen = null;
        awaitingClick = false;
    }

    /** The route to draw: the tested one, else the last one a bot planned. Null when there is none. */
    ChunkPath shownPath() {
        if (result != null) return result.path;
        return botPath;
    }

    boolean shownIsBot() {
        return result == null && botPath != null;
    }

    @Override
    public void tick(double dt) {
        super.tick(dt);
        double now = Utils.rtime();
        if (now - destsAt > 2) {
            destsAt = now;
            refreshDests();
        }
        if (pending != null && pending.done()) {
            try {
                result = pending.get();
            } catch (Defer.DeferredException e) {
                result = new Result(null, chosen == null ? "?" : chosen.label, -1, String.valueOf(e.getCause()), 0);
            }
            pending = null;
        }
        ChunkNavManager mgr = wnd.manager();
        ChunkPath last = mgr == null ? null : mgr.getLastPlannedPath();
        if (last != botPath && (result == null || last != result.path)) {
            botPath = last;
            botAt = now;
        }
    }

    /* ---- drawing ---- */

    @Override
    public void draw(GOut g) {
        g.chcolor(UITheme.PANEL);
        g.frect(Coord.z, sz);
        g.chcolor(UITheme.ACCENT);
        g.frect(Coord.z, Coord.of(sz.x, 1));
        g.chcolor();
        Tex head = ChunkNavText.tex(ChunkNavText.head, ChunkNavText.get("chunknav.route.title").toUpperCase(), UITheme.MUTED);
        g.image(head, Coord.of(PAD, (sz.y - head.sz().y) / 2));
        chipHits.clear();
        int x = textX, cy = sz.y / 2;
        if (pending != null) {
            text(g, ChunkNavText.get("chunknav.route.planning"), UITheme.MUTED, x, cy);
        } else if (awaitingClick) {
            text(g, ChunkNavText.get("chunknav.route.click_hint"), UITheme.ACCENT, x, cy);
        } else if (result != null && result.path == null) {
            text(g, "× " + result.target + ": " + result.why, ChunkPaint.SEAM, x, cy);
        } else if (result != null) {
            x = text(g, summary(result.path) + " · " + ChunkNavText.get("chunknav.route.ms", String.format("%.0f", result.ms)), ChunkPaint.CROSS, x, cy);
            chips(g, result.path, x + UI.scale(10), cy);
        } else if (botPath != null && !botPath.segments.isEmpty()) {
            long ago = Math.round(Utils.rtime() - botAt);
            x = text(g, ChunkNavText.get("chunknav.route.bot", summary(botPath), ago), BOT, x, cy);
            chips(g, botPath, x + UI.scale(10), cy);
        } else {
            text(g, ChunkNavText.get("chunknav.route.idle"), UITheme.MUTED, x, cy);
        }
        super.draw(g);
    }

    private int text(GOut g, String s, Color col, int x, int cy) {
        Tex t = ChunkNavText.tex(ChunkNavText.small, s, col);
        Coord at = Coord.of(x, cy - t.sz().y / 2);
        g.image(t, at, at, Coord.of(sz.x - PAD, at.y + t.sz().y));
        return x + t.sz().x;
    }

    static String summary(ChunkPath p) {
        int portals = 0;
        for (ChunkPath.PathSegment s : p.segments) if (s.type == ChunkPath.SegmentType.PORTAL) portals++;
        return ChunkNavText.get("chunknav.route.summary", p.getTotalTileSteps(), portals);
    }

    /** The route as steps: walk N, through a portal into a place, ..., walk N. Portal chips show where they lead. */
    private void chips(GOut g, ChunkPath path, int x, int cy) {
        ChunkNavModel m = wnd.model();
        if (m == null) return;
        List<Object[]> steps = steps(m, path);
        for (int i = 0; i < steps.size(); i++) {
            String s = (String) steps.get(i)[0];
            long grid = (Long) steps.get(i)[1];
            boolean portal = grid != -1;
            Tex t = ChunkNavText.tex(ChunkNavText.small, s, portal ? ChunkPaint.PORTAL : UITheme.TEXT);
            Coord csz = t.sz().add(UI.scale(10), UI.scale(4));
            if (x + csz.x > sz.x - PAD) {
                text(g, "…", UITheme.MUTED, x, cy);
                break;
            }
            Coord ul = Coord.of(x, cy - csz.y / 2);
            g.chcolor(UITheme.ROW);
            g.frect(ul, csz);
            g.chcolor();
            ChunkNavMapView.frame(g, ul, csz, portal ? ChunkPaint.PORTAL : UITheme.LINE);
            g.image(t, ul.add(UI.scale(5, 2)));
            if (portal) chipHits.add(new Pair<>(Area.sized(ul, csz), grid));
            x += csz.x + UI.scale(3);
            if (i < steps.size() - 1) {
                Tex a = ChunkNavText.tex(ChunkNavText.small, "›", UITheme.MUTED);
                g.image(a, Coord.of(x, cy - a.sz().y / 2));
                x += a.sz().x + UI.scale(3);
            }
        }
    }

    /** {label, grid of the place a portal leads into (-1 for a walk)} per step. */
    static List<Object[]> steps(ChunkNavModel m, ChunkPath path) {
        List<Object[]> res = new ArrayList<>();
        int walk = 0;
        List<ChunkPath.PathSegment> segs = path.segments;
        for (int i = 0; i < segs.size(); i++) {
            ChunkPath.PathSegment s = segs.get(i);
            walk += s.steps.size();
            if (s.type == ChunkPath.SegmentType.PORTAL && i + 1 < segs.size()) {
                if (walk > 0) res.add(new Object[] {ChunkNavText.get("chunknav.route.walk", walk), -1L});
                walk = 0;
                ChunkNavData from = m.byId.get(s.gridId), to = m.byId.get(segs.get(i + 1).gridId);
                ChunkPortal p = from == null || s.steps.isEmpty() ? null : portalTo(from, segs.get(i + 1).gridId, s.steps.get(s.steps.size() - 1).localCoord);
                String what = p == null ? ChunkNavText.get("chunknav.portal.door") : ChunkNavText.gobTitle(p.gobName);
                String where = to == null ? "?" : m.placeName(to);
                res.add(new Object[] {what + " → " + where, to == null ? -1L : to.gridId});
            }
        }
        if (walk > 0) res.add(new Object[] {ChunkNavText.get("chunknav.route.walk_end", walk), -1L});
        return res;
    }

    /** The linked portal of a chunk that leads to a grid, nearest the tile the route leaves from. */
    static ChunkPortal portalTo(ChunkNavData from, long to, Coord near) {
        ChunkPortal best = null;
        double bd = Double.MAX_VALUE;
        for (ChunkPortal p : from.portals) {
            if (p.connectsToGridId != to || p.localCoord == null) continue;
            double d = near == null ? 0 : p.localCoord.dist(near);
            if (d < bd) {bd = d; best = p;}
        }
        return best;
    }

    @Override
    public boolean mousedown(MouseDownEvent ev) {
        if (ev.b == 1) {
            for (Pair<Area, Long> h : chipHits) {
                if (h.a.contains(ev.c)) {
                    wnd.reveal(h.b);
                    return true;
                }
            }
        }
        return super.mousedown(ev);
    }

    @Override
    public Object tooltip(Coord c, Widget prev) {
        for (Pair<Area, Long> h : chipHits)
            if (h.a.contains(c)) return ChunkNavText.get("chunknav.route.chip_tip");
        if (c.x >= textX && result != null && result.path != null) {
            ChunkNavModel m = wnd.model();
            if (m == null) return null;
            StringBuilder sb = new StringBuilder(result.target);
            for (Object[] s : steps(m, result.path)) sb.append("\n· ").append(s[0]);
            return ChunkNavText.tip(sb.toString());
        }
        return super.tooltip(c, prev);
    }
}

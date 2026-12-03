package nurgling.widgets.chunknav;

import haven.*;
import nurgling.navigation.ChunkNavData;
import nurgling.navigation.ChunkPortal;
import nurgling.styles.UITheme;

import java.awt.Color;
import java.util.*;

/**
 * Places as a metro map: every place (a stretch of surface, a mine level, a building, a cellar) is a station, every
 * pair of places joined by linked portals is a line labelled with the portal kind. Laid out as a tree from the place
 * you stand in; same-named dead-end buildings off one place fold into one station. Drag to pan, click to open.
 */
final class PlacesGraph extends Widget {
    private static final int W = UI.scale(170), H = UI.scale(54), GAPX = UI.scale(130), GAPY = UI.scale(12);
    private static final int MARGIN = UI.scale(24);
    private final ChunkNavWindow wnd;
    private ChunkNavModel built;
    private ChunkNavModel.Place builtRoot;
    private final List<Node> nodes = new ArrayList<>();
    private final List<Edge> edges = new ArrayList<>();
    private Coord pan = null;
    private Coord layoutSz = Coord.z;
    private int isolatedTop = -1;
    private UI.Grab grab;
    private Coord dragFrom, panFrom;
    private boolean dragged;
    private Node hover;

    PlacesGraph(ChunkNavWindow wnd) {
        super(Coord.z);
        this.wnd = wnd;
    }

    private static final class Node {
        final List<ChunkNavModel.Place> places = new ArrayList<>();
        final ChunkNavModel.Kind kind;
        String label;
        int chunks, unlinked;
        int depth;
        double row;
        /** Isolated places (no portal links) sit in a grid under the trees instead. */
        Coord grid;
        Node parent;
        String via;
        final List<Node> kids = new ArrayList<>();
        Node(ChunkNavModel.Place p) {kind = p.kind; places.add(p);}
        Coord ul() {
            if (grid != null) return grid;
            return Coord.of(depth * (W + GAPX), (int) Math.round(row * (H + GAPY)));
        }
    }

    private static final class Edge {
        final Node a, b;
        final Set<String> kinds = new LinkedHashSet<>();
        Edge(Node a, Node b) {this.a = a; this.b = b;}
    }

    /* ---- building ---- */

    private void rebuild(ChunkNavModel m) {
        built = m;
        builtRoot = wnd.playerPlace();
        nodes.clear();
        edges.clear();
        hover = null;
        List<ChunkNavModel.Place> places = m.places;
        if (places.isEmpty()) return;

        /* Place adjacency through linked portals, with the portal kinds seen each way. */
        Map<ChunkNavModel.Place, Map<ChunkNavModel.Place, Set<String>>> adj = new LinkedHashMap<>();
        Map<ChunkNavModel.Place, Integer> unlinked = new HashMap<>();
        for (ChunkNavModel.Place p : places) adj.put(p, new LinkedHashMap<>());
        for (ChunkNavData c : m.chunks) {
            ChunkNavModel.Place from = m.placeOf(c);
            for (ChunkPortal portal : c.portals) {
                if (portal.connectsToGridId == -1) {
                    unlinked.merge(from, 1, Integer::sum);
                    continue;
                }
                ChunkNavModel.Place to = m.placeOf(m.byId.get(portal.connectsToGridId));
                if (to == null || to == from) continue;
                String kind = ChunkNavText.typeName(portal.type);
                adj.get(from).computeIfAbsent(to, k -> new LinkedHashSet<>()).add(kind);
                adj.get(to).computeIfAbsent(from, k -> new LinkedHashSet<>());
            }
        }

        /* Spanning trees by breadth-first search, the player's place (else the biggest) first. */
        List<ChunkNavModel.Place> order = new ArrayList<>(places);
        if (builtRoot != null && order.remove(builtRoot)) order.add(0, builtRoot);
        Map<ChunkNavModel.Place, ChunkNavModel.Place> parent = new HashMap<>();
        Map<ChunkNavModel.Place, Integer> depth = new HashMap<>();
        List<ChunkNavModel.Place> roots = new ArrayList<>();
        for (ChunkNavModel.Place r : order) {
            if (depth.containsKey(r)) continue;
            roots.add(r);
            depth.put(r, 0);
            ArrayDeque<ChunkNavModel.Place> q = new ArrayDeque<>();
            q.add(r);
            while (!q.isEmpty()) {
                ChunkNavModel.Place p = q.poll();
                for (ChunkNavModel.Place n : adj.get(p).keySet()) {
                    if (depth.containsKey(n)) continue;
                    depth.put(n, depth.get(p) + 1);
                    parent.put(n, p);
                    q.add(n);
                }
            }
        }

        /* Nodes; dead-end buildings of one name under one parent fold into one node. */
        Map<ChunkNavModel.Place, Node> nodeOf = new HashMap<>();
        Map<String, Node> folded = new HashMap<>();
        for (ChunkNavModel.Place p : order) {
            ChunkNavModel.Place par = parent.get(p);
            boolean leaf = adj.get(p).size() == 1 && par != null;
            boolean foldable = leaf && (p.kind == ChunkNavModel.Kind.INTERIOR || p.kind == ChunkNavModel.Kind.CELLAR) && p != builtRoot;
            String key = foldable ? System.identityHashCode(par) + "|" + p.kind + "|" + PlaceList.base(p.name) : null;
            Node n = key == null ? null : folded.get(key);
            if (n == null) {
                n = new Node(p);
                nodes.add(n);
                if (key != null) folded.put(key, n);
            } else {
                n.places.add(p);
            }
            nodeOf.put(p, n);
        }
        for (Node n : nodes) {
            n.depth = depth.get(n.places.get(0));
            for (ChunkNavModel.Place p : n.places) {
                n.chunks += p.chunks.size();
                n.unlinked += unlinked.getOrDefault(p, 0);
            }
            n.label = n.places.size() == 1 ? n.places.get(0).name : PlaceList.base(n.places.get(0).name) + " ×" + n.places.size();
            ChunkNavModel.Place par = parent.get(n.places.get(0));
            if (par != null) {
                Node pn = nodeOf.get(par);
                n.parent = pn;
                if (!pn.kids.contains(n)) pn.kids.add(n);
            }
        }

        /* Edges between nodes, one per pair. */
        Map<String, Edge> byPair = new LinkedHashMap<>();
        for (Map.Entry<ChunkNavModel.Place, Map<ChunkNavModel.Place, Set<String>>> e : adj.entrySet()) {
            Node a = nodeOf.get(e.getKey());
            for (Map.Entry<ChunkNavModel.Place, Set<String>> t : e.getValue().entrySet()) {
                Node b = nodeOf.get(t.getKey());
                if (a == b) continue;
                Node first = a.depth <= b.depth ? a : b, second = first == a ? b : a;
                String key = System.identityHashCode(first) + "|" + System.identityHashCode(second);
                Edge edge = byPair.computeIfAbsent(key, k -> new Edge(first, second));
                if (first == a) edge.kinds.addAll(t.getValue());
            }
        }
        edges.addAll(byPair.values());
        for (Edge e : edges) {
            if (e.b.parent == e.a && !e.kinds.isEmpty()) {
                List<String> k = new ArrayList<>(e.kinds);
                e.b.via = ChunkNavText.get("chunknav.graph.via", k.size() <= 2 ? String.join(", ", k) : k.get(0) + ", " + k.get(1) + "…");
            }
        }

        /* Tidy tree rows: leaves take the next free row, a parent sits at the middle of its children. */
        double[] next = {0};
        List<Node> isolated = new ArrayList<>();
        for (ChunkNavModel.Place r : roots) {
            Node rn = nodeOf.get(r);
            if (rn.places.get(0) != r) continue;
            if (rn.kids.isEmpty() && rn.places.size() == 1 && adj.get(r).isEmpty() && r != builtRoot) {
                isolated.add(rn);
                continue;
            }
            place(rn, next);
            next[0] += 0.6;
        }
        if (!isolated.isEmpty()) {
            int top = (int) Math.round(next[0] * (H + GAPY)) + (next[0] > 0 ? UI.scale(30) : 0);
            int cols = Math.max(1, (Math.max(sz.x, W * 3) - MARGIN * 2 + UI.scale(16)) / (W + UI.scale(16)));
            for (int i = 0; i < isolated.size(); i++)
                isolated.get(i).grid = Coord.of((i % cols) * (W + UI.scale(16)), top + (i / cols) * (H + GAPY));
            isolatedTop = top;
        } else {
            isolatedTop = -1;
        }
        int maxx = 0, maxy = 0;
        for (Node n : nodes) {
            Coord ul = n.ul();
            maxx = Math.max(maxx, ul.x + W);
            maxy = Math.max(maxy, ul.y + H);
        }
        layoutSz = Coord.of(maxx, maxy);
        if (pan == null) pan = Coord.of(Math.max(MARGIN, (sz.x - maxx) / 2), Math.max(MARGIN, (sz.y - maxy) / 2));
    }

    private static void place(Node n, double[] next) {
        if (n.kids.isEmpty()) {
            n.row = next[0]++;
            return;
        }
        double lo = Double.MAX_VALUE, hi = -Double.MAX_VALUE;
        for (Node k : n.kids) {
            place(k, next);
            lo = Math.min(lo, k.row);
            hi = Math.max(hi, k.row);
        }
        n.row = (lo + hi) / 2;
    }

    @Override
    public void tick(double dt) {
        super.tick(dt);
        ChunkNavModel m = wnd.model();
        if (m != null && (m != built || builtRoot != wnd.playerPlace())) rebuild(m);
    }

    /* ---- drawing ---- */

    @Override
    public void draw(GOut g) {
        g.chcolor(UITheme.INPUT);
        g.frect(Coord.z, sz);
        g.chcolor();
        if (pan != null) {
            for (Edge e : edges) drawEdge(g, e);
            for (Node n : nodes) drawNode(g, n);
            if (isolatedTop >= 0) {
                Tex c = ChunkNavText.tex(ChunkNavText.head, ChunkNavText.get("chunknav.graph.isolated").toUpperCase(), UITheme.MUTED);
                g.image(c, pan.add(0, isolatedTop - c.sz().y - UI.scale(6)));
            }
        }
        if (nodes.isEmpty()) {
            Tex t = ChunkNavText.tex(ChunkNavText.get(built == null ? "chunknav.status.loading" : "chunknav.graph.empty"), UITheme.MUTED);
            g.aimage(t, sz.div(2), 0.5, 0.5);
        } else {
            Tex t = ChunkNavText.tex(ChunkNavText.small, ChunkNavText.get("chunknav.graph.hint"), UITheme.MUTED);
            int hy = sz.y - t.sz().y - UI.scale(8);
            g.chcolor(UITheme.INPUT);
            g.frect(Coord.of(0, hy - UI.scale(4)), Coord.of(sz.x, sz.y - hy + UI.scale(4)));
            g.chcolor();
            g.image(t, Coord.of(UI.scale(8), hy));
        }
        ChunkNavMapView.frame(g, Coord.z, sz, UITheme.ACCENT);
    }

    private void drawEdge(GOut g, Edge e) {
        Coord a = e.a.ul().add(pan), b = e.b.ul().add(pan);
        Coord p1, p2;
        if (e.b.depth > e.a.depth) {
            p1 = a.add(W, H / 2);
            p2 = b.add(0, H / 2);
        } else {
            p1 = a.add(W / 2, a.y < b.y ? H : 0);
            p2 = b.add(W / 2, a.y < b.y ? 0 : H);
        }
        int mx = e.b.depth > e.a.depth ? p2.x - GAPX / 2 : p1.x;
        g.chcolor(ChunkPaint.PORTAL);
        double w = UI.scale(3);
        if (e.b.depth > e.a.depth) {
            g.line(p1, Coord.of(mx, p1.y), w);
            g.line(Coord.of(mx, p1.y), Coord.of(mx, p2.y), w);
            g.line(Coord.of(mx, p2.y), p2, w);
        } else {
            g.line(p1, p2, w);
        }
        g.chcolor();
        if (!e.kinds.isEmpty() && e.b.parent != e.a) {
            List<String> k = new ArrayList<>(e.kinds);
            String label = k.size() <= 2 ? String.join(", ", k) : k.get(0) + ", " + k.get(1) + "…";
            Tex t = ChunkNavText.tex(ChunkNavText.small, label, ChunkPaint.PORTAL);
            Coord at, lim;
            if (e.b.depth > e.a.depth) {
                /* above the last stretch into the child, right-aligned to it */
                int left = mx + UI.scale(4), right = p2.x - UI.scale(6);
                at = Coord.of(Math.max(left, right - t.sz().x), p2.y - t.sz().y - UI.scale(2));
                lim = Coord.of(right, at.y + t.sz().y);
            } else {
                at = Coord.of(p1.x + UI.scale(6), (p1.y + p2.y) / 2 - t.sz().y / 2);
                lim = Coord.of(p1.x + W / 2 - UI.scale(4), at.y + t.sz().y);
            }
            g.chcolor(13, 20, 21, 220);
            g.frect(at.sub(UI.scale(2), 0), Coord.of(Math.min(t.sz().x, lim.x - at.x) + UI.scale(4), t.sz().y));
            g.chcolor();
            g.image(t, at, at, lim);
        }
    }

    private void drawNode(GOut g, Node n) {
        Coord ul = n.ul().add(pan);
        if (ul.x > sz.x || ul.y > sz.y || ul.x + W < 0 || ul.y + H < 0) return;
        boolean shown = n.places.contains(wnd.shownPlace());
        boolean here = n.places.contains(wnd.playerPlace());
        g.chcolor(n == hover ? UITheme.HOVER : shown ? UITheme.SELECTED : UITheme.ROW);
        g.frect(ul, Coord.of(W, H));
        g.chcolor(PlaceList.kindColor(n.kind));
        g.frect(ul, Coord.of(UI.scale(4), H));
        g.chcolor();
        ChunkNavMapView.frame(g, ul, Coord.of(W, H), shown || here ? UITheme.ACCENT : UITheme.LINE);
        int tx = ul.x + UI.scale(10);
        Tex t = ChunkNavText.tex(ChunkNavText.body, n.label, UITheme.TEXT);
        Coord at = Coord.of(tx, ul.y + UI.scale(4));
        g.image(t, at, at, Coord.of(ul.x + W - UI.scale(4), at.y + t.sz().y));
        String sub = ChunkNavText.get("chunknav.graph.chunks", n.chunks)
                + (n.unlinked > 0 ? " · " + ChunkNavText.get("chunknav.graph.unlinked", n.unlinked) : "");
        if (here) sub = ChunkNavText.get("chunknav.graph.here") + " · " + sub;
        Tex s = ChunkNavText.tex(ChunkNavText.small, sub, here ? UITheme.ACCENT : UITheme.MUTED);
        Coord sat = Coord.of(tx, ul.y + H - s.sz().y - UI.scale(4));
        g.image(s, sat, sat, Coord.of(ul.x + W - UI.scale(4), sat.y + s.sz().y));
        if (n.via != null) {
            Tex v = ChunkNavText.tex(ChunkNavText.small, n.via, ChunkPaint.PORTAL);
            Coord vat = Coord.of(tx, (at.y + t.sz().y + sat.y) / 2 - v.sz().y / 2);
            g.image(v, vat, vat, Coord.of(ul.x + W - UI.scale(4), vat.y + v.sz().y));
        }
    }

    /* ---- input ---- */

    private Node nodeAt(Coord c) {
        if (pan == null) return null;
        for (Node n : nodes) {
            Coord ul = n.ul().add(pan);
            if (c.isect(ul, Coord.of(W, H))) return n;
        }
        return null;
    }

    @Override
    public boolean mousedown(MouseDownEvent ev) {
        if (ev.b == 1 && pan != null) {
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
        if (grab != null) {
            if (!dragged && ev.c.dist(dragFrom) > UI.scale(4)) dragged = true;
            if (dragged) {
                Coord p = panFrom.add(ev.c.sub(dragFrom));
                int minx = Math.min(MARGIN, sz.x - layoutSz.x - MARGIN), miny = Math.min(MARGIN, sz.y - layoutSz.y - MARGIN);
                pan = Coord.of(Math.max(minx, Math.min(Math.max(MARGIN, sz.x - layoutSz.x - MARGIN), p.x)),
                        Math.max(miny, Math.min(Math.max(MARGIN, sz.y - layoutSz.y - MARGIN), p.y)));
            }
        }
        hover = nodeAt(ev.c);
        super.mousemove(ev);
    }

    @Override
    public boolean mouseup(MouseUpEvent ev) {
        if (ev.b == 1 && grab != null) {
            grab.remove();
            grab = null;
            if (!dragged) {
                Node n = nodeAt(ev.c);
                if (n != null) wnd.showPlace(n.places.get(0));
            }
            return true;
        }
        return super.mouseup(ev);
    }

    @Override
    public Object tooltip(Coord c, Widget prev) {
        Node n = nodeAt(c);
        if (n == null) return null;
        StringBuilder sb = new StringBuilder();
        for (ChunkNavModel.Place p : n.places) {
            if (sb.length() > 0) sb.append("\n");
            sb.append(p.name).append(" · ").append(ChunkNavText.get("chunknav.graph.chunks", p.chunks.size()));
        }
        if (n.unlinked > 0) sb.append("\n").append(ChunkNavText.get("chunknav.graph.unlinked_tip", n.unlinked));
        sb.append("\n").append(ChunkNavText.get("chunknav.graph.open_tip"));
        return ChunkNavText.tip(sb.toString());
    }

    /** Centre the layout again (on a resize or when the window is first shown). */
    void recentre() {
        pan = null;
        built = null;
    }

    @Override
    public void resize(Coord sz) {
        super.resize(sz);
        recentre();
    }
}

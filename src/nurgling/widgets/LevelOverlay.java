package nurgling.widgets;

import haven.*;
import nurgling.LabeledMarkService;
import nurgling.NConfig;
import nurgling.NGameUI;
import nurgling.minelevel.LevelLinks;

import java.util.*;

import static haven.MCache.cmaps;

/**
 * Draws another level's map over the one a map view shows (big map only): every segment of the
 * chosen level that is lined up with the shown one (see {@link LevelLinks}), see-through, and
 * optionally that level's map marks and prospect marks at their lined-up places.
 */
public class LevelOverlay {
    private final NMiniMap mm;
    private final Map<Long, Layer> layers = new HashMap<>();

    /** One overlaid segment: its map tiles at the current zoom, and its marks. */
    private final class Layer {
        final long seg;
        private Defer.Future<MapFile.Segment> load;
        private MapFile.Segment s;
        int lvl = -1;
        final Map<Coord, MiniMap.DisplayGrid> grids = new HashMap<>();
        private int markseq = -1;
        private List<MiniMap.DisplayMarker> marks = Collections.emptyList();

        Layer(long seg) {this.seg = seg;}

        /** The segment, loaded off the UI thread; null until it is. */
        MapFile.Segment segment() {
            if(s != null)
                return(s);
            MapFile file = mm.file;
            if(load == null) {
                load = Defer.later(() -> {
                    file.lock.readLock().lock();
                    try {
                        return(file.segments.get(seg));
                    } finally {
                        file.lock.readLock().unlock();
                    }
                });
            }
            if(load.done()) {
                try {
                    s = load.get();
                } catch(Loading l) {
                    return(null);
                }
            }
            return(s);
        }

        List<MiniMap.DisplayMarker> marks() {
            MapFile file = mm.file;
            if((markseq != file.markerseq) && file.lock.readLock().tryLock()) {
                try {
                    List<MiniMap.DisplayMarker> res = new ArrayList<>();
                    for(MapFile.Marker m : file.markers) {
                        if(m.seg == seg)
                            res.add(new MiniMap.DisplayMarker(mm, m));
                    }
                    marks = res;
                    markseq = file.markerseq;
                } finally {
                    file.lock.readLock().unlock();
                }
            }
            return(marks);
        }
    }

    public LevelOverlay(NMiniMap mm) {
        this.mm = mm;
    }

    /** The level drawn over the shown one, or -1 for none. */
    public static int level() {
        Object v = NConfig.get(NConfig.Key.levelOverlay);
        return((v instanceof Number) ? ((Number) v).intValue() : -1);
    }

    /** Percent, 10 to 90. */
    public static int opacity() {
        Object v = NConfig.get(NConfig.Key.levelOverlayOpacity);
        return(Utils.clip((v instanceof Number) ? ((Number) v).intValue() : 50, 10, 90));
    }

    public static boolean marks() {
        Object v = NConfig.get(NConfig.Key.levelOverlayMarks);
        return(!(v instanceof Boolean) || (Boolean) v);
    }

    /** Every segment lined up with the shown one, by segment id, the shown one included; empty when none. */
    public Map<Long, LevelLinks.Node> around() {
        NGameUI gui = mm.getparent(NGameUI.class);
        MiniMap.Location d = mm.dloc;
        if((gui == null) || (gui.mineLevel == null) || (d == null))
            return(Collections.emptyMap());
        LevelLinks ll = gui.mineLevel.store().levelLinks(mm.file);
        return((ll == null) ? Collections.emptyMap() : ll.around(d.seg.id));
    }

    /** The lined-up segments of the overlay level. */
    private List<LevelLinks.Node> targets() {
        int want = level();
        if(want < 0)
            return(Collections.emptyList());
        List<LevelLinks.Node> res = new ArrayList<>();
        for(LevelLinks.Node n : around().values()) {
            if((n.depth != 0) && (n.level != null) && (n.level == want))
                res.add(n);
        }
        return(res);
    }

    private Layer layer(long seg) {
        return(layers.computeIfAbsent(seg, Layer::new));
    }

    /** Draw the overlay level's map tiles; called right after the shown map. */
    public void drawMap(GOut g) {
        List<LevelLinks.Node> ts = targets();
        Set<Long> keep = new HashSet<>();
        for(LevelLinks.Node n : ts)
            keep.add(n.seg);
        layers.keySet().retainAll(keep);
        if(ts.isEmpty() || (mm.dloc == null))
            return;
        int lvl = mm.getDataLevelPublic();
        double sf = mm.scalef();
        Coord hsz = mm.sz.div(2);
        Coord dtc = mm.dloc.tc;
        int zt = cmaps.x << lvl;
        int alpha = opacity() * 255 / 100;
        for(LevelLinks.Node n : ts) {
            Layer l = layer(n.seg);
            MapFile.Segment seg = l.segment();
            if(seg == null)
                continue;
            if(l.lvl != lvl) {
                l.grids.clear();
                l.lvl = lvl;
            }
            /* This segment's tile coordinates are the shown one's minus dt. */
            Coord dt = n.delta.mul(cmaps);
            Coord2d tl = Coord2d.of(dtc.sub(dt)).sub(Coord2d.of(hsz).mul(sf));
            Coord2d br = tl.add(Coord2d.of(mm.sz).mul(sf));
            Coord gul = Coord.of((int)Math.floor(tl.x / zt), (int)Math.floor(tl.y / zt));
            Coord gbr = Coord.of((int)Math.floor(br.x / zt), (int)Math.floor(br.y / zt));
            Set<Coord> seen = new HashSet<>();
            for(int y = gul.y; y <= gbr.y; y++) {
                for(int x = gul.x; x <= gbr.x; x++) {
                    Coord c = Coord.of(x, y);
                    seen.add(c);
                    MiniMap.DisplayGrid disp = l.grids.get(c);
                    if((disp == null) && mm.file.lock.readLock().tryLock()) {
                        try {
                            disp = new MiniMap.DisplayGrid(mm, seg, c, lvl, seg.grid(lvl, c.mul(1 << lvl)));
                            l.grids.put(c, disp);
                        } finally {
                            mm.file.lock.readLock().unlock();
                        }
                    }
                    if(disp == null)
                        continue;
                    Tex img;
                    try {
                        img = disp.img();
                    } catch(Loading e) {
                        continue;
                    }
                    if(img == null)
                        continue;
                    Coord2d u = Coord2d.of(c.mul(zt).add(dt).sub(dtc)).div(sf).add(Coord2d.of(hsz));
                    Coord2d b = Coord2d.of(c.add(1, 1).mul(zt).add(dt).sub(dtc)).div(sf).add(Coord2d.of(hsz));
                    Coord ul = Coord.of((int)Math.floor(u.x), (int)Math.floor(u.y));
                    Coord lr = Coord.of((int)Math.ceil(b.x), (int)Math.ceil(b.y));
                    g.chcolor(255, 255, 255, alpha);
                    g.image(img, ul, lr.sub(ul));
                    g.chcolor();
                }
            }
            l.grids.keySet().retainAll(seen);
        }
    }

    /** Draw the overlay level's map marks and prospect marks at their lined-up places. */
    public void drawMarks(GOut g) {
        if(!marks() || (mm.dloc == null))
            return;
        List<LevelLinks.Node> ts = targets();
        if(ts.isEmpty())
            return;
        NGameUI gui = mm.getparent(NGameUI.class);
        LabeledMarkService lms = (gui == null) ? null : gui.labeledMarkService;
        double sf = mm.scalef();
        Coord hsz = mm.sz.div(2);
        Coord dtc = mm.dloc.tc;
        int pad = UI.scale(20);
        int iconSize = UI.scale(18);
        for(LevelLinks.Node n : ts) {
            Coord dt = n.delta.mul(cmaps);
            for(MiniMap.DisplayMarker dm : layer(n.seg).marks()) {
                if(mm.filter(dm))
                    continue;
                Coord p = place(dm.m.tc, dt, dtc, sf, hsz);
                if(onScreen(p, pad))
                    dm.draw(g, p);
            }
            if(lms == null)
                continue;
            for(LabeledMinimapMark m : lms.getMarksForSegment(n.seg)) {
                if(!NMiniMap.markVisible(m))
                    continue;
                Coord p = place(m.tileCoords, dt, dtc, sf, hsz);
                if(!onScreen(p, pad))
                    continue;
                TexI icon = m.getIconTex();
                if(icon != null) {
                    int dsz = Math.max(icon.sz().x, icon.sz().y);
                    g.aimage(icon, p, 0.5, 0.5, Coord.of(iconSize * icon.sz().x / dsz, iconSize * icon.sz().y / dsz));
                }
                Text label = m.getLabelText();
                if(label != null)
                    g.aimage(label.tex(), p.add(0, UI.scale(10)), 0.5, 0);
            }
        }
    }

    private static Coord place(Coord tc, Coord dt, Coord dtc, double sf, Coord hsz) {
        Coord2d p = Coord2d.of(tc.add(dt).sub(dtc)).div(sf).add(Coord2d.of(hsz));
        return(Coord.of((int)Math.round(p.x), (int)Math.round(p.y)));
    }

    private boolean onScreen(Coord p, int pad) {
        return((p.x >= -pad) && (p.y >= -pad) && (p.x <= mm.sz.x + pad) && (p.y <= mm.sz.y + pad));
    }
}

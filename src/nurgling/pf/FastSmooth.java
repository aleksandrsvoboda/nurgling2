package nurgling.pf;

import haven.Coord;
import haven.Coord2d;
import haven.Gob;
import nurgling.NHitBox;
import nurgling.NUtils;
import nurgling.tools.Finder;

import java.util.*;

/**
 * {@link Graph#getPath} with the same result, faster. getPath tests a corridor (a box from one corner to a later one) by
 * rasterizing the box's whole bounding square, with a box-intersection test per cell: a long diagonal corridor costs
 * the square of its length. Here a cell is only tested if it lies within reach of the box (its middle within a cell's
 * half-diagonal of the box's edges): intersects() only says yes for boxes that really overlap, so the cells skipped
 * could never have counted. The rest is getPath's logic, over an array instead of LinkedList.get(i).
 */
public final class FastSmooth {
    // a cell (half-size 2.75) can only overlap the box if its middle is within its half-diagonal of it, plus slack
    private static final double REACH = 2.75 * Math.sqrt(2) + 0.5;

    private FastSmooth() {
    }

    public static LinkedList<Graph.Vertex> getPath(NPFMap map, LinkedList<Graph.Vertex> path) {
        Coord dir = new Coord();

        if (!path.isEmpty()) {
            Iterator<Graph.Vertex> it = path.iterator();
            Graph.Vertex prev = it.next();
            prev.val = 9;
            Set<Graph.Vertex> remove = Collections.newSetFromMap(new IdentityHashMap<>());
            while (it.hasNext()) {
                Graph.Vertex cur = it.next();
                int dx = cur.i - prev.i, dy = cur.j - prev.j;
                if (dx == dir.x && dy == dir.y)
                    remove.add(prev);
                else {
                    prev.val = 9;
                    dir = Coord.of(dx, dy);
                }
                prev = cur;
            }
            if (!remove.isEmpty())
                path.removeIf(remove::contains);
        }
        if (!path.isEmpty()) {
            Graph.Vertex[] p = path.toArray(new Graph.Vertex[0]);
            Set<Graph.Vertex> remove = Collections.newSetFromMap(new IdentityHashMap<>());
            int shift = 2;
            NHitBoxD tile = new NHitBoxD(Coord.z);
            for (int i = -1; i < p.length; i++) {
                int di = 0;
                while (i + shift < p.length) {
                    Coord2d first = (i != -1) ? Utils.pfGridToWorld(p[i].pos) : NUtils.player().rc;
                    Coord2d second = Utils.pfGridToWorld(p[i + shift].pos);
                    Coord2d fsdir = second.sub(first);
                    Coord2d center = fsdir.div(2).add(first);
                    int hlen = (int) Math.ceil(fsdir.len() / 2);
                    NHitBox hb = new NHitBox(new Coord(-hlen, -2), new Coord(hlen, 2));
                    NHitBoxD box = new NHitBoxD(hb.begin, hb.end, center, fsdir.curAngle());
                    List<Coord> data = blockedUnder(map, box, tile);
                    boolean free;
                    if (data.isEmpty()) {
                        free = true;
                    } else {
                        free = true;
                        List<Coord> corners = new ArrayList<>(4);
                        for (Coord2d c2d : box.c)
                            corners.add(Utils.toPfGrid(c2d).sub(map.begin));
                        for (Coord datac : data) {
                            if (corners.contains(datac)) {
                                for (long id : map.cells[datac.x][datac.y].content) {
                                    Gob g = Finder.findGob(id);
                                    if (g != null) {
                                        for (NHitBoxD solid : NHitBoxD.solid(g)) {
                                            if (box.intersects(solid, true)) {
                                                free = false;
                                                break;
                                            }
                                        }
                                        if (!free)
                                            break;
                                    }
                                }
                                if (!free)
                                    break;
                            } else {
                                free = false;
                                break;
                            }
                        }
                    }
                    if (free) {
                        remove.add(p[i + shift - 1]);
                        shift++;
                        di++;
                    } else {
                        shift = 2;
                        i += di;
                        break;
                    }
                }
            }
            if (!remove.isEmpty())
                path.removeIf(remove::contains);
        }
        return path;
    }

    /**
     * map.checkCA(new CellsArray(box)): the map cells, not free, that the box covers. Same bounding test on the box's
     * cells, same per-cell test, only skipping cells too far from the box to touch it.
     */
    private static List<Coord> blockedUnder(NPFMap map, NHitBoxD box, NHitBoxD tile) {
        List<Coord> result = new ArrayList<>();
        Coord begin = Utils.toPfGrid(box.getCircumscribedUL());
        Coord end = Utils.toPfGrid(box.getCircumscribedBR());
        Coord mb = map.begin, me = map.end;
        if (!((begin.x >= mb.x && begin.x <= me.x || end.x >= mb.x && end.x <= me.x) &&
                (begin.y >= mb.y && begin.y <= me.y || end.y >= mb.y && end.y <= me.y)))
            return result;
        // the box's edges from its first corner (corners go round, so c[1] and c[3] are its neighbours)
        Coord2d o = box.c[0];
        double ax = box.c[1].x - o.x, ay = box.c[1].y - o.y, bx = box.c[3].x - o.x, by = box.c[3].y - o.y;
        double al = Math.sqrt(ax * ax + ay * ay), bl = Math.sqrt(bx * bx + by * by);
        if (al > 0) {
            ax /= al;
            ay /= al;
        }
        if (bl > 0) {
            bx /= bl;
            by /= bl;
        }
        double hs = haven.MCache.tilehsz.x;
        int size = map.size;
        for (int x = begin.x; x <= end.x; x++) {
            int ii = x - mb.x;
            if (ii <= 0 || ii >= size)
                continue;
            for (int y = begin.y; y <= end.y; y++) {
                int jj = y - mb.y;
                if (jj <= 0 || jj >= size)
                    continue;
                if (map.cells[ii][jj].val == 0)
                    continue;
                double px = x * hs - o.x, py = y * hs - o.y;
                double t1 = px * ax + py * ay, t2 = px * bx + py * by;
                if (t1 < -REACH || t1 > al + REACH || t2 < -REACH || t2 > bl + REACH)
                    continue;
                tile.setUnitSquare(Coord.of(x, y));
                if (tile.intersects(box, false))
                    result.add(new Coord(ii, jj));
            }
        }
        return result;
    }
}

package nurgling.pf;

import haven.Coord;

import java.util.*;

/**
 * The classic {@link Graph} search, made fast but kept exact: for the same {@link NPFMap}, start and goal it returns the
 * same path, vertex for vertex, and the same length.
 *
 * <p>Why the same: Graph sets a vertex's length once, when it is first seen, and never lowers it, so a vertex's key
 * ({@code dist * 100 + len}) never changes once it is in the open list. Graph re-sorts that list with a stable sort
 * after every step, which keeps it ordered by (key, order of insertion); a heap ordered by the same pair pops the same
 * vertex every time. Path reconstruction tries the neighbours in Graph's order with Graph's tests.
 *
 * <p>What makes it fast: a heap instead of sorting the whole open list per step, flat arrays reused between searches
 * instead of a Vertex object per cell per goal, and two checks that skip searches whose answer is already known:
 * <ul>
 *   <li>a flood fill with Graph's own moves marks every cell the start can reach; a goal outside it has no path;</li>
 *   <li>with several goals (NEAREST) the classic picks the shortest, the earliest on a tie. A length is never below
 *       the shortest path to that goal (one Dijkstra from the start; with one or two goals, the octile distance),
 *       so a goal whose bound is already longer than the best length found is skipped.</li>
 * </ul>
 */
public final class FastSearch {
    private static final byte OPEN = 1, CLOSED = 2, PATH = 3;
    private static final ThreadLocal<Work> WORK = ThreadLocal.withInitial(Work::new);

    /** A search's answer: Graph's path (empty when there is none) and Graph.getPathLen(). */
    public static final class Result {
        public final LinkedList<Graph.Vertex> path;
        public final int len;

        Result(LinkedList<Graph.Vertex> path, int len) {
            this.path = path;
            this.len = len;
        }
    }

    /** Arrays kept per thread between searches; a generation number marks what the current search has touched. */
    private static final class Work {
        FastSearch owner;
        int cap = 0;
        short[] base;
        int[] reach, stamp, len, queue, hseq, hidx;
        byte[] st;
        double[] hkey;
        long[] dheap = new long[1024];
        int gen = 0;

        void ensure(int n) {
            if (n <= cap)
                return;
            cap = n;
            base = new short[n];
            reach = new int[n];
            stamp = new int[n];
            len = new int[n];
            st = new byte[n];
            queue = new int[n];
            hkey = new double[n];
            hseq = new int[n];
            hidx = new int[n];
            gen = 0;
        }

        int next() {
            if (++gen == Integer.MAX_VALUE) {
                Arrays.fill(reach, 0);
                Arrays.fill(stamp, 0);
                gen = 1;
            }
            return gen;
        }
    }

    private final NPFMap.Cell[][] cells;
    private final int size;
    private final Coord start;
    private final int startIdx;
    private final Work w;
    // the flood fill's generation, 0 until it is needed (several goals, an availability check that failed, enclosed())
    private int reachGen = 0;
    // Whether a cell the start reaches lies next to the grid's border ring (the ring is a wall of the grid, not the world).
    private boolean touchesEdge = false;
    // A search that found no path saw exactly the cells the flood fill would (Graph's moves, run to the end): its
    // edge contact answers enclosed() without flooding again.
    private boolean searchEdge, exhausted = false, exhaustedEdge;
    // The goal side (goalSide): a goal shut off from the start, in a pocket away from the grid's edge.
    private boolean goalEnclosed = false;
    // Cells a goal-side flood may visit before giving up (it is meant for goals in a small closed pocket).
    private static final int GOAL_BUDGET = 2048;
    /** Vertices taken from the open list, over every search of this map. */
    public int explored = 0;
    /** Searches actually run (goals not skipped). */
    public int searches = 0;

    // the current search
    private int g;
    private int hn;
    private int seq;
    private int ex, ey;

    /** Takes the map's cells as they are now (approach cells, value 7, count as free like Graph's do). */
    public FastSearch(NPFMap map, Coord start) {
        this.cells = map.getCells();
        this.size = map.getSize();
        this.start = start;
        this.startIdx = start.x * size + start.y;
        int n = size * size;
        w = WORK.get();
        w.ensure(n);
        w.owner = this;
        short[] base = w.base;
        for (int i = 0; i < size; i++) {
            NPFMap.Cell[] row = cells[i];
            int o = i * size;
            for (int j = 0; j < size; j++) {
                short v = row[j].val;
                base[o + j] = (v == 7) ? 0 : v;
            }
        }
    }

    private void ensureFlood() {
        if (reachGen == 0)
            reachGen = flood();
    }

    /**
     * Whether everything the start can reach is walled in by the world itself, away from the grid's edge: then a
     * bigger grid has the same cells around the start, and no goal this grid can't reach becomes reachable in one.
     */
    public boolean enclosed() {
        own();
        if (reachGen == 0 && exhausted)
            return !exhaustedEdge;
        ensureFlood();
        return !touchesEdge;
    }

    /** Whether Graph would find a path from the start to this cell. */
    public boolean reachable(Coord c) {
        own();
        ensureFlood();
        return w.reach[c.x * size + c.y] == reachGen;
    }

    /**
     * Whether the last goal found unreachable sits in a closed pocket away from the grid's edge: a bigger grid has the
     * same cells around it, so it stays unreachable there too.
     */
    public boolean goalEnclosed() {
        return goalEnclosed;
    }

    /** Graph(map, start, goal): the path to one goal (a search that finds none has run out of cells, as Graph's does). */
    public Result single(Coord goal) throws InterruptedException {
        own();
        if (reachGen != 0) {
            if (!reachable(goal))
                return new Result(new LinkedList<>(), Integer.MAX_VALUE);
        } else if (goalSide(Collections.singletonList(goal)) < 0) {
            return new Result(new LinkedList<>(), Integer.MAX_VALUE);
        }
        return search(goal);
    }

    /**
     * Whether any of the goals is reachable, as cheaply as possible: a search to the nearest by octile distance. When
     * that one finds no path it has seen every cell the start can reach, so the others are reachable only if seen.
     */
    public boolean anyReachable(List<Coord> goals) throws InterruptedException {
        own();
        if (goals.isEmpty())
            return false;
        int side = (reachGen != 0) ? 0 : goalSide(goals);
        if (side != 0)
            return side > 0;
        if (reachGen != 0) {
            for (Coord c : goals)
                if (reachable(c))
                    return true;
            return false;
        }
        Coord first = goals.get(0);
        for (Coord c : goals)
            if (octile(c) < octile(first))
                first = c;
        if (search(first).len != Integer.MAX_VALUE)
            return true;
        for (Coord c : goals)
            if (w.stamp[c.x * size + c.y] == g)
                return true;
        return false;
    }

    /**
     * The classic NEAREST choice: one Graph per goal, the shortest path wins, the earliest goal on a tie (a stable
     * sort by length). Null when there are no goals, as the classic has no graph then.
     */
    public Result nearest(List<Coord> goals) throws InterruptedException {
        own();
        int k = goals.size();
        if (k == 0)
            return null;
        Integer[] order = new Integer[k];
        int[] lb = new int[k];
        // the bound: the octile distance, or with several goals the shortest path from the start (one Dijkstra)
        int distinct = 0;
        Set<Integer> cellsSeen = new HashSet<>();
        for (Coord c : goals)
            if (reachable(c) && cellsSeen.add(c.x * size + c.y))
                distinct++;
        int[] sp = (distinct >= 3) ? shortest(goals) : null;
        for (int i = 0; i < k; i++) {
            order[i] = i;
            lb[i] = (sp != null) ? sp[i] : octile(goals.get(i));
        }
        Arrays.sort(order, (a, b) -> (lb[a] != lb[b]) ? Integer.compare(lb[a], lb[b]) : Integer.compare(a, b));
        Map<Integer, Result> done = new HashMap<>();
        Result best = null;
        int bestLen = Integer.MAX_VALUE, bestIdx = -1;
        for (int o : order) {
            if (bestIdx >= 0) {
                if (lb[o] > bestLen)
                    break;
                if (lb[o] == bestLen && o > bestIdx)
                    continue;
            }
            Coord c = goals.get(o);
            if (!reachable(c))
                continue;
            int key = c.x * size + c.y;
            Result r = done.get(key);
            if (r == null) {
                r = search(c);
                done.put(key, r);
            }
            if (r.len < bestLen || (r.len == bestLen && o < bestIdx)) {
                best = r;
                bestLen = r.len;
                bestIdx = o;
            }
        }
        if (best == null)
            return new Result(new LinkedList<>(), Integer.MAX_VALUE);
        return best;
    }

    private void own() {
        if (w.owner != this)
            throw new IllegalStateException("FastSearch used after another search on this thread replaced it");
    }

    /**
     * The shortest length from the start to each goal (Integer.MAX_VALUE when out of reach), with Graph's moves and
     * costs. Graph never lowers a length once set, so its lengths are lengths of real paths: never below these.
     */
    private int[] shortest(List<Coord> goals) {
        Set<Integer> left = new HashSet<>();
        for (Coord c : goals)
            if (reachable(c))
                left.add(c.x * size + c.y);
        int dg = w.next();
        int[] stamp = w.stamp, len = w.len;
        byte[] st = w.st;
        short[] base = w.base;
        stamp[startIdx] = dg;
        len[startIdx] = 0;
        st[startIdx] = OPEN;
        int dn = 0;
        dn = dpush(dn, 0, startIdx);
        while (dn > 0 && !left.isEmpty()) {
            long top = w.dheap[0];
            dn = dpop(dn);
            int d = (int) (top >>> 32), v = (int) top;
            if (st[v] == CLOSED || len[v] != d)
                continue;
            st[v] = CLOSED;
            left.remove(v);
            int i = v / size, j = v - i * size;
            if (i > 0) {
                if (j > 0 && passO(v - 1) && passO(v - size))
                    dn = relax(dn, dg, v - size - 1, d + 141);
                dn = relax(dn, dg, v - size, d + 100);
                if (j < size - 1 && passO(v + 1) && passO(v - size))
                    dn = relax(dn, dg, v - size + 1, d + 141);
            }
            if (j > 0) {
                dn = relax(dn, dg, v - 1, d + 100);
                if (i < size - 1 && passO(v - 1) && passO(v + size))
                    dn = relax(dn, dg, v + size - 1, d + 141);
            }
            if (i < size - 1) {
                dn = relax(dn, dg, v + size, d + 100);
                if (j < size - 1 && passO(v + 1) && passO(v + size))
                    dn = relax(dn, dg, v + size + 1, d + 141);
            }
            if (j < size - 1)
                dn = relax(dn, dg, v + 1, d + 100);
        }
        int[] ret = new int[goals.size()];
        for (int k = 0; k < ret.length; k++) {
            int c = goals.get(k).x * size + goals.get(k).y;
            ret[k] = (stamp[c] == dg && st[c] == CLOSED) ? len[c] : Integer.MAX_VALUE;
        }
        return ret;
    }

    private int relax(int dn, int dg, int c, int d) {
        if (w.base[c] != 0)
            return dn;
        if (w.stamp[c] == dg && (w.st[c] == CLOSED || w.len[c] <= d))
            return dn;
        w.stamp[c] = dg;
        w.len[c] = d;
        w.st[c] = OPEN;
        return dpush(dn, d, c);
    }

    private int dpush(int dn, int d, int c) {
        if (dn == w.dheap.length)
            w.dheap = Arrays.copyOf(w.dheap, dn * 2);
        long[] h = w.dheap;
        long key = ((long) d << 32) | c;
        int k = dn;
        while (k > 0) {
            int p = (k - 1) >> 1;
            if (h[p] <= key)
                break;
            h[k] = h[p];
            k = p;
        }
        h[k] = key;
        return dn + 1;
    }

    private int dpop(int dn) {
        long[] h = w.dheap;
        long last = h[--dn];
        int k = 0;
        while (true) {
            int l = 2 * k + 1;
            if (l >= dn)
                break;
            int m = (l + 1 < dn && h[l + 1] < h[l]) ? l + 1 : l;
            if (h[m] >= last)
                break;
            h[k] = h[m];
            k = m;
        }
        if (dn > 0)
            h[k] = last;
        return dn;
    }

    /** No Graph length to a cell is below this: every step costs 100 straight or 141 diagonally. */
    private int octile(Coord c) {
        int dx = Math.abs(c.x - start.x), dy = Math.abs(c.y - start.y);
        int lo = Math.min(dx, dy), hi = Math.max(dx, dy);
        return 141 * lo + 100 * (hi - lo);
    }

    /** Every cell Graph could reach from the start: its moves, with the start counted as visited (value 4). */
    private int flood() {
        int rg = w.next();
        int[] reach = w.reach, q = w.queue;
        short[] base = w.base;
        int head = 0, tail = 0;
        reach[startIdx] = rg;
        q[tail++] = startIdx;
        while (head < tail) {
            int v = q[head++];
            int i = v / size, j = v - i * size;
            if (i <= 1 || j <= 1 || i >= size - 2 || j >= size - 2)
                touchesEdge = true;
            if (i > 0) {
                if (j > 0 && passO(v - 1) && passO(v - size))
                    tail = reach(v - size - 1, rg, tail);
                tail = reach(v - size, rg, tail);
                if (j < size - 1 && passO(v + 1) && passO(v - size))
                    tail = reach(v - size + 1, rg, tail);
            }
            if (j > 0) {
                tail = reach(v - 1, rg, tail);
                if (i < size - 1 && passO(v - 1) && passO(v + size))
                    tail = reach(v + size - 1, rg, tail);
            }
            if (i < size - 1) {
                tail = reach(v + size, rg, tail);
                if (j < size - 1 && passO(v + 1) && passO(v + size))
                    tail = reach(v + size + 1, rg, tail);
            }
            if (j < size - 1)
                tail = reach(v + 1, rg, tail);
        }
        return rg;
    }

    /**
     * A flood from the goals' side, with the start counted as passable: Graph's moves are symmetric then (a step needs
     * the cell stepped onto free, a diagonal both side cells), so it meets the start exactly when the start reaches a
     * goal. 1: met the start; -1: ran out of cells without (no goal reachable); 0: too big to tell, gave up.
     */
    private int goalSide(List<Coord> goals) {
        int gg = w.next();
        int[] mark = w.stamp, q = w.queue;
        int head = 0, tail = 0;
        boolean edge = false;
        for (Coord c : goals) {
            int k = c.x * size + c.y;
            if (k == startIdx)
                return 1;
            if (w.base[k] != 0)
                continue;   // not a cell Graph could stand on: never reached, so no help
            if (mark[k] != gg) {
                mark[k] = gg;
                q[tail++] = k;
            }
        }
        while (head < tail) {
            if (tail > GOAL_BUDGET)
                return 0;
            int v = q[head++];
            int i = v / size, j = v - i * size;
            if (i <= 1 || j <= 1 || i >= size - 2 || j >= size - 2)
                edge = true;
            int[] nb = {
                    (i > 0 && j > 0 && passO(v - 1) && passO(v - size)) ? v - size - 1 : -1,
                    (i > 0) ? v - size : -1,
                    (i > 0 && j < size - 1 && passO(v + 1) && passO(v - size)) ? v - size + 1 : -1,
                    (j > 0) ? v - 1 : -1,
                    (j > 0 && i < size - 1 && passO(v - 1) && passO(v + size)) ? v + size - 1 : -1,
                    (i < size - 1) ? v + size : -1,
                    (i < size - 1 && j < size - 1 && passO(v + 1) && passO(v + size)) ? v + size + 1 : -1,
                    (j < size - 1) ? v + 1 : -1};
            for (int c : nb) {
                if (c < 0 || mark[c] == gg)
                    continue;
                if (c == startIdx)
                    return 1;
                if (w.base[c] != 0)
                    continue;
                mark[c] = gg;
                q[tail++] = c;
            }
        }
        goalEnclosed = tail > 0 && !edge;
        return -1;
    }

    private int reach(int c, int rg, int tail) {
        if (w.reach[c] != rg && w.base[c] == 0) {
            w.reach[c] = rg;
            w.queue[tail++] = c;
        }
        return tail;
    }

    private boolean edge(int c) {
        int i = c / size, j = c - i * size;
        return i <= 1 || j <= 1 || i >= size - 2 || j >= size - 2;
    }

    /** A side cell a diagonal step may pass: Graph's (val & 3) == 0, with the start already visited (4). */
    private boolean passO(int c) {
        return c == startIdx || (w.base[c] & 3) == 0;
    }

    // ---- the search: Graph.run, analise, check and addToPath over flat arrays ----

    /** The value Graph's vertex has now: 4 visited, 8 on the path, else the map's (7 read as 0). */
    private int val(int c) {
        if (w.stamp[c] == g) {
            byte s = w.st[c];
            return (s == CLOSED) ? 4 : (s == PATH) ? 8 : 0;
        }
        return w.base[c];
    }

    private boolean side(int c) {
        return (val(c) & 3) == 0;
    }

    private int lenOf(int c) {
        return (w.stamp[c] == g) ? w.len[c] : -1;
    }

    private Result search(Coord goal) throws InterruptedException {
        searches++;
        g = w.next();
        hn = 0;
        seq = 0;
        ex = goal.x;
        ey = goal.y;
        int endIdx = goal.x * size + goal.y;
        int[] stamp = w.stamp;
        byte[] st = w.st;
        stamp[startIdx] = g;
        w.len[startIdx] = 0;
        st[startIdx] = OPEN;
        int next = startIdx;
        int pops = 0;
        searchEdge = edge(startIdx);
        while (true) {
            analise(next);
            if (stamp[endIdx] == g && st[endIdx] == CLOSED)
                break;
            if (hn == 0) {
                exhausted = true;
                exhaustedEdge = searchEdge;
                return new Result(new LinkedList<>(), Integer.MAX_VALUE);
            }
            next = pop();
            explored++;
            if ((++pops & 4095) == 0 && Thread.interrupted())
                throw new InterruptedException();
        }
        return new Result(path(endIdx), w.len[endIdx]);
    }

    private void analise(int v) {
        w.st[v] = CLOSED;
        int i = v / size, j = v - i * size;
        if (i > 0) {
            if (j > 0 && side(v - 1) && side(v - size))
                check(v - size - 1);
            check(v - size);
            if (j < size - 1 && side(v + 1) && side(v - size))
                check(v - size + 1);
        }
        if (j > 0) {
            check(v - 1);
            if (i < size - 1 && side(v - 1) && side(v + size))
                check(v + size - 1);
        }
        if (i < size - 1) {
            check(v + size);
            if (j < size - 1 && side(v + 1) && side(v + size))
                check(v + size + 1);
        }
        if (j < size - 1)
            check(v + 1);
    }

    private void check(int c) {
        // Graph: c.val == 0 && c.len == -1, i.e. free and not seen yet
        if (w.stamp[c] == g || w.base[c] != 0)
            return;
        int ci = c / size, cj = c - ci * size;
        int l = Integer.MAX_VALUE, t;
        if (ci > 0) {
            if (cj > 0 && side(c - 1) && side(c - size)) {
                t = lenOf(c - size - 1);
                if (t != -1 && t + 141 < l)
                    l = t + 141;
            }
            t = lenOf(c - size);
            if (t != -1 && t + 100 < l)
                l = t + 100;
            if (cj < size - 1 && side(c + 1) && side(c - size)) {
                t = lenOf(c - size + 1);
                if (t != -1 && t + 141 < l)
                    l = t + 141;
            }
        }
        if (cj > 0) {
            t = lenOf(c - 1);
            if (t != -1 && t + 100 < l)
                l = t + 100;
        }
        if (cj < size - 1) {
            t = lenOf(c + 1);
            if (t != -1 && t + 100 < l)
                l = t + 100;
        }
        if (ci < size - 1) {
            if (cj > 0 && side(c - 1) && side(c + size)) {
                t = lenOf(c + size - 1);
                if (t != -1 && t + 141 < l)
                    l = t + 141;
            }
            t = lenOf(c + size);
            if (t != -1 && t + 100 < l)
                l = t + 100;
            if (cj < size - 1 && side(c + 1) && side(c + size)) {
                t = lenOf(c + size + 1);
                if (t != -1 && t + 141 < l)
                    l = t + 141;
            }
        }
        w.stamp[c] = g;
        w.len[c] = l;
        w.st[c] = OPEN;
        if (ci <= 1 || cj <= 1 || ci >= size - 2 || cj >= size - 2)
            searchEdge = true;
        push(c, dist(ci, cj) * 100 + l);
    }

    /** Coord(i, j).dist(goal), as Graph computes it. */
    private double dist(int i, int j) {
        long dx = ex - i;
        long dy = ey - j;
        return Math.sqrt((dx * dx) + (dy * dy));
    }

    private boolean before(int a, int b) {
        double ka = w.hkey[a], kb = w.hkey[b];
        return ka < kb || (ka == kb && w.hseq[a] < w.hseq[b]);
    }

    private void push(int c, double key) {
        double[] hk = w.hkey;
        int[] hs = w.hseq, hi = w.hidx;
        int k = hn++;
        hk[k] = key;
        hs[k] = seq++;
        hi[k] = c;
        while (k > 0) {
            int p = (k - 1) >> 1;
            if (!before(k, p))
                break;
            swap(k, p);
            k = p;
        }
    }

    private int pop() {
        int top = w.hidx[0];
        hn--;
        if (hn > 0) {
            w.hkey[0] = w.hkey[hn];
            w.hseq[0] = w.hseq[hn];
            w.hidx[0] = w.hidx[hn];
            int k = 0;
            while (true) {
                int l = 2 * k + 1;
                if (l >= hn)
                    break;
                int m = (l + 1 < hn && before(l + 1, l)) ? l + 1 : l;
                if (!before(m, k))
                    break;
                swap(k, m);
                k = m;
            }
        }
        return top;
    }

    private void swap(int a, int b) {
        double tk = w.hkey[a];
        w.hkey[a] = w.hkey[b];
        w.hkey[b] = tk;
        int ts = w.hseq[a];
        w.hseq[a] = w.hseq[b];
        w.hseq[b] = ts;
        int ti = w.hidx[a];
        w.hidx[a] = w.hidx[b];
        w.hidx[b] = ti;
    }

    /** Graph.checkPath: visited, not on the path yet, with exactly this length. */
    private boolean step(int c, int l) {
        return w.stamp[c] == g && w.st[c] == CLOSED && w.len[c] == l;
    }

    /** Graph.addToPath, as a loop: back from the goal through the first neighbour (in Graph's order) one step shorter. */
    private LinkedList<Graph.Vertex> path(int endIdx) {
        LinkedList<Graph.Vertex> path = new LinkedList<>();
        int v = endIdx;
        while (true) {
            path.addFirst(vertex(v));
            w.st[v] = PATH;
            int l = w.len[v];
            if (l == 0)
                break;
            int i = v / size, j = v - i * size;
            int p = -1;
            if (i > 0) {
                if (j > 0 && side(v - size) && side(v - 1) && step(v - size - 1, l - 141))
                    p = v - size - 1;
                else if (step(v - size, l - 100))
                    p = v - size;
                else if (j < size - 1 && side(v - size) && side(v + 1) && step(v - size + 1, l - 141))
                    p = v - size + 1;
            }
            if (p < 0 && j > 0 && step(v - 1, l - 100))
                p = v - 1;
            if (p < 0 && j < size - 1 && step(v + 1, l - 100))
                p = v + 1;
            if (p < 0 && i < size - 1) {
                if (j > 0 && step(v + size - 1, l - 141) && side(v + size) && side(v - 1))
                    p = v + size - 1;
                else if (step(v + size, l - 100))
                    p = v + size;
                else if (j < size - 1 && side(v + size) && side(v + 1) && step(v + size + 1, l - 141))
                    p = v + size + 1;
            }
            if (p < 0)
                break;
            v = p;
        }
        return path;
    }

    /** The Graph.Vertex the classic search would put in its path for this cell. */
    private Graph.Vertex vertex(int c) {
        int i = c / size, j = c - i * size;
        NPFMap.Cell cell = cells[i][j];
        Graph.Vertex v = new Graph.Vertex(cell.pos, cell.val);
        v.i = i;
        v.j = j;
        v.dist = dist(i, j);
        v.len = w.len[c];
        v.val = 8;
        return v;
    }
}

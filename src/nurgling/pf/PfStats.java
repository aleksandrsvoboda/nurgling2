package nurgling.pf;

import java.util.concurrent.atomic.AtomicLong;

/** Where one PathFinder.construct() spent its time, summed over its grid sizes (mul). Read by the pathfinder bench. */
public final class PfStats {
    /** Shadow comparisons over the whole session (pfShadow): how many, and how many found different paths. */
    public static final AtomicLong shadowCompared = new AtomicLong();
    public static final AtomicLong shadowDifferent = new AtomicLong();
    public static final AtomicLong shadowGridsDifferent = new AtomicLong();
    public static final AtomicLong shadowSmoothDifferent = new AtomicLong();

    /** The search this construct used, and whether it also ran the other one to compare. */
    public boolean fast, shadow;
    /** Grid made and filled (NPFMap + build + zones + the placed ghost), and of that: cells made, objects, ground. */
    public long buildNs, allocNs, gobNs, tileNs;
    /** Start and end cells, clearance growth. */
    public long prepNs;
    /** The search used, and in shadow mode each of the two on its own. */
    public long searchNs, classicNs, fastNs;
    /** Graph.getPath. */
    public long smoothNs;
    public long totalNs;
    /** Grid sizes tried, the last grid's side, its end cells, vertices the fast search took from its open list. */
    public int muls, side, ends, explored, searches;
    /** Shadow comparisons in this construct (searches, then grids), and how many differed. */
    public int compared, different, gridsCompared, gridsDifferent, smoothCompared, smoothDifferent;
    /** Stopped growing the grid: the start is walled in (fast mode). */
    public boolean earlyStop;
    public boolean found;

    public void reset() {
        fast = shadow = found = earlyStop = false;
        allocNs = gobNs = tileNs = 0;
        gridsCompared = gridsDifferent = smoothCompared = smoothDifferent = 0;
        buildNs = prepNs = searchNs = classicNs = fastNs = smoothNs = totalNs = 0;
        muls = side = ends = explored = searches = compared = different = 0;
    }

    public static double ms(long ns) {
        return ns / 1e6;
    }
}

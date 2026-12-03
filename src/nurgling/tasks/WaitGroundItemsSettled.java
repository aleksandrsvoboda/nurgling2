package nurgling.tasks;

import haven.Coord2d;
import haven.Gob;
import haven.OCache;
import haven.Pair;
import nurgling.NUtils;
import nurgling.tools.NAlias;
import nurgling.tools.NParser;

/**
 * Waits for a harvest's drops to show up in an area: they arrive a moment after the plant
 * disappears, so a scan made right away can miss them. Ends once some are there and nothing
 * has changed for {@code quietMs}, or after {@code capMs} in any case (never throws).
 */
public class WaitGroundItemsSettled extends NTask {
    private final Pair<Coord2d, Coord2d> area;
    private final NAlias alias;
    private final long quietMs;
    private final long capMs;
    private final long start = System.currentTimeMillis();
    private long lastChange = start;
    private long lastSignature = -1;
    private int count = 0;

    public WaitGroundItemsSettled(Pair<Coord2d, Coord2d> area, NAlias alias, long quietMs, long capMs) {
        this.area = area;
        this.alias = alias;
        this.quietMs = quietMs;
        this.capMs = capMs;
    }

    @Override
    public boolean check() {
        long now = System.currentTimeMillis();
        if (area == null || NUtils.getGameUI() == null)
            return true;
        int matched = 0;
        int unnamed = 0;
        synchronized (NUtils.getGameUI().ui.sess.glob.oc) {
            for (Gob gob : NUtils.getGameUI().ui.sess.glob.oc) {
                if (gob instanceof OCache.Virtual)
                    continue;
                if (gob.rc.x < area.a.x || gob.rc.y < area.a.y || gob.rc.x > area.b.x || gob.rc.y > area.b.y)
                    continue;
                if (gob.ngob.name == null)
                    unnamed++;
                else if (NParser.checkName(gob.ngob.name, alias))
                    matched++;
            }
        }
        count = matched;
        long signature = ((long) matched << 32) | unnamed;
        if (signature != lastSignature) {
            lastSignature = signature;
            lastChange = now;
        }
        return (matched > 0 && unnamed == 0 && now - lastChange >= quietMs) || now - start >= capMs;
    }

    /** Matching items seen in the area when the wait ended. */
    public int count() {
        return count;
    }
}

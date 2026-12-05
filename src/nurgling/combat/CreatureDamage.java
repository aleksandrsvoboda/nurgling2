package nurgling.combat;

import haven.Gob;
import haven.Utils;
import nurgling.NGameUI;
import nurgling.NGob;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Red damage seen on each creature, for the fight overlay's HP bar. One per session (it lives on
 * {@link NGameUI}), keyed by gob id so a creature that flees and is engaged again keeps its wounds.
 *
 * Only red score numbers count: the soft-HP damage the creature's HP is measured in. Yellow
 * (hard) and green (armour) numbers are ignored. Every client near the creature receives these
 * numbers, so hits by party members are counted too.
 *
 * Fed from the score-number decoder on a loader thread and read from overlay ticks, hence the
 * locking.
 */
public final class CreatureDamage {
    /** Score colour of red damage numbers (0xF00F, the same code {@code NDMGOverlay} reads). */
    public static final int RED = 0xF00F;
    /** Damage on a creature that has not been hit for this long is dropped (seconds). */
    public static final double FORGET_AFTER = 30 * 60;

    private static final class Entry {
        int taken;
        double last;
    }

    private final Map<Long, Entry> byGob = new HashMap<>();

    /** Record a hit of {@code dmg} on a creature at time {@code now} (seconds). */
    public synchronized void hit(long gobid, int dmg, double now) {
        prune(now);
        Entry e = byGob.computeIfAbsent(gobid, k -> new Entry());
        e.taken += dmg;
        e.last = now;
    }

    /** Total red damage on a creature, or 0 when none is remembered. */
    public synchronized int taken(long gobid, double now) {
        Entry e = byGob.get(gobid);
        if (e == null)
            return 0;
        if (now - e.last > FORGET_AFTER) {
            byGob.remove(gobid);
            return 0;
        }
        return e.taken;
    }

    public synchronized void forget(long gobid) {
        byGob.remove(gobid);
    }

    private void prune(double now) {
        for (Iterator<Entry> it = byGob.values().iterator(); it.hasNext(); ) {
            if (now - it.next().last > FORGET_AFTER)
                it.remove();
        }
    }

    /** What the bar shows: current and maximum HP, and whether the maximum had to grow. */
    public static final class Estimate {
        public final int cur;
        public final int max;
        /** The creature took more than its listed HP and is still alive (a high-quality one). */
        public final boolean grown;

        Estimate(int cur, int max, boolean grown) {
            this.cur = cur;
            this.max = max;
            this.grown = grown;
        }
    }

    /**
     * HP left out of {@code listedMax} after {@code taken} damage. A creature still alive after
     * taking its listed HP is tougher than the table says; its maximum grows to the damage taken
     * plus a tenth of the listed HP, so the bar never sits at zero on a live creature.
     */
    public static Estimate estimate(int listedMax, int taken) {
        if (taken < listedMax)
            return new Estimate(listedMax - taken, listedMax, false);
        int left = Math.max(1, listedMax / 10);
        return new Estimate(left, taken + left, true);
    }

    /**
     * Called for every score number shown over a gob. Records red, plain-integer numbers on
     * creatures that have a listed HP, in the tracker of the session the gob belongs to.
     */
    public static void score(Gob gob, int col, int fl, int num) {
        if (col != RED || ((fl & 6) != 0) || num <= 0)
            return;
        if (gob.ngob == null || CreatureHp.max(gob.ngob.name) < 0)
            return;
        NGameUI gui = NGob.ownerGui(gob);
        if (gui != null)
            gui.creatureDamage.hit(gob.id, num, Utils.rtime());
    }
}

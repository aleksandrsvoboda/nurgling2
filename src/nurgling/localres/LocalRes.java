package nurgling.localres;

import haven.Coord;
import haven.Gob;
import nurgling.NConfig;
import nurgling.NCore;
import nurgling.NGItem;
import nurgling.NGameUI;
import nurgling.NGob;
import nurgling.NUI;
import nurgling.i18n.L10n;
import nurgling.discovery.DiscoveryTracker;
import nurgling.overlays.QualityOl;
import nurgling.timers.Timer;
import nurgling.timers.TimerDurations;
import nurgling.timers.TimerStore;

import java.util.HashMap;
import java.util.Map;

/**
 * Localized resources for one session: inspecting a node records its quality and starts its timer from the
 * server's "Will refill in ..." line; collecting from a node starts the timer from the wiki's refill
 * interval. Timers are the ordinary resource timers (same id as one set by hand on the marker), shared
 * through the database whenever one is connected.
 *
 * <p>Logs every step with a {@code [LocalRes]} prefix, including notices that arrive after inspecting a
 * node but match neither line, so new server wording shows up in the log.
 */
public final class LocalRes {
    /** The Quality line and the refill line of one inspect arrive within this of each other. */
    private static final long PAIR_MS = 3000;
    /** An item arriving this soon after right-clicking a node came from it (walking there included). */
    private static final long COLLECT_CLICK_MS = 20_000;
    /** Several pieces taken in one go are one collect. */
    private static final long COLLECT_DEBOUNCE_MS = 60_000;

    private final NGameUI gui;
    private final LocalResStore store;
    private Gob target = null;
    private long targetAt = 0;
    private final Map<String, Long> lastCollect = new HashMap<>();

    public LocalRes(NGameUI gui, LocalResStore store) {
        this.gui = gui;
        this.store = store;
    }

    public static boolean enabled() {
        return Boolean.TRUE.equals(NConfig.get(NConfig.Key.localResTracking));
    }

    /** A node's place: grid id and the tile inside the grid. Null while the gob's grid is not known yet. */
    private static long[] place(Gob gob) {
        NGob ng = gob.ngob;
        if(ng == null || ng.storageHash() == null || ng.storageCoord() == null)
            return null;
        Coord t = LocalResStore.tile(ng.storageCoord());
        return new long[] {ng.storageGridId(), t.x, t.y};
    }

    // -------------------- Inspect --------------------

    /**
     * A server notice, with the gob of the latest map click. Returns true when it was a node's Quality or
     * refill line and has been handled here.
     */
    public boolean onNotice(String text, Gob clicked) {
        if(!enabled() || text == null)
            return false;
        long now = System.currentTimeMillis();
        if(clicked != null && LocalResCatalog.of(clicked) != null) {
            target = clicked;
            targetAt = now;
        } else if(clicked != null || target == null || now - targetAt > PAIR_MS) {
            // Clicked something else since: this notice is about that, not the node.
            return false;
        }
        Gob gob = target;
        LocalResCatalog.Node node = LocalResCatalog.of(gob);
        if(node == null)
            return false;
        LocalResNotice n = LocalResNotice.parse(text);
        if(n == null) {
            System.out.println("[LocalRes] other notice after clicking " + node.name + " (" + gob.ngob.name + "): " + text);
            return false;
        }
        long[] at = place(gob);
        if(at == null) {
            System.out.println("[LocalRes] " + node.name + ": grid not known yet, skipped \"" + text + "\"");
            return true;
        }
        if(n.kind == LocalResNotice.Kind.QUALITY)
            quality(gob, node, at, n.quality, now);
        else
            refill(node, at, n, now);
        return true;
    }

    private void quality(Gob gob, LocalResCatalog.Node node, long[] at, double q, long now) {
        NGob ng = gob.ngob;
        store.putQuality(new LocalResStore.Reading(ng.storageHash(), ng.name, q, ng.storageGridId(), ng.storageCoord(),
            gui.chrid, now));
        gob.delol(QualityOl.class);
        gob.addcustomol(new QualityOl(gob, (int) Math.round(q)));
        System.out.println("[LocalRes] " + node.name + " at " + at[0] + "/" + at[1] + "," + at[2] + ": quality " + q
            + (LocalResStore.db() != null ? " (database)" : " (file)"));
    }

    private void refill(LocalResCatalog.Node node, long[] at, LocalResNotice n, long now) {
        if(!node.refills)
            return;
        Timer t = setTimer(node, at, n.refillMs, now, new LocalResStore.Note(n.text, true, now));
        if(t != null) {
            gui.timerStore.rememberDuration(TimerStore.durationKey(Timer.Kind.RESOURCE, node.icon), n.refillMs);
            System.out.println("[LocalRes] " + node.name + ": \"" + n.text + "\" -> timer " + TimerDurations.format(n.refillMs)
                + (t.shared ? " (shared)" : " (private)"));
        }
    }

    // -------------------- Collect --------------------

    /** An item turned up somewhere; if it is the player's and came from a node, start the node's timer. */
    public void onItemArrived(NGItem item) {
        if(!enabled() || !(item.ui instanceof NUI))
            return;
        NCore core = ((NUI) item.ui).core;
        if(core == null)
            return;
        Gob gob = core.lastGobRightClick(COLLECT_CLICK_MS);
        LocalResCatalog.Node node = LocalResCatalog.of(gob);
        if(node == null || !node.refills || !DiscoveryTracker.owned(item))
            return;
        long[] at = place(gob);
        if(at == null || gui.timerStore == null)
            return;
        long now = System.currentTimeMillis();
        String key = LocalResStore.key(at[0], (int) at[1], (int) at[2]);
        Long last = lastCollect.get(key);
        if(last != null && now - last < COLLECT_DEBOUNCE_MS)
            return;
        lastCollect.put(key, now);

        Timer existing = gui.timerStore.findResource(at[0], (int) at[1], (int) at[2], node.icon);
        if(existing != null && !existing.isReady(now)) {
            LocalResStore.Note note = store.note(existing.id);
            if(note != null && note.fromGame && note.at >= existing.startedAt) {
                System.out.println("[LocalRes] collected from " + node.name + "; keeping the inspected timer");
                return;
            }
        }
        long ms;
        String text;
        if(node.wikiIntervalMs > 0) {
            ms = node.wikiIntervalMs;
            text = "wiki: every " + TimerDurations.formatShort(ms);
        } else {
            ms = gui.timerStore.lastDuration(TimerStore.durationKey(Timer.Kind.RESOURCE, node.icon));
            text = "last inspect: " + TimerDurations.formatShort(Math.max(ms, 0));
        }
        if(ms <= 0) {
            System.out.println("[LocalRes] collected from " + node.name + ": no wiki interval and never inspected, no timer");
            return;
        }
        Timer t = setTimer(node, at, ms, now, new LocalResStore.Note(text, false, now));
        if(t != null)
            System.out.println("[LocalRes] collected from " + node.name + " -> timer " + TimerDurations.format(ms) + " (" + text + ")"
                + (t.shared ? " (shared)" : " (private)"));
    }

    // -------------------- Timer --------------------

    /** Start the node's resource timer: the existing one again, or a new one with the same id a hand-set one gets. */
    private Timer setTimer(LocalResCatalog.Node node, long[] at, long ms, long now, LocalResStore.Note note) {
        TimerStore ts = gui.timerStore;
        if(ts == null)
            return null;
        long gid = at[0];
        int ox = (int) at[1], oy = (int) at[2];
        boolean db = (Boolean) NConfig.get(NConfig.Key.ndbenable) && NCore.databaseManager != null;
        Timer existing = ts.findResource(gid, ox, oy, node.icon);
        Timer t;
        if(existing != null) {
            t = existing.withDetails(existing.name, existing.icon, existing.repeatMs, existing.shared || db).restarted(now, ms);
        } else {
            t = new Timer(Timer.resourceId(ts.genus(), gid, ox, oy, node.icon), Timer.Kind.RESOURCE, gid, ox, oy, node.icon,
                node.name, null, now, ms, 0, gui.chrid, db, 0, 0, null);
        }
        ts.put(t);
        store.putNote(t.id, note);
        return t;
    }

    // -------------------- Gob --------------------

    /**
     * Put a node's remembered quality back on its gob after it loads. Returns false while the gob's icon or
     * grid is not known yet (ask again), true once settled either way.
     */
    public boolean restore(Gob gob) {
        if(!enabled())
            return true;
        String icon = LocalResCatalog.iconRes(gob);
        if(icon == null)
            return false;
        if(LocalResCatalog.byIcon(icon) == null)
            return true;
        long[] at = place(gob);
        if(at == null)
            return false;
        Double q = store.quality(at[0], (int) at[1], (int) at[2]);
        if(q != null)
            gob.addcustomol(new QualityOl(gob, (int) Math.round(q)));
        return true;
    }

    public LocalResStore store() {
        return store;
    }

    /** The note on where a timer came from, for its tooltip; null for timers this never set. */
    public LocalResStore.Note note(Timer t) {
        return (t == null) ? null : store.note(t.id);
    }

    /** "Game said: Will refill in 3 days (14:02)" or "Wiki estimate: every 3d (14:02)". */
    public static String describe(LocalResStore.Note n) {
        String when = TimerDurations.formatClock(n.at, L10n.get("timers.tomorrow"));
        return n.fromGame ? L10n.get("localres.note_game", n.text, when) : L10n.get("localres.note_estimate", n.text, when);
    }
}

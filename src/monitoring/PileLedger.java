package monitoring;

import haven.Coord;
import haven.Coord2d;
import haven.GItem;
import haven.Gob;
import haven.OCache;
import haven.WItem;
import haven.Widget;
import haven.res.ui.stackinv.ItemStack;
import nurgling.NConfig;
import nurgling.NCore;
import nurgling.NGItem;
import nurgling.NGameUI;
import nurgling.NUtils;
import nurgling.db.DatabaseManager;
import nurgling.db.dao.StorageItemDao;
import nurgling.widgets.BulkStorageWindowExtension;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Learns what a stockpile holds by watching items go in and out. The game never says: a pile's
 * window names only the general kind ("Hide", "Board", "Stone"), and its model has one texture.
 *
 * <p>A pile is a stack, first in last out, and its storageitems rows are that stack: row
 * "#pile:i" is the item at height i. Rows whose kind wasn't seen going in carry a trailing "?"
 * and the general name the window showed.
 *
 * <p>Every action aimed at a pile (from the player or a bot, they send the same messages) is noted:
 * placing a new pile, using the hand item on a pile (right-click, shift+right-click), taking with
 * shift+right-click, and the pile window's own put and take. The action is then confirmed from what
 * actually changed in the hand and main inventory: names that went down were put in, the number
 * of items that came in was taken off the top. The window count, whenever a pile window closes,
 * is the true total and the stack is reconciled against it.
 *
 * <p>One per session, fed from NMapView.wdgmsg and NISBox.wdgmsg (any thread), ticked from
 * NGameUI.tick. Database changes go through one writer thread so they apply in order.
 */
public class PileLedger {
    /** A change is done once hand and inventory have been still this long. */
    private static final long SETTLE_MS = 700;
    /** Give up on an action that changed nothing (or never settled) after this long. */
    private static final long MAX_MS = 8_000;
    /** How often the pre-action picture is refreshed while nothing is going on. */
    private static final long IDLE_SNAPSHOT_MS = 100;
    private static final double PLACED_PILE_RADIUS = 11;
    private static final String PILE_PREFIX = "gfx/terobjs/stockpile";
    /** Key of items whose name hasn't loaded yet. */
    private static final String UNNAMED = "\u0000";

    private static final ExecutorService writer = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "PileLedger-Writer");
        t.setDaemon(true);
        return t;
    });

    enum Dir { PUT, TAKE }

    private static final class Note {
        final Dir dir;
        final long gobId;          // -1 for a placement
        final Coord2d placeAt;     // where a new pile goes; null otherwise
        final Reconcile reconcile; // a window closed; everything else unused

        Note(Dir dir, long gobId, Coord2d placeAt, Reconcile reconcile) {
            this.dir = dir;
            this.gobId = gobId;
            this.placeAt = placeAt;
            this.reconcile = reconcile;
        }
    }

    /** A pile window closed showing `count` items of the general kind `name`. */
    public static final class Reconcile {
        final String hash;
        final String name;
        final int count;
        final long gridId;
        final String coord;

        public Reconcile(String hash, String name, int count, long gridId, String coord) {
            this.hash = hash;
            this.name = name;
            this.count = count;
            this.gridId = gridId;
            this.coord = coord;
        }
    }

    private static final class Op {
        final Dir dir;
        final long gobId;
        final Coord2d placeAt;
        final Map<String, Integer> before;
        final long startedAt;
        Map<String, Integer> seen;
        long changedAt = 0;

        Op(Note n, Map<String, Integer> before, long now) {
            this.dir = n.dir;
            this.gobId = n.gobId;
            this.placeAt = n.placeAt;
            this.before = before;
            this.seen = before;
            this.startedAt = now;
        }
    }

    /** One item of a pile's stack. */
    static final class Entry {
        final String name;
        /** Not seen going in: the general name the window showed. */
        final boolean general;

        Entry(String name, boolean general) {
            this.name = name;
            this.general = general;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Entry && ((Entry) o).name.equals(name) && ((Entry) o).general == general;
        }

        @Override
        public int hashCode() {
            return name.hashCode() * 2 + (general ? 1 : 0);
        }

        @Override
        public String toString() {
            return general ? name + "?" : name;
        }
    }

    private final NGameUI gui;
    private final ConcurrentLinkedQueue<Note> notes = new ConcurrentLinkedQueue<>();
    private final ArrayDeque<Reconcile> waiting = new ArrayDeque<>();
    private Map<String, Integer> last = null;
    private long lastAt = 0;
    private Op pending = null;

    public PileLedger(NGameUI gui) {
        this.gui = gui;
    }

    private static boolean enabled() {
        DatabaseManager db = NCore.databaseManager;
        return db != null && db.isEnabled() && Boolean.TRUE.equals(NConfig.get(NConfig.Key.ndbenable));
    }

    private static boolean isPile(Gob gob) {
        return gob != null && gob.ngob != null && gob.ngob.name != null && gob.ngob.name.startsWith(PILE_PREFIX);
    }

    // ------------------------------------------------------------------ notes (any thread)

    /** A message the map view sends: placing, using the hand item on a gob, clicking a gob. */
    public void noteMapMsg(String msg, Object[] args) {
        if ("place".equals(msg)) {
            if (args.length >= 1 && args[0] instanceof Coord)
                notes.add(new Note(Dir.PUT, -1, ((Coord) args[0]).mul(OCache.posres), null));
        } else if ("itemact".equals(msg)) {
            // pc, mc, modflags, then the gob's click args: 0, id, ...
            if (args.length >= 5 && args[4] instanceof Integer && pileById((Integer) args[4]))
                notes.add(new Note(Dir.PUT, Integer.toUnsignedLong((Integer) args[4]), null, null));
        } else if ("click".equals(msg)) {
            // pc, mc, button, modflags, 0, id, ...: shift + right-click with an empty hand takes
            if (args.length >= 6 && args[2] instanceof Integer && (Integer) args[2] == 3
                    && args[3] instanceof Integer && ((Integer) args[3] & 1) != 0
                    && args[5] instanceof Integer && gui.vhand == null && pileById((Integer) args[5]))
                notes.add(new Note(Dir.TAKE, Integer.toUnsignedLong((Integer) args[5]), null, null));
        }
    }

    private boolean pileById(int id) {
        if (gui.ui == null || gui.ui.sess == null)
            return false;
        return isPile(gui.ui.sess.glob.oc.getgob(Integer.toUnsignedLong(id)));
    }

    /** A message the pile window's box sends, for the pile the window belongs to. */
    public void noteBoxMsg(Gob pile, String msg, Object[] args) {
        if (pile == null)
            return;
        Dir dir = null;
        if ("drop".equals(msg) || "iact".equals(msg))
            dir = Dir.PUT;
        else if ("xfer".equals(msg) || "click".equals(msg))
            dir = Dir.TAKE;
        else if ("xfer2".equals(msg) && args.length >= 1 && args[0] instanceof Integer)
            dir = (Integer) args[0] > 0 ? Dir.PUT : Dir.TAKE;
        if (dir != null)
            notes.add(new Note(dir, pile.id, null, null));
    }

    /** A pile window closed; applied after any action still settling. */
    public void reconcile(Reconcile r) {
        notes.add(new Note(null, -1, null, r));
    }

    // ------------------------------------------------------------------ tick (UI thread)

    public void tick() {
        if (!enabled()) {
            notes.clear();
            waiting.clear();
            pending = null;
            last = null;
            return;
        }
        long now = System.currentTimeMillis();
        boolean active = pending != null || !notes.isEmpty() || !waiting.isEmpty();
        if (last == null || active || now - lastAt >= IDLE_SNAPSHOT_MS) {
            Map<String, Integer> pre = last;
            Note n;
            while ((n = notes.poll()) != null) {
                if (n.reconcile != null) {
                    waiting.add(n.reconcile);
                    continue;
                }
                if (pre == null)
                    pre = snapshot();
                // A new action: the one before it is over, as of the picture taken before this one,
                // and so are the window counts read meanwhile, which don't include the new action.
                if (pending != null) {
                    finish(pending, pre);
                    pending = null;
                }
                while (!waiting.isEmpty())
                    submitReconcile(waiting.poll());
                pending = new Op(n, pre, now);
            }
            Map<String, Integer> cur = snapshot();
            if (pending != null) {
                if (!cur.equals(pending.seen)) {
                    pending.seen = cur;
                    pending.changedAt = now;
                }
                boolean settled = pending.changedAt > 0 && now - pending.changedAt >= SETTLE_MS && !cur.containsKey(UNNAMED);
                if (settled || now - pending.startedAt > MAX_MS) {
                    finish(pending, cur);
                    pending = null;
                }
            }
            if (pending == null) {
                while (!waiting.isEmpty())
                    submitReconcile(waiting.poll());
            }
            last = cur;
            lastAt = now;
        }
    }

    /** Items in the hand and the main inventory by name, stacks counted item by item. */
    private Map<String, Integer> snapshot() {
        Map<String, Integer> counts = new HashMap<>();
        WItem hand = gui.vhand;
        if (hand != null)
            count(hand.item, counts);
        Widget inv = gui.maininv;
        if (inv != null) {
            for (Widget w = inv.child; w != null; w = w.next) {
                if (w instanceof WItem)
                    count(((WItem) w).item, counts);
            }
        }
        return counts;
    }

    private static void count(GItem item, Map<String, Integer> counts) {
        if (item == null)
            return;
        if (item.contents instanceof ItemStack) {
            for (GItem in : new ArrayList<>(((ItemStack) item.contents).order))
                count(in, counts);
            return;
        }
        String name = (item instanceof NGItem) ? ((NGItem) item).name() : null;
        counts.merge(name == null ? UNNAMED : name, 1, Integer::sum);
    }

    private void finish(Op op, Map<String, Integer> after) {
        List<String> pushes = new ArrayList<>();
        int pops = 0;
        // Sorted so a put of several kinds stacks the same way every time.
        Map<String, Integer> names = new TreeMap<>();
        for (String k : op.before.keySet()) names.put(k, 0);
        for (String k : after.keySet()) names.put(k, 0);
        for (String name : names.keySet()) {
            if (UNNAMED.equals(name))
                continue;
            int d = after.getOrDefault(name, 0) - op.before.getOrDefault(name, 0);
            if (op.dir == Dir.PUT && d < 0)
                pushes.addAll(Collections.nCopies(-d, name));
            else if (op.dir == Dir.TAKE && d > 0)
                pops += d;
        }
        if (pushes.isEmpty() && pops == 0)
            return;
        Gob pile = resolve(op);
        if (pile == null || pile.ngob.storageHash() == null || pile.ngob.storageCoord() == null)
            return;
        String hash = pile.ngob.storageHash();
        boolean reset = op.placeAt != null;
        final int popCount = pops;
        long gridId = pile.ngob.storageGridId();
        String coord = pile.ngob.storageCoord().toString();
        System.out.println("[PileLedger] " + (reset ? "new pile " : "") + hash.substring(0, 8)
            + (pushes.isEmpty() ? "" : " +" + pushes.size() + " " + new TreeMap<>(countNames(pushes)))
            + (popCount == 0 ? "" : " -" + popCount));
        writer.submit(() -> change(hash, gridId, coord, stack -> {
            if (reset)
                stack.clear();
            pop(stack, popCount);
            for (String name : pushes)
                stack.add(new Entry(name, false));
        }));
    }

    private static Map<String, Integer> countNames(List<String> names) {
        Map<String, Integer> m = new HashMap<>();
        for (String n : names)
            m.merge(n, 1, Integer::sum);
        return m;
    }

    private Gob resolve(Op op) {
        if (gui.ui == null || gui.ui.sess == null)
            return null;
        OCache oc = gui.ui.sess.glob.oc;
        if (op.placeAt == null) {
            Gob gob = oc.getgob(op.gobId);
            return isPile(gob) ? gob : null;
        }
        Gob best = null;
        synchronized (oc) {
            for (Gob g : oc) {
                if (isPile(g) && g.rc.dist(op.placeAt) <= PLACED_PILE_RADIUS
                        && (best == null || g.rc.dist(op.placeAt) < best.rc.dist(op.placeAt)))
                    best = g;
            }
        }
        return best;
    }

    private static void submitReconcile(Reconcile r) {
        writer.submit(() -> change(r.hash, r.gridId, r.coord, stack -> reconcile(stack, r.name, r.count)));
    }

    // ------------------------------------------------------------------ stack rules (pure)

    /** Take n off the top. */
    static void pop(List<Entry> stack, int n) {
        for (int i = 0; i < n && !stack.isEmpty(); i++)
            stack.remove(stack.size() - 1);
    }

    /**
     * Bring the stack in line with the window: the window showed `count` items of the general kind
     * `name`. Entries of that name are only the general kind. Missing items were taken off the top;
     * extra ones were put on top by someone this client didn't see.
     */
    static void reconcile(List<Entry> stack, String name, int count) {
        if (name != null) {
            for (int i = 0; i < stack.size(); i++) {
                if (stack.get(i).name.equals(name) && !stack.get(i).general)
                    stack.set(i, new Entry(name, true));
            }
        }
        if (count < stack.size())
            pop(stack, stack.size() - count);
        else if (name != null)
            while (stack.size() < count)
                stack.add(new Entry(name, true));
    }

    /** The stack stored in these rows, bottom first. Rows that aren't pile rows are dropped. */
    static List<Entry> fromRows(List<StorageItemDao.StorageItemData> rows) {
        TreeMap<Integer, Entry> byHeight = new TreeMap<>();
        List<Entry> unindexed = new ArrayList<>();
        for (StorageItemDao.StorageItemData row : rows) {
            String c = row.getCoordinates();
            if (c == null || !c.startsWith(BulkStorageWindowExtension.PILE_TAG) || row.getName() == null)
                continue;
            boolean general = c.endsWith("?");
            String num = c.substring(BulkStorageWindowExtension.PILE_TAG.length(), c.length() - (general ? 1 : 0));
            Entry e = new Entry(row.getName(), general);
            try {
                byHeight.put(Integer.parseInt(num), e);
            } catch (NumberFormatException ex) {
                unindexed.add(e);
            }
        }
        List<Entry> stack = new ArrayList<>(byHeight.values());
        stack.addAll(unindexed);
        return stack;
    }

    static List<ItemWatcher.Row> toRows(String hash, List<Entry> stack) {
        List<ItemWatcher.Row> rows = new ArrayList<>(stack.size());
        for (int i = 0; i < stack.size(); i++) {
            Entry e = stack.get(i);
            String coordinates = BulkStorageWindowExtension.PILE_TAG + i + (e.general ? "?" : "");
            rows.add(new ItemWatcher.Row(NUtils.calculateSHA256(hash + "|" + e.name + "|" + coordinates),
                e.name, null, coordinates));
        }
        return rows;
    }

    // ------------------------------------------------------------------ database (writer thread)

    private static void change(String hash, long gridId, String coord, java.util.function.Consumer<List<Entry>> edit) {
        DatabaseManager db = NCore.databaseManager;
        if (db == null || !db.isEnabled())
            return;
        try {
            List<StorageItemDao.StorageItemData> rows = db.executeOperation(
                adapter -> new StorageItemDao().loadStorageItemsByContainer(adapter, hash));
            List<Entry> stack = fromRows(rows);
            edit.accept(stack);
            ItemWatcher.replacing(toRows(hash, stack), db, hash, gridId, coord).run();
        } catch (SQLException e) {
            System.out.println("[PileLedger] " + hash.substring(0, 8) + " not saved: " + e.getMessage());
        }
    }
}

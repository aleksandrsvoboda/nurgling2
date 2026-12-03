package monitoring;

import nurgling.NConfig;
import nurgling.NCore;
import nurgling.db.DatabaseManager;
import nurgling.db.dao.StorageItemDao;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * What each storage gob in view mostly holds, read from the storage database, for the item icons
 * drawn above containers (NStorageIconOverlay).
 *
 * <p>Overlays ask for their storage hash every half second. Hashes not known yet are fetched in
 * one query about once a second; hashes still in view are fetched again every minute, to pick up
 * what other villagers changed. What this client writes itself is applied at once (applyLocal).
 * Hashes out of view for five minutes are forgotten. Nothing here touches session state, so one
 * cache serves every session.
 */
public final class StorageIconCache {
    /** What a container mostly holds. */
    public static final class Entry {
        /** Item name with the most rows; null for a container known to be empty. */
        public final String primary;
        /** How many other item names the container holds. */
        public final int others;

        Entry(String primary, int others) {
            this.primary = primary;
            this.others = others;
        }
    }

    static final Entry EMPTY = new Entry(null, 0);

    private static final class Slot {
        volatile Entry entry;      // null: not fetched yet
        volatile long seenAt;
        volatile long fetchedAt;
        volatile long localAt;     // when applyLocal last set it; a fetch begun before that is stale
    }

    private static final long FETCH_EVERY_MS = 1_000;
    private static final long REFRESH_MS = 60_000;
    private static final long FORGET_MS = 5 * 60_000;
    private static final long CONFIG_EVERY_MS = 1_000;
    /** Parameters per query; well under the SQLite and Postgres limits. */
    private static final int CHUNK = 500;

    private static final Map<String, Slot> slots = new ConcurrentHashMap<>();
    private static final AtomicBoolean fetching = new AtomicBoolean(false);
    private static volatile long lastFetch = 0;
    private static volatile boolean enabled = false;
    private static volatile long lastConfigCheck = 0;

    private StorageIconCache() {
    }

    /** Whether the icons are on: the QoL toggle, and the storage database in use. */
    public static boolean enabled() {
        long now = System.currentTimeMillis();
        if (now - lastConfigCheck > CONFIG_EVERY_MS) {
            lastConfigCheck = now;
            Object show = NConfig.get(NConfig.Key.showStorageIcons);
            Object db = NConfig.get(NConfig.Key.ndbenable);
            boolean on = !(show instanceof Boolean) || (Boolean) show;
            boolean was = enabled;
            enabled = on && Boolean.TRUE.equals(db);
            // Kept while off so turning back on shows icons at once; refetched in the background
            // since what changed meanwhile wasn't applied.
            if (!was && enabled)
                for (Slot s : slots.values())
                    s.fetchedAt = 0;
        }
        return enabled;
    }

    /** The setting just changed (hotkey or settings Save): read it now, not on the next check. */
    public static void configChanged() {
        lastConfigCheck = 0;
        enabled();
    }

    /** Whether the icons were on at the last check; one volatile read, cheap enough for every frame. */
    public static boolean shown() {
        return enabled;
    }

    /**
     * What the container under this storage hash mostly holds: null while unknown, an entry with a
     * null primary when it is empty. Asking marks the hash as in view.
     */
    public static Entry get(String hash) {
        if (hash == null || !enabled())
            return null;
        long now = System.currentTimeMillis();
        Slot slot = slots.computeIfAbsent(hash, h -> new Slot());
        slot.seenAt = now;
        maybeFetch(now);
        return slot.entry;
    }

    /** This client just wrote these rows for the container; show them without asking the database. */
    public static void applyLocal(String hash, List<ItemWatcher.Row> rows) {
        if (hash == null || hash.startsWith(StorageItemDao.CHAR_TAG) || !enabled())
            return;
        Map<String, StorageItemDao.Kind> kinds = new HashMap<>();
        for (ItemWatcher.Row row : rows) {
            StorageItemDao.Kind k = kinds.get(row.name);
            int count = (k == null ? 0 : k.count) + 1;
            double qs = (k == null ? 0 : k.qualitySum) + (row.quality == null ? 0 : row.quality);
            int general = (k == null ? 0 : k.general)
                    + (row.coordinates != null && row.coordinates.endsWith("?") ? 1 : 0);
            kinds.put(row.name, new StorageItemDao.Kind(hash, row.name, count, qs, general));
        }
        long now = System.currentTimeMillis();
        Slot slot = slots.computeIfAbsent(hash, h -> new Slot());
        slot.entry = pickPrimary(new ArrayList<>(kinds.values()));
        slot.localAt = now;
        slot.fetchedAt = now;
        if (slot.seenAt == 0)
            slot.seenAt = now;
    }

    /** A carried container was put down elsewhere and its stored rows moved to a new hash. */
    public static void move(String oldHash, String newHash) {
        if (oldHash == null || newHash == null)
            return;
        Slot slot = slots.remove(oldHash);
        if (slot != null)
            slots.put(newHash, slot);
        else
            slots.remove(newHash);
    }

    /**
     * The item with the most rows; on a tie the one with the higher summed quality, then the name
     * that sorts first, so the pick doesn't change between fetches. Pile rows of only the general
     * kind ("Hide", see PileLedger) count only when no specific kind is known, and are not
     * counted among the others then.
     */
    static Entry pickPrimary(List<StorageItemDao.Kind> kinds) {
        boolean anyKnown = false;
        for (StorageItemDao.Kind k : kinds)
            if (k.name != null && k.count > k.general)
                anyKnown = true;
        StorageItemDao.Kind best = null;
        int bestScore = 0;
        for (StorageItemDao.Kind k : kinds) {
            int score = anyKnown ? k.count - k.general : k.count;
            if (k.name == null || score <= 0)
                continue;
            if (best == null || score > bestScore
                    || (score == bestScore && (k.qualitySum > best.qualitySum
                        || (k.qualitySum == best.qualitySum && k.name.compareTo(best.name) < 0)))) {
                best = k;
                bestScore = score;
            }
        }
        if (best == null)
            return EMPTY;
        int others = 0;
        for (StorageItemDao.Kind k : kinds)
            if (k.name != null && k != best && (anyKnown ? k.count - k.general : k.count) > 0)
                others++;
        return new Entry(best.name, others);
    }

    private static void maybeFetch(long now) {
        if (now - lastFetch < FETCH_EVERY_MS || fetching.get())
            return;
        DatabaseManager db = NCore.databaseManager;
        if (db == null || !db.isEnabled())
            return;
        List<String> wanted = new ArrayList<>();
        for (Iterator<Map.Entry<String, Slot>> it = slots.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<String, Slot> e = it.next();
            Slot s = e.getValue();
            if (now - s.seenAt > FORGET_MS) {
                it.remove();
                continue;
            }
            if (s.entry == null || (now - s.fetchedAt > REFRESH_MS && now - s.seenAt < REFRESH_MS) || s.fetchedAt == 0)
                wanted.add(e.getKey());
        }
        if (wanted.isEmpty() || !fetching.compareAndSet(false, true))
            return;
        lastFetch = now;
        if (db.submitTask(() -> fetch(db, wanted)) == null)
            fetching.set(false);
    }

    private static void fetch(DatabaseManager db, List<String> wanted) {
        long start = System.currentTimeMillis();
        try {
            StorageItemDao dao = new StorageItemDao();
            Map<String, List<StorageItemDao.Kind>> byContainer = new HashMap<>();
            for (int i = 0; i < wanted.size(); i += CHUNK) {
                List<String> chunk = wanted.subList(i, Math.min(wanted.size(), i + CHUNK));
                List<StorageItemDao.Kind> kinds = db.executeOperation(adapter -> dao.loadKindsByContainers(adapter, chunk));
                for (StorageItemDao.Kind k : kinds)
                    byContainer.computeIfAbsent(k.container, c -> new ArrayList<>()).add(k);
            }
            long done = System.currentTimeMillis();
            for (String hash : wanted) {
                Slot slot = slots.get(hash);
                if (slot == null || slot.localAt >= start)
                    continue;
                List<StorageItemDao.Kind> kinds = byContainer.get(hash);
                slot.entry = kinds == null ? EMPTY : pickPrimary(kinds);
                slot.fetchedAt = done;
            }
        } catch (SQLException e) {
            System.out.println("[StorageIcons] fetch failed: " + e.getMessage());
            lastFetch = System.currentTimeMillis() + 10_000; // don't retry every second while the database is down
        } finally {
            fetching.set(false);
        }
    }
}

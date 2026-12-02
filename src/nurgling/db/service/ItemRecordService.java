package nurgling.db.service;

import nurgling.db.DatabaseManager;
import nurgling.db.dao.ItemRecordDao;
import nurgling.db.dao.ItemRecordDao.Record;

import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.*;

/**
 * Keeps the best quality ever seen per item name. Items report what they show through {@link #seen};
 * anything not above the known best stops there, in memory. New highs wait in a pending map (the max
 * per name) and one thread writes them as one batch every few seconds. The database only ever raises
 * a record, so the known best here only saves writes, it never decides what is stored.
 */
public class ItemRecordService {
    private static final long FLUSH_MS = 5_000;
    /** Picks up villagers' records for tooltips; the Storage window reloads on its own. */
    private static final long RELOAD_MS = 5 * 60_000;

    private final DatabaseManager databaseManager;
    private final ItemRecordDao dao = new ItemRecordDao();
    /** Best known per name: loaded from the database, raised by what this client sees. */
    private final Map<String, Record> known = new ConcurrentHashMap<>();
    /** New highs not yet written. */
    private final Map<String, Record> pending = new ConcurrentHashMap<>();
    /** Whether the database's records have been read once; until then everything seen looks new. */
    private volatile boolean loaded = false;
    private final ScheduledExecutorService writer = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "Records-Writer");
        t.setDaemon(true);
        return t;
    });

    public ItemRecordService(DatabaseManager databaseManager) {
        this.databaseManager = databaseManager;
        writer.scheduleWithFixedDelay(this::flush, FLUSH_MS, FLUSH_MS, TimeUnit.MILLISECONDS);
        writer.scheduleWithFixedDelay(this::reload, 0, RELOAD_MS, TimeUnit.MILLISECONDS);
    }

    /** Whether quality would be a new best for name: the cheap check before working out the context. */
    public boolean beats(String name, double quality) {
        if (name == null || !(quality > 0))
            return false;
        Record best = known.get(name);
        return best == null || best.quality < Math.round(quality * 100) / 100.0;
    }

    /** Called for every item seen with a quality; cheap, any thread. */
    public void seen(String name, double quality, String res, String seenBy, String seenIn) {
        if (name == null || name.isEmpty() || !(quality > 0))
            return;
        double q = Math.round(quality * 100) / 100.0;
        Record best = known.get(name);
        if (best != null && best.quality >= q)
            return;
        Record r = new Record(name, q, res, seenBy, seenIn, System.currentTimeMillis());
        known.merge(name, r, ItemRecordService::higher);
        pending.merge(name, r, ItemRecordService::higher);
    }

    /** The best known for a name, or null. */
    public Record best(String name) {
        return name == null ? null : known.get(name);
    }

    /** Forget a record, here and in the database. */
    public void forget(String name) {
        known.remove(name);
        pending.remove(name);
        writer.execute(() -> {
            try {
                databaseManager.executeOperation(adapter -> {
                    dao.delete(adapter, name);
                    return null;
                });
            } catch (SQLException e) {
                System.err.println("[ItemRecords] forget failed: " + e.getMessage());
            }
        });
    }

    /** Every record in the database, for the Storage window; also refreshes the known best. */
    public List<Record> loadAll() throws SQLException {
        List<Record> all = databaseManager.executeOperation(dao::loadAll);
        for (Record r : all)
            known.merge(r.name, r, ItemRecordService::higher);
        loaded = true;
        return all;
    }

    private void reload() {
        if (!databaseManager.isEnabled())
            return;
        try {
            loadAll();
        } catch (SQLException e) {
            System.err.println("[ItemRecords] load failed: " + e.getMessage());
        }
    }

    private void flush() {
        if (pending.isEmpty() || !databaseManager.isEnabled())
            return;
        // Seen before the records were read: read them first, so what isn't new isn't written
        if (!loaded)
            reload();
        List<Record> batch = new ArrayList<>();
        for (String name : new ArrayList<>(pending.keySet())) {
            Record r = pending.remove(name);
            Record best = (r == null) ? null : known.get(name);
            if (r != null && (best == null || best == r || best.quality <= r.quality))
                batch.add(r);
        }
        if (batch.isEmpty())
            return;
        try {
            databaseManager.executeOperation(adapter -> {
                dao.saveMany(adapter, batch);
                return null;
            });
        } catch (SQLException e) {
            // Put them back: the next flush tries again, and a higher one seen meanwhile wins
            for (Record r : batch)
                pending.merge(r.name, r, ItemRecordService::higher);
            System.err.println("[ItemRecords] write of " + batch.size() + " record(s) failed: " + e.getMessage());
        }
    }

    /** Lets the last new highs land before the database closes; called on shutdown. */
    public void flushWrites(long timeoutMs) {
        writer.execute(this::flush);
        writer.shutdown();
        try {
            if (!writer.awaitTermination(timeoutMs, TimeUnit.MILLISECONDS))
                System.out.println("[ItemRecords] shutdown: records still pending after " + timeoutMs + " ms");
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
    }

    static Record higher(Record a, Record b) {
        return b.quality > a.quality ? b : a;
    }
}

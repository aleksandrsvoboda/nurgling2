package nurgling.db.service;

import nurgling.db.DatabaseManager;
import nurgling.db.dao.StationQualityDao;
import nurgling.db.dao.StationQualityDao.Station;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.*;

/**
 * Inspected station qualities. Keeps every known station in memory for the Storage window's
 * Structures tab, writes an inspect as one upsert, and reads villagers' inspects every few minutes.
 */
public class StationQualityService {
    private static final long RELOAD_MS = 5 * 60_000;

    private final DatabaseManager databaseManager;
    private final StationQualityDao dao = new StationQualityDao();
    private final Map<String, Station> known = new ConcurrentHashMap<>();
    /** Changes made here and not yet written: a reload must not undo them. Empty = forgotten. */
    private final Map<String, java.util.Optional<Station>> unwritten = new ConcurrentHashMap<>();
    /** Bumped on every change, so views know to rebuild. */
    private volatile long version = 0;
    private final ScheduledExecutorService writer = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "Stations-Writer");
        t.setDaemon(true);
        return t;
    });

    public StationQualityService(DatabaseManager databaseManager) {
        this.databaseManager = databaseManager;
        writer.scheduleWithFixedDelay(this::reload, 0, RELOAD_MS, TimeUnit.MILLISECONDS);
    }

    /** An inspect of a station: shown at once, written in the background. */
    public void inspected(Station s) {
        known.put(s.hash, s);
        unwritten.put(s.hash, java.util.Optional.of(s));
        version++;
        writer.execute(() -> {
            try {
                databaseManager.executeOperation(adapter -> {
                    dao.upsert(adapter, s);
                    return null;
                });
            } catch (SQLException e) {
                System.err.println("[Stations] save failed: " + e.getMessage());
            }
            unwritten.remove(s.hash, java.util.Optional.of(s));
        });
    }

    public void forget(String hash) {
        known.remove(hash);
        unwritten.put(hash, java.util.Optional.empty());
        version++;
        writer.execute(() -> {
            try {
                databaseManager.executeOperation(adapter -> {
                    dao.delete(adapter, hash);
                    return null;
                });
            } catch (SQLException e) {
                System.err.println("[Stations] forget failed: " + e.getMessage());
            }
            unwritten.remove(hash, java.util.Optional.empty());
        });
    }

    /** Every known station. */
    public List<Station> all() {
        return new ArrayList<>(known.values());
    }

    public long version() {
        return version;
    }

    /** Read the database again, off the UI thread; the Storage window asks on every refresh. */
    public void reloadAsync() {
        writer.execute(this::reload);
    }

    private void reload() {
        if (!databaseManager.isEnabled())
            return;
        try {
            List<Station> all = databaseManager.executeOperation(dao::loadAll);
            Map<String, Station> fresh = new java.util.HashMap<>();
            for (Station s : all)
                fresh.put(s.hash, s);
            // Keep what was changed here but isn't in the database yet
            for (Map.Entry<String, java.util.Optional<Station>> e : unwritten.entrySet()) {
                if (e.getValue().isPresent())
                    fresh.put(e.getKey(), e.getValue().get());
                else
                    fresh.remove(e.getKey());
            }
            known.keySet().retainAll(fresh.keySet());
            known.putAll(fresh);
            version++;
        } catch (SQLException e) {
            System.err.println("[Stations] load failed: " + e.getMessage());
        }
    }

    /** Lets a pending inspect land before the database closes. */
    public void shutdown() {
        writer.shutdown();
        try {
            writer.awaitTermination(3, TimeUnit.SECONDS);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
    }
}

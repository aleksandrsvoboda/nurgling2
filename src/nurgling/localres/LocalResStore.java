package nurgling.localres;

import haven.Coord;
import nurgling.NConfig;
import nurgling.NCore;
import nurgling.db.dao.StationQualityDao;
import nurgling.db.service.StationQualityService;
import nurgling.tools.NFileUtils;
import nurgling.tools.StationCatalog;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * What inspecting and collecting localized resources taught this world: each node's quality, and a note on
 * where each node's timer came from (the server's own line, or the wiki's interval).
 *
 * <p>A quality goes to the database when one is connected, in {@code station_qualities}: its columns fit a
 * node exactly, and the Storage window only lists rows whose resource is a crafting station, so node rows
 * cost no migration and every client, old or new, ignores them there. With no database it goes to this
 * world's JSON file instead. Lookups read both, the database first.
 *
 * <p>Nodes are keyed on grid id plus the tile inside the grid, which is also how their timers and map
 * markers are placed. One store per world, shared by every session on it; lookups come from the UI thread
 * and from gob ticks on pool threads, so the indexes are immutable maps swapped whole.
 */
public final class LocalResStore {
    private static final ExecutorService WRITER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "LocalRes-Writer");
        t.setDaemon(true);
        return t;
    });
    /** Grid coords are stored in posres units; this many make one tile. */
    private static final int POSRES_PER_TILE = 1024;

    public static final class Reading {
        public final String hash;
        public final String res;
        public final double quality;
        public final long gridId;
        /** The gob's place inside its grid in posres units, as {@code station_qualities.coord} has it. */
        public final Coord coord;
        public final String by;
        public final long at;

        public Reading(String hash, String res, double quality, long gridId, Coord coord, String by, long at) {
            this.hash = hash;
            this.res = res;
            this.quality = quality;
            this.gridId = gridId;
            this.coord = coord;
            this.by = by;
            this.at = at;
        }

        JSONObject toJson() {
            JSONObject j = new JSONObject();
            j.put("hash", hash);
            j.put("res", res);
            j.put("quality", quality);
            j.put("gridId", gridId);
            j.put("cx", coord.x);
            j.put("cy", coord.y);
            if(by != null)
                j.put("by", by);
            j.put("at", at);
            return j;
        }

        static Reading fromJson(JSONObject j) {
            return new Reading(j.getString("hash"), j.getString("res"), j.getDouble("quality"), j.getLong("gridId"),
                Coord.of(j.getInt("cx"), j.getInt("cy")), j.optString("by", null), j.getLong("at"));
        }
    }

    /** Where a node's timer came from: the server's words, or the wiki's interval. Kept on this client only. */
    public static final class Note {
        public final String text;
        public final boolean fromGame;
        public final long at;

        public Note(String text, boolean fromGame, long at) {
            this.text = text;
            this.fromGame = fromGame;
            this.at = at;
        }
    }

    private final String path;
    private final Object saveLock = new Object();
    private final AtomicBoolean saveQueued = new AtomicBoolean(false);
    /** Readings kept in the file, by node key. */
    private final Map<String, Reading> local = new HashMap<>();
    private final Map<String, Note> notes = new HashMap<>();
    private volatile Map<String, Double> localIndex = Collections.emptyMap();
    private volatile Map<String, Double> dbIndex = Collections.emptyMap();
    private long dbIndexVersion = -1;
    private StationQualityService dbIndexOf = null;

    public LocalResStore(String path) {
        this.path = path;
        load();
    }

    public static String key(long gridId, int ox, int oy) {
        return gridId + "|" + ox + "|" + oy;
    }

    /** The tile inside the grid for a coord in posres units. */
    public static Coord tile(Coord posresCoord) {
        return Coord.of(Math.floorDiv(posresCoord.x, POSRES_PER_TILE), Math.floorDiv(posresCoord.y, POSRES_PER_TILE));
    }

    /** The shared quality table, or null when there is no database to write to. */
    static StationQualityService db() {
        if(!(Boolean) NConfig.get(NConfig.Key.ndbenable) || NCore.databaseManager == null)
            return null;
        return NCore.databaseManager.getStationQualityService();
    }

    /** Record an inspected quality: in the database when there is one, else in the file. */
    public void putQuality(Reading r) {
        StationQualityService db = db();
        if(db != null) {
            db.inspected(new StationQualityDao.Station(r.hash, r.res, r.quality, r.gridId, r.coord.toString(), r.by, r.at));
            return;
        }
        synchronized(this) {
            Coord t = tile(r.coord);
            local.put(key(r.gridId, t.x, t.y), r);
            rebuildLocalIndex();
        }
        scheduleSave();
    }

    /** The node's last known quality, or null. */
    public Double quality(long gridId, int ox, int oy) {
        String k = key(gridId, ox, oy);
        Double q = dbIndex().get(k);
        return (q != null) ? q : localIndex.get(k);
    }

    public boolean isEmpty() {
        return localIndex.isEmpty() && dbIndex().isEmpty();
    }

    private Map<String, Double> dbIndex() {
        StationQualityService db = db();
        if(db == null)
            return Collections.emptyMap();
        if(db != dbIndexOf || db.version() != dbIndexVersion) {
            synchronized(this) {
                long v = db.version();
                if(db != dbIndexOf || v != dbIndexVersion) {
                    Map<String, Double> idx = new HashMap<>();
                    for(StationQualityDao.Station s : db.all()) {
                        if(StationCatalog.isStation(s.res))
                            continue;
                        Coord c = parseCoord(s.coord);
                        if(c == null)
                            continue;
                        Coord t = tile(c);
                        idx.put(key(s.gridId, t.x, t.y), s.quality);
                    }
                    dbIndex = Collections.unmodifiableMap(idx);
                    dbIndexVersion = v;
                    dbIndexOf = db;
                }
            }
        }
        return dbIndex;
    }

    /** A {@link Coord#toString()} "(x, y)" back to a coord. */
    static Coord parseCoord(String s) {
        if(s == null)
            return null;
        String[] parts = s.replace("(", "").replace(")", "").replace(" ", "").split(",");
        if(parts.length != 2)
            return null;
        try {
            return Coord.of(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]));
        } catch(NumberFormatException e) {
            return null;
        }
    }

    private void rebuildLocalIndex() {
        Map<String, Double> idx = new HashMap<>();
        for(Map.Entry<String, Reading> e : local.entrySet())
            idx.put(e.getKey(), e.getValue().quality);
        localIndex = Collections.unmodifiableMap(idx);
    }

    public synchronized Note note(String timerId) {
        return notes.get(timerId);
    }

    public void putNote(String timerId, Note n) {
        synchronized(this) {
            notes.put(timerId, n);
        }
        scheduleSave();
    }

    // -------------------- File --------------------

    private void scheduleSave() {
        if(saveQueued.compareAndSet(false, true)) {
            WRITER.execute(() -> {
                saveQueued.set(false);
                save();
            });
        }
    }

    private void save() {
        synchronized(saveLock) {
            try {
                NFileUtils.writeAtomically(path, serialize());
            } catch(IOException e) {
                System.err.println("[LocalRes] could not save " + path + ": " + e.getMessage());
            }
        }
    }

    private synchronized String serialize() {
        JSONObject main = new JSONObject();
        main.put("version", 1);
        JSONArray q = new JSONArray();
        for(Reading r : local.values())
            q.put(r.toJson());
        main.put("qualities", q);
        JSONObject n = new JSONObject();
        for(Map.Entry<String, Note> e : notes.entrySet()) {
            JSONObject j = new JSONObject();
            j.put("text", e.getValue().text);
            j.put("game", e.getValue().fromGame);
            j.put("at", e.getValue().at);
            n.put(e.getKey(), j);
        }
        main.put("notes", n);
        return main.toString();
    }

    private void load() {
        String content = NFileUtils.readWithBackupFallback(path);
        if(content == null || content.isEmpty())
            return;
        synchronized(this) {
            try {
                JSONObject main = new JSONObject(content);
                JSONArray q = main.optJSONArray("qualities");
                if(q != null) {
                    for(int i = 0; i < q.length(); i++) {
                        Reading r = Reading.fromJson(q.getJSONObject(i));
                        Coord t = tile(r.coord);
                        local.put(key(r.gridId, t.x, t.y), r);
                    }
                }
                JSONObject n = main.optJSONObject("notes");
                if(n != null) {
                    for(String id : n.keySet()) {
                        JSONObject j = n.getJSONObject(id);
                        notes.put(id, new Note(j.getString("text"), j.optBoolean("game", false), j.optLong("at", 0)));
                    }
                }
            } catch(JSONException e) {
                System.err.println("[LocalRes] could not read " + path + ": " + e.getMessage());
            }
            rebuildLocalIndex();
        }
    }
}

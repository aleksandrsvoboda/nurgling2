package nurgling.minelevel;

import haven.MapFile;
import nurgling.tools.NFileUtils;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The mine level of every mine grid a character of this world has stood on.
 *
 * <p>Grid ids are permanent and every level has its own, so a grid id is all it takes to know the
 * level again after a relog. Levels are often only known relative to each other at first (a
 * character already deep in a mine when this was installed), so each grid belongs to a group and
 * has an offset in it: level = base(group) + offset. A group's base stays unknown until something
 * certain happens (leaving to the surface, arriving from it, or the player setting it), and then
 * every grid of the group is known at once. Walking keeps the level, a minehole goes one down, a
 * ladder one up; a relation between two groups joins them.
 *
 * <p>It also keeps {@link Link}s, one per minehole, ladder or cave trip: "this grid is directly
 * above that one". Every level shares one grid lattice, so a link lines up the map segments of the
 * two levels exactly; see {@link LevelLinks}.
 */
public class MineLevelStore {
    private static final ExecutorService WRITER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Mine-Level-Writer");
        t.setDaemon(true);
        return t;
    });

    /**
     * Grid {@code upper} is directly above grid {@code lower}, give or take a whole grid: the lower
     * grid sits at the upper grid's place plus ({@code sx}, {@code sy}) grids (0 unless the trip
     * crossed a grid border).
     */
    public static final class Link {
        public final long upper, lower;
        public final int sx, sy;
        public Link(long upper, long lower, int sx, int sy) {
            this.upper = upper; this.lower = lower; this.sx = sx; this.sy = sy;
        }
        List<Long> key() {return(Arrays.asList(upper, lower));}
    }

    static final class Entry {
        final long group;
        final int off;
        Entry(long group, int off) {this.group = group; this.off = off;}
    }

    private final String path;
    private final Executor writer;
    private final Random rnd = new Random();
    private final Map<Long, Entry> grids = new HashMap<>();
    private final Map<Long, Integer> bases = new HashMap<>();
    /** (upper grid, lower grid) -> link. */
    private final Map<List<Long>, Link> links = new HashMap<>();
    private volatile long revision = 0;

    private final Object saveLock = new Object();
    private final AtomicBoolean saveQueued = new AtomicBoolean(false);

    /* Map window: the level of each map segment, worked out off the UI thread from the grids. */
    private volatile Map<Long, Integer> segLevels = Collections.emptyMap();
    private volatile MapFile segFile = null;
    private volatile long segRev = -1;
    private volatile long segAt = 0;
    private volatile boolean segMissing = false;
    private final AtomicBoolean segBusy = new AtomicBoolean(false);
    private static final long SEG_RETRY_MS = 10000;

    public MineLevelStore(String path) {
        this(path, WRITER);
    }

    /** With the file writes run on {@code writer}; tests pass one that runs them in place. */
    MineLevelStore(String path, Executor writer) {
        this.path = path;
        this.writer = writer;
        if(path != null) {
            synchronized(this) {
                read(grids, bases, links);
            }
        }
    }

    /** Bumped on every change. */
    public long revision() {return(revision);}

    /** Whether this grid is a recorded mine grid. */
    public synchronized boolean has(long grid) {
        return(grids.containsKey(grid));
    }

    /** The grid's level, or null when it is unrecorded or only known relative to others. */
    public synchronized Integer level(long grid) {
        Entry e = grids.get(grid);
        if(e == null)
            return(null);
        Integer base = bases.get(e.group);
        return((base == null) ? null : base + e.off);
    }

    /**
     * The least the grid's level can be: its level when known, otherwise how far it is below the
     * shallowest grid of its group, plus one, since every mine level is at least 1. 0 when unrecorded.
     */
    public synchronized int minLevel(long grid) {
        Entry e = grids.get(grid);
        if(e == null)
            return(0);
        Integer base = bases.get(e.group);
        if(base != null)
            return(base + e.off);
        int min = e.off;
        for(Entry o : grids.values()) {
            if(o.group == e.group)
                min = Math.min(min, o.off);
        }
        return(e.off - min + 1);
    }

    /** Record a mine grid whose level is not known yet; a no-op when it is already recorded. */
    public synchronized void begin(long grid) {
        if(grids.containsKey(grid))
            return;
        grids.put(grid, new Entry(rnd.nextLong(), 0));
        changed();
    }

    /** Record that {@code to} is {@code delta} levels below {@code from} (0 = walked, -1 = climbed). */
    public synchronized void relate(long from, long to, int delta) {
        begin(from);
        Entry ef = grids.get(from);
        Entry et = grids.get(to);
        int want = ef.off + delta;
        if(et == null) {
            grids.put(to, new Entry(ef.group, want));
        } else if(et.group == ef.group) {
            if(et.off == want)
                return;
            System.out.printf("[MineLevel] grid %x moved from offset %d to %d in its group%n", to, et.off, want);
            grids.put(to, new Entry(ef.group, want));
        } else {
            int shift = want - et.off;
            Integer bf = bases.get(ef.group), bt = bases.remove(et.group);
            for(Map.Entry<Long, Entry> g : grids.entrySet()) {
                Entry o = g.getValue();
                if(o.group == et.group)
                    g.setValue(new Entry(ef.group, o.off + shift));
            }
            if(bt != null) {
                int implied = bt - shift;
                if(bf == null)
                    bases.put(ef.group, implied);
                else if(bf != implied)
                    System.out.printf("[MineLevel] joined groups disagree: base %d vs %d; keeping %d%n", bf, implied, bf);
            }
        }
        changed();
    }

    /** Record for certain that this grid is on {@code level}; the rest of its group follows. */
    public synchronized void anchor(long grid, int level) {
        begin(grid);
        Entry e = grids.get(grid);
        int base = level - e.off;
        Integer old = bases.get(e.group);
        if((old != null) && (old == base))
            return;
        if(old != null)
            System.out.printf("[MineLevel] grid %x set to level %d, its group said %d%n", grid, level, old + e.off);
        bases.put(e.group, base);
        changed();
    }

    /** Record that {@code upper} is directly above {@code lower}; see {@link Link}. */
    public synchronized void link(long upper, long lower, int sx, int sy) {
        Link l = new Link(upper, lower, sx, sy);
        Link old = links.put(l.key(), l);
        if((old != null) && (old.sx == sx) && (old.sy == sy))
            return;
        if(old != null)
            System.out.printf("[MineLevel] link %x over %x moved from (%d, %d) to (%d, %d)%n", upper, lower, old.sx, old.sy, sx, sy);
        changed();
    }

    public synchronized List<Link> links() {
        return(new ArrayList<>(links.values()));
    }

    // -------------------- Map segments --------------------

    /**
     * The level of a map segment, from the known levels of the grids recorded in it; null when none
     * is known (yet). The lookup goes through the map file's grid index, which reads from disk, so
     * it runs on the writer thread and this returns what the last run found. It runs again when
     * the levels change, or a little later when the map file did not have some grid yet.
     */
    public Integer segmentLevel(MapFile file, long seg) {
        Map<Long, Integer> cur = segLevels;
        Integer l = cur.get(seg);
        long rev = revision;
        /* Grids the map file has not saved yet are looked up again a little later. */
        boolean stale = (segFile != file) || (segRev != rev) ||
            (segMissing && (System.currentTimeMillis() - segAt > SEG_RETRY_MS));
        if(stale && segBusy.compareAndSet(false, true)) {
            Map<Long, Integer> known = new HashMap<>();
            synchronized(this) {
                for(Map.Entry<Long, Entry> g : grids.entrySet()) {
                    Integer base = bases.get(g.getValue().group);
                    if(base != null)
                        known.put(g.getKey(), base + g.getValue().off);
                }
            }
            writer.execute(() -> {
                try {
                    Map<Long, Integer> res = new HashMap<>();
                    boolean missing = false;
                    /* gridinfo reads from disk on a miss, and only under the map file's lock. */
                    file.lock.readLock().lock();
                    try {
                        for(Map.Entry<Long, Integer> g : known.entrySet()) {
                            MapFile.GridInfo info = file.gridinfo.get(g.getKey());
                            if(info != null)
                                res.putIfAbsent(info.seg, g.getValue());
                            else
                                missing = true;
                        }
                    } finally {
                        file.lock.readLock().unlock();
                    }
                    segLevels = res;
                    segFile = file;
                    segRev = rev;
                    segMissing = missing;
                    segAt = System.currentTimeMillis();
                } finally {
                    segBusy.set(false);
                }
            });
        }
        return((segFile == file) ? l : null);
    }

    private volatile LevelLinks linkView = null;
    private volatile MapFile linkFile = null;
    private volatile long linkRev = -1;
    private volatile long linkAt = 0;
    private volatile boolean linkMissing = false;
    private final AtomicBoolean linkBusy = new AtomicBoolean(false);

    /**
     * How the map segments of the levels line up, from the recorded links; null until worked out.
     * Like {@link #segmentLevel} it runs on the writer thread and returns the last result.
     */
    public LevelLinks levelLinks(MapFile file) {
        long rev = revision;
        boolean stale = (linkFile != file) || (linkRev != rev) ||
            (linkMissing && (System.currentTimeMillis() - linkAt > SEG_RETRY_MS));
        if(stale && linkBusy.compareAndSet(false, true)) {
            List<LevelLinks.Edge> pending = new ArrayList<>();
            synchronized(this) {
                for(Link l : links.values()) {
                    Integer low = level(l.lower);
                    /* A grid that is not a recorded mine grid, above a mine, is the surface. */
                    Integer up = !grids.containsKey(l.upper) ? Integer.valueOf(0) : level(l.upper);
                    pending.add(new LevelLinks.Edge(l, up, low));
                }
            }
            writer.execute(() -> {
                try {
                    boolean missing = false;
                    List<LevelLinks.Edge> res = new ArrayList<>();
                    file.lock.readLock().lock();
                    try {
                        for(LevelLinks.Edge e : pending) {
                            MapFile.GridInfo up = file.gridinfo.get(e.link.upper);
                            MapFile.GridInfo low = file.gridinfo.get(e.link.lower);
                            if((up == null) || (low == null))
                                missing = true;
                            else
                                res.add(e.placed(up.seg, up.sc, low.seg, low.sc));
                        }
                    } finally {
                        file.lock.readLock().unlock();
                    }
                    linkView = new LevelLinks(res);
                    linkFile = file;
                    linkRev = rev;
                    linkMissing = missing;
                    linkAt = System.currentTimeMillis();
                } finally {
                    linkBusy.set(false);
                }
            });
        }
        return((linkFile == file) ? linkView : null);
    }

    // -------------------- Persistence --------------------

    private void changed() {
        revision++;
        if((path != null) && saveQueued.compareAndSet(false, true)) {
            writer.execute(() -> {
                /* Cleared before writing, so a change made during the write queues the next one. */
                saveQueued.set(false);
                save();
            });
        }
    }

    /** Write the file now; used on shutdown. */
    public void flush() {
        save();
    }

    /**
     * Merges in what another client process wrote since (grids this one has not seen, with their
     * groups), so two clients on one world do not drop each other's grids, then writes the file.
     */
    private void save() {
        if(path == null)
            return;
        synchronized(saveLock) {
            Map<Long, Entry> dg = new HashMap<>();
            Map<Long, Integer> db = new HashMap<>();
            Map<List<Long>, Link> dl = new HashMap<>();
            read(dg, db, dl);
            String out;
            synchronized(this) {
                boolean merged = false;
                for(Map.Entry<Long, Entry> g : dg.entrySet()) {
                    if(grids.containsKey(g.getKey()))
                        continue;
                    long group = g.getValue().group;
                    grids.put(g.getKey(), g.getValue());
                    Integer base = db.get(group);
                    if((base != null) && !bases.containsKey(group))
                        bases.put(group, base);
                    merged = true;
                }
                for(Map.Entry<List<Long>, Link> l : dl.entrySet()) {
                    if(links.putIfAbsent(l.getKey(), l.getValue()) == null)
                        merged = true;
                }
                if(merged)
                    revision++;
                out = serialize();
            }
            try {
                NFileUtils.writeAtomically(path, out);
            } catch(IOException e) {
                System.err.println("[MineLevel] could not save " + path + ": " + e.getMessage());
            }
        }
    }

    private String serialize() {
        JSONObject jg = new JSONObject();
        for(Map.Entry<Long, Entry> g : grids.entrySet())
            jg.put(Long.toString(g.getKey()), new JSONArray().put(g.getValue().group).put(g.getValue().off));
        JSONObject jb = new JSONObject();
        for(Map.Entry<Long, Integer> b : bases.entrySet())
            jb.put(Long.toString(b.getKey()), b.getValue());
        JSONArray jl = new JSONArray();
        for(Link l : links.values())
            jl.put(new JSONArray().put(l.upper).put(l.lower).put(l.sx).put(l.sy));
        JSONObject main = new JSONObject();
        main.put("version", 1);
        main.put("grids", jg);
        main.put("bases", jb);
        main.put("links", jl);
        return(main.toString());
    }

    private void read(Map<Long, Entry> grids, Map<Long, Integer> bases, Map<List<Long>, Link> links) {
        String content = NFileUtils.readWithBackupFallback(path);
        if((content == null) || content.isEmpty())
            return;
        try {
            JSONObject main = new JSONObject(content);
            JSONObject jg = main.optJSONObject("grids");
            if(jg != null) {
                for(String k : jg.keySet()) {
                    JSONArray a = jg.getJSONArray(k);
                    grids.put(Long.parseLong(k), new Entry(a.getLong(0), a.getInt(1)));
                }
            }
            JSONObject jb = main.optJSONObject("bases");
            if(jb != null) {
                for(String k : jb.keySet())
                    bases.put(Long.parseLong(k), jb.getInt(k));
            }
            JSONArray jl = main.optJSONArray("links");
            if(jl != null) {
                for(int i = 0; i < jl.length(); i++) {
                    JSONArray a = jl.getJSONArray(i);
                    Link l = new Link(a.getLong(0), a.getLong(1), a.getInt(2), a.getInt(3));
                    links.put(l.key(), l);
                }
            }
        } catch(JSONException | NumberFormatException e) {
            System.err.println("[MineLevel] could not read " + path + ": " + e.getMessage());
        }
    }
}

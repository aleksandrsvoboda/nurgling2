/*
 *  This file is part of the Haven & Hearth game client.
 *  Copyright (C) 2009 Fredrik Tolf <fredrik@dolda2000.com>, and
 *                     Björn Johannessen <johannessen.bjorn@gmail.com>
 *
 *  Redistribution and/or modification of this file is subject to the
 *  terms of the GNU Lesser General Public License, version 3, as
 *  published by the Free Software Foundation.
 *
 *  This program is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  Other parts of this source tree adhere to other copying
 *  rights. Please see the file `COPYING' in the root directory of the
 *  source tree for details.
 *
 *  A copy the GNU Lesser General Public License is distributed along
 *  with the source tree of which this file is a part in the file
 *  `doc/LPGL-3'. If it is missing for any reason, please see the Free
 *  Software Foundation's website at <http://www.fsf.org/>, or write
 *  to the Free Software Foundation, Inc., 59 Temple Place, Suite 330,
 *  Boston, MA 02111-1307 USA
 */

package haven;

import java.io.*;
import java.nio.charset.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.*;
import java.lang.ref.*;
import java.util.stream.*;

import haven.render.*;
import nurgling.*;
import nurgling.areas.*;
import nurgling.overlays.map.*;
import nurgling.tools.NFileUtils;
import nurgling.profiles.ConfigFactory;
import nurgling.tasks.GridsFilled;
import nurgling.tasks.NTask;
import org.json.*;

/* XXX: This whole file is a bit of a mess and could use a bit of a
 * rewrite some rainy day. Synchronization especially is quite hairy. */
public class MCache implements MapSource {
    public static final Coord2d tilesz = Coord2d.of(11, 11);
    public static final Coord2d tilehsz = Coord2d.of(5.5, 5.5);
    public static final Coord2d tileqsz = Coord2d.of(2.75, 2.75);
    public static final Coord2d tilehqsz = Coord2d.of(1.375, 1.375);
    public static final Coord2d dtilepfsz = Coord2d.of(2.75, 2.75);
    public static final Coord tilesz2 = tilesz.round(); /* XXX: Remove me in due time. */
    public static final Coord cmaps = Coord.of(100, 100);
    public static final Coord cutsz = Coord.of(25, 25);
    public static final Coord cutn = cmaps.div(cutsz);

	public final static int customolssize = 10;
    private final Object setmon = new Object();
    @SuppressWarnings("unchecked")
    public Indir<Resource>[] sets = new Indir[16];
    @SuppressWarnings("unchecked")
    private Reference<Tileset>[] csets = new Reference[16];
    @SuppressWarnings("unchecked")
    private Reference<Tiler>[] tiles = new Reference[16];
    private final Waitable.Queue gridwait = new Waitable.Queue();
    Map<Coord, Request> req = new HashMap<Coord, Request>();
    public Map<Coord, Grid> grids = new HashMap<Coord, Grid>();
    public final HashMap<Integer, NArea> areas = new HashMap<>();
    Session sess;
    Set<LocalOverlay> ols = new HashSet<>();
    public volatile int olseq = 0, chseq = 0;
    /* nurgling: whether this session keeps terrain meshes. A session in
     * the background is never drawn, so it keeps none: its MapView's
     * grids let go of their cuts, it frees what was built (dropmeshes),
     * and heights come from the grids' height maps instead of the mesh
     * surfaces. The mesh surfaces only refine how things are drawn;
     * bots read tiles, the height map and 2D positions. */
    private volatile boolean meshes = true;
    Map<Integer, Defrag> fragbufs = new TreeMap<Integer, Defrag>();

    /**
     * Get the appropriate areas path based on current profile context
     */
    public String getAreasPath() {
        try {
            // Try to get the current genus from NGameUI if available
            String genus = getCurrentGenus();

            if (genus != null && !genus.isEmpty()) {
                // Always use the profile-specific path, whether it exists or not
                // This ensures new worlds don't inherit global areas
                return ConfigFactory.getConfig(genus).getAreasPath();
            }
        } catch (Exception e) {
            // If there's any issue getting the genus, fall back to global config for compatibility
        }

        // Fallback to global configuration only when genus is not available
        return NConfig.getGlobalInstance().getAreasPath();
    }

    /**
     * Get the current genus from the game context if available
     */
    private String getCurrentGenus() {
        try {
            // Use NUtils to get the current game UI
            NGameUI ngui = nurgling.NUtils.getGameUI();
            if (ngui != null) {
                return ngui.getGenus();
            }
        } catch (Exception e) {
            // Ignore exceptions and fall back to null
        }
        return null;
    }

	public boolean areasLoaded = false;

	// Per-session area-save dirty tracking. Lives here (on the per-session
	// MCache), NOT on the genus-shared NConfig, so that two same-world sessions
	// in one client don't share - and clobber - each other's save trigger.
	// Each session persists its own edited areas map.
	public volatile boolean isAreasUpd = false;
	public volatile long lastAreasChangeTime = 0;
	private static final long AREAS_DEBOUNCE_MS = 3000; // 3s debounce, batches rapid edits

	// File mode only: mtime of the shared per-genus areas file at last load/save.
	// Used to detect edits another in-process session wrote to the same file so
	// this session can self-reload (DB mode uses the sync worker instead).
	public volatile long areasFileMtime = 0;

	public void markAreasDirty() {
		this.isAreasUpd = true;
		this.lastAreasChangeTime = System.currentTimeMillis();
	}

	public void clearAreasDirty() {
		this.isAreasUpd = false;
		this.lastAreasChangeTime = 0;
	}

	/** True when areas changed locally AND the debounce window has elapsed. */
	public boolean isAreasUpdated() {
		if (isAreasUpd && lastAreasChangeTime > 0) {
			return System.currentTimeMillis() - lastAreasChangeTime >= AREAS_DEBOUNCE_MS;
		}
		return false;
	}

	void init()
	{
		// Delay areas loading until genus is available
	}

	public void loadAreasIfNeeded() {
		if (areasLoaded) return;

		// Clear locally deleted areas when reloading areas
		if (nurgling.NUtils.getGameUI() != null && nurgling.NUtils.getGameUI().map != null) {
			((nurgling.NMapView)nurgling.NUtils.getGameUI().map).clearLocallyDeletedAreas();
		}

		// In DB mode the AreaService owns the bulk load: its first sync tick
		// fires loadAreas + onFullSync on the sync worker thread. Loading here
		// would race against that tick on a different thread.
		if ((Boolean) nurgling.NConfig.get(nurgling.NConfig.Key.ndbenable)) {
			areasLoaded = true;
			return;
		}

		// DB not enabled - load from file (legacy support)
		String areasPath = getAreasPath();
		try { areasFileMtime = new java.io.File(areasPath).lastModified(); }
		catch (Exception e) { areasFileMtime = 0; }

		String content = NFileUtils.readWithBackupFallback(areasPath);
		if (content != null && !content.isEmpty())
		{
			try {
				JSONObject main = new JSONObject(content);
				JSONArray array = (JSONArray) main.get("areas");
				for (int i = 0; i < array.length(); i++)
				{
					NArea a = new NArea((JSONObject) array.get(i));
					areas.put(a.id, a);
				}
				System.out.println("Loaded " + areas.size() + " areas from file");
			} catch (org.json.JSONException e) {
				System.err.println("[MCache] Failed to parse areas file (corrupt JSON): " + e.getMessage());
			}
		}
		areasLoaded = true;
	}

    public static class LoadingMap extends Loading {
	public final Coord gc;
	private transient final MCache map;

	public LoadingMap(MCache map, Coord gc) {
	    super("Waiting for map data...");
	    this.gc = gc;
	    this.map = map;
	}

	public void waitfor(Runnable callback, Consumer<Waitable.Waiting> reg) {
	    synchronized(map.grids) {
		if(map.grids.containsKey(gc)) {
		    reg.accept(Waitable.Waiting.dummy);
		    callback.run();
		} else {
		    reg.accept(new Waitable.Checker(callback) {
			    protected Object monitor() {return(map.grids);}
			    double st = Utils.rtime();
			    protected boolean check() {
				if((Utils.rtime() - st > 5)) {
				    st = Utils.rtime();
				    return(true);
				}
				return(map.grids.containsKey(gc));
			    }
			    protected Waitable.Waiting add() {return(map.gridwait.add(this));}
			}.addi());
		}
	    }
	}
    }

    private static class Request {
	private long lastreq = 0;
	private int reqs = 0;
    }

    public static interface ZSurface {
	public default double getz(Coord tc) {
	    return(getz(tc.mul(tilesz)));
	}

	/* nurgling: tile height without a Coord, for surfaces that can
	 * (see Tiler.MapZSurface); others take the Coord path. */
	public default double getz(int tx, int ty) {
	    return(getz(Coord.of(tx, ty)));
	}

	public default double getz(Coord2d pc) {
	    double tw = tilesz.x, th = tilesz.y;
	    int ux = Utils.floordiv(pc.x, tw), uy = Utils.floordiv(pc.y, th);
	    double sx = (pc.x - (ux * tw)) / tw, ix = 1.0 - sx;
	    double sy = (pc.y - (uy * th)) / th, iy = 1.0 - sy;
	    try {
		return((iy * ((ix * getz(ux, uy    )) + (sx * getz(ux + 1, uy    )))) +
		       (sy * ((ix * getz(ux, uy + 1)) + (sx * getz(ux + 1, uy + 1)))));
	    } catch(ArrayIndexOutOfBoundsException e) {
		Debug.dump(pc, Coord.of(ux, uy), sx, sy);
		throw(e);
	    }
	}

	public default Coord3f getnorm(Coord2d pc) {
	    return(getnormt(pc));
	}

	public default Coord3f getnormt(Coord2d pc) {
	    double tw = tilesz.x, th = tilesz.y;
	    Coord ul = Coord.of(Utils.floordiv(pc.x, tw), Utils.floordiv(pc.y, th));
	    double sx = (pc.x - (ul.x * tw)) / tw, ix = 1.0 - sx;
	    double sy = (pc.y - (ul.y * th)) / th, iy = 1.0 - sy;
	    double z0 = getz(ul), z1 = getz(ul.add(1, 0)), z2 = getz(ul.add(1, 1)), z3 = getz(ul.add(0, 1));
	    double nx = ((z1 * iy) + (z2 * sy)) - ((z0 * iy) + (z3 * sy));
	    double ny = ((z3 * iy) + (z2 * sy)) - ((z0 * iy) + (z1 * sy));
	    return(Coord3f.of((float)tw, 0, (float)nx).cmul(0, (float)th, (float)ny).norm());
	}

	public default Coord3f getnormp(Coord2d pc) {
	    double D = 0.01;
	    Coord2d tul = pc.sub(pc.mod(tilesz)), tbr = tul.add(tilesz);
	    double l = Math.max(pc.x - D, tul.x), u = Math.max(pc.y - D, tul.y);
	    double r = Math.min(pc.x + D, tbr.x), b = Math.min(pc.y + D, tbr.y);
	    double z0 = getz(Coord2d.of(pc.x, u));
	    double z1 = getz(Coord2d.of(r, pc.y));
	    double z2 = getz(Coord2d.of(pc.x, b));
	    double z3 = getz(Coord2d.of(l, pc.y));
	    return(Coord3f.of((float)(r - l), 0, (float)(z1 - z3)).cmul(0, (float)(b - u), (float)(z2 - z0)).norm());
	}
    }

    public static class SurfaceID {
	public final SurfaceID parent;

	public SurfaceID(SurfaceID parent) {
	    this.parent = parent;
	}

	public boolean hasparent(SurfaceID p) {
	    for(SurfaceID id = this; id != null; id = id.parent) {
		if(id == p)
		    return(true);
	    }
	    return(false);
	}

	public static final SurfaceID map = new SurfaceID(null);
	public static final SurfaceID trn = new SurfaceID(map);
    }

    public final Gob.Placer mapplace = new Gob.DefaultPlace(this, SurfaceID.map);
    public final Gob.Placer trnplace = new Gob.DefaultPlace(this, SurfaceID.trn);

    public static interface OverlayInfo {
	public Collection<String> tags();
	public Material mat();
	public default Material omat() {return(null);}
    }

    @Resource.LayerName("overlay")
    public static class ResOverlay extends Resource.Layer implements OverlayInfo {
	public final Collection<String> tags;
	private final int matid, omatid;

	public ResOverlay(Resource res, Message buf) {
	    res.super();
	    int ver = buf.uint8();
	    if(ver == 1) {
		int matid = 0, omatid = -1;
		Collection<String> tags = Collections.emptyList();
		Object[] data = buf.list(resmapper());
		for(Object argp : data) {
		    Object[] arg = (Object[])argp;
		    switch((String)arg[0]) {
		    case "tags": {
			ArrayList<String> tbuf = new ArrayList<>();
			for(int i = 1; i < arg.length; i++)
			    tbuf.add(((String)arg[i]).intern());
			tbuf.trimToSize();
			tags = tbuf;
			break;
		    }
		    case "mat": {
			matid = Utils.iv(arg[1]);
			break;
		    }
		    case "omat": {
			omatid = Utils.iv(arg[1]);
			break;
		    }
		    }
		}
		this.matid = matid;
		this.omatid = omatid;
		this.tags = tags;
	    } else {
		throw(new Resource.UnknownFormatException(res, "overlay version", ver));
	    }
	}

	public void init() {
	}

	public Collection<String> tags() {
	    return(tags);
	}

	public Material mat() {
	    return(getres().flayer(Material.Res.class, matid).get());
	}
	public Material omat() {
	    if(omatid < 0)
		return(null);
	    return(getres().flayer(Material.Res.class, omatid).get());
	}

	public String toString() {
	    return(String.format("#<res-overlay %s %d>", getres().name, matid));
	}
    }

    public static interface LocalOverlay {
	public OverlayInfo id();
	public void fill(Area a, boolean[] buf);
	public default boolean filter(Area a) {return(false);}
	public default void tick() {}
    }

    public void add(LocalOverlay ol) {
	ols.add(ol);
	olseq++;
    }

    public void remove(LocalOverlay ol) {
	ols.remove(ol);
	olseq++;
    }

    public class RectOverlay implements LocalOverlay {
	public final OverlayInfo id;
	public Area a;

	public RectOverlay(OverlayInfo id, Area a) {
	    this.id = id;
	    this.a = a;
	}

	public OverlayInfo id() {return(id);}

	public boolean filter(Area b) {
	    return(b.overlap(a) == null);
	}

	public void fill(Area b, boolean[] buf) {
	    Area ol = a.overlap(b);
	    if(ol != null) {
		for(Coord lc : ol)
		    buf[b.ri(lc)] = true;
	    }
	}

	public void update(Area a) {
	    if(!a.equals(this.a)) {
		this.a = a;
		olseq++;
	    }
	}
    }

    @Deprecated
    public class Overlay extends RectOverlay {
	public Overlay(Area a, OverlayInfo id) {
	    super(id, a);
	    ols.add(this);
	    olseq++;
	}

	public void destroy() {
	    ols.remove(this);
	    olseq++;
	}
    }

    private void cktileid(int id) {
	if(id >= sets.length) {
	    synchronized(setmon) {
		if(id >= sets.length) {
		    sets  = Utils.extend(sets,  Integer.highestOneBit(id) * 2);
		    csets = Utils.extend(csets, Integer.highestOneBit(id) * 2);
		    tiles = Utils.extend(tiles, Integer.highestOneBit(id) * 2);
		}
	    }
	}
    }

    public class Grid implements MapSource {
	public final Coord gc, ul;
	public final int tiles[] = new int[cmaps.x * cmaps.y];
	public final float z[] = new float[cmaps.x * cmaps.y];
	public Indir<Resource>[] ols;
	public boolean ol[][];
	public long id;
	public int seq = -1;
	public boolean removed = false;
	public final Cut[] cuts;

	public abstract class Deferred<T> implements Disposable {
	    private Defer.Future<T> def;
	    private T val;
	    private boolean inited = false;

		public boolean isReady()
		{
			return val!=null || (val == null && def!=null && def.done());
		}

	    public T get() {
		T ret = this.val;
		if((ret == null) || (this.def != null)) {
		    synchronized(this) {
			if(!inited) {
			    rebuild();
			    inited = true;
			}
			ret = this.val;
			if((ret == null) && (this.def == null)) {
			    /* Grid has been disposed, so wait for new one to arrive. */
			    throw(new LoadingMap(MCache.this, gc));
			}
			if((ret == null) || ((this.def != null) && this.def.done())) {
			    T prev = ret;
			    update(ret = this.def.get());
			    this.def = null;
			    if(prev != null)
				retire(prev);
			}
		    }
		}
		return(ret);
	    }

	    protected void update(T val) {
		this.val = val;
	    }

	    /* nurgling: called with the value a rebuild replaced. */
	    protected void retire(T prev) {
		if(prev instanceof Disposable)
		    ((Disposable)prev).dispose();
	    }

	    public T cur() {
		return(this.val);
	    }

	    /* nurgling: whether anything is built or being built. */
	    synchronized boolean held() {
		return((this.val != null) || (this.def != null));
	    }

	    /* nurgling: forgets the built value, which goes the way a
	     * rebuild's replaced value would (retire); the next get()
	     * builds it again. */
	    public void drop() {
		T prev;
		synchronized(this) {
		    if(this.def != null) {
			this.def.cancel();
			this.def = null;
		    }
		    prev = this.val;
		    this.val = null;
		    this.inited = false;
		}
		if(prev != null)
		    retire(prev);
	    }

	    public void rebuild() {
		synchronized(this) {
		    Defer.Future<T> prev = this.def;
		    this.def = Defer.later(new Defer.Callable<T>() {
			    public T call() {return(build());}
			    public String toString() {return(message());}
			});
		    if(prev != null)
			prev.cancel();
		}
	    }

	    public void dispose() {
		synchronized(this) {
		    inited = true;
		    if(this.def != null) {
			this.def.cancel();
			this.def = null;
		    }
		    if(this.val != null) {
			if(this.val instanceof Disposable)
			    ((Disposable)this.val).dispose();
			this.val = null;
		    }
		}
	    }

	    protected abstract T build();
	    protected abstract String message();
	}

	public class Cut {
	    public final Coord cc;
	    public final Deferred<MapMesh> mesh;
	    public final Deferred<Flavobjs> fo;
	    public final Map<OverlayInfo, RenderTree.Node> ols = new HashMap<>();
	    public final Map<OverlayInfo, RenderTree.Node> olols = new HashMap<>();

		public final Map<Integer, RenderTree.Node> nols = new HashMap<>();
		public final Map<Integer, RenderTree.Node> nedgs = new HashMap<>();
	    /* nurgling: overlay meshes are invalidated per cut. Bumped when this
	     * cut's terrain mesh is replaced (its overlays reference the old
	     * mesh's vertices); the ol and nol maps each remember the mesh
	     * version and global overlay sequence they were built against.
	     * Upstream reset the whole grid instead, so any cut rebuild redid
	     * every overlay in all of the grid's cuts inside the frame. */
	    volatile int meshver = 0;
	    int olmv = -1, olgseq = -1, nolmv = -1, nolgseq = -1;

	    /* nurgling: overlay meshes are built on Defer threads instead of
	     * inside the frame. Until a rebuild lands, the grid keeps showing
	     * the old node, so replaced nodes are retired rather than
	     * disposed, and disposed once their replacement is handed out.
	     * Old terrain meshes are kept alive while retired overlay nodes
	     * may still reference their vertices. Keys are OverlayInfo (ols)
	     * or Integer (nols). Guarded by the Cut's monitor. */
	    private final Map<Object, Defer.Future<RenderTree.Node[]>> olbuild = new HashMap<>();
	    private final Map<Object, List<RenderTree.Node>> retired = new HashMap<>();
	    private final List<MapMesh> oldmeshes = new ArrayList<>();

	    private void retire(Object key, RenderTree.Node... nodes) {
		for(RenderTree.Node n : nodes) {
		    if(n != null)
			retired.computeIfAbsent(key, k -> new ArrayList<>()).add(n);
		}
	    }

	    private void cancelbuild(Object key) {
		Defer.Future<RenderTree.Node[]> f = olbuild.remove(key);
		if(f != null)
		    f.cancel();
	    }

	    /* The node for key is being replaced right now; free what it replaces. */
	    private void consume(Object key) {
		List<RenderTree.Node> old = retired.remove(key);
		if(old != null) {
		    for(RenderTree.Node n : old) {
			if(n instanceof Disposable)
			    ((Disposable)n).dispose();
		    }
		}
		sweepmeshes();
	    }

	    private void sweepmeshes() {
		if(retired.isEmpty() && !oldmeshes.isEmpty()) {
		    for(MapMesh m : oldmeshes)
			m.dispose();
		    oldmeshes.clear();
		}
	    }

	    synchronized void retiremesh(MapMesh prev) {
		/* Overlay nodes built on prev stay in ols/nols until the
		 * getters notice meshver changed; keep it until they're gone. */
		if(ols.isEmpty() && olols.isEmpty() && nols.isEmpty() && nedgs.isEmpty() && retired.isEmpty() && olbuild.isEmpty())
		    prev.dispose();
		else
		    oldmeshes.add(prev);
	    }

	    /* Returns the finished build for key, starting it if needed;
	     * throws Loading while it runs. */
	    private RenderTree.Node[] build(Object key, Defer.Callable<RenderTree.Node[]> task) {
		Defer.Future<RenderTree.Node[]> f = olbuild.get(key);
		if(f == null)
		    olbuild.put(key, f = Defer.later(task));
		RenderTree.Node[] ret = f.get();
		olbuild.remove(key);
		return(ret);
	    }

	    private void clearols() {
		for(OverlayInfo id : ols.keySet())
		    retire(id, ols.get(id), olols.get(id));
		ols.clear();
		olols.clear();
		for(Object key : new ArrayList<>(olbuild.keySet())) {
		    if(key instanceof OverlayInfo)
			cancelbuild(key);
		}
	    }

	    private void clearnols(Integer only) {
		if(only == null) {
		    for(Integer id : nols.keySet())
			retire(id, nols.get(id), nedgs.get(id));
		    nols.clear();
		    nedgs.clear();
		    for(Object key : new ArrayList<>(olbuild.keySet())) {
			if(key instanceof Integer)
			    cancelbuild(key);
		    }
		} else {
		    retire(only, nols.remove(only), nedgs.remove(only));
		    cancelbuild(only);
		}
	    }

	    public Cut(Coord cc) {
		this.cc = cc;
		this.mesh = new Deferred<MapMesh>() {
			public MapMesh build() {
			    Random rnd = new Random(id);
			    rnd.setSeed(rnd.nextInt() ^ cc.x);
			    rnd.setSeed(rnd.nextInt() ^ cc.y);
			    return(MapMesh.build(MCache.this, rnd, ul.add(cc.mul(cutsz)), cutsz));
			}
			public void update(MapMesh mesh) {
			    super.update(mesh);
			    meshver++;
			}
			protected void retire(MapMesh prev) {
			    retiremesh(prev);
			}
			public String message() {
			    return("Building map...");
			}
		    };
		this.fo = new Deferred<Flavobjs>() {
			public Flavobjs build() {
			    return(makeflavor(cc));
			}
			public String message() {
			    return("Flavoring map...");
			}
		    };
	    }

	    public void invalidate() {
		mesh.rebuild();
		fo.rebuild();
	    }

	    public void dispose() {
		synchronized(this) {
		    freenodes();
		}
		/* Outside the Cut's monitor: a mesh swap takes the Deferred's
		 * monitor and then this Cut's (retiremesh), so taking them in
		 * the other order here could deadlock. */
		mesh.dispose();
		fo.dispose();
	    }

	    /* nurgling: whether this cut holds anything built for drawing. */
	    boolean holds() {
		synchronized(this) {
		    if(!olbuild.isEmpty() || !retired.isEmpty() || !oldmeshes.isEmpty() || !ols.isEmpty() ||
		       !olols.isEmpty() || !nols.isEmpty() || !nedgs.isEmpty())
			return(true);
		}
		return(mesh.held() || fo.held());
	    }

	    /* nurgling: frees everything built for drawing this cut - the
	     * terrain mesh, its flavor objects and overlay nodes - and
	     * leaves the cut able to build them again when next asked. */
	    void drop() {
		synchronized(this) {
		    freenodes();
		    olmv = olgseq = nolmv = nolgseq = -1;
		}
		/* Outside the Cut's monitor, as in dispose(). */
		mesh.drop();
		fo.drop();
	    }

	    /* Guarded by the Cut's monitor. */
	    private void freenodes() {
		    for(Defer.Future<RenderTree.Node[]> f : olbuild.values())
			f.cancel();
		    olbuild.clear();
		    for(List<RenderTree.Node> l : retired.values()) {
			for(RenderTree.Node n : l) {
			    if(n instanceof Disposable)
				((Disposable)n).dispose();
			}
		    }
		    retired.clear();
		    for(MapMesh m : oldmeshes)
			m.dispose();
		    oldmeshes.clear();
		    for(RenderTree.Node r : ols.values()) {
			if(r instanceof Disposable)
			    ((Disposable)r).dispose();
		    }
		    ols.clear();
		    for(RenderTree.Node r : olols.values()) {
			if(r instanceof Disposable)
			    ((Disposable)r).dispose();
		    }
		    olols.clear();
			for(RenderTree.Node nol : nols.values())
			{
			if(nol instanceof Disposable)
				((Disposable)nol).dispose();
			}
			nols.clear();
			for(RenderTree.Node nol : nedgs.values())
			{
				if(nol instanceof Disposable)
					((Disposable)nol).dispose();
			}
			nedgs.clear();
	    }
	}

	public Grid(Coord gc) {
	    this.gc = gc;
	    this.ul = gc.mul(cmaps);
	    cuts = new Cut[cutn.x * cutn.y];
	    for(int y = 0, i = 0; y < cutn.y; y++) {
		for(int x = 0; x < cutn.x; x++)
		    cuts[i++] = new Cut(Coord.of(x, y));
	    }
	}

	public int gettile(Coord tc) {
	    return(tiles[tc.x + (tc.y * cmaps.x)]);
	}

	public double getz(Coord tc) {
	    return(z[tc.x + (tc.y * cmaps.x)]);
	}

	/* nurgling: grid-local tile coordinates, without a Coord per
	 * lookup; height queries run per gob per tick. */
	public int gettile(int x, int y) {
	    return(tiles[x + (y * cmaps.x)]);
	}

	public double getz(int x, int y) {
	    return(z[x + (y * cmaps.x)]);
	}

	public void getol(OverlayInfo id, Area a, boolean[] buf) {
	    for(int i = 0; i < ols.length; i++) {
		if(ols[i].get().layer(ResOverlay.class) == id) {
		    int o = 0;
		    for(Coord c : a)
			buf[o++] = ol[i][c.x + (c.y * cmaps.x)];
		    return;
		}
	    }
	    for(int o = 0; o < buf.length; o++)
		buf[o] = false;
	}

	private class Flavobjs implements RenderTree.Node {
	    final RenderTree.Node[] mats;
	    final Gob[] all;

	    Flavobjs(Map<NodeWrap, Collection<Gob>> flavobjs) {
		Collection<Gob> all = new ArrayList<>();
		RenderTree.Node[] mats = new RenderTree.Node[flavobjs.size()];
		int i = 0;
		for(Map.Entry<NodeWrap, Collection<Gob>> matent : flavobjs.entrySet()) {
		    final NodeWrap mat = matent.getKey();
		    Collection<Gob> fos = matent.getValue();
		    final Gob[] fol = fos.toArray(new Gob[0]);
		    all.addAll(fos);
		    mats[i] = new RenderTree.Node() {
			    public void added(RenderTree.Slot slot) {
				for(Gob fo : fol)
				    slot.add(fo.placed);
			    }
			};
		    if(mat != null)
			mats[i] = mat.apply(mats[i]);
		    i++;
		}
		this.mats = mats;
		this.all = all.toArray(new Gob[0]);
	    }

	    public void added(RenderTree.Slot slot) {
		for(RenderTree.Node mat : mats)
		    slot.add(mat);
	    }

	    void tick(double dt) {
		for(Gob fo : all)
		    fo.ctick(dt);
	    }

	    void gtick(Render g) {
		for(Gob fo : all)
		    fo.gtick(g);
	    }
	}

	private Flavobjs makeflavor(Coord cutc) {
	    Area area = Area.sized(cutc.mul(cutsz), cutsz);
	    Area garea = area.xl(gc.mul(cmaps));
	    Random rnd = new Random(id + cutc.x + (cutc.y * cutn.x));
	    Tileset.Flavor.Buffer buf = new Tileset.Flavor.Buffer(sess.glob, garea, rnd.nextLong());

	    int[] ids = new int[16];
	    int nids = 0;
	    {
		boolean[] uids = new boolean[sets.length];
		int i = area.ul.x + (area.ul.y * cmaps.x);
		for(int y = 0; y < cutsz.y; y++, i += (cmaps.x - cutsz.x)) {
		    for(int x = 0; x < cutsz.x; x++, i++) {
			int id = tiles[i];
			if(!uids[id]) {
			    uids[id] = true;
			    if(nids >= ids.length)
				ids = Arrays.copyOf(ids, ids.length * 2);
			    ids[nids++] = id;
			}
		    }
		}
	    }

	    for(int i = 0; i < nids; i++) {
		Tileset.Flavor.Terrain trn = new Tileset.Flavor.Terrain(this, MCache.this, ids[i], garea, area.ul.sub(garea.ul));
		Tileset set = trn.tileset(ids[i]);
		int o = 0;
		for(Indir<Tileset.Flavor> flp : set.flavors) {
		    rnd.setSeed(buf.seed ^ (ids[i] << 16) ^ o);
		    flp.get().flavor(buf, trn, rnd);
		    o++;
		}
	    }
	    buf.finish();
	    return(new Flavobjs(buf.mats));
	}

	public RenderTree.Node getfo(Coord cc) {
	    return(geticut(cc).fo.get());
	}

	private Cut geticut(Coord cc) {
	    return(cuts[cc.x + (cc.y * cutn.x)]);
	}

	public MapMesh getcut(Coord cc) {
	    return(geticut(cc).mesh.get());
	}
	
	public RenderTree.Node getolcut(OverlayInfo id, Coord cc) {
	    Cut cut = geticut(cc);
	    /* Fetch first: picking up a finished mesh bumps meshver. */
	    MapMesh mm = cut.mesh.get();
	    synchronized(cut) {
		int gseq = MCache.this.olseq, mv = cut.meshver;
		if((cut.olgseq != gseq) || (cut.olmv != mv)) {
		    cut.clearols();
		    cut.olgseq = gseq;
		    cut.olmv = mv;
		}
		if(!cut.ols.containsKey(id)) {
		    RenderTree.Node[] b = cut.build(id, () -> new RenderTree.Node[] {mm.makeol(id), mm.makeolol(id)});
		    cut.ols.put(id, b[0]);
		    cut.olols.put(id, b[1]);
		    cut.consume(id);
		}
		return(cut.ols.get(id));
	    }
	}

	/* nol: the overlay asking, which belongs to this map's session. Not
	 * looked up through NUtils.getGameUI(): with several sessions that is
	 * the active one, whose overlay of the same id would build (and
	 * register) this session's cuts from its own areas. */
	public RenderTree.Node getnolcut(NOverlay nol, Coord cc) {
		Integer id = nol.id;
		boolean requpd = nol.requpdate2;
		if((areas.get(id)!= null && areas.get(id).grids_id.contains(this.id)) || NMapView.isCustom(id)
		   || (nol instanceof nurgling.overlays.map.NLevelPlanOverlay))
		{
			Cut cut = geticut(cc);
			// Fetch first: picking up a finished mesh bumps meshver.
			MapMesh mm = cut.mesh.get();
			if (requpd)
			{
				// The area's geometry changed: only its own meshes are stale.
				for (int i = 0; i < cutn.x * cutn.y; i++)
				{
					synchronized (cuts[i])
					{
						cuts[i].clearnols(id);
					}
				}
			}
			synchronized (cut)
			{
				int gseq = MCache.this.olseq, mv = cut.meshver;
				if (cut.nolgseq != gseq || cut.nolmv != mv)
				{
					cut.clearnols(null);
					cut.nolgseq = gseq;
					cut.nolmv = mv;
				}
				if (!cut.nols.containsKey(id))
				{
					long gid = this.id;
					Coord gul = ul;
					RenderTree.Node[] b = cut.build(id, () -> new RenderTree.Node[] {nol.makenol(mm, gid, gul), nol.makenolol(mm, gid, gul)});
					cut.nols.put(id, b[0]);
					cut.nedgs.put(id, b[1]);
					cut.consume(id);
					nol.cuts.add(cut);
				}
				return (cut.nols.get(id));
			}
		}
		return null;
	}
	
	public RenderTree.Node getololcut(OverlayInfo id, Coord cc) {
	    getolcut(id, cc);
	    Cut cut = geticut(cc);
	    synchronized(cut) {
		return(cut.olols.get(id));
	    }
	}

	public RenderTree.Node getnedgecut(NOverlay nol, Coord cc) {
		getnolcut(nol, cc);
		Cut cut = geticut(cc);
		synchronized(cut) {
			return(cut.nedgs.get(nol.id));
		}
	}


		public void ivneigh(Coord nc) {
	    Coord cc = new Coord();
	    for(cc.y = 0; cc.y < cutn.y; cc.y++) {
		for(cc.x = 0; cc.x < cutn.x; cc.x++) {
		    if((((nc.x < 0) && (cc.x == 0)) || ((nc.x > 0) && (cc.x == cutn.x - 1)) || (nc.x == 0)) &&
		       (((nc.y < 0) && (cc.y == 0)) || ((nc.y > 0) && (cc.y == cutn.y - 1)) || (nc.y == 0)))
		    {
			geticut(Coord.of(cc)).invalidate();
		    }
		}
	    }
	}

	/* nurgling: ivneigh for a remembered-ground cache (putgrid): the
	 * terrain meshes alone, and only of the cuts that hold one, so no
	 * flavor objects are made for ground nobody stands on. */
	void ivneighmesh(Coord nc) {
	    Coord cc = new Coord();
	    for(cc.y = 0; cc.y < cutn.y; cc.y++) {
		for(cc.x = 0; cc.x < cutn.x; cc.x++) {
		    if((((nc.x < 0) && (cc.x == 0)) || ((nc.x > 0) && (cc.x == cutn.x - 1)) || (nc.x == 0)) &&
		       (((nc.y < 0) && (cc.y == 0)) || ((nc.y > 0) && (cc.y == cutn.y - 1)) || (nc.y == 0)))
		    {
			Cut cut = geticut(Coord.of(cc));
			if(cut.mesh.held())
			    cut.mesh.rebuild();
		    }
		}
	    }
	}

	public void tick(double dt) {
	    for(Cut cut : cuts) {
		Flavobjs fo = cut.fo.cur();
		if(fo != null)
		    fo.tick(dt);
	    }
	}
	
	public void gtick(Render g) {
	    for(Cut cut : cuts) {
		Flavobjs fo = cut.fo.cur();
		if(fo != null)
		    fo.gtick(g);
	    }
	}
	
	private void invalidate() {
	    for(int y = 0; y < cutn.y; y++) {
		for(int x = 0; x < cutn.x; x++) {
		    geticut(Coord.of(x, y)).invalidate();
		}
	    }
	    for(Coord ic : new Coord[] {
		    Coord.of(-1, -1), Coord.of( 0, -1), Coord.of( 1, -1),
		    Coord.of(-1,  0),                   Coord.of( 1,  0),
		    Coord.of(-1,  1), Coord.of( 0,  1), Coord.of( 1,  1)}) {
		Grid ng = grids.get(gc.add(ic));
		if(ng != null)
		    ng.ivneigh(ic.inv());
	    }
	}

	public void dispose() {
	    removed = true;
	    for(Cut cut : cuts)
		cut.dispose();
	}

	private void filltiles(Message buf) {
	    while(true) {
		int tileid = buf.uint8();
		if(tileid == 255)
		    break;
		String resnm = buf.string();
		int resver = buf.uint16();
		cktileid(tileid);
		sets[tileid] = new Resource.Spec(Resource.remote(), resnm, resver);
	    }
	    for(int i = 0; i < tiles.length; i++) {
		tiles[i] = buf.uint8();
		if(sets[tiles[i]] == null)
		    throw(new Message.FormatError(String.format("Got undefined tile: " + tiles[i])));
	    }
	}

	private void filltiles2(Message buf) {
	    int[] tileids = new int[1];
	    int maxid = 0;
	    while(true) {
		int encid = buf.uint16();
		if(encid == 65535)
		    break;
		maxid = Math.max(maxid, encid);
		int tileid = buf.uint16();
		if(encid >= tileids.length)
		    tileids = Utils.extend(tileids, Integer.highestOneBit(encid) * 2);
		tileids[encid] = tileid;
		String resnm = buf.string();
		int resver = buf.uint16();
		cktileid(tileid);
		sets[tileid] = new Resource.Spec(Resource.remote(), resnm, resver);
	    }
	    boolean lg = maxid >= 256;
	    for(int i = 0; i < tiles.length; i++) {
		tiles[i] = tileids[lg ? buf.uint16() : buf.uint8()];
		if(sets[tiles[i]] == null)
		    throw(new Message.FormatError(String.format("Got undefined tile: " + tiles[i])));
	    }
	}

	private void filltiles3(Message buf) {
	    int[] tileids = new int[1];
	    int maxid = 0;
	    while(true) {
		int encid = buf.uint16();
		if(encid == 65535)
		    break;
		maxid = Math.max(maxid, encid);
		int tileid = buf.uint16();
		if(encid >= tileids.length)
		    tileids = Utils.extend(tileids, Integer.highestOneBit(encid) * 2);
		tileids[encid] = tileid;
		Indir<Resource> res = sess.getres(buf.uint16());
		cktileid(tileid);
		sets[tileid] = res;
	    }
	    boolean lg = maxid >= 256;
	    for(int i = 0; i < tiles.length; i++) {
		tiles[i] = tileids[lg ? buf.uint16() : buf.uint8()];
		if(sets[tiles[i]] == null)
		    throw(new Message.FormatError(String.format("Got undefined tile: " + tiles[i])));
	    }
	}

	private void fillz(Message buf) {
	    int fmt = buf.uint8();
	    if(fmt == 0) {
		float z = buf.float32() * 11;
		for(int i = 0; i < this.z.length; i++)
		    this.z[i] = z;
	    } else if(fmt == 1) {
		float min = buf.float32() * 11, q = buf.float32() * 11;
		for(int i = 0; i < z.length; i++)
		    z[i] = min + (buf.uint8() * q);
	    } else if(fmt == 2) {
		float min = buf.float32() * 11, q = buf.float32() * 11;
		for(int i = 0; i < z.length; i++)
		    z[i] = min + (buf.uint16() * q);
	    } else if(fmt == 3) {
		for(int i = 0; i < z.length; i++)
		    z[i] = buf.float32() * 11;
	    } else {
		throw(new Message.FormatError(String.format("Unknown z-map format: %d", fmt)));
	    }
	}

	private Indir<Resource>[] fill_plots;
	private void decplots(Message buf) {
	    @SuppressWarnings("unchecked") Indir<Resource>[] pt = new Indir[256];
	    while(!buf.eom()) {
		int pidx = buf.uint8();
		if(pidx == 255)
		    break;
		pt[pidx] = sess.getres(buf.uint16());
	    }
	    fill_plots = pt;
	}

	private void fillplots(Message buf) {
	    if(fill_plots == null)
		return;
	    @SuppressWarnings("unchecked") Indir<Resource>[] olids = new Indir[0];
	    boolean[][] ols = {};
	    while(!buf.eom()) {
		int pidx = buf.uint8();
		if(pidx == 255)
		    break;
		int fl = buf.uint8();
		Coord c1 = Coord.of(buf.uint8(), buf.uint8());
		Coord c2 = Coord.of(buf.uint8(), buf.uint8());
		boolean[] mask = new boolean[(c2.x - c1.x) * (c2.y - c1.y)];
		if((fl & 1) != 0) {
		    for(int i = 0, l = 0, m = buf.uint8(); i < mask.length; i++) {
			if(l >= 8) {
			    m = buf.uint8();
			    l = 0;
			}
			mask[i] = (m & 1) != 0;
			m >>= 1;
			l++;
		    }
		} else {
		    for(int i = 0; i < mask.length; i++)
			mask[i] = true;
		}
		Indir<Resource> olid = fill_plots[pidx];
		if(olid == null)
		    continue;
		int oi;
		find: {
		    for(oi = 0; oi < olids.length; oi++) {
			if(olids[oi] == olid)
			    break find;
		    }
		    olids = Arrays.copyOf(olids, oi + 1);
		    ols = Arrays.copyOf(ols, oi + 1);
		    olids[oi] = olid;
		}
		boolean[] ol = ols[oi];
		if(ol == null)
		    ols[oi] = ol = new boolean[cmaps.x * cmaps.y];
		for(int y = c1.y, mi = 0; y < c2.y; y++) {
		    for(int x = c1.x; x < c2.x; x++) {
			ol[x + (y * cmaps.x)] |= mask[mi++];
		    }
		}
	    }
	    this.ols = olids;
	    this.ol = ols;
		initcustom();
	    fill_plots = null;
	}

	private void initcustom()
	{
		ols = Arrays.copyOf(ols, ols.length + customolssize + 2);
		ol = Arrays.copyOf(ol, ol.length + customolssize + 2);
		for (int i = customolssize; i > 0; i--)
		{
			ols[ols.length - i] = Resource.remote().load("map/overlay/areas-o"+String.valueOf(i-1));
			ol[ol.length - i] = new boolean[cmaps.x * cmaps.y];
		}

		ols[ols.length - customolssize - 2] = Resource.remote().load("map/overlay/minesup-o");
		ols[ols.length - customolssize - 1] = Resource.remote().load("map/overlay/areash-o");
		ol[ol.length - customolssize - 2] = new boolean[cmaps.x * cmaps.y];
		ol[ol.length - customolssize - 1] = new boolean[cmaps.x * cmaps.y];
	}

	private void subfill(Message msg) {
	    while(!msg.eom()) {
		String lnm = msg.string();
		int len = msg.uint8();
		if((len & 0x80) != 0)
		    len = msg.int32();
		Message buf = new LimitMessage(msg, len);
		switch(lnm) {
		case "z":
		    subfill(new ZMessage(buf));
		    break;
		case "m":
		    id = buf.int64();
		    break;
		case "t":
		    filltiles(buf);
		    break;
		case "t2":
		    filltiles2(buf);
		    break;
		case "t3":
		    filltiles3(buf);
		    break;
		case "h":
		    fillz(buf);
		    break;
		case "pi":
		    decplots(buf);
		    break;
		case "p":
		    fillplots(buf);
		    break;
		}
		buf.skip();
	    }
	}

	public void fill(Message msg) {
	    int ver = msg.uint8();
	    if(ver == 1) {
		subfill(msg);
	    } else {
		throw(new RuntimeException("Unknown map data version " + ver));
	    }
	    invalidate();
	    seq++;
	}

	public double getfz(Coord c) {return(getz(c));}
	public Tileset tileset(int i) {return(MCache.this.tileset(i));}
	public Tiler tiler(int i) {return(MCache.this.tiler(i));}
    }

    /** Fish nodes worked out from the jumping-fish splashes, for this session only. */
    public final nurgling.overlays.FishNodes fishNodes;

    public MCache(Session sess) {
	this.sess = sess;
	init();
	fishNodes = new nurgling.overlays.FishNodes(this);
    }

    public void ctick(double dt) {
	Collection<Grid> copy;
	synchronized(grids) {
	    copy = new ArrayList<>(grids.values());
	}
	for(Grid g : copy)
	    g.tick(dt);
	for(LocalOverlay lol : new ArrayList<>(ols))
	    lol.tick();
    }

    public void gtick(Render g) {
	Collection<Grid> copy;
	synchronized(grids) {
	    copy = new ArrayList<>(grids.values());
	}
	for(Grid gr : copy)
	    gr.gtick(g);
    }

    public void invalidate(Coord cc) {
	synchronized(req) {
	    if(req.get(cc) == null)
		req.put(cc, new Request());
	}
    }

    /* Rebuilds every loaded cut from the map data already held, without asking the server for
     * anything. For render settings that change how existing tiles are meshed rather than what
     * those tiles are. The sequence bumps make gob placers (which key on chseq) and cut overlays
     * (which key on olseq) recompute their heights against the new meshes. */
    public void invalidateAll() {
	synchronized(grids) {
	    for(Grid g : grids.values())
		g.invalidate();
	}
	olseq++;
	chseq++;
    }

    public void invalblob(Message msg) {
	int type = msg.uint8();
	if(type == 0) {
	    invalidate(msg.coord());
	} else if(type == 1) {
	    Coord ul = msg.coord();
	    Coord lr = msg.coord();
	    synchronized(this) {
		trim(ul, lr);
	    }
	} else if(type == 2) {
	    /* nurgling: count the server's whole-map drops (teleports); trimall() is also called locally. */
	    mapresetseq++;
	    synchronized(this) {
		trimall();
	    }
	}
    }

    /** nurgling: bumped each time the server drops the whole map, which it does on a teleport. */
    public volatile int mapresetseq = 0;

    /* Apparently, the values of thread-locals don't necessarily
     * become unreachable just because the thread-local itself becomes
     * unreachable, so keep the grid in a weak reference. */
    private final ThreadLocal<Reference<Grid>> cached = new ThreadLocal<>();
    public Grid getgrid(Coord gc) {
	Reference<Grid> ref = cached.get();
	Grid ret = (ref == null) ? null : ref.get();
	if((ret != null) && ret.gc.equals(gc) && !ret.removed)
	    return(ret);
	synchronized(grids) {
	    ret = grids.get(gc);
	    if(ret == null) {
		request(gc);
		throw(new LoadingMap(this, gc));
	    }
	    cached.set(new WeakReference<>(ret));
	    return(ret);
	}
    }

	public boolean checkGrid(Coord gc)
	{
		Reference<Grid> ref = cached.get();
		Grid ret = (ref == null) ? null : ref.get();
		if ((ret != null) && ret.gc.equals(gc) && !ret.removed)
			return true;
		synchronized(grids) {
			ret = grids.get(gc);
			if (ret == null) {
				return false;
			}
			return true;
		}
	}

	public boolean inReq(Coord gc)
	{
		return req.containsKey(gc);
	}

	public String[][] constructSection(Coord coord) throws InterruptedException {
		final String[][] gridMap = new String[3][3];
		NUtils.addTask(new NTask() {
			private static final int MAX_FRAMES = 100; // ~0.5 sec at 200fps, prevents map upload blocking
			private int frameCount = 0;
			
			@Override
			public boolean check() {
				// Timeout to prevent blocking when grids aren't loading
				if (frameCount++ >= MAX_FRAMES) {
					return true;
				}
				MCache mc = (NUtils.getGameUI().map.glob != null) ? NUtils.getGameUI().map.glob.map : null;
				if(mc != null)
				{
					synchronized(mc.grids) {
						if(mc.grids.size() != 9)
							return false;
						if(mc.grids.get(coord) == null)
							return true;
					}
					return NUtils.player()!=null;
				}
				return false;
			}
		});
		/* grids is a plain HashMap mutated by the session thread; constructSection
		 * runs on the automapper's requestor thread, so the whole snapshot must be
		 * taken under the same lock every other accessor uses. */
		synchronized(grids) {
			if(!grids.containsKey(coord))
				return null;
			for(Map.Entry<Coord, Grid> e : grids.entrySet())
			{
				Coord pos = e.getKey().sub(coord.sub(1,1));
				if(pos.x<0||pos.x>=3||pos.y<0||pos.y>=3)
				{
					return null;
				}
				gridMap[pos.x][pos.y] = String.valueOf(e.getValue().id);
			}
		}
		return gridMap;
	}

	/* nurgling: one locked pass for callers that look up many grid ids
	 * per frame (area overlays), instead of a locked scan per lookup. */
	public Map<Long, Grid> gridsById() {
		Map<Long, Grid> ret = new HashMap<>();
		synchronized(grids) {
			for(Grid g : grids.values())
				ret.put(g.id, g);
		}
		return(ret);
	}

	public Grid findGrid(long id)
	{
		synchronized(grids) {
			for(Grid g : grids.values())
			{
				if(g.id == id)
				{
					return g;
				}
			}
		}
		return null;
	}

    public Grid getgridt(Coord tc) {
	return(getgridt(tc.x, tc.y));
    }

    /* nurgling: the tile-coordinate lookups below allocate nothing
     * while the grid is this thread's cached one; they ran per gob per
     * tick and were a tenth of all garbage. */
    public Grid getgridt(int tx, int ty) {
	int gx = Utils.floordiv(tx, cmaps.x), gy = Utils.floordiv(ty, cmaps.y);
	Reference<Grid> ref = cached.get();
	Grid ret = (ref == null) ? null : ref.get();
	if((ret != null) && (ret.gc.x == gx) && (ret.gc.y == gy) && !ret.removed)
	    return(ret);
	return(getgrid(Coord.of(gx, gy)));
    }

    public int gettile(Coord tc) {
	return(gettile(tc.x, tc.y));
    }

    public int gettile(int tx, int ty) {
	Grid g = getgridt(tx, ty);
	return(g.gettile(tx - g.ul.x, ty - g.ul.y));
    }

    public double getfz(Coord tc) {
	return(getfz(tc.x, tc.y));
    }

    public double getfz(int tx, int ty) {
	Grid g = getgridt(tx, ty);
	return(g.getz(tx - g.ul.x, ty - g.ul.y));
    }

    public double getcz(double px, double py) {
	double tw = tilesz.x, th = tilesz.y;
	int ux = Utils.floordiv(px, tw), uy = Utils.floordiv(py, th);
	double sx = (px - (ux * tw)) / tw;
	double sy = (py - (uy * th)) / th;
	return(((1.0f - sy) * (((1.0f - sx) * getfz(ux, uy)) + (sx * getfz(ux + 1, uy)))) +
	       (sy * (((1.0f - sx) * getfz(ux, uy + 1)) + (sx * getfz(ux + 1, uy + 1)))));
    }

    public double getcz(Coord2d pc) {
	return(getcz(pc.x, pc.y));
    }

    public float getcz(float px, float py) {
	return((float)getcz((double)px, (double)py));
    }

    public float getcz(Coord pc) {
	return(getcz(pc.x, pc.y));
    }

    public Coord3f getzp(Coord2d pc) {
		if((Boolean)NConfig.get(NConfig.Key.flatsurface))
			return(Coord3f.of((float)pc.x, (float)pc.y, 0));
		else
			return(Coord3f.of((float)pc.x, (float)pc.y, (float)getcz(pc)));
    }

    public final ZSurface zsurf = new ZSurface() {
	    public double getz(Coord tc) {
		return(getfz(tc));
	    }
	};

    public double getz(SurfaceID id, Coord tc) {
	if(!meshes)
	    return(getfz(tc));
	Grid g = getgridt(tc);
	MapMesh cut = g.getcut(tc.sub(g.ul).div(cutsz));
	Tiler t = tiler(g.gettile(tc.sub(g.ul)));
	return(cut.getsurf(id, t).getz(tc));
    }

    public double getz(SurfaceID id, Coord2d pc) {
	if((Boolean) NConfig.get(NConfig.Key.flatsurface))
		return 0;
	if(!meshes)
	    return(getcz(pc));
	Coord tc = pc.floor(tilesz);
	Grid g = getgridt(tc);
	MapMesh cut = g.getcut(tc.sub(g.ul).div(cutsz));
	Tiler t = tiler(g.gettile(tc.sub(g.ul)));
	ZSurface surf = cut.getsurf(id, t);
	return(surf.getz(pc));
    }

    public Coord3f getzp(SurfaceID id, Coord2d pc) {
	if((Boolean) NConfig.get(NConfig.Key.flatsurface))
	{
		return(Coord3f.of((float)pc.x, (float)pc.y, 0));
	}
	else
		return(Coord3f.of((float)pc.x, (float)pc.y, (float)getz(id, pc)));
    }

    public Coord3f getnorm(SurfaceID id, Coord2d pc) {
	if(!meshes)
	    return(Coord3f.zu);
	Coord tc = pc.floor(tilesz);
	Grid g = getgridt(tc);
	MapMesh cut = g.getcut(tc.sub(g.ul).div(cutsz));
	Tiler t = tiler(g.gettile(tc.sub(g.ul)));
	return(cut.getsurf(id, t).getnorm(pc));
    }

    public Collection<OverlayInfo> getols(Area a) {
	Collection<OverlayInfo> ret = new ArrayList<>();
	for(Coord gc : a.div(cmaps)) {
	    Grid g = getgrid(gc);
	    if(g.ols == null)
		continue;
	    for(Indir<Resource> res : g.ols) {
		OverlayInfo id = res.get().flayer(ResOverlay.class);
		if(!ret.contains(id))
		    ret.add(id);
	    }
	}
	for(LocalOverlay lol : ols) {
	    if(!lol.filter(a) && !ret.contains(lol.id()))
		ret.add(lol.id());
	}
	return(ret);
    }

    public void getol(OverlayInfo id, Area a, boolean[] buf) {
	Area ga = a.div(cmaps);
	if(ga.area() == 1) {
	    Grid g = getgrid(ga.ul);
	    g.getol(id, a.xl(g.ul.inv()), buf);
	} else {
	    boolean[] gbuf = new boolean[cmaps.x * cmaps.y];
	    for(Coord gc : ga) {
		Grid g = getgrid(gc);
		Area gt = Area.sized(g.ul, cmaps);
		g.getol(id, Area.sized(Coord.z, cmaps), gbuf);
		for(Coord tc : a.overlap(gt))
		    buf[a.ri(tc)] = gbuf[(tc.x - gt.ul.x) + ((tc.y - gt.ul.y) * cmaps.x)];
	    }
	}
	for(LocalOverlay lol : ols) {
	    if(lol.id() != id)
		continue;
	    lol.fill(a, buf);
	}
    }
    
    public MapMesh getcut(Coord cc) {
	return(getgrid(cc.div(cutn)).getcut(cc.mod(cutn)));
    }
    
    public RenderTree.Node getfo(Coord cc) {
	synchronized(grids) {
	    return(getgrid(cc.div(cutn)).getfo(cc.mod(cutn)));
	}
    }

    public RenderTree.Node getolcut(OverlayInfo id, Coord cc) {
	synchronized(grids) {
	    return(getgrid(cc.div(cutn)).getolcut(id, cc.mod(cutn)));
	}
    }

    public RenderTree.Node getololcut(OverlayInfo id, Coord cc) {
	synchronized(grids) {
	    return(getgrid(cc.div(cutn)).getololcut(id, cc.mod(cutn)));
	}
    }

	public RenderTree.Node getnolcut(NOverlay nol, Coord cc) {
		synchronized(grids) {
			return(getgrid(cc.div(cutn)).getnolcut(nol, cc.mod(cutn)));
		}
	}

	public RenderTree.Node getnedgecut(NOverlay nol, Coord cc) {
		synchronized(grids) {
			return(getgrid(cc.div(cutn)).getnedgecut(nol, cc.mod(cutn)));
		}
	}


    public void mapdata2(Message msg) {
	Coord c = msg.coord();
	synchronized(grids) {
	    synchronized(req) {
		if(req.containsKey(c)) {
		    Grid g = grids.get(c);
		    if(g == null)
			grids.put(c, g = new Grid(c));
		    g.fill(msg);
		    req.remove(c);
		    /* nurgling: no olseq bump. fill() rebuilds this grid's cut
		     * meshes and its neighbours' edge cuts, and each mesh
		     * replacement invalidates that cut's overlays. A global
		     * bump made every loaded grid rebuild every overlay in
		     * view (twice: against the old mesh, then the new one). */
		    chseq++;
		    gridwait.wnotify();
		}
	    }
	}
    }

    public void mapdata(Message msg) {
	long now = System.currentTimeMillis();
	int pktid = msg.int32();
	int off = msg.uint16();
	int len = msg.uint16();
	Defrag fragbuf;
	synchronized(fragbufs) {
	    if((fragbuf = fragbufs.get(pktid)) == null) {
		fragbuf = new Defrag(len);
		fragbufs.put(pktid, fragbuf);
	    }
	    fragbuf.add(msg.bytes(), off);
	    fragbuf.last = now;
	    if(fragbuf.done()) {
		mapdata2(fragbuf.msg());
		fragbufs.remove(pktid);
	    }
	
	    /* Clean up old buffers */
	    for(Iterator<Map.Entry<Integer, Defrag>> i = fragbufs.entrySet().iterator(); i.hasNext();) {
		Map.Entry<Integer, Defrag> e = i.next();
		Defrag old = e.getValue();
		if(now - old.last > 10000)
		    i.remove();
	    }
	}
    }

    public Resource tilesetr(int i) {
	Indir<Resource>[] sets = this.sets;
	if(sets[i] == null)
	    return(null);
	return(sets[i].get());
    }

	public String tilesetname(int i) {
		Indir<Resource>[] sets = this.sets;
		if(i >= sets.length || sets[i] == null)
			return(null);
		if(sets[i] instanceof Resource.Spec)
			return(((Resource.Spec)sets[i]).name);
		try {
			return(sets[i].get().name);
		} catch(Loading e) {
			return(null);
		}
	}

    public Tileset tileset(int i) {
	Reference<Tileset>[] csets = this.csets;
	if(i >= csets.length)
	    return(null);
	Tileset cset = (csets[i] == null) ? null : csets[i].get();
	if(cset == null) {
	    Resource res = tilesetr(i);
	    if(res == null)
		return(null);
	    csets[i] = new SoftReference<>(cset = res.flayer(Tileset.class));
	}
	return(cset);
    }

    public Tiler tiler(int i) {
	Reference<Tiler>[] tiles = this.tiles;
	if(i >= tiles.length)
	    return(null);
	Tiler tile = (tiles[i] == null) ? null : tiles[i].get();
	if(tile == null) {
	    Tileset set = tileset(i);
	    if(set == null)
		return(null);
	    tiles[i] = new SoftReference<>(tile = set.tfac().create(i, set));
	}
	return(tile);
    }

    /* nurgling: remembered ground (nurgling.render.remembered.RecallMap)
     * keeps a cache of its own, filled from the map file and never from
     * the server. These put a recorded grid in and take it out again. */
    public void settileset(int id, Indir<Resource> res) {
	cktileid(id);
	sets[id] = res;
    }

    public void putgrid(Grid g) {
	List<Pair<Grid, Coord>> neigh = new ArrayList<>();
	synchronized(grids) {
	    Grid prev = grids.put(g.gc, g);
	    if(prev != null)
		prev.dispose();
	    synchronized(req) {
		req.remove(g.gc);
	    }
	    for(int y = -1; y <= 1; y++) {
		for(int x = -1; x <= 1; x++) {
		    if((x == 0) && (y == 0))
			continue;
		    Coord ic = Coord.of(x, y);
		    Grid ng = grids.get(g.gc.add(ic));
		    if(ng != null)
			neigh.add(new Pair<>(ng, ic.inv()));
		}
	    }
	    gridwait.wnotify();
	}
	/* The neighbours' edge cuts read this grid's tiles; outside the
	 * grids monitor, as a cut's rebuild takes its own. */
	for(Pair<Grid, Coord> n : neigh)
	    n.a.ivneighmesh(n.b);
    }

    public void dropgrid(Coord gc) {
	Grid g;
	synchronized(grids) {
	    g = grids.remove(gc);
	    synchronized(req) {
		req.remove(gc);
	    }
	}
	if(g != null)
	    g.dispose();
    }

    /* The grids asked for and not had: a cache that is never sent
     * (sendreqs) only collects them. */
    public int pendingreqs() {
	synchronized(req) {
	    return(req.size());
	}
    }

    public void clearreqs() {
	synchronized(req) {
	    req.clear();
	}
    }

    public boolean meshes() {
	return(meshes);
    }

    public void meshes(boolean on) {
	if(on) {
	    /* MapView ticks its grids and drops meshes holding this
	     * monitor; turning meshes back on waits for that, so a session
	     * that is about to be drawn never has them dropped. */
	    synchronized(this) {
		setmeshes(true);
	    }
	} else {
	    setmeshes(false);
	}
    }

    private void setmeshes(boolean on) {
	if(meshes == on)
	    return;
	meshes = on;
	/* Placements made from the height maps are redone against the
	 * surfaces once they're built again. */
	olseq++;
	chseq++;
    }

    /* Frees every built mesh; called by the session's MapView once its
     * grids have let go of their cuts. */
    public void dropmeshes() {
	Collection<Grid> copy;
	synchronized(grids) {
	    copy = new ArrayList<>(grids.values());
	}
	for(Grid g : copy) {
	    for(Grid.Cut cut : g.cuts) {
		if(cut.holds())
		    cut.drop();
	    }
	}
    }

    public void trimall() {
	synchronized(grids) {
	    synchronized(req) {
		for(Grid g : grids.values())
		    g.dispose();
		grids.clear();
		req.clear();
	    }
	    gridwait.wnotify();
	}
    }

    public void trim(Coord ul, Coord lr) {
	synchronized(grids) {
	    synchronized(req) {
		for(Iterator<Map.Entry<Coord, Grid>> i = grids.entrySet().iterator(); i.hasNext();) {
		    Map.Entry<Coord, Grid> e = i.next();
		    Coord gc = e.getKey();
		    Grid g = e.getValue();
		    if((gc.x < ul.x) || (gc.y < ul.y) || (gc.x > lr.x) || (gc.y > lr.y)) {
			g.dispose();
			i.remove();
		    }
		}
		for(Iterator<Coord> i = req.keySet().iterator(); i.hasNext();) {
		    Coord gc = i.next();
		    if((gc.x < ul.x) || (gc.y < ul.y) || (gc.x > lr.x) || (gc.y > lr.y))
			i.remove();
		}
	    }
	    gridwait.wnotify();
	}
    }

    public void request(Coord gc) {
	synchronized(req) {
	    if(!req.containsKey(gc))
		req.put(Coord.of(gc), new Request());
	}
    }

    public void reqarea(Coord ul, Coord br) {
	ul = ul.div(cutsz); br = br.div(cutsz);
	Coord rc = new Coord();
	for(rc.y = ul.y; rc.y <= br.y; rc.y++) {
	    for(rc.x = ul.x; rc.x <= br.x; rc.x++) {
		try {
		    getcut(Coord.of(rc));
		} catch(Loading e) {}
	    }
	}
    }

    public void sendreqs() {
	long now = System.currentTimeMillis();
	boolean updated = false;
	synchronized(req) {
	    for(Iterator<Map.Entry<Coord, Request>> i = req.entrySet().iterator(); i.hasNext();) {
		Map.Entry<Coord, Request> e = i.next();
		Coord c = e.getKey();
		Request r = e.getValue();
		if(now - r.lastreq > 1000) {
		    r.lastreq = now;
		    if(++r.reqs >= 5) {
			i.remove();
			updated = true;
		    } else {
			PMessage msg = new PMessage(Session.MSG_MAPREQ);
			msg.addcoord(c);
			sess.sendmsg(msg);
		    }
		}
	    }
	}
	if(updated) {
	    synchronized(grids) {
		gridwait.wnotify();
	    }
	}
    }

	public Coord2d gridToScene(Coord gridCoord, long gridId) {
		// Находим грид по ID
		Grid grid = findGrid(gridId);
		if(grid == null) return null;

		// Преобразуем координаты внутри грида в абсолютные координаты тайлов
		Coord tc = gridCoord.add(grid.ul);

		// Преобразуем координаты тайлов в координаты сцены
		return Coord2d.of(tc.x * tilesz.x + tilesz.x/2,
				tc.y * tilesz.y + tilesz.y/2);
	}

	public Coord sceneToGrid(Coord2d sceneCoord, long gridId) {
		// Находим грид по ID
		Grid grid = findGrid(gridId);
		if(grid == null) return null;

		// Преобразуем координаты сцены в координаты тайлов
		Coord tc = new Coord((int)(sceneCoord.x / tilesz.x),
				(int)(sceneCoord.y / tilesz.y));

		// Преобразуем абсолютные координаты тайлов в координаты внутри грида
		return tc.sub(grid.ul);
	}
}

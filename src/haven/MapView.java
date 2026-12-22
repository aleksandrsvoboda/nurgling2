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

import haven.MCache.OverlayInfo;
import haven.render.*;
import haven.render.sl.Type;
import haven.render.sl.Uniform;
import nurgling.NConfig;
import nurgling.NMapView;
import nurgling.NUtils;
import nurgling.overlays.map.NOverlay;
import nurgling.tools.CheckGridsState;

import java.awt.*;
import java.awt.event.KeyEvent;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Supplier;

import static haven.MCache.tilesz;
import static haven.OCache.posres;

public class MapView extends PView implements DTarget, Console.Directory {
    public static boolean clickdb = false;
    public long plgob = -1;
    public Coord2d cc;
    public final Glob glob;
    public final nurgling.render.SceneDebug sceneDebug = new nurgling.render.SceneDebug();
    public int view = 2;
    private Collection<Delayed> delayed = new LinkedList<Delayed>();
    private Collection<Delayed> delayed2 = new LinkedList<Delayed>();
    public Camera camera = restorecam();
    public Loader.Future<Plob> placing = null;
    private Grabber grab;
    public Selector selection;
    private Coord3f camoff = new Coord3f(Coord3f.o);
    public double shake = 0.0;
    public static double plobpgran = Utils.getprefd("plobpgran", 8);
    public static double plobagran = Utils.getprefd("plobagran", 12);
    protected static final Map<String, Class<? extends Camera>> camtypes = new HashMap<String, Class<? extends Camera>>();


	public static class ClickedGob{
		public Gob gob;
		int btn;

		public ClickedGob(Gob gob, int btn) {
			this.gob = gob;
			this.btn = btn;
		}
	}
	public ClickedGob clickedGob = null;
	public HashMap<Integer, NOverlay> nols = new HashMap<>();
    public interface Delayed {
	public void run(GOut g);
    }

    public interface Grabber {
	boolean mmousedown(Coord mc, int button);
	boolean mmouseup(Coord mc, int button);
	boolean mmousewheel(Coord mc, int amount);
	void mmousemove(Coord mc);
    }

    public abstract class Camera implements Pipe.Op {
	protected haven.render.Camera view = new haven.render.Camera(Matrix4f.identity());
	protected Projection proj = new Projection(Matrix4f.identity());
	
	public Camera() {
	    resized();
	}

	public boolean keydown(KeyDownEvent ev) {
	    return(false);
	}

	public boolean click(Coord sc) {
	    return(false);
	}
	public void drag(Coord sc) {}
	public void release() {}
	public boolean wheel(MouseWheelEvent ev) {
	    return(false);
	}
	
	public void resized() {
	    float field = 0.5f;
	    float aspect = ((float)sz.y) / ((float)sz.x);
	    proj = Projection.frustum(-field, field, -aspect * field, aspect * field, 1, zfar());
	}

	public void apply(Pipe p) {
	    proj.apply(p);
	    view.apply(p);
	}
	
	public abstract float angle();
	public abstract void tick(double dt);

	/* nurgling: jump to the current centre on the next tick instead of
	 * easing there (a commander camera hand-over to another session). */
	public void snap() {}

	public String stats() {return("N/A");}

	/**
	 * Capture current camera state for syncing across sessions.
	 * Override in subclasses to capture camera-specific state.
	 */
	public nurgling.sessions.CameraState captureState() {
	    return null; // Default: no state to capture
	}

	/**
	 * Apply camera state from another session.
	 * Override in subclasses to apply camera-specific state.
	 */
	public void applyState(nurgling.sessions.CameraState state) {
	    // Default: do nothing
	}

	protected Coord inversion(Coord c, Coord o) {
		return c.add(
				(Boolean)NConfig.get(NConfig.Key.invert_hor) ? (o.x - c.x) * 2 : 0,
				(Boolean)NConfig.get(NConfig.Key.invert_ver) ? (o.y - c.y) * 2 : 0
		);
	}
    }
    
    public class FollowCam extends Camera {
	private final float fr = 0.0f, h = 10.0f;
	private float ca, cd;
	private Coord3f curc = null;
	private float elev, telev;
	private float angl, tangl;
	private Coord dragorig = null;
	private float anglorig;
	
	public FollowCam() {
	    elev = telev = (float)Math.PI / 6.0f;
	    angl = tangl = 0.0f;
	}
	
	public void resized() {
	    ca = (float)sz.y / (float)sz.x;
	    cd = 400.0f * ca;
	}
	
	public boolean click(Coord c) {
	    anglorig = tangl;
	    dragorig = c;
	    return(true);
	}
	
	public void drag(Coord c) {
		c = inversion(c, dragorig);
	    tangl = anglorig + ((float)(c.x - dragorig.x) / 100.0f);
	    tangl = tangl % ((float)Math.PI * 2.0f);
	}

	private double f0 = 0.2, f1 = 0.5, f2 = 0.9;
	private double fl = Math.sqrt(2);
	private double fa = ((fl * (f1 - f0)) - (f2 - f0)) / (fl - 2);
	private double fb = ((f2 - f0) - (2 * (f1 - f0))) / (fl - 2);
	private float field(float elev) {
	    double a = elev / (Math.PI / 4);
	    return((float)(f0 + (fa * a) + (fb * Math.sqrt(a))));
	}

	private float dist(float elev) {
	    float da = (float)Math.atan(ca * field(elev));
	    return((float)(((cd - (h / Math.tan(elev))) * Math.sin(elev - da) / Math.sin(da)) - (h / Math.sin(elev))));
	}

	public void tick(double dt) {
	    elev += (telev - elev) * (float)(1.0 - Math.pow(500, -dt));
	    if(Math.abs(telev - elev) < 0.0001)
		elev = telev;
	    
	    float dangl = tangl - angl;
	    while(dangl >  Math.PI) dangl -= (float)(2 * Math.PI);
	    while(dangl < -Math.PI) dangl += (float)(2 * Math.PI);
	    angl += dangl * (float)(1.0 - Math.pow(500, -dt));
	    if(Math.abs(tangl - angl) < 0.0001)
		angl = tangl;
	    
	    Coord3f cc = getcc().invy();
	    if(curc == null)
		curc = cc;
	    float dx = cc.x - curc.x, dy = cc.y - curc.y;
	    float dist = (float)Math.sqrt((dx * dx) + (dy * dy));
	    if(dist > 250) {
		curc = cc;
	    } else if(dist > fr) {
		Coord3f oc = curc;
		float pd = (float)Math.cos(elev) * dist(elev);
		Coord3f cambase = new Coord3f(curc.x + ((float)Math.cos(tangl) * pd), curc.y + ((float)Math.sin(tangl) * pd), 0.0f);
		float a = cc.xyangle(curc);
		float nx = cc.x + ((float)Math.cos(a) * fr), ny = cc.y + ((float)Math.sin(a) * fr);
		Coord3f tgtc = new Coord3f(nx, ny, cc.z);
		curc = curc.add(tgtc.sub(curc).mul((float)(1.0 - Math.pow(500, -dt))));
		if(curc.dist(tgtc) < 0.01)
		    curc = tgtc;
		tangl = curc.xyangle(cambase);
	    }
	    
	    float field = field(elev);
	    view = haven.render.Camera.pointed(curc.add(camoff).add(0.0f, 0.0f, h), dist(elev), elev, angl);
	    proj = Projection.frustum(-field, field, -ca * field, ca * field, 1, zfar());
	}

	public float angle() {
	    return(angl);
	}
	
	private static final float maxang = (float)(Math.PI / 2 - 0.1);
	private static final float mindist = 50.0f;
	public boolean wheel(MouseWheelEvent ev) {
	    float fe = telev;
	    telev += ev.s * telev * 0.02f;
	    if(telev > maxang)
		telev = maxang;
	    if(dist(telev) < mindist)
		telev = fe;
	    return(true);
	}

	public String stats() {
	    return(String.format("%f %f %f", elev, dist(elev), field(elev)));
	}

	@Override
	public nurgling.sessions.CameraState captureState() {
	    return new nurgling.sessions.CameraState("FollowCam", telev, tangl);
	}

	@Override
	public void applyState(nurgling.sessions.CameraState state) {
	    if (state == null) return;
	    // Apply rotation regardless of camera type (set both target and current for instant change)
	    this.tangl = state.rotation;
	    this.angl = state.rotation;
	    // Only apply zoom if camera types match
	    if ("FollowCam".equals(state.cameraType)) {
		this.telev = state.zoom;
		this.elev = state.zoom;
	    }
	}
    }
    static {camtypes.put("follow", FollowCam.class);}

    public class SimpleCam extends Camera {
	public float dist = 50.0f;
	private float elev = (float)Math.PI / 4.0f;
	private float angl = 0.0f;
	private Coord dragorig = null;
	private float elevorig, anglorig;

	public void tick(double dt) {
	    Coord3f cc = getcc().invy();
	    view = haven.render.Camera.pointed(cc.add(camoff).add(0.0f, 0.0f, 15f), dist, elev, angl);
	}
	
	public float angle() {
	    return(angl);
	}
	
	public boolean click(Coord c) {
	    elevorig = elev;
	    anglorig = angl;
	    dragorig = c;
	    return(true);
	}
	
	public void drag(Coord c) {
		c = inversion(c, dragorig);
	    elev = elevorig - ((float)(c.y - dragorig.y) / 100.0f);
	    if(elev < 0.0f) elev = 0.0f;
	    if(elev > (Math.PI / 2.0)) elev = (float)Math.PI / 2.0f;
	    angl = anglorig + ((float)(c.x - dragorig.x) / 100.0f);
	    angl = angl % ((float)Math.PI * 2.0f);
	}

	public boolean wheel(MouseWheelEvent ev) {
	    float d = dist + (float)(ev.s * 25);
	    if(d < 5)
		d = 5;
	    dist = d;
	    return(true);
	}

	@Override
	public nurgling.sessions.CameraState captureState() {
	    return new nurgling.sessions.CameraState("SimpleCam", dist, angl);
	}

	@Override
	public void applyState(nurgling.sessions.CameraState state) {
	    if (state == null) return;
	    // Apply rotation (SimpleCam doesn't have separate target/current for rotation)
	    this.angl = state.rotation;
	    // Only apply zoom if camera types match (SimpleCam doesn't have separate target/current for dist)
	    if ("SimpleCam".equals(state.cameraType)) {
		this.dist = state.zoom;
	    }
	}
    }
    static {camtypes.put("worse", SimpleCam.class);}

    public class FreeCam extends Camera {
	private float dist = 50.0f, tdist = dist;
	private float elev = (float)Math.PI / 4.0f, telev = elev;
	private float angl = 0.0f, tangl = angl;
	private Coord dragorig = null;
	private float elevorig, anglorig;
	private final float pi2 = (float)(Math.PI * 2);
	private Coord3f cc = null;

	public void tick(double dt) {
	    float cf = (1f - (float)Math.pow(500, -dt * 3));
	    angl = angl + ((tangl - angl) * cf);
	    while(angl > pi2) {angl -= pi2; tangl -= pi2; anglorig -= pi2;}
	    while(angl < 0)   {angl += pi2; tangl += pi2; anglorig += pi2;}
	    if(Math.abs(tangl - angl) < 0.0001) angl = tangl;

	    elev = elev + ((telev - elev) * cf);
	    if(Math.abs(telev - elev) < 0.0001) elev = telev;

	    dist = dist + ((tdist - dist) * cf);
	    if(Math.abs(tdist - dist) < 0.0001) dist = tdist;

	    Coord3f mc = getcc().invy();
	    if((cc == null) || (Math.hypot(mc.x - cc.x, mc.y - cc.y) > 250))
		cc = mc;
	    else
		cc = cc.add(mc.sub(cc).mul(cf));
	    view = haven.render.Camera.pointed(cc.add(0.0f, 0.0f, 15f), dist, elev, angl);
	}

	public float angle() {
	    return(angl);
	}

	public boolean click(Coord c) {
	    elevorig = elev;
	    anglorig = angl;
	    dragorig = c;
	    return(true);
	}

	public void drag(Coord c) {
		c = inversion(c, dragorig);
	    telev = elevorig - ((float)(c.y - dragorig.y) / 100.0f);
	    if(telev < 0.0f) telev = 0.0f;
	    if(telev > (Math.PI / 2.0)) telev = (float)Math.PI / 2.0f;
	    tangl = anglorig + ((float)(c.x - dragorig.x) / 100.0f);
	}

	public boolean wheel(MouseWheelEvent ev) {
	    float d = tdist + (float)(ev.s * 25);
	    if(d < 5)
		d = 5;
	    tdist = d;
	    return(true);
	}

	@Override
	public nurgling.sessions.CameraState captureState() {
	    return new nurgling.sessions.CameraState("FreeCam", tdist, tangl, cc, telev);
	}

	@Override
	public void applyState(nurgling.sessions.CameraState state) {
	    if (state == null) return;
	    // Apply rotation regardless of camera type (set both target and current for instant change)
	    this.tangl = state.rotation;
	    this.angl = state.rotation;
	    // Only apply zoom if camera types match
	    if ("FreeCam".equals(state.cameraType)) {
		this.tdist = state.zoom;
		this.dist = state.zoom;
		if (!Float.isNaN(state.elevation)) {
		    this.telev = state.elevation;
		    this.elev = state.elevation;
		}
		// Skip position sync - let camera reset to current player position
	    }
	}
    }
    static {camtypes.put("bad", FreeCam.class);}
    
    public class OrthoCam extends Camera {
	public boolean exact = true;
	protected float dfield = (float)(100 * Math.sqrt(2));
	protected float dist = 500.0f;
	protected float elev = (float)Math.PI / 6.0f;
	protected float angl = -(float)Math.PI / 4.0f;
    public float field = dfield;
	private Coord dragorig = null;
	private float anglorig;
	protected Coord3f cc, jc;
	/* nurgling: how far, in screen pixels, exact mode moved the view
	 * to land on whole pixels (the frame bridge carries the scene on
	 * from where it would have been). */
	public float snapx, snapy;

	public void tick2(double dt) {
	    this.cc = getcc().invy();
	}

	public void tick(double dt) {
	    tick2(dt);
	    float aspect = ((float)sz.y) / ((float)sz.x);
	    Matrix4f vm = haven.render.Camera.makepointed(new Matrix4f(), cc.add(camoff).add(0.0f, 0.0f, 15f), dist, elev, angl);
	    if(exact) {
		if(jc == null)
		    jc = cc;
		float pfac = rsz.x / (field * 2);
		Coord3f vjc = vm.mul4(jc).mul(pfac);
		Coord3f corr = new Coord3f(Math.round(vjc.x) - vjc.x, Math.round(vjc.y) - vjc.y, 0).div(pfac);
		snapx = Math.round(vjc.x) - vjc.x;
		snapy = -(Math.round(vjc.y) - vjc.y);
		if((Math.abs(vjc.x) > 500) || (Math.abs(vjc.y) > 500))
		    jc = null;
		vm = Location.makexlate(new Matrix4f(), corr).mul1(vm);
	    }
	    view = new haven.render.Camera(vm);
	    proj = Projection.ortho(-field, field, -field * aspect, field * aspect, 1, zfar());
	}

	public float angle() {
	    return(angl);
	}

	public void snap() {
	    cc = null;
	    jc = null;
	}

	public boolean click(Coord c) {
	    anglorig = angl;
	    dragorig = c;
	    return(true);
	}

	public void drag(Coord c) {
		c = inversion(c, dragorig);
	    angl = anglorig + ((float)(c.x - dragorig.x) / 100.0f);
	    angl = angl % ((float)Math.PI * 2.0f);
	}

	public String stats() {
	    return(String.format("%.1f %.2f %.2f %.1f", dist, elev / Math.PI, angl / Math.PI, field));
	}

	@Override
	public nurgling.sessions.CameraState captureState() {
	    return new nurgling.sessions.CameraState("OrthoCam", field, angl);
	}

	@Override
	public void applyState(nurgling.sessions.CameraState state) {
	    if (state == null) return;
	    // Apply rotation (OrthoCam doesn't have separate target/current for rotation)
	    this.angl = state.rotation;
	    // Only apply zoom if camera types match (OrthoCam doesn't have separate target/current for field)
	    if ("OrthoCam".equals(state.cameraType)) {
		this.field = state.zoom;
	    }
	}
    }

    public static KeyBinding kb_camleft  = KeyBinding.get("cam-left",  KeyMatch.forcode(KeyEvent.VK_LEFT, 0));
    public static KeyBinding kb_camright = KeyBinding.get("cam-right", KeyMatch.forcode(KeyEvent.VK_RIGHT, 0));
    public static KeyBinding kb_camin    = KeyBinding.get("cam-in",    KeyMatch.forcode(KeyEvent.VK_UP, 0));
    public static KeyBinding kb_camout   = KeyBinding.get("cam-out",   KeyMatch.forcode(KeyEvent.VK_DOWN, 0));
    public static KeyBinding kb_camreset = KeyBinding.get("cam-reset", KeyMatch.forcode(KeyEvent.VK_HOME, 0));
    public class SOrthoCam extends OrthoCam {
	private Coord dragorig = null;
	private float anglorig;
	private float tangl = angl;
	protected float tfield = field;
	private boolean isometric = true;
	private final float pi2 = (float)(Math.PI * 2);
	private double tf = 1.0;

	public SOrthoCam(String... args) {
	    PosixArgs opt = PosixArgs.getopt(args, "enift:Z:");
	    for(char c : opt.parsed()) {
		switch(c) {
		case 'e':
		    exact = true;
		    break;
		case 'n':
		    exact = false;
		    break;
		case 'i':
		    isometric = true;
		    break;
		case 'f':
		    isometric = false;
		    break;
		case 't':
		    tf = Double.parseDouble(opt.arg);
		    break;
		case 'Z':
		    field = tfield = dfield = Float.parseFloat(opt.arg);
		    break;
		}
	    }
	}

	public void tick2(double dt) {
	    dt *= tf;
	    float cf = 1f - (float)Math.pow(500, -dt);
	    Coord3f mc = getcc().invy();
	    if((cc == null) || (Math.hypot(mc.x - cc.x, mc.y - cc.y) > 250))
		cc = mc;
	    else if(!exact || (mc.dist(cc) > 2))
		cc = cc.add(mc.sub(cc).mul(cf));

	    angl = angl + ((tangl - angl) * cf);
	    while(angl > pi2) {angl -= pi2; tangl -= pi2; anglorig -= pi2;}
	    while(angl < 0)   {angl += pi2; tangl += pi2; anglorig += pi2;}
	    if(Math.abs(tangl - angl) < 0.001)
		angl = tangl;
	    else
		jc = cc;

	    field = field + ((tfield - field) * cf);
	    if(Math.abs(tfield - field) < 0.1)
		field = tfield;
	    else
		jc = cc;
	}

	public boolean click(Coord c) {
	    anglorig = angl;
	    dragorig = c;
	    return(true);
	}

	public void drag(Coord c) {
		c = inversion(c, dragorig);
	    tangl = anglorig + ((float)(c.x - dragorig.x) / 100.0f);
	}

	public void release() {
	    if(isometric && (tfield > 100))
		tangl = (float)(Math.PI * 0.5 * (Math.floor(tangl / (Math.PI * 0.5)) + 0.5));
	}

	protected void chfield(float nf) {
	    tfield = nf;
	    tfield = Math.max(Math.min(tfield, sz.x * (float)Math.sqrt(2) / 8f), 50);
	    if(tfield > 100)
		release();
	}

	public boolean wheel(MouseWheelEvent ev) {
	    chfield(tfield + (float)ev.s * 10);
	    return(true);
	}

	public boolean keydown(KeyDownEvent ev) {
	    if(kb_camleft.key().match(ev)) {
		tangl = (float)(Math.PI * 0.5 * (Math.floor((tangl / (Math.PI * 0.5)) - 0.51) + 0.5));
		return(true);
	    } else if(kb_camright.key().match(ev)) {
		tangl = (float)(Math.PI * 0.5 * (Math.floor((tangl / (Math.PI * 0.5)) + 0.51) + 0.5));
		return(true);
	    } else if(kb_camin.key().match(ev)) {
		chfield(tfield - 50);
		return(true);
	    } else if(kb_camout.key().match(ev)) {
		chfield(tfield + 50);
		return(true);
	    } else if(kb_camreset.key().match(ev)) {
		tangl = angl + (float)Utils.cangle(-(float)Math.PI * 0.25f - angl);
		chfield(dfield);
		return(true);
	    }
	    return(false);
	}

	@Override
	public nurgling.sessions.CameraState captureState() {
	    return new nurgling.sessions.CameraState("SOrthoCam", tfield, tangl);
	}

	@Override
	public void applyState(nurgling.sessions.CameraState state) {
	    if (state == null) return;
	    // Apply rotation regardless of camera type (set both target and current for instant change)
	    this.tangl = state.rotation;
	    this.angl = state.rotation;
	    this.anglorig = state.rotation; // Also set origin to prevent snap-back
	    // Only apply zoom if camera types match
	    if ("SOrthoCam".equals(state.cameraType)) {
		this.tfield = state.zoom;
		this.field = state.zoom;
	    }
	}
    }
    static {camtypes.put("ortho", SOrthoCam.class);}

    @RName("mapview")
    public static class $_ implements Factory {
	public Widget create(UI ui, Object[] args) {
	    Coord sz = UI.scale((Coord)args[0]);
	    Coord2d mc = ((Coord)args[1]).mul(posres);
	    long pgob = -1;
	    if(args.length > 2)
		pgob = Utils.uiv(args[2]);
	    return(new NMapView(sz, ui.sess.glob, mc, pgob));
	}
    }
    
    public MapView(Coord sz, Glob glob, Coord2d cc, long plgob) {
	super(sz);
	this.glob = glob;
	this.cc = cc;
	this.plgob = plgob;
	basic.add(new Outlines(false));
	basic.add(this.gobs = new Gobs());
	basic.add(this.terrain = new Terrain());
	this.clickmap = new ClickMap();
	clmaptree.add(clickmap);
	setcanfocus(true);
    }
    
    protected void envdispose() {
	if(directionalShadows != null) { directionalShadows.dispose(); directionalShadows = null; }
	if(smap != null) {
	    smap.dispose(); smap = null;
	    slist.dispose(); slist = null;
	}
	super.envdispose();
    }

    public void dispose() {
		remembered.clear();
		if(gobs!=null && gobs.slot!=null)
			gobs.slot.remove();
		if(clmaplist!=null)
			clmaplist.dispose();
		if(clobjlist!=null)
			clobjlist.dispose();
		super.dispose();
		sceneDebug.dispose();
    }

    public boolean visol(String tag) {
	synchronized(oltags) {
	    return(oltags.containsKey(tag));
	}
    }

    public void enol(String tag) {
	synchronized(oltags) {
	    oltags.put(tag, oltags.getOrDefault(tag, 0) + 1);
	}
    }

    public void disol(String tag) {
	synchronized(oltags) {
	    Integer rc = oltags.get(tag);
	    if((rc != null) && (--rc > 0))
		oltags.put(tag, rc);
	    else
		oltags.remove(tag);;
	}
    }

    private final Gobs gobs;
    private class Gobs implements RenderTree.Node, OCache.ChangeCallback {
	final OCache oc = glob.oc;
	final Map<Gob, Loader.Future<?>> adding = new HashMap<>();
	final Map<Gob, RenderTree.Slot> current = new HashMap<>();
	RenderTree.Slot slot;

	private void addgob(Gob ob) {
	    RenderTree.Slot slot = this.slot;
	    if(slot == null)
		return;
	    synchronized(ob) {
		synchronized(this) {
		    if(!adding.containsKey(ob))
			return;
		}
		RenderTree.Slot nslot;
		try {
		    nslot = slot.add(ob.placed);
		} catch(RenderTree.SlotRemoved e) {
		    /* Ignore here as there is a harmless remove-race
		     * on disposal. */
		    return;
		}
		synchronized(this) {
		    if(adding.remove(ob) != null)
			current.put(ob, nslot);
		    else
			nslot.remove();
		}
	    }
	}

	public void added(RenderTree.Slot slot) {
	    synchronized(this) {
		if(this.slot != null)
		    throw(new RuntimeException());
		this.slot = slot;
		synchronized(oc) {
		    for(Gob ob : oc)
			adding.put(ob, glob.loader.defer(() -> addgob(ob), null));
		    oc.callback(this);
		}
	    }
	}

	public void removed(RenderTree.Slot slot) {
	    synchronized(this) {
		if(this.slot != slot)
		    throw(new RuntimeException());
		this.slot = null;
		oc.uncallback(this);
		Collection<Loader.Future<?>> tasks = new ArrayList<>(adding.values());
		adding.clear();
		for(Loader.Future<?> task : tasks)
		    task.restart();
		current.clear();
	    }
	}

	public void added(Gob ob) {
	    synchronized(this) {
		if(current.containsKey(ob))
		    throw(new RuntimeException());
		adding.put(ob, glob.loader.defer(() -> addgob(ob), null));
	    }
	}

	public void removed(Gob ob) {
	    RenderTree.Slot slot;
	    synchronized(this) {
		slot = current.remove(ob);
		if(slot == null) {
		    Loader.Future<?> t = adding.remove(ob);
		    if(t != null)
			t.restart();
		}
	    }
	    if(slot != null) {
		try {
		    slot.remove();
		} catch(RenderTree.SlotRemoved e) {
		    /* Ignore here as there is a harmless remove-race
		     * on disposal. */
		}
	    }
	}

	public Loading loading() {
	    synchronized(this) {
		if(adding.isEmpty())
		    return(null);
		for(Loader.Future<?> t : adding.values()) {
		    Loading l = t.lastload();
		    if(l != null)
			return(l);
		}
	    }
	    return(new Loading("Loading objects..."));
	}
    }

    public static class MapRaster extends RenderTree.Node.Track1 {
	/* nurgling: in Commander mode the live ground covers the session's
	 * whole loaded area (3x3 grids = 12x12 cuts) wherever the camera is
	 * in it, so panning shows ground that is all there instead of a
	 * patch of live ground chasing the camera through remembered ground. */
	static final int COMMANDER_VIEW = 7;

	static boolean commanderWide() {
	    return(nurgling.sessions.SessionManager.getInstance().squad().commander());
	}

	public MapRaster(MCache map, int view)
	{
		this.map = map;
		this.view = view;
	}
	int view;
	protected final MCache map;
	public Area area;
	Loading lastload = new Loading("Initializing map...");

	protected abstract class Grid<T> extends RenderTree.Node.Track1 {
	    final Map<Coord, Pair<T, RenderTree.Slot>> cuts = new HashMap<>();
	    final boolean position;
	    public Loading lastload = new Loading("Initializing map...");

	    Grid(boolean position) {
		this.position = position;
	    }

	    public Grid() {this(true);}

	    protected abstract T getcut(Coord cc);
	    RenderTree.Node produce(T cut) {return((RenderTree.Node)cut);}

	    public void tick() {
		if(slot == null)
		    return;
		/* nurgling: a background session keeps no meshes (MCache.meshes);
		 * let go of every cut so they can be freed. */
		if(!map.meshes()) {
		    clear();
		    this.lastload = null;
		    return;
		}
		Loading curload = null;
		boolean wide = commanderWide();
		for(Coord cc : area) {
		    /* nurgling: the commander's wide area reaches past the loaded grids; never ask the server for those. */
		    if(wide && !map.checkGrid(cc.div(MCache.cutn)))
			continue;
		    try {
			T cut = getcut(cc);
			Pair<T, RenderTree.Slot> cur = cuts.get(cc);
			if((cur == null) || (cur.a != cut)) {
			    double started = Utils.rtime();
			    Coord2d pc = cc.mul(MCache.cutsz).mul(tilesz);
			    RenderTree.Node draw = produce(cut);
			    Pipe.Op cs = null;
			    if(position)
				cs = Location.xlate(new Coord3f((float)pc.x, -(float)pc.y, 0));
			    cuts.put(cc, new Pair<>(cut, slot.add(draw, cs)));
			    if(cur != null)
				cur.b.remove();
			    nurgling.diagnostics.MovementTrace.mapCut(map, cc, started,
				"attach " + getClass().getName());
			}
		    } catch(Loading l) {
			l.boostprio(5);
			curload = l;
		    }
		}
		this.lastload = curload;
		for(Iterator<Map.Entry<Coord, Pair<T, RenderTree.Slot>>> i = cuts.entrySet().iterator(); i.hasNext();) {
		    Map.Entry<Coord, Pair<T, RenderTree.Slot>> ent = i.next();
		    if(!area.contains(ent.getKey())) {
			double started = Utils.rtime();
			ent.getValue().b.remove();
			nurgling.diagnostics.MovementTrace.mapCut(map, ent.getKey(), started,
			    "remove " + getClass().getName());
			i.remove();
		    }
		}
	    }

	    public void removed(RenderTree.Slot slot) {
		super.removed(slot);
		cuts.clear();
	    }

	    void clear() {
		for(Pair<T, RenderTree.Slot> cut : cuts.values())
		    cut.b.remove();
		cuts.clear();
	    }
	}

	public void tick() {
	    /* XXX: Should be taken out of the main rendering
	     * loop. Probably not a big deal, but still. */
	    try {
		if(NUtils.getGameUI()==null || NUtils.getGameUI().map == null)
			return;
		Coord cc = new Coord2d(NUtils.getGameUI().map.getcc()).floor(tilesz).div(MCache.cutsz);
		int r = commanderWide() ? COMMANDER_VIEW : view;
		area = new Area(cc.sub(r, r), cc.add(r, r).add(1, 1));
		lastload = null;
	    } catch(Loading l) {
		l.boostprio(5);
		lastload = l;
	    }
	}

	public Loading loading() {
	    if(this.lastload != null)
		return(this.lastload);
	    return(null);
	}
    }

    public final Terrain terrain;

    /* nurgling: the ground of explored grids past the live terrain, drawn
     * out of the map file (Options > World > Remembered ground). */
    public final nurgling.render.remembered.RememberedGround remembered = new nurgling.render.remembered.RememberedGround(this);

    /* The cameras' far plane: past the remembered ground while it is on. */
    public float zfar() {
	return(nurgling.render.remembered.RememberedGround.zfar(5000));
    }

    /* Whether the live terrain has this cut (session cut coords) in the scene. */
    public boolean livecut(Coord cc) {
	return(terrain.main.cuts.containsKey(cc));
    }

    /* nurgling: {cuts the live terrain has in the scene, cuts it wants}
     * around the camera centre, or null before its first tick. */
    public int[] terrainfill() {
	Area a = terrain.area;
	if(a == null)
	    return(null);
	int drawn = 0, wanted = 0;
	for(Coord c : a) {
	    /* Only cuts that can be built count: a cut reads into its neighbours, so one at the rim of the loaded
	     * grids never builds (and Commander mode's area reaches past them). */
	    if(!buildable(c))
		continue;
	    wanted++;
	    if(terrain.main.cuts.containsKey(c))
		drawn++;
	}
	return(new int[] {drawn, wanted});
    }

    private boolean buildable(Coord cut) {
	for(int dx = -1; dx <= 1; dx++) {
	    for(int dy = -1; dy <= 1; dy++) {
		if(!glob.map.checkGrid(cut.add(dx, dy).div(MCache.cutn)))
		    return(false);
	    }
	}
	return(true);
    }

    /* The cuts the live terrain draws, or null before its first tick. */
    public Area terrainarea() {
	return(terrain.area);
    }

    /* Where the camera's eye is, in render coordinates (y inverted). */
    public Coord3f cameye() {
	return(camera.view.fin(Matrix4f.id).invert().mul4(Coord3f.o));
    }

    public class Terrain extends MapRaster {
	final Grid main = new Grid<MapMesh>() {
		protected MapMesh getcut(Coord cc) {
		    return(map.getcut(cc));
		}
	    };
	final Grid flavobjs = new Grid<RenderTree.Node>(false) {
		protected RenderTree.Node getcut(Coord cc) {
		    return(map.getfo(cc));
		}
	    };

	private Terrain() {
		super(glob.map, MapView.this.view);
	}

	public void tick() {
	    super.tick();
	    if(area != null) {
		try(nurgling.diagnostics.MovementTrace.Stage part = nurgling.diagnostics.MovementTrace.stage(ui, "terrain-meshes")) {
		    main.tick();
		}
		try(nurgling.diagnostics.MovementTrace.Stage part = nurgling.diagnostics.MovementTrace.stage(ui, "terrain-decoration")) {
		    flavobjs.tick();
		}
	    }
	}

	public void added(RenderTree.Slot slot) {
	    slot.add(main);
	    slot.add(flavobjs);
	    super.added(slot);
	}

	public Loading loading() {
	    Loading ret = super.loading();
	    if(ret != null)
		return(ret);
	    if((ret = main.lastload) != null)
		return(ret);
	    if((ret = flavobjs.lastload) != null)
		return(ret);
	    return(null);
	}
    }

    public class Overlay extends MapRaster {
	final OverlayInfo id;
	int rc = 0;
	boolean used;

	final Grid base = new Grid<RenderTree.Node>() {
		protected RenderTree.Node getcut(Coord cc) {
		    return(map.getolcut(id, cc));
		}
	    };
	final Grid outl = new Grid<RenderTree.Node>() {
		protected RenderTree.Node getcut(Coord cc) {
		    return(map.getololcut(id, cc));
		}
	    };

	public Overlay(OverlayInfo id) {
		super(glob.map, MapView.this.view);
		this.id = id;
	}

	public void tick() {
	    super.tick();
	    if(area != null) {
		base.tick();
		outl.tick();
	    }
	}

	public void added(RenderTree.Slot slot) {
	    slot.add(base, id.mat());
	    Material omat = id.omat();
	    if(omat != null)
		slot.add(outl, omat);
	    super.added(slot);
	}

	public Loading loading() {
	    Loading ret = super.loading();
	    if(ret != null)
		return(ret);
	    if((ret = base.lastload) != null)
		return(ret);
	    return(null);
	}

	public void remove() {
	    slot.remove();
	}
    }

	public void addCustomOverlay(Integer id){
		NOverlay n;
		nols.put(id ,n = new NOverlay(id));
		basic.add(n);
	}

	public void addCustomOverlay(Integer id, NOverlay ol){
		nols.put(id ,ol);
		basic.add(ol);
	}


    private final Map<String, Integer> oltags = new HashMap<>();
    private final Map<OverlayInfo, Overlay> ols = new HashMap<>();
    {oltags.put("show", 1);}
    protected void oltick() {
	try {
	    for(Overlay ol : ols.values())
		ol.used = false;
	    if(terrain.area != null) {
		for(OverlayInfo id : glob.map.getols(terrain.area.mul(MCache.cutsz))) {
		    boolean vis = false;
		    synchronized(oltags) {
			for(String tag : id.tags()) {
			    if(oltags.containsKey(tag)) {
				vis = true;
				break;
			    }
			}
		    }
		    if(vis) {
			Overlay ol = ols.get(id);
			if(ol == null) {
			    try {
				basic.add(ol = new Overlay(id));
				ols.put(id, ol);
			    } catch(Loading l) {
				l.boostprio(2);
				continue;
			    }
			}
			ol.used = true;
		    }
		}
	    }
	    for(Iterator<Overlay> i = ols.values().iterator(); i.hasNext();) {
		Overlay ol = i.next();
		if(!ol.used) {
		    ol.remove();
		    i.remove();
		}
	    }
	} catch(Loading l) {
	    l.boostprio(2);
	}
	for(Overlay ol : ols.values())
	    ol.tick();
    }

    private static final Material gridmat = new Material(new BaseColor(255, 255, 255, 48), States.maskdepth, new MapMesh.OLOrder(null),
							 Location.xlate(new Coord3f(0, 0, 0.5f))   /* Apparently, there is no depth bias for lines. :P */
							 );
    private class GridLines extends MapRaster {
	final Grid grid = new Grid<RenderTree.Node>() {
		protected RenderTree.Node getcut(Coord cc) {
		    return(map.getcut(cc).grid());
		}
	    };

	private GridLines() {
		super(glob.map, MapView.this.view);
	}

	public void tick() {
	    super.tick();
	    if(area != null)
		grid.tick();
	}

	public void added(RenderTree.Slot slot) {
	    slot.ostate(gridmat);
	    slot.add(grid);
	    super.added(slot);
	}

	public void remove() {
	    slot.remove();
	}
    }

    GridLines gridlines = null;
    public void showgrid(boolean show) {
	if((gridlines == null) && show) {
	    basic.add(gridlines = new GridLines());
	} else if((gridlines != null) && !show) {
	    gridlines.remove();
	    gridlines = null;
	}
    }

    static class MapClick extends Clickable {
	final MapMesh cut;

	MapClick(MapMesh cut) {
	    this.cut = cut;
	}

	public String toString() {
	    return(String.format("#<mapclick %s>", cut));
	}
    }

    private final ClickMap clickmap;
    private class ClickMap extends MapRaster {
		public ClickMap()
		{
			super(glob.map, MapView.this.view);
		}

		final Grid grid = new Grid<MapMesh>() {
		protected MapMesh getcut(Coord cc) {
		    return(map.getcut(cc));
		}
		RenderTree.Node produce(MapMesh cut) {
		    return(new MapClick(cut).apply(cut.flat));
		}
	    };

	public void tick() {
	    super.tick();
	    if(area != null) {
		grid.tick();
	    }
	}

	public void added(RenderTree.Slot slot) {
	    slot.add(grid);
	    super.added(slot);
	}

	public Loading loading() {
	    Loading ret = super.loading();
	    if(ret != null)
		return(ret);
	    if((ret = grid.lastload) != null)
		return(ret);
	    return(null);
	}
    }

    public String camstats() {
	String cc;
	try {
	    Coord3f c = getcc();
	    cc = String.format("(%.1f %.1f %.1f)", c.x / tilesz.x, c.y / tilesz.y, c.z / tilesz.x);
	} catch(Loading l) {
	    cc = "<nil>";
	}
	return(String.format("C: %s, Cam: %s", cc, camera.stats()));
    }

    public String stats() {
	String ret = String.format("Tree %s", tree.stats());
	if(back != null)
	    ret = String.format("%s, Inst %s, Draw %s", ret, instancer.stats(), back.stats());
	return(ret);
    }

    private Coord3f smapcc = null;
    private volatile ShadowMap.ShadowList slist = null;
    private volatile ShadowMap smap = null;
    private volatile nurgling.render.DirectionalShadows directionalShadows;
    private double lsmch = 0;
    private void updsmap(DirLight light) {
	nurgling.render.NGfx.Settings graphics = nurgling.render.NGfx.effective(ui.getenv());
	boolean improved = graphics.bettershadows && outdoorLighting();
	if(improved && light != null && instancer != null) {
	    Coord3f center;
	    try { center = getcc().invy(); } catch(Loading loading) { return; }
	    if(smap != null) {
	        ShadowMap sm = smap;
	        smap = null;
	        basic(ShadowMap.class,null);
	        instancer.remove(slist); retire(slist); slist=null;
	        retire(sm::dispose); smapcc=null;
	    }
	    if(directionalShadows == null || directionalShadows.master() != instancer) {
	        retire(directionalShadows);
	        directionalShadows = new nurgling.render.DirectionalShadows(instancer);
	    }
	    basic(nurgling.render.DirectionalShadows.class,directionalShadows.update(light,center));
	    return;
	}
	if(directionalShadows != null) {
	    basic(nurgling.render.DirectionalShadows.class,null);
	    retire(directionalShadows); directionalShadows=null;
	}
	boolean usesdw = ui.gprefs.lshadow.val && light != null;
	int filter = 0;
	int sdwres = ui.gprefs.shadowres.val;
	sdwres = (sdwres < 0) ? (2048 >> -sdwres) : (2048 << sdwres);
	if(usesdw) {
	    Coord3f dir, cc;
	    try {
		dir = new Coord3f(-light.dir[0], -light.dir[1], -light.dir[2]);
		cc = getcc().invy();
	    } catch(Loading l) {
		return;
	    }
	    /* Built in a local and published whole: the present thread
	     * draws whatever smap holds, and a map without its position
	     * yet has no depth target. */
	    ShadowMap sm = smap;
	    if(sm == null) {
		if(instancer == null)
		    return;
		slist = new ShadowMap.ShadowList(instancer);
		sm = new ShadowMap(new Coord(sdwres, sdwres), 750, 5000, 1, filter);
	    } else if((sm.lbuf.w != sdwres) || (sm.soft != filter)) {
		smap = null;
		basic(ShadowMap.class, null);
		retire(sm::dispose);
		sm = new ShadowMap(new Coord(sdwres, sdwres), 750, 5000, 1, filter);
		smapcc = null;
	    }
	    sm = sm.light(light);
	    boolean ch = false;
	    double now = Utils.rtime();
	    if((smapcc == null) || (smapcc.dist(cc) > 50)) {
		smapcc = cc;
		ch = true;
	    } else {
		if(now - lsmch > 0.1)
		    ch = true;
	    }
	    if(ch || !sm.haspos()) {
		sm = sm.setpos(smapcc.add(dir.neg().mul(1000f)), dir);
		lsmch = now;
	    }
	    smap = sm;
	    basic(ShadowMap.class, sm);
	} else {
	    if(smap != null) {
		ShadowMap sm = smap;
		smap = null;
		instancer.remove(slist);
		retire(sm::dispose);
		retire(slist); slist = null;
		basic(ShadowMap.class, null);
	    }
	    smapcc = null;
	}
    }

    private void drawsmap(Render out) {
	/* Each read once: the UI thread replaces these while the present
	 * thread draws. */
	nurgling.render.DirectionalShadows ds = directionalShadows;
	if(ds != null) ds.draw(out);
	ShadowMap sm = smap;
	ShadowMap.ShadowList sl = slist;
	if((sm != null) && (sl != null))
	    sm.update(out, sl);
    }

    public DirLight amblight = null;
    private float rainCloudCover = 0;
    private float clearWeatherLight = 0;
    private RenderTree.Slot s_amblight = null;
    private final nurgling.render.InteriorTiles interiorTiles = new nurgling.render.InteriorTiles();
    public boolean outdoorLighting() {
	Gob player = player();
	Coord2d position = (player == null) ? cc : player.rc;
	Boolean inside = (position == null) ? null : interiorTiles.inside(glob.map, position.floor(MCache.tilesz));
	if(Boolean.TRUE.equals(inside) || (inside == null && plgob >= 0)) return false;
	synchronized(glob) {
	    return nurgling.render.WorldLighting.outdoors(glob.lightdif, glob.tlightdif);
	}
    }
    private void amblight() {
	synchronized(glob) {
	    boolean outdoors = outdoorLighting();
	    nurgling.render.NGfx.Settings graphics = nurgling.render.NGfx.effective(ui.getenv());
	    // An explicit debug time override always previews, even indoors or underground.
	    if(sceneDebug.hasTime()) {
		amblight = sceneDebug.light();
	    } else if(glob.lightamb != null) {
		// Auto-exposure is night vision when it is in effect; never stack the light boost on it.
		boolean expo = graphics.autoexp;
		amblight = new DirLight(expo ? glob.lightamb : glob.blightamb,
		        expo ? glob.lightdif : glob.blightdif,
		        expo ? glob.lightspc : glob.blightspc,
		        Coord3f.o.sadd((float)glob.lightelev, (float)glob.lightang, 1f));
		amblight.prio(100);
	    } else {
		amblight = null;
	    }
	    basic(nurgling.render.WorldLighting.Smooth.class,
	            outdoors && ((graphics.worldlight && graphics.worldlightstrength > 0) || graphics.bettershadows) ? nurgling.render.WorldLighting.smooth : null);
	    if((outdoors || sceneDebug.hasTime()) && graphics.worldlight && (sceneDebug.hasTime() || glob.ast != null)) {
		amblight = nurgling.render.WorldLighting.apply(amblight,
		        sceneDebug.hasTime() ? sceneDebug.minutes() / 1440.0 : glob.ast.dt,
		        graphics.worldlightstrength, clearWeatherLight, graphics.autoexp);
	    }
	    if((outdoors || sceneDebug.hasWeather()) && graphics.enabled)
		amblight = nurgling.render.RainLighting.apply(amblight, rainCloudCover);
	}
	if(s_amblight != null) {
	    s_amblight.remove();
	    s_amblight = null;
	}
	if(amblight != null)
	    s_amblight = basic.add(amblight);
    }

    public static class LightCompiler {
	public final GSettings gprefs;
	private final Lighting.LightGrid zgrid;
	private final int maxlights;

	public LightCompiler(GSettings gprefs) {
	    this.gprefs = gprefs;
	    if(gprefs == null) {
		zgrid = null;
		maxlights = 0;
	    } else {
		maxlights = gprefs.maxlights.val;
		if(gprefs.lightmode.val == GSettings.LightMode.ZONED) {
		    zgrid = new Lighting.LightGrid(64, 64, 64);
		    if(maxlights != 0)
			zgrid.maxlights = maxlights;
		} else {
		    zgrid = null;
		}
	    }
	}

	public boolean valid(GSettings prefs) {
	    return((prefs == gprefs) ||
		   (((prefs == null) == (gprefs == null)) &&
		    (prefs.lightmode.val == gprefs.lightmode.val) &&
		    (prefs.maxlights.val == gprefs.maxlights.val)));
	}

	public Pipe.Op compile(Object[][] params, Projection proj) {
	    if(zgrid == null) {
		Lighting.SimpleLights ret = new Lighting.SimpleLights(params);
		if(maxlights != 0)
		    ret.maxlights = maxlights;
		return(ret);
	    } else {
		return(zgrid.compile(params, proj));
	    }
	}
    }

    private LightCompiler lighting;
    protected void lights() {
	/* Compiling frees the previous light grid before the new one is
	 * set; under the tree lock no draw list reads the state between. */
	try(Locked lk = tree.lock()) {
	    GSettings gprefs = basic.state().get(GSettings.slot);
	    if((lighting == null) || !lighting.valid(gprefs)) {
		basic(Light.class, null);
		lighting = new LightCompiler(gprefs);
	    }
	    Projection proj = (camera == null) ? new Projection(Matrix4f.id) : camera.proj;
	    basic(Light.class, Pipe.Op.compose(lights, lighting.compile(lights.params(), proj)));
	}
    }

    public static final Uniform amblight_idx = new Uniform(Type.INT, p -> {
	    DirLight light = ((MapView)((WidgetContext)p.get(RenderContext.slot)).widget()).amblight;
	    Light.LightList lights = p.get(Light.lights);
	    int idx = -1;
	    if(light != null)
		idx = lights.index(light);
	    return(idx);
	}, RenderContext.slot, Light.lights);

    private final Map<RenderTree.Node, RenderTree.Slot> rweather = new HashMap<>();
    public Collection<Glob.Weather> weather() {
	// A debug weather override previews regardless of terrain; otherwise only outdoors.
	return((outdoorLighting() || sceneDebug.hasWeather()) ? sceneDebug.weather(glob.weather()) : glob.weather());
    }

    private void updweather() {
	Glob.Weather[] wls = weather().toArray(new Glob.Weather[0]);
	Pipe.Op[] wst = new Pipe.Op[wls.length];
	for(int i = 0; i < wls.length; i++)
	    wst[i] = wls[i].state();
	try(nurgling.diagnostics.MovementTrace.Stage stage = nurgling.diagnostics.MovementTrace.stage(ui, "weather-state")) {
	    /* Only Vulkan rebuilds programs when a reserved weather slot changes to or
	     * from null; OpenGL updates uniforms alone and then reads the missing state
	     * (CloudShadow.cdir NPE), so it keeps the plain definition-change path. */
	    boolean gl = (ui != null) && (ui.getenv() instanceof haven.render.gl.GLEnvironment);
	    basic(Glob.Weather.class, gl ? Pipe.Op.compose(wst) : WeatherState.compose(wst));
	} catch(Loading l) {
	}
	Collection<RenderTree.Node> old =new ArrayList<>(rweather.keySet());
	for(Glob.Weather w : wls) {
	    if(w instanceof RenderTree.Node) {
		RenderTree.Node n = (RenderTree.Node)w;
		old.remove(n);
		if(rweather.get(n) == null) {
		    try {
			rweather.put(n, basic.add(n));
		    } catch(Loading l) {
		    }
		}
	    }
	}
	for(RenderTree.Node rem : old)
	    rweather.remove(rem).remove();
    }

    public RenderTree.Slot drawadd(RenderTree.Node extra) {
	return(basic.add(extra));
    }

    /* nurgling: called many times per frame; the lookup boxes the id
     * each time. The cached gob is reused while it is still the
     * player's and still in the world. */
    private Gob plcache = null;
    public Gob player() {
	long id = plgob;
	if(id < 0)
	    return(null);
	Gob c = plcache;
	if((c != null) && (c.id == id) && !c.removed)
	    return(c);
	return(plcache = glob.oc.getgob(id));
    }
    
    /* nurgling: the camera centre's offset from the player (:commander
     * far/pan), or null to stay on the player. Where the ground under it is
     * not loaded, the player's height stands in and ccfallback counts it. */
    public volatile Coord2d ccoff = null;
    public volatile int ccfallback = 0;
    /* nurgling: the commander camera's point in this session's frame, or
     * null to look at the player. Set by the commander (CommanderView on
     * the session on screen, CommanderTick on a warm background one). */
    public volatile Coord2d camfocus = null;
    private float lastccz = 0;

    public Coord3f getcc() {
	Coord2d cf = camfocus;
	if(cf != null) {
	    double z;
	    try {
		z = glob.map.getcz(cf);
	    } catch(Loading l) {
		z = remembered.height(cf);
		if(Double.isNaN(z)) {
		    ccfallback++;
		    z = lastccz;
		}
	    }
	    lastccz = (float)z;
	    return(Coord3f.of((float)cf.x, (float)cf.y, (float)z));
	}
	/* nurgling: this view's own player, never NUtils.player(). getcc() also runs on the shared
	 * Loader thread (the placement ghost starts here), where NUtils resolves to the session on
	 * screen: a background session's ghost then waited forever for ground it never loads. */
	Gob pl = player();
	if(pl != null) {
	    Coord2d off = ccoff;
	    Coord3f pc = pl.getrenderc();
	    lastccz = pc.z;
	    if(off == null)
		return(pc);
	    Coord2d at = Coord2d.of(pc).add(off);
	    try {
		return(glob.map.getzp(at));
	    } catch(Loading l) {
		ccfallback++;
		return(Coord3f.of((float)at.x, (float)at.y, pc.z));
	    }
	} else
		return(glob.map.getzp(cc));
	}

    public static class Clicklist implements RenderList<Rendered>, RenderList.Adapter {
	public static final Pipe.Op clickbasic = Pipe.Op.compose(new States.Depthtest(States.Depthtest.Test.LE),
								 new States.Facecull(),
								 Homo3D.state);
	private static final int MAXID = 0xffffff;
	private final RenderList.Adapter master;
	private final boolean doinst;
	private final ProxyPipe basic = new ProxyPipe();
	private final Map<Slot<? extends Rendered>, Clickslot> slots = new HashMap<>();
	private final Map<Integer, Clickslot> idmap = new HashMap<>();
	private DefPipe curbasic = null;
	private RenderList<Rendered> back;
	private DrawList draw;
	private InstanceList instancer;
	private int nextid = 1;

	public class Clickslot implements Slot<Rendered> {
	    public final Slot<? extends Rendered> bk;
	    public final int id;
	    final Pipe idp;
	    private GroupPipe state;

	    public Clickslot(Slot<? extends Rendered> bk, int id) {
		this.bk = bk;
		this.id = id;
		this.idp = new SinglePipe<>(FragID.id, new FragID.ID(id));
	    }

	    public Rendered obj() {
		return(bk.obj());
	    }

	    public GroupPipe state() {
		if(state == null)
		    state = new IDState(bk.state());
		return(state);
	    }

	    private class IDState implements GroupPipe {
		static final int idx_bas = 0, idx_idp = 1, idx_back = 2;
		final GroupPipe back;

		IDState(GroupPipe back) {
		    this.back = back;
		}

		public Pipe group(int idx) {
		    switch(idx) {
		    case idx_bas: return(basic);
		    case idx_idp: return(idp);
		    default: return(back.group(idx - idx_back));
		    }
		}

		public int gstate(int id) {
		    if(id == FragID.id.id)
			return(idx_idp);
		    if(State.Slot.byid(id).type == State.Slot.Type.GEOM) {
			int ret = back.gstate(id);
			if(ret >= 0)
			    return(ret + idx_back);
		    }
		    if((id < curbasic.mask.length) && curbasic.mask[id])
			return(idx_bas);
		    return(-1);
		}

		public int nstates() {
		    return(Math.max(Math.max(back.nstates(), curbasic.mask.length), FragID.id.id + 1));
		}
	    }
	}

	public Clicklist(RenderList.Adapter master, boolean doinst) {
	    this.master = master;
	    this.doinst = doinst;
	    asyncadd(this.master, Rendered.class);
	}

	public void add(Slot<? extends Rendered> slot) {
	    if(slot.state().get(Clickable.slot) == null)
		return;
	    int id;
	    while(idmap.get(id = nextid) != null) {
		if(++nextid > MAXID)
		    nextid = 1;
	    }
	    Clickslot ns = new Clickslot(slot, id);
	    if(back != null)
		back.add(ns);
	    if(((slots.put(slot, ns)) != null) || (idmap.put(id, ns) != null))
		throw(new AssertionError());
	}

	public void remove(Slot<? extends Rendered> slot) {
	    Clickslot cs = slots.remove(slot);
	    if(cs != null) {
		if(idmap.remove(cs.id) != cs)
		    throw(new AssertionError());
		if(back != null)
		    back.remove(cs);
	    }
	}

	public void update(Slot<? extends Rendered> slot) {
	    if(back != null) {
		Clickslot cs = slots.get(slot);
		if(cs != null) {
		    cs.state = null;
		    back.update(cs);
		}
	    }
	}

	public void update(Pipe group, int[] statemask) {
	    if(back != null)
		back.update(group, statemask);
	}

	public Locked lock() {
	    return(master.lock());
	}

	public Iterable<? extends Slot<?>> slots() {
	    return(slots.values());
	}

	/* Shouldn't have to care. */
	public <R> void add(RenderList<R> list, Class<? extends R> type) {}
	public void remove(RenderList<?> list) {}

	public void basic(Pipe.Op st) {
	    try(Locked lk = lock()) {
		DefPipe buf = new DefPipe();
		buf.prep(st);
		if(curbasic != null) {
		    if(curbasic.maskdiff(buf).length != 0)
			throw(new RuntimeException("changing clickbasic definition mask is not supported"));
		}
		int[] mask = basic.dupdate(buf);
		curbasic = buf;
		if(back != null)
		    back.update(basic, mask);
	    }
	}

	public Coord sz() {
	    return(basic.get(States.viewport).area.sz());
	}

	public void draw(Render out) {
	    if((draw == null) || !out.env().compatible(draw)) {
		if(draw != null)
		    dispose();
		draw = out.env().drawlist().async(false).desc("click-list: " + this);
		if(doinst) {
		    instancer = new InstanceList(this);
		    instancer.add(draw, Rendered.class);
		    instancer.asyncadd(this, Rendered.class);
		    back = instancer;
		} else {
		    draw.asyncadd(this, Rendered.class);
		    back = draw;
		}
	    }
	    try(Locked lk = lock()) {
		if(instancer != null)
		    instancer.commit(out);
		draw.draw(out);
	    }
	}

	public void get(Render out, Coord c, Consumer<ClickData> cb) {
	    if(!c.isect(Coord.z, this.sz())) {
		Utils.defer(() -> cb.accept(null));
		return;
	    }
	    out.pget(basic, FragID.fragid, Area.sized(Coord.of(c.x, sz().y - c.y), new Coord(1, 1)), new VectorFormat(1, NumberFormat.SINT32), data -> {
		    int id = data.getInt(0);
		    if(id == 0) {
			cb.accept(null);
			return;
		    }
		    Clickslot cs = idmap.get(id);
		    if(cs == null) {
			cb.accept(null);
			return;
		    }
		    cb.accept(new ClickData(cs.bk.state().get(Clickable.slot), (RenderTree.Slot)cs.bk.cast(RenderTree.Node.class)));
		});
	}

	public void fuzzyget(Render out, Coord c, int rad, Consumer<ClickData> cb) {
	    Coord gc = Coord.of(c.x, sz().y - 1 - c.y);
	    Area area = new Area(gc.sub(rad, rad), gc.add(rad + 1, rad + 1)).overlap(Area.sized(Coord.z, this.sz()));
	    if(area == null) {
		Utils.defer(() -> cb.accept(null));
		return;
	    }
	    out.pget(basic, FragID.fragid, area, new VectorFormat(1, NumberFormat.SINT32), data -> {
		    Clickslot cs;
		    {
			int id = data.getInt(area.ridx(gc) * 4);
			if((id != 0) && ((cs = idmap.get(id)) != null)) {
			    cb.accept(new ClickData(cs.bk.state().get(Clickable.slot), (RenderTree.Slot)cs.bk.cast(RenderTree.Node.class)));
			    return;
			}
		    }
		    int maxr = Integer.MAX_VALUE;
		    Map<Clickslot, Integer> score = new HashMap<>();
		    for(Coord fc : area) {
			int id = data.getInt(area.ridx(fc) * 4);
			if((id == 0) || ((cs = idmap.get(id)) == null))
			    continue;
			int r = (int)Math.round(fc.dist(gc) * 10);
			if(r < maxr) {
			    score.clear();
			    maxr = r;
			} else if(r > maxr) {
			    continue;
			}
			score.put(cs, score.getOrDefault(cs, 0) + 1);
		    }
		    int maxscore = 0;
		    cs = null;
		    for(Map.Entry<Clickslot, Integer> ent : score.entrySet()) {
			if((cs == null) || (ent.getValue() > maxscore)) {
			    maxscore = ent.getValue();
			    cs = ent.getKey();
			}
		    }
		    if(cs == null) {
			cb.accept(null);
			return;
		    }
		    cb.accept(new ClickData(cs.bk.state().get(Clickable.slot), (RenderTree.Slot)cs.bk.cast(RenderTree.Node.class)));
		});
	}

	public void dispose() {
	    if(instancer != null) {
		instancer.dispose();
		instancer = null;
	    }
	    if(draw != null) {
		draw.dispose();
		draw = null;
	    }
	    back = null;
	}

	public String stats() {
	    if(back == null)
		return("");
	    return(String.format("Tree %s, Inst %s, Draw %s, Map %d", master.stats(), (instancer == null) ? null : instancer.stats(), draw.stats(), idmap.size()));
	}
    }

    private final RenderTree clmaptree = new RenderTree();
    private final Clicklist clmaplist = new Clicklist(clmaptree, false);
    private final Clicklist clobjlist = new Clicklist(tree, true);
    private FragID<Texture.Image<Texture2D>> clickid;
    private ClickLocation<Texture.Image<Texture2D>> clickloc;
    private DepthBuffer<Texture.Image<Texture2D>> clickdepth;
    private Pipe.Op curclickbasic;
    protected Pipe.Op clickbasic(Coord sz) {
	if((curclickbasic == null) || !clickid.image.tex.sz().equals(sz)) {
	    if(clickid != null) {
		clickid.image.tex.dispose();
		clickloc.image.tex.dispose();
		clickdepth.image.tex.dispose();
	    }
	    clickid = new FragID<>(new Texture2D(sz, DataBuffer.Usage.STATIC, new VectorFormat(1, NumberFormat.SINT32), null).image(0));
	    clickloc = new ClickLocation<>(new Texture2D(sz, DataBuffer.Usage.STATIC, new VectorFormat(2, NumberFormat.UNORM16), null).image(0));
	    clickdepth = new DepthBuffer<>(new Texture2D(sz, DataBuffer.Usage.STATIC, Texture.DEPTH, new VectorFormat(1, NumberFormat.FLOAT32), null).image(0));
	    curclickbasic = Pipe.Op.compose(Clicklist.clickbasic, clickid, clickdepth, new States.Viewport(Area.sized(Coord.z, sz)));
	}
	/* XXX: FrameInfo shouldn't be treated specially. Is a new
	 * Slot.Type in order, perhaps? */
	return(Pipe.Op.compose(curclickbasic, camera, conf.state().get(FrameInfo.slot)));
    }

    private void checkmapclick(Render out, Pipe.Op basic, Coord c, Consumer<Coord2d> cb) {
	new Object() {
	    MapMesh cut;
	    Coord2d pos;

	    {
		clmaplist.basic(Pipe.Op.compose(basic, clickloc));
		clmaplist.draw(out);
		if(clickdb) {
		    GOut.debugimage(out, clmaplist.basic, FragID.fragid, Area.sized(Coord.z, clmaplist.sz()), new VectorFormat(1, NumberFormat.SINT32),
				    img -> Debug.dumpimage(img, Debug.somedir("click1.png")));
		    GOut.debugimage(out, clmaplist.basic, ClickLocation.fragloc, Area.sized(Coord.z, clmaplist.sz()), new VectorFormat(3, NumberFormat.UNORM16),
				    img -> Debug.dumpimage(img, Debug.somedir("click2.png")));
		}
		clmaplist.get(out, c, cd -> {
			if(clickdb)
			    Debug.log.printf("map-id: %s\n", cd);
			if(cd != null)
			    this.cut = ((MapClick)cd.ci).cut;
			ckdone(1);
		    });
		out.pget(clmaplist.basic, ClickLocation.fragloc, Area.sized(Coord.of(c.x, clmaplist.sz().y - c.y), new Coord(1, 1)), new VectorFormat(2, NumberFormat.FLOAT32), data -> {
			pos = new Coord2d(data.getFloat(0), data.getFloat(4));
			if(clickdb)
			    Debug.log.printf("map-pos: %s\n", pos);
			ckdone(2);
		    });
	    }

	    int dfl = 0;
	    void ckdone(int fl) {
		synchronized(this) {
		    if((dfl |= fl) == 3) {
			if(cut == null)
			    cb.accept(null);
			else
			    cb.accept(new Coord2d(cut.ul).add(pos.mul(new Coord2d(cut.sz))).mul(tilesz));
		    }
		}
	    }
	};
    }
    
    private static int gobclfuzz = 3;
    private void checkgobclick(Render out, Pipe.Op basic, Coord c, Consumer<ClickData> cb) {
	clobjlist.basic(basic);
	clobjlist.draw(out);
	if(clickdb) {
	    GOut.debugimage(out, clobjlist.basic, FragID.fragid, Area.sized(Coord.z, clobjlist.sz()), new VectorFormat(1, NumberFormat.SINT32),
			  img -> Debug.dumpimage(img, Debug.somedir("click3.png")));
	    Consumer<ClickData> ocb = cb;
	    cb = cl -> {
		Debug.log.printf("obj-id: %s\n", cl);
		ocb.accept(cl);
	    };
	}
	clobjlist.fuzzyget(out, c, gobclfuzz, cb);
    }
    
    public void delay(Delayed d) {
	synchronized(delayed) {
	    delayed.add(d);
	}
    }

    public void delay2(Delayed d) {
	synchronized(delayed2) {
	    delayed2.add(d);
	}
    }

    protected void undelay(Collection<Delayed> list, GOut g) {
	synchronized(list) {
	    for(Delayed d : list)
		d.run(g);
	    list.clear();
	}
    }

    static class PolText {
	Text text; double tm;
	PolText(Text text, double tm) {this.text = text; this.tm = tm;}
    }

    private static final Text.Furnace polownertf = new PUtils.BlurFurn(new Text.Foundry(Text.serif, 30).aa(true), 3, 1, Color.BLACK);
    private final Map<Integer, PolText> polowners = new HashMap<Integer, PolText>();

    public void setpoltext(int id, String text) {
	synchronized(polowners) {
	    polowners.put(id, new PolText(polownertf.render(text), Utils.rtime()));
	}
    }

    private void poldraw(GOut g) {
	if(polowners.isEmpty())
	    return;
	double now = Utils.rtime();
	synchronized(polowners) {
	    int y = (sz.y / 3) - (polowners.values().stream().map(t -> t.text.sz().y).reduce(0, (a, b) -> a + b + 10) / 2);
	    for(Iterator<PolText> i = polowners.values().iterator(); i.hasNext();) {
		PolText t = i.next();
		double poldt = now - t.tm;
		if(poldt < 6.0) {
		    int a;
		    if(poldt < 1.0)
			a = (int)(255 * poldt);
		    else if(poldt < 4.0)
			a = 255;
		    else
			a = (int)((255 * (2.0 - (poldt - 4.0))) / 2.0);
		    g.chcolor(255, 255, 255, a);
		    g.aimage(t.text.tex(), new Coord((sz.x - t.text.sz().x) / 2, y), 0.0, 0.0);
		    y += t.text.sz().y + 10;
		    g.chcolor();
		} else {
		    i.remove();
		}
	    }
	}
    }
    
    private void drawarrow(GOut g, double a) {
	Coord hsz = sz.div(2);
	double ca = -Coord.z.angle(hsz);
	Coord ac;
	if((a > ca) && (a < -ca)) {
	    ac = new Coord(sz.x, hsz.y - (int)(Math.tan(a) * hsz.x));
	} else if((a > -ca) && (a < Math.PI + ca)) {
	    ac = new Coord(hsz.x - (int)(Math.tan(a - Math.PI / 2) * hsz.y), 0);
	} else if((a > -Math.PI - ca) && (a < ca)) {
	    ac = new Coord(hsz.x + (int)(Math.tan(a + Math.PI / 2) * hsz.y), sz.y);
	} else {
	    ac = new Coord(0, hsz.y + (int)(Math.tan(a) * hsz.x));
	}
	Coord bc = ac.add(Coord.sc(a, -10));
	g.line(bc, bc.add(Coord.sc(a, -40)), 2);
	g.line(bc, bc.add(Coord.sc(a + Math.PI / 4, -10)), 2);
	g.line(bc, bc.add(Coord.sc(a - Math.PI / 4, -10)), 2);
    }

    public HomoCoord4f clipxf(Coord3f mc, boolean doclip) {
	HomoCoord4f ret = Homo3D.obj2clip(new Coord3f(mc.x, -mc.y, mc.z), basic.state());
	if(doclip && ret.clipped(HomoCoord4f.AX | HomoCoord4f.AY | HomoCoord4f.PZ)) {
	    Projection s_prj = basic.state().get(Homo3D.prj);
	    Matrix4f prj = (s_prj == null) ? Matrix4f.id : s_prj.fin(Matrix4f.id);
	    ret = HomoCoord4f.lineclip(HomoCoord4f.fromclip(prj, Coord3f.o), ret, HomoCoord4f.AX | HomoCoord4f.AY | HomoCoord4f.PZ);
	}
	return(ret);
    }

    public Coord3f screenxf(Coord3f mc) {
	return(clipxf(mc, false).toview(Area.sized(this.sz)));
    }

    public Coord3f screenxf(Coord2d mc) {
	Coord3f cc;
	try {
	    cc = getcc();
	} catch(Loading e) {
	    return(null);
	}
	return(screenxf(new Coord3f((float)mc.x, (float)mc.y, cc.z)));
    }

    public double screenangle(Coord2d mc, boolean clip) {
	Coord3f cc;
	try {
	    cc = getcc();
	} catch(Loading e) {
	    return(Double.NaN);
	}
	Coord3f mloc = new Coord3f((float)mc.x, -(float)mc.y, cc.z);
	float[] sloc = camera.proj.toclip(camera.view.fin(Matrix4f.id).mul4(mloc));
	if(clip) {
	    float w = sloc[3];
	    if((sloc[0] > -w) && (sloc[0] < w) && (sloc[1] > -w) && (sloc[1] < w))
		return(Double.NaN);
	}
	float a = ((float)sz.y) / ((float)sz.x);
	return(Math.atan2(sloc[1] * a, sloc[0]));
    }

    private void partydraw(GOut g) {
	for(Party.Member m : ui.sess.glob.party.memb.values()) {
	    if(m.gobid == this.plgob)
		continue;
	    Coord2d mc = m.getc();
	    if(mc == null)
		continue;
	    double a = screenangle(mc, true);
	    if(Double.isNaN(a))
		continue;
	    g.chcolor(m.col);
	    drawarrow(g, a);
	}
	g.chcolor();
    }

    protected boolean presentable() {
	return(true);
    }

    /* nurgling: the camera state last set from the UI thread, which
     * the present thread shifts along with the player (presentcam). */
    private volatile Pipe.Op camstate = null;
    protected void camstate(Pipe.Op cam) {
	camstate = cam;
	basic(Camera.class, cam);
    }

    private static class CamShift implements Pipe.Op {
	final Coord3f d;

	CamShift(Coord3f d) {
	    this.d = d;
	}

	public void apply(Pipe p) {
	    haven.render.Camera cam = p.get(Homo3D.cam);
	    if(cam != null)
		p.put(Homo3D.cam, new haven.render.Camera(cam.fin(Matrix4f.id).mul(Transform.makexlate(new Matrix4f(), d.inv()))));
	}
    }

    /* Present thread: moves movers and the camera on to time now. */
    void presentmotion(double now) {
	for(Gob gob : glob.oc.movers) {
	    try {
		if(!gob.placed.present(now))
		    glob.oc.movers.remove(gob);
	    } catch(RenderTree.SlotRemoved e) {
		glob.oc.movers.remove(gob);
	    }
	}
	Pipe.Op cam = camstate;
	if(cam == null)
	    return;
	Gob pl = player();
	Coord3f d = (pl == null) ? null : pl.placed.ahead(now);
	basic(Camera.class, (d == null) ? cam : Pipe.Op.compose(cam, new CamShift(d)));
    }

    protected void maindraw(Render out) {
	drawsmap(out);
	super.maindraw(out);
    }

    /* nurgling: through the frame bridge (see BridgeToolkit), the map
     * draws into its own scene image instead of the interface layer,
     * and reports how the scene slides on screen, so the presenter can
     * place it between frames. Returns g itself without a bridge, or
     * when g already is this frame's scene. */
    private GOut scenegout = null;
    private Coord3f manchor = null, manchors = null;
    private double mtime;
    private Coord3f mbasx = null, mbasy = null;
    private double mox, moy;
    private int mogen;
    protected GOut bridgescene(GOut g) {
	haven.iosys.tk.BridgeToolkit.BridgeWindow bw = haven.iosys.tk.BridgeToolkit.of(ui);
	if((bw == null) || (g == scenegout))
	    return(g);
	scenemotion(bw);
	return(scenegout = bw.scene(g.out, sz, rootpos()));
    }

    /* Adds up how far the last frame's camera center moved on screen
     * under this frame's camera, unless the camera turned, zoomed or
     * jumped, which starts a new run (mogen). */
    private void scenemotion(haven.iosys.tk.BridgeToolkit.BridgeWindow bw) {
	/* The scene shows the world as of its last tick. */
	double now = glob.ctime();
	float snx = 0, sny = 0;
	try {
	    double dt = now - mtime;
	    if(camera instanceof OrthoCam) {
		snx = ((OrthoCam)camera).snapx;
		sny = ((OrthoCam)camera).snapy;
	    }
	    Coord3f a = getcc();
	    Coord3f as = screenxf(a);
	    /* How the camera maps the world's axes onto the screen: when
	     * that changes, the camera turned or zoomed, and the scene
	     * cannot be carried on by sliding it. */
	    Coord3f ax = screenxf(a.add(11, 0, 0)).sub(as), ay = screenxf(a.add(0, 11, 0)).sub(as);
	    /* Relative: the projection of world coordinates in the tens of
	     * thousands is only so exact in floats, more so zoomed in. */
	    boolean slid = (mbasx != null) &&
		(Math.abs(ax.x - mbasx.x) + Math.abs(ax.y - mbasx.y) + Math.abs(ay.x - mbasy.x) + Math.abs(ay.y - mbasy.y) <
		 0.002f * (Math.abs(ax.x) + Math.abs(ax.y) + Math.abs(ay.x) + Math.abs(ay.y)));
	    boolean cont = false;
	    if(slid && (manchor != null) && (manchors != null) && (dt >= 0) && (dt < 0.25)) {
		Coord3f s = screenxf(manchor);
		float mx = (s.x - snx) - manchors.x, my = (s.y - sny) - manchors.y;
		/* Faster than any walk or ride: the camera jumped. */
		cont = Math.hypot(mx, my) < 3000 * Math.max(dt, 0.005);
		if(cont) {
		    mox += mx;
		    moy += my;
		}
	    }
	    if(!cont)
		mogen++;
	    mbasx = ax;
	    mbasy = ay;
	    manchor = a;
	    manchors = new Coord3f(as.x - snx, as.y - sny, as.z);
	    mtime = now;
	} catch(Loading l) {
	    manchor = null;
	    mogen++;
	    mbasx = mbasy = null;
	}
	bw.scenemotion(mox, moy, mogen, snx, sny, System.nanoTime() - (long)((Utils.rtime() - now) * 1e9));
    }

    private Loading camload = null;
	public Loading lastload = null;
    public void draw(GOut g) {
	g = bridgescene(g);
	Loader.Future<Plob> placing = this.placing;
	if((placing != null) && placing.done())
	    placing.get().gtick(g.out);
	glob.map.sendreqs();
	if((olftimer != 0) && (olftimer < Utils.rtime()))
	    unflashol();
	try {
	    if(camload != null)
		throw(new Loading(camload));
	    undelay(delayed, g);
	    super.draw(g);
	    undelay(delayed2, g);
	    poldraw(g);
	    partydraw(g);
	    glob.map.reqarea(cc.floor(tilesz).sub(MCache.cutsz.mul(view + 1)),
			     cc.floor(tilesz).add(MCache.cutsz.mul(view + 1)));
	} catch(Loading e) {
	    e.boostprio(6);
	    lastload = e;
	    String text = e.getMessage();
	    if(text == null)
		text = "Loading...";
	    g.chcolor(Color.BLACK);
	    g.frect(Coord.z, sz);
	    g.chcolor(Color.WHITE);
	    g.atext(text, sz.div(2), 0.5, 0.5);
	}
    }
    
    private double initload = -2;
    private boolean initdraw = false;
    private void checkload() {
	if(initload == -1)
	    return;
	double now = Utils.rtime();
	if(initload == -2) {
	    delay2(g -> initdraw = true);
	    initload = now;
	}
	if((terrain.loading() == null) && (gobs.loading() == null) && initdraw) {
	    initload(now - initload);
	    initload = -1;
	}
    }

    protected void initload(double time) {
	wdgmsg("initload", time);
    }

    public void tick(double dt) {
	super.tick(dt);
	try(nurgling.diagnostics.MovementTrace.Stage movementStage = nurgling.diagnostics.MovementTrace.stage(ui, "map-checkload")) {
		checkload();
	}

	try(nurgling.diagnostics.MovementTrace.Stage movementStage = nurgling.diagnostics.MovementTrace.stage(ui, "camera-tick")) {
		camload = null;
		try {
		    if((shake = shake * Math.pow(100, -dt)) < 0.01)
			shake = 0;
		    camoff.x = (float)((Math.random() - 0.5) * shake);
		    camoff.y = (float)((Math.random() - 0.5) * shake);
		    camoff.z = (float)((Math.random() - 0.5) * shake);
		    camera.tick(dt);
		} catch(Loading e) {
		    e.boostprio(5);
		    camload = e;
		}
		camstate(camera);
	}

	try(nurgling.diagnostics.MovementTrace.Stage movementStage = nurgling.diagnostics.MovementTrace.stage(ui, "lighting-weather")) {
		sceneDebug.prepare();
		boolean weatherActive = outdoorLighting() || sceneDebug.hasWeather();
		float rain = weatherActive ? nurgling.render.RainLighting.intensity(weather()) : 0;
		rainCloudCover = weatherActive ? nurgling.render.RainLighting.approach(rainCloudCover, rain, dt) : 0;
		clearWeatherLight = weatherActive ? nurgling.render.WorldLighting.approachClearWeather(clearWeatherLight, rain, dt) : 0;
		amblight();
		updsmap(amblight);
		updweather();
		sceneDebug.tick(dt);
	}

	try(nurgling.diagnostics.MovementTrace.Stage movementStage = nurgling.diagnostics.MovementTrace.stage(ui, "map-terrain-overlays")) {
		synchronized(glob.map) {
		    try(nurgling.diagnostics.MovementTrace.Stage part = nurgling.diagnostics.MovementTrace.stage(ui, "terrain-update")) {
			terrain.tick();
		    }
		    try(nurgling.diagnostics.MovementTrace.Stage part = nurgling.diagnostics.MovementTrace.stage(ui, "terrain-overlays")) {
			oltick();
		    }
		    if(gridlines != null) {
			try(nurgling.diagnostics.MovementTrace.Stage part = nurgling.diagnostics.MovementTrace.stage(ui, "terrain-gridlines")) {
			    gridlines.tick();
			}
		    }
		    try(nurgling.diagnostics.MovementTrace.Stage part = nurgling.diagnostics.MovementTrace.stage(ui, "terrain-picking")) {
			clickmap.tick();
		    }
		    /* nurgling: in a background session the grids above have just
		     * let go of their cuts; free the meshes they held. */
		    if(!glob.map.meshes())
			glob.map.dropmeshes();
		}
	}

	try(nurgling.diagnostics.MovementTrace.Stage movementStage = nurgling.diagnostics.MovementTrace.stage(ui, "remembered-ground")) {
		remembered.tick();
	}

	Loader.Future<Plob> placing = this.placing;
	if((placing != null) && placing.done()) {
	    Plob ob = placing.get();
	    synchronized(ob) {
		ob.ctick(dt);
	    }
	}
    }
    
    public void resize(Coord sz) {
	super.resize(sz);
	camera.resized();
    }

    public static interface PlobAdjust {
	public void adjust(Plob plob, Coord pc, Coord2d mc, int modflags);
	public default boolean rotate(Plob plob, MouseWheelEvent data, int modflags) {return(rotate(plob, data.a, modflags));}
	@Deprecated public default boolean rotate(Plob plob, int amount, int modflags) {return(false);}
    }

    public static class StdPlace implements PlobAdjust {
	boolean freerot = false;

	public void adjust(Plob plob, Coord pc, Coord2d mc, int modflags) {
	    Coord2d nc;
	    if((modflags & UI.MOD_SHIFT) == 0)
		nc = mc.floor(tilesz).mul(tilesz).add(tilesz.div(2));
	    else if(plobpgran > 0)
		nc = mc.div(tilesz).mul(plobpgran).roundf().div(plobpgran).mul(tilesz);
	    else
		nc = mc;
	    Gob pl = plob.mv().player();
	    if((pl != null) && !freerot)
		plob.move(nc, Math.round(plob.rc.angle(pl.rc) / (Math.PI / 2)) * (Math.PI / 2));
	    else
		plob.move(nc);
	}

	public boolean rotate(Plob plob, MouseWheelEvent data, int modflags) {
	    if((modflags & (UI.MOD_CTRL | UI.MOD_SHIFT)) == 0)
		return(false);
	    freerot = true;
	    double na;
	    if((modflags & UI.MOD_SHIFT) == 0)
		na = (Math.PI / 4) * (Math.round(plob.a / (Math.PI / 4)) + data.a);
	    else
		na = plob.a + data.s * Math.PI / plobagran;
	    na = Utils.cangle(na);
	    plob.move(na);
	    return(true);
	}
    }

    public class Plob extends Gob {
	public PlobAdjust adjust = new StdPlace();
	Coord lastmc = null;
	public RenderTree.Slot slot;

	protected Plob(Indir<Resource> res, Message sdt) {
	    super(MapView.this.glob, Coord2d.of(getcc()));
	    setattr(new ResDrawable(this, res, sdt));
	}

	public MapView mv() {return(MapView.this);}

	public void move(Coord2d c, double a) {
	    super.move(c, a);
	    updated();
	}

	public void move(Coord2d c) {
	    move(c, this.a);
	}

	public void move(double a) {
	    move(this.rc, a);
	}

	public void place() {
	    if(ui.mc.isect(rootpos(), sz))
		new Adjust(ui.mc.sub(rootpos()), 0).run();
	    this.slot = basic.add(this.placed);
	}

	private class Adjust extends Maptest {
	    int modflags;
	    
	    Adjust(Coord c, int modflags) {
		super(c);
		this.modflags = modflags;
	    }
	    
	    public void hit(Coord pc, Coord2d mc) {
		adjust.adjust(Plob.this, pc, mc, modflags);
		lastmc = pc;
	    }
	}

	public String toString() {
	    return("#<plob>");
	}
    }

    /**
     * Public factory so subclasses outside the haven package (e.g. NMapView)
     * can construct a Plob for client-local placement scenarios. The Plob's
     * protected constructor isn't reachable through Java protected-access
     * rules from foreign-package subclasses (protected applies to the
     * declaring class Plob, not to its outer class MapView).
     */
    public Plob createPlob(Indir<Resource> res, Message sdt) {
	return(new Plob(res, sdt));
    }

    private Collection<String> olflash = null;
    private double olftimer;

    private void unflashol() {
	if(olflash != null) {
	    olflash.forEach(this::disol);
	}
	olflash = null;
	olftimer = 0;
    }

    private void flashol(Collection<String> ols, double tm) {
	unflashol();
	ols.forEach(this::enol);
	olflash = ols;
	olftimer = Utils.rtime() + tm;
    }

    public void uimsg(String msg, Object... args) {
	if(msg == "place") {
	    Loader.Future<Plob> placing = this.placing;
	    if(placing != null) {
		if(!placing.cancel()) {
		    Plob ob = placing.get();
		    synchronized(ob) {
			ob.slot.remove();
			ob.removed();
		    }
		}
		this.placing = null;
	    }
	    int a = 0;
	    Indir<Resource> res = ui.sess.getresv(args[a++]);
	    Message sdt;
	    if((args.length > a) && (args[a] instanceof byte[]))
		sdt = new MessageBuf((byte[])args[a++]);
	    else
		sdt = Message.nil;
	    int oa = a;
	    this.placing = glob.loader.defer(new Supplier<Plob>() {
		    int a = oa;
		    Plob ret = null;
		    public Plob get() {
			if(ret == null)
			    ret = new Plob(res, new MessageBuf(sdt));
			while(a < args.length) {
			    int a2 = a;
			    Indir<Resource> ores = ui.sess.getresv(args[a2++]);
			    Message odt;
			    if((args.length > a2) && (args[a2] instanceof byte[]))
				odt = new MessageBuf((byte[])args[a2++]);
			    else
				odt = Message.nil;
			    ret.addol(ores, odt);
			    a = a2;
			}
			ret.place();
			return(ret);
		    }
		});
	} else if(msg == "unplace") {
	    Loader.Future<Plob> placing = this.placing;
	    if(placing != null) {
		if(!placing.cancel()) {
		    Plob ob = placing.get();
		    synchronized(ob) {
			ob.slot.remove();
			ob.removed();
		    }
		}
		this.placing = null;
	    }
	} else if(msg == "move") {
	    cc = ((Coord)args[0]).mul(posres);
	} else if(msg == "plob") {
	    if(args[0] == null)
		plgob = -1;
	    else {
			plgob = Utils.uiv(args[0]);
			new Thread(new CheckGridsState(), "plgob_create").start();
		}
	} else if(msg == "flashol2") {
	    Collection<String> ols = new LinkedList<>();
	    double tm = Utils.dv(args[0]) / 100.0;
	    for(int a = 1; a < args.length; a++)
		ols.add((String)args[a]);
	    flashol(ols, tm);
	} else if(msg == "sel") {
	    boolean sel = Utils.bv(args[0]);
	    synchronized(this) {
		if(selection != null) {
		    selection.destroy();
		    selection = null;
		}
		if(sel) {
		    Coord max = (args.length > 1) ? (Coord)args[1] : null;
		    selection = new Selector(max);
		}
	    }
	} else if(msg == "shake") {
	    shake += Utils.dv(args[0]);
	} else {
	    super.uimsg(msg, args);
	}
    }

    public abstract class Maptest {
	private final Coord pc;

	public Maptest(Coord c) {
	    this.pc = c;
	}

	public void run() {
	    Environment env = ui.env;
	    Render out = env.render();
	    Pipe.Op basic = clickbasic(MapView.this.sz);
	    Pipe bstate = new BufPipe().prep(basic);
	    out.clear(bstate, FragID.fragid, FColor.BLACK);
	    out.clear(bstate, 1.0);
	    checkmapclick(out, basic, pc, mc -> {
		    synchronized(ui) {
			if(mc != null)
			    hit(pc, mc);
			else
			    nohit(pc);
		    }
		});
	    env.submit(out);
	}

	protected abstract void hit(Coord pc, Coord2d mc);
	protected void nohit(Coord pc) {}
    }

    public abstract class Hittest {
	private final Coord pc;
	private Coord2d mapcl;
	private ClickData objcl;
	private int dfl = 0;
	
	public Hittest(Coord c) {
	    pc = c;
	}
	
	public void run() {
	    Environment env = ui.env;
	    Render out = env.render();
	    Pipe.Op basic = clickbasic(MapView.this.sz);
	    Pipe bstate = new BufPipe().prep(basic);
	    out.clear(bstate, FragID.fragid, FColor.BLACK);
	    out.clear(bstate, 1.0);
	    checkmapclick(out, basic, pc, mc -> {mapcl = mc; ckdone(1);});
	    out.clear(bstate, FragID.fragid, FColor.BLACK);
	    checkgobclick(out, basic, pc, cl -> {objcl = cl; ckdone(2);});
	    env.submit(out);
	}

	private void ckdone(int fl) {
	    boolean done = false;
	    synchronized(this) {
		    if((dfl |= fl) == 3)
			done = true;
	    }
	    if(done) {
		synchronized(ui) {
		    if(mapcl != null) {
			if(objcl == null)
			    hit(pc, mapcl, null);
			else
			    hit(pc, mapcl, objcl);
		    } else {
			nohit(pc);
		    }
		}
	    }
	}
	
	protected abstract void hit(Coord pc, Coord2d mc, ClickData inf);
	protected void nohit(Coord pc) {}
    }

    protected class Click extends Hittest {
	int clickb;
	
	protected Click(Coord c, int b) {
	    super(c);
	    clickb = b;
	}
	
	protected void hit(Coord pc, Coord2d mc, ClickData inf) {
		if(NMapView.hitNWidgetsInfo(pc, clickb))
			return;
		if(NMapView.isRecordingRoutePoint) {
			return;
		}
	    Object[] args = {pc, mc.floor(posres), clickb, ui.modflags()};
	    if(inf != null)
		args = Utils.extend(args, inf.clickargs());
		if(inf!=null)
		{
			if(inf.ci instanceof Composited.CompositeClick)
			{
				clickedGob = new ClickedGob(((Composited.CompositeClick)inf.ci).gi.gob,clickb);
			}
			else if (inf.ci instanceof Gob.GobClick)
			{
				clickedGob =  new ClickedGob(((Gob.GobClick)inf.ci).gob,clickb);
			}
			else
				clickedGob = null;
		}
		else
			clickedGob = null;

		if(ui.modmeta && ui.modshift && !ui.modctrl && clickb == 1) {
			if(clickedGob != null) {
				if(nurgling.NMapView.sendToSelectedChat(String.format("@%d", clickedGob.gob.id)))
					return;
			} else if(MapView.this instanceof nurgling.NMapView) {
				if(((nurgling.NMapView)MapView.this).sendPointPing(mc))
					return;
			}
		}

		if(ui.modmeta && !ui.modshift && !ui.modctrl && clickb == 1) {
			if(MapView.this instanceof nurgling.NMapView) {
				if(((nurgling.NMapView)MapView.this).addWaypointAt(mc))
					return;
			}
		}

		if(!ui.modmeta && !ui.modshift && !ui.modctrl && clickb == 1 && clickedGob != null) {
			if(MapView.this instanceof nurgling.NMapView) {
				if(((nurgling.NMapView)MapView.this).spliceMilestoneAt(clickedGob.gob))
					return;
			}
		}

		if(clickb==3 && clickedGob!=null)
		{
			NUtils.getUI().core.setLastAction(clickedGob.gob);
		}
		
		// Save click destination for path line (left click or right click on object)
		try {
			if(clickb == 1 || (clickb == 3 && inf != null)) {
				if(MapView.this instanceof nurgling.NMapView) {
					((nurgling.NMapView)MapView.this).clickDestination = new Coord3f((float)mc.x, (float)mc.y, glob.map.getzp(mc).z);
				}
			}
		} catch(Exception ignored) {}
		
	    wdgmsg("click", args);
	}
    }
    
    public void grab(Grabber grab) {
	this.grab = grab;
    }
    
    public void release(Grabber grab) {
	if(this.grab == grab)
	    this.grab = null;
    }
    
    private UI.Grab camdrag = null;

    public boolean mousedown(MouseDownEvent ev) {
	// Block all clicks in DRAG mode to prevent character movement during UI adjustment
	if(ui.core.mode == nurgling.NCore.Mode.DRAG) {
	    return true;
	}
	
	parent.setfocus(this);
	Loader.Future<Plob> placing_l = this.placing;
	if(ev.b == 2) {
	    if((camdrag == null) && camera.click(ev.c)) {
		camdrag = ui.grabmouse(this);
	    }
	} else if((placing_l != null) && placing_l.done()) {
	    Plob placing = placing_l.get();
	    if(placing.lastmc != null)
		wdgmsg("place", placing.rc.floor(posres), (int)Math.round(placing.a * 32768 / Math.PI), ev.b, ui.modflags());
	} else if((grab != null) && grab.mmousedown(ev.c, ev.b)) {
	} else {
	    new Click(ev.c, ev.b).run();
	}
	return(true);
    }
    
    public void mousemove(MouseMoveEvent ev) {
	if(grab != null)
	    grab.mmousemove(ev.c);
	Loader.Future<Plob> placing_l = this.placing;
	if(camdrag != null) {
	    camera.drag(ev.c);
	} else if((placing_l != null) && placing_l.done()) {
	    Plob placing = placing_l.get();
	    if((placing.lastmc == null) || !placing.lastmc.equals(ev.c)) {
		placing.new Adjust(ev.c, ui.modflags()).run();
	    }
	}
    }
    
    public boolean mouseup(MouseUpEvent ev) {
	// Block all clicks in DRAG mode to prevent character movement during UI adjustment
	if(ui.core.mode == nurgling.NCore.Mode.DRAG) {
	    return true;
	}
	
	if(ev.b == 2) {
	    if(camdrag != null) {
		camera.release();
		camdrag.remove();
		camdrag = null;
	    }
	} else if(grab != null) {
	    grab.mmouseup(ev.c, ev.b);
	}
	return(true);
    }

    public boolean mousewheel(MouseWheelEvent ev) {
	Loader.Future<Plob> placing_l = this.placing;
	if((grab != null) && grab.mmousewheel(ev.c, ev.a))
	    return(true);
	if((placing_l != null) && placing_l.done()) {
	    Plob placing = placing_l.get();
	    if(placing.adjust.rotate(placing, ev, ui.modflags()))
		return(true);
	}
	return(camera.wheel(ev));
    }
    
    public boolean drop(final Coord cc, Coord ul) {
	new Hittest(cc) {
	    public void hit(Coord pc, Coord2d mc, ClickData inf) {
			if(ui.modctrl)
				wdgmsg("drop", pc, mc.floor(posres), ui.modflags());
	    }
	}.run();
	return(ui.modctrl);
    }
    
    public boolean iteminteract(Coord cc, Coord ul) {
	new Hittest(cc) {
	    public void hit(Coord pc, Coord2d mc, ClickData inf) {
		Object[] args = {pc, mc.floor(posres), ui.modflags()};
		if(inf != null)
		    args = Utils.extend(args, inf.clickargs());
		wdgmsg("itemact", args);
	    }
	}.run();
	return(true);
    }

    public boolean keydown(KeyDownEvent ev) {
	Loader.Future<Plob> placing_l = this.placing;
	if((placing_l != null) && placing_l.done()) {
	    Plob placing = placing_l.get();
	    if((ev.code == KeyEvent.VK_LEFT) && placing.adjust.rotate(placing, new MouseWheelEvent(Coord.z, -1, -1), ui.modflags()))
		return(true);
	    if((ev.code == KeyEvent.VK_RIGHT) && placing.adjust.rotate(placing, new MouseWheelEvent(Coord.z, 1, 1), ui.modflags()))
		return(true);
	}
	if(camera.keydown(ev))
	    return(true);
	return(super.keydown(ev));
    }

    public static final KeyBinding kb_grid = KeyBinding.get("grid", KeyMatch.forchar('G', KeyMatch.C));
    public boolean globtype(GlobKeyEvent ev) {
	if(kb_grid.key().match(ev)) {
	    showgrid(gridlines == null);
	    return(true);
	}
	return(super.globtype(ev));
    }

    public Object tooltip(Coord c, Widget prev) {
	if(selection != null) {
	    if(selection.tt != null)
		return(selection.tt);
	}
	return(super.tooltip(c, prev));
    }

    public class GrabXL implements Grabber {
	private final Grabber bk;
	public boolean mv = false;

	public GrabXL(Grabber bk) {
	    this.bk = bk;
	}

	public boolean mmousedown(Coord cc, final int button) {
	    new Maptest(cc) {
		public void hit(Coord pc, Coord2d mc) {
		    bk.mmousedown(mc.round(), button);
		}
	    }.run();
	    return(true);
	}

	public boolean mmouseup(Coord cc, final int button) {
	    new Maptest(cc) {
		public void hit(Coord pc, Coord2d mc) {
		    bk.mmouseup(mc.round(), button);
		}
	    }.run();
	    return(true);
	}

	public boolean mmousewheel(Coord cc, final int amount) {
	    new Maptest(cc) {
		public void hit(Coord pc, Coord2d mc) {
		    bk.mmousewheel(mc.round(), amount);
		}
	    }.run();
	    return(true);
	}

	public void mmousemove(Coord cc) {
	    if(mv) {
		new Maptest(cc) {
		    public void hit(Coord pc, Coord2d mc) {
			bk.mmousemove(mc.round());
		    }
		}.run();
	    }
	}
    }

    public static final OverlayInfo selol = new OverlayInfo() {
	    final Material mat = new Material(new BaseColor(255, 255, 0, 32), States.maskdepth);

	    public Collection<String> tags() {
		return(Arrays.asList("show"));
	    }

	    public Material mat() {return(mat);}
	};
    public class Selector implements Grabber {
	public final Coord max;
	public Coord sc;
	public int modflags;
	protected MCache.RectOverlay ol;
	protected UI.Grab mgrab;
	protected Text tt;
	protected final GrabXL xl = new GrabXL(this) {
		public boolean mmousedown(Coord cc, int button) {
		    if(button != 1)
			return(false);
		    return(super.mmousedown(cc, button));
		}
		public boolean mmousewheel(Coord cc, int amount) {
		    return(false);
		}
	    };

	{
	    grab(xl);
	}

	public Selector(Coord max) {
	    this.max = max;
	}

	public boolean mmousedown(Coord mc, int button) {
	    synchronized(MapView.this) {
		if(selection != this)
		    return(false);
		if(sc != null) {
		    glob.map.remove(ol);
		    mgrab.remove();
		}
		sc = mc.div(MCache.tilesz2);
		modflags = ui.modflags();
		xl.mv = true;
		mgrab = ui.grabmouse(MapView.this);
		ol = glob.map.new RectOverlay(selol, Area.sized(sc, new Coord(1, 1)));
		glob.map.add(ol);
		return(true);
	    }
	}

	public Coord getec(Coord mc) {
	    Coord tc = mc.div(MCache.tilesz2);
	    if(max != null) {
		Coord dc = tc.sub(sc);
		tc = sc.add(Utils.clip(dc.x, -(max.x - 1), (max.x - 1)),
			    Utils.clip(dc.y, -(max.y - 1), (max.y - 1)));
	    }
	    return(tc);
	}

	public boolean mmouseup(Coord mc, int button) {
	    synchronized(MapView.this) {
		if(sc != null) {
		    Coord ec = getec(mc);
		    xl.mv = false;
		    tt = null;
		    glob.map.remove(ol);
		    mgrab.remove();
		    wdgmsg("sel", sc, ec, modflags);
		    sc = null;
		}
		return(true);
	    }
	}

	public boolean mmousewheel(Coord mc, int amount) {
	    return(false);
	}

	public void mmousemove(Coord mc) {
	    synchronized(MapView.this) {
		if(sc != null) {
		    Coord tc = getec(mc);
		    Coord c1 = new Coord(Math.min(tc.x, sc.x), Math.min(tc.y, sc.y));
		    Coord c2 = new Coord(Math.max(tc.x, sc.x), Math.max(tc.y, sc.y));
		    ol.update(new Area(c1, c2.add(1, 1)));
		    tt = Text.render(String.format("%d\u00d7%d", c2.x - c1.x + 1, c2.y - c1.y + 1));
		}
	    }
	}

	public void destroy() {
	    synchronized(MapView.this) {
		if(sc != null) {
		    glob.map.remove(ol);
		    mgrab.remove();
		}
		release(xl);
	    }
	}
    }

    private Camera makecam(Class<? extends Camera> ct, String... args) {
	try {
	    try {
		Constructor<? extends Camera> cons = ct.getConstructor(MapView.class, String[].class);
		return(cons.newInstance(new Object[] {this, args}));
	    } catch(IllegalAccessException e) {
	    } catch(NoSuchMethodException e) {
	    }
	    try {
		Constructor<? extends Camera> cons = ct.getConstructor(MapView.class);
		return(cons.newInstance(new Object[] {this}));
	    } catch(IllegalAccessException e) {
	    } catch(NoSuchMethodException e) {
	    }
	} catch(InstantiationException e) {
	    throw(new Error(e));
	} catch(InvocationTargetException e) {
	    if(e.getCause() instanceof RuntimeException)
		throw((RuntimeException)e.getCause());
	    throw(new RuntimeException(e));
	}
	throw(new RuntimeException("No valid constructor found for camera " + ct.getName()));
    }

    Camera restorecam() {
	Class<? extends Camera> ct = camtypes.get(Utils.getpref("defcam", null));
	if(ct == null)
	    return(new SOrthoCam());
	String[] args = (String [])Utils.deserialize(Utils.getprefb("camargs", null));
	if(args == null) args = new String[0];
	try {
	    return(makecam(ct, args));
	} catch(Exception e) {
	    return(new SOrthoCam());
	}
    }

    private Map<String, Console.Command> cmdmap = new TreeMap<String, Console.Command>();
    {
	cmdmap.put("cam", (cons, args) -> {
	    if(args.length >= 2) {
		Class<? extends Camera> ct = camtypes.get(args[1]);
		String[] cargs = Utils.splice(args, 2);
		if(ct != null) {
		    camera = makecam(ct, cargs);
		    Utils.setpref("defcam", args[1]);
		    Utils.setprefb("camargs", Utils.serialize(cargs));
		} else {
		    throw(new Exception("no such camera: " + args[1]));
		}
	    }
	});
	cmdmap.put("recall", (cons, args) -> {
	    cons.out.println(remembered.stats());
	});
	cmdmap.put("whyload", (cons, args) -> {
	    Loading l = lastload;
	    if(l == null)
		throw(new Exception("Not loading"));
	    l.printStackTrace(cons.out);
	});
    }
    public Map<String, Console.Command> findcmds() {
	return(cmdmap);
    }

    static {
	Console.setscmd("placegrid", (cons, args) -> {
	    if((plobpgran = Double.parseDouble(args[1])) < 0)
		plobpgran = 0;
	    Utils.setprefd("plobpgran", plobpgran);
	});
	Console.setscmd("placeangle", (cons, args) -> {
	    if((plobagran = Double.parseDouble(args[1])) < 2)
		plobagran = 2;
	    Utils.setprefd("plobagran", plobagran);
	});
	Console.setscmd("clickfuzz", (cons, args) -> {
	    if((gobclfuzz = Integer.parseInt(args[1])) < 0)
		gobclfuzz = 0;
	});
	Console.setscmd("clickdb", (cons, args) -> {
	    clickdb = Utils.parsebool(args[1], false);
	});
    }

	public class NOrthoCam extends SOrthoCam {
		@Override
		public void release () {

		}

		@Override
		public void chfield ( float nf ) {
			/* nurgling: Commander mode zooms out further, RTS style. */
			float max = nurgling.sessions.SessionManager.getInstance().squad().commander() ? 1600 : 800;
			if ( nf > 20 && nf < max ) {
				super.tfield = nf;
			}
		}

		@Override
		public boolean wheel(MouseWheelEvent ev) {
			chfield ( super.tfield + (float)ev.s * 10 );
			return ( true );
		}
	}

	public class RSTCam extends Camera {
		public float dist = 1000.0f;
		private float elev = (float)Math.PI / 2.0f;
		private float angl = -(float)Math.PI / 2.0f;
		private Coord dragorig = null;
		private float elevorig, anglorig;

		public void tick(double dt) {
			Coord3f cc = getcc().invy();
			view = haven.render.Camera.pointed(cc.add(camoff).add(0.0f, 0.0f, 15f), dist, elev, angl);
		}

		public float angle() {
			return(angl);
		}

		public boolean click(Coord c) {
			elevorig = elev;
			anglorig = angl;
			dragorig = c;
			return(true);
		}

		public void drag(Coord c) {
			c = inversion(c, dragorig);
			elev = elevorig - ((float)(c.y - dragorig.y) / 100.0f);
			if(elev < 0.0f) elev = 0.0f;
			if(elev > (Math.PI / 2.0)) elev = (float)Math.PI / 2.0f;
			angl = anglorig + ((float)(c.x - dragorig.x) / 100.0f);
			angl = angl % ((float)Math.PI * 2.0f);
		}

		public boolean wheel(MouseWheelEvent ev) {
			float d = dist + (float)(ev.s * 25);
			if(d < 5)
				d = 5;
			dist = d;
			return(true);
		}

		@Override
		public nurgling.sessions.CameraState captureState() {
			return new nurgling.sessions.CameraState("RSTCam", dist, angl, null, elev);
		}

		@Override
		public void applyState(nurgling.sessions.CameraState state) {
			if (state == null) return;
			this.angl = state.rotation;
			if ("RSTCam".equals(state.cameraType)) {
				this.dist = state.zoom;
				if (!Float.isNaN(state.elevation))
					this.elev = state.elevation;
			}
		}
	}
	static {camtypes.put("RTS", RSTCam.class);}
}

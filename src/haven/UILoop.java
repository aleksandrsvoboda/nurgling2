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

import java.util.*;
import haven.render.*;
import haven.iosys.audio.*;
import haven.iosys.tk.*;
import java.awt.image.BufferedImage;
import haven.GSettings.SyncMode;
import haven.render.gl.GLEnvironment;
import haven.render.gl.GLRender;

public abstract class UILoop implements Console.Directory {
    public static final Config.Variable<Boolean> dbtext = Config.Variable.propb("haven.dbtext", false);
    public static final Config.Variable<Boolean> profile = Config.Variable.propb("haven.profile", false);
    public final Windeye wnd;
    public final Thread th;
    public final CPUProfile uprof = new CPUProfile(300), rprof = new CPUProfile(300);
    public final GPUProfile gprof = new GPUProfile(300);
    public Environment env;
    public UI ui;
    private final Cursor.Caps curscaps;
    private final Object uilock = new Object();
    private UI lockedui;
    private long frameno = 0;
    private PresentLoop present = null;
    /* Set when the present thread died; cleared when the option is turned off. */
    private boolean presentfailed = false;

    public UILoop(Windeye wnd) {
	this.wnd = wnd;
	wnd.drophandler(new Dropper());
	setenv(wnd.env());
	this.curscaps = wnd.toolkit().cursorcaps();
	newui(null);
	this.th = new HackThread(this::run, "Haven UI thread");
    }

    public void start() {
	this.th.start();
    }

    private void setenv(Environment env) {
	this.env = env;
	if(ui != null)
	    ui.env = env;
	haven.error.ErrorHandler errh = haven.error.ErrorHandler.find();
	if(errh != null) {
	    Environment.Caps caps = env.caps();
	    errh.lsetprop("tk.desc", wnd.toolkit().description());
	    errh.lsetprop("gl.vendor", caps.vendor());
	    errh.lsetprop("gl.version", caps.driver());
	    errh.lsetprop("gl.renderer", caps.device());
	    errh.lsetprop("render.caps", caps);
	}
    }

    /* nurgling: overridable factory so subclasses (client/headless) can build NUI
     * instead of plain UI without duplicating the swap logic below. */
    protected UI mkui(Windeye wnd, Audio.Root audio, Coord sz, UI.Runner fun) {
	return new UI(wnd, audio, sz, fun);
    }

    /* nurgling: the UI constructor calls fun.init() (-> NRemoteUI.onInit, which needs
     * ui.getLoop()) before newui() can assign ui.loop. Expose the loop under
     * construction via a thread-local so the UI ctor can set ui.loop *before* init. */
    private static final ThreadLocal<UILoop> constructing = new ThreadLocal<>();
    static UILoop constructing() { return constructing.get(); }

    /* nurgling: multi-session lifecycle hooks (formerly on GLPanel.Loop). */
    private UILifecycleListener lifecycleListener;
    public void setUILifecycleListener(UILifecycleListener l) { this.lifecycleListener = l; }
    public UILifecycleListener getUILifecycleListener() { return lifecycleListener; }

    private Audio.Root audio = null;

    /* nurgling: the window's audio root, shared with UIs built off this loop (background logins).
     * Null until the first UI is made. */
    public Audio.Root audioroot() {
	return(audio);
    }

    public UI newui(UI.Runner fun) {
	if(audio == null)
	    audio = new Audio.Root(audiosink());
	UI prevui, newui;
	/* nurgling: a listener may supply an existing UI to reuse (session switch). */
	UI reuse = (lifecycleListener != null) ? lifecycleListener.beforeNewUI(fun, this.ui, this) : null;
	if(reuse != null) {
	    newui = reuse;
	    newui.env = this.env;
	} else {
	    constructing.set(this);
	    try {
		newui = mkui(wnd, audio, new Coord(wnd.size()), fun);
	    } finally {
		constructing.remove();
	    }
	    newui.env = this.env;
	    newui.cons.add(this);
	    /* nurgling: keep the static UI fallback current (was GLPanel.Loop's
	     * `UI.ui = newui`); UI.getInstance() prefers SessionManager.getActiveUI()
	     * but falls back to this during bootstrap / before the session is active. */
	    if(newui instanceof nurgling.NUI)
		UI.setInstance((nurgling.NUI)newui);
	}
	newui.loop = this;
	synchronized(uilock) {
	    prevui = this.ui;
	    this.ui = newui;
	    ui.root.guprof = uprof;
	    ui.root.grprof = rprof;
	    ui.root.ggprof = gprof;
	    while((this.lockedui != null) && (this.lockedui == prevui)) {
		try {
		    uilock.wait();
		} catch(InterruptedException e) {
		    Thread.currentThread().interrupt();
		    break;
		}
	    }
	}
	/* nurgling: listener decides whether the old UI is destroyed or demoted. */
	boolean destroyOld = (lifecycleListener == null) || lifecycleListener.afterNewUI(newui, prevui);
	if((prevui != null) && (prevui != newui) && destroyOld) {
	    prevui.destroy();
	}
	return(newui);
    }

    /* XXX: Move to UI? */
    private Object prevtooltip = null;
    private Indir<Tex> prevtooltex = null;
    private Disposable freetooltex = null;
    private void drawtooltip(UI ui, GOut g) {
	Object tooltip;
	synchronized(ui) {
	    /* nurgling: not while the pointer is in the pop-out map, which draws its own. */
	    tooltip = (ui.pointerin != null) ? null : ui.tooltip(ui.mc);
	}
	Indir<Tex> tt = null;
	if(Utils.eq(tooltip, prevtooltip)) {
	    tt = prevtooltex;
	} else {
	    if(freetooltex != null) {
		freetooltex.dispose();
		freetooltex = null;
	    }
	    prevtooltip = null;
	    prevtooltex = null;
	    Disposable free = null;
	    if(tooltip != null) {
		if(tooltip instanceof Text) {
		    Tex t = ((Text)tooltip).tex();
		    tt = () -> t;
		} else if(tooltip instanceof Tex) {
		    Tex t = (Tex)tooltip;
		    tt = () -> t;
		} else if(tooltip instanceof Indir<?>) {
		    @SuppressWarnings("unchecked")
			Indir<Tex> c = (Indir<Tex>)tooltip;
		    tt = c;
		} else if(tooltip instanceof String) {
		    if(((String)tooltip).length() > 0) {
			Tex r = new TexI(Text.render((String)tooltip).img, false);
			tt = () -> r;
			free = r;
		    }
		}
	    }
	    prevtooltip = tooltip;
	    prevtooltex = tt;
	    freetooltex = free;
	}
	Tex tex = (tt == null) ? null : tt.get();
	if(tex != null) {
	    Coord sz = tex.sz();
	    Coord pos = ui.mc.sub(sz).sub(curshotspot);
	    Coord lim = (ui.root == null) ? null : ui.root.sz;
	    if(lim != null) {
		if(pos.x + sz.x > lim.x)
		    pos.x = lim.x - sz.x;
		if(pos.y + sz.y > lim.y)
		    pos.y = lim.y - sz.y;
	    }
	    if(pos.x < 0)
		pos.x = 0;
	    if(pos.y < 0)
		pos.y = 0;
	    Coord br = pos.add(sz);
	    /* nurgling: tooltip border/bg from TooltipStyle (was on GLPanel.drawtooltip;
	     * GLPANEL_MARGIN is also assumed by NWItem image layout). */
	    Coord m = UI.scale(nurgling.styles.TooltipStyle.GLPANEL_MARGIN, nurgling.styles.TooltipStyle.GLPANEL_MARGIN);
	    g.chcolor(nurgling.styles.TooltipStyle.COLOR_TOOLTIP_BORDER);
	    g.rect2(pos.sub(m).sub(1, 1), br.add(m));
	    g.chcolor(nurgling.styles.TooltipStyle.COLOR_TOOLTIP_BG);
	    g.frect2(pos.sub(m), br.add(m));
	    g.chcolor();
	    g.image(tex, pos);
	}
	ui.lasttip = tooltip;
    }

    private final Map<Resource, Cursor> cursors = new WeakHashMap<>();
    private final Map<Cursor, Coord> curshotspots = new WeakHashMap<>();
    private Object lastcursor = null;
    private Coord curshotspot = Coord.z;
    protected void drawcursor(UI ui, GOut g) {
	/* nurgling: the pop-out map sets its own window's cursor. */
	if(ui.pointerin != null)
	    return;
	Object curs;
	synchronized(ui) {
	    curs = ui.getcurs(ui.mc);
	}
	if(curs instanceof Resource) {
	    Resource res = (Resource)curs;
	    if(curscaps == null) {
		if(!(lastcursor instanceof Resource))
		    wnd.cursor(Cursor.Std.NONE);
		curshotspot = UI.scale(res.flayer(Resource.negc).cc);
		Coord dc = ui.mc.sub(curshotspot);
		g.image(res.flayer(Resource.imgc), dc);
	    } else {
		if(curs != lastcursor) {
		    Cursor tkc = cursors.get(res);
		    if(tkc == null) {
			Coord hotspot = res.flayer(Resource.negc).cc;
			BufferedImage img = res.flayer(Resource.imgc).img;
			Coord sz = PUtils.imgsz(img);
			Coord tsz;
			if(curscaps.pref != 0) {
			    tsz = sz.mul(curscaps.pref).div(sz.max());
			} else {
			    tsz = UI.scale(sz);
			    if((tsz.x > curscaps.max) || (tsz.y > curscaps.max))
				tsz = tsz.mul(curscaps.max).div(tsz.max());
			}
			if(!Utils.eq(tsz, sz)) {
			    img = PUtils.uiscale(img, tsz);
			    hotspot = hotspot.mul(tsz).div(sz);
			}
			cursors.put(res, tkc = wnd.toolkit().makecursor(img, hotspot));
			curshotspots.put(tkc, hotspot);
		    }
		    curshotspot = curshotspots.get(tkc);
		    wnd.cursor(tkc);
		}
	    }
	} else if(curs instanceof Cursor.Std) {
	    if(curs != lastcursor)
		wnd.cursor((Cursor.Std)curs);
	} else {
	    if(curs != lastcursor)
		Warning.warn("unexpected cursor specification: %s", curs);
	}
	lastcursor = curs;
    }

    private long prevfree = 0, framealloc = 0;
    protected void statlines(Collection<String> buf, UI ui) {
	haven.iosys.tk.BridgeToolkit.BridgeWindow bw = (wnd instanceof haven.iosys.tk.BridgeToolkit.BridgeWindow) ? (haven.iosys.tk.BridgeToolkit.BridgeWindow)wnd : null;
	if(bw != null)
	    buf.add(String.format("FPS: %d shown, %d rendered (%d%% idle, latency %.2f ms)", bw.shownfps(), fps, (int)(uidle * 100.0), framelag * 1000));
	else
	    buf.add(String.format("FPS: %d (%d%% idle, latency %.2f ms)", fps, (int)(uidle * 100.0), framelag * 1000));
	Runtime rt = Runtime.getRuntime();
	long free = rt.freeMemory(), total = rt.totalMemory();
	if(free < prevfree)
	    framealloc = ((prevfree - free) + (framealloc * 19)) / 20;
	prevfree = free;
	buf.add(String.format("Mem: %,011d/%,011d/%,011d/%,011d (%,d)", free, total - free, total, rt.maxMemory(), framealloc));
	buf.add(String.format("State slots: %d", State.Slot.numslots()));
	Environment env = ui.getenv();
	if(env instanceof GLEnvironment) {
	    GLEnvironment gl = (GLEnvironment)env;
	    buf.add(String.format("GL progs: %d", gl.numprogs()));
	    buf.add(String.format("V-Mem: %s", gl.memstats()));
	}
	@SuppressWarnings("deprecation") MapView map = ui.root.findchild(MapView.class);
	if((map != null) && (map.back != null)) {
	    buf.add(String.format("Camera: %s", map.camstats()));
	    buf.add(String.format("Mapview: %s", map.stats()));
	    // buf.add(String.format("Click: Map: %s, Obj: %s", map.clmaplist.stats(), map.clobjlist.stats()));
	}
	if((ui.sess != null) && (ui.sess.conn instanceof Connection))
	    buf.add(String.format("Connection: %s", ((Connection)ui.sess.conn).stats));
	buf.add(String.format("Async: L %s, D %s", ui.loader.stats(), Defer.gstats()));
	int rqd = Resource.local().qdepth() + Resource.remote().qdepth();
	if(rqd > 0)
	    buf.add(String.format("RQ depth: %d (%d)", rqd, Resource.local().numloaded() + Resource.remote().numloaded()));
	wnd.stats(buf);
    }

    private void drawstats(UI ui, GOut g, Render buf) {
	Collection<String> lines = new ArrayList<>();
	statlines(lines, ui);
	synchronized(Debug.framestats) {
	    Debug.framestats.forEach(s -> lines.add(String.valueOf(s)));
	}
	int y = g.sz().y - UI.scale(190), dy = FastText.h;
	for(String ln : lines)
	    FastText.aprint(g, new Coord(10, y -= dy), 0, 1, ln);
    }

    protected Pipe basestate() {
	Pipe base = new BufPipe();
	base.prep(wnd.fbstate());
	return(base);
    }

    /* nurgling: the window client draws with a PresentLoop when the
     * decoupled renderer is on; headless and streaming loops never do. */
    protected boolean canpresent() {
	return(false);
    }

    PresentLoop present() {
	return(present);
    }

    /* layer: the UI layer's state when drawing for the present thread,
     * which then also draws the FPS counter. */
    private void display(UI ui, Render buf, Pipe layer) {
	Area wnd = Area.sized(ui.root.sz);
	Pipe base = layer;
	if(base == null) {
	    base = basestate();
	    /* nurgling: through the frame bridge, the interface is a layer the
	     * presenter puts over the map's scene: transparent, and blended so
	     * that its colors come out premultiplied. */
	    boolean bridged = (this.wnd instanceof haven.iosys.tk.BridgeToolkit.BridgeWindow);
	    base.prep(bridged ? Window.cblend : FragColor.blend(new BlendMode()));
	    base.prep(new States.Viewport(wnd)).prep(new Ortho2D(wnd));
	    base.prep(new FrameInfo());
	    buf.clear(base, FragColor.fragcol, bridged ? new FColor(0, 0, 0, 0) : FColor.BLACK);
	}
	GOut g = new GOut(buf, base, wnd.sz());
	synchronized(ui) {
	    ui.draw(g);
	}
	/* nurgling: Commander draws a warm background session's scene off screen, so it is ready to be shown. */
	nurgling.sessions.commander.CommanderPrime.frame(ui, g);
	/* nurgling: and the characters' own portraits in the Commander roster. */
	nurgling.sessions.commander.CommanderPortraits.frame(ui, g);
	/* nurgling: the pop-out map draws into its own texture, for its own window. */
	nurgling.widgets.popout.MapPopout pop = popout();
	if(pop != null)
	    pop.frame(ui, buf);
	/* nurgling: always-on FPS counter (was in GLPanel.display, bottom-left). */
	if(layer == null)
	    FastText.aprintf(g, new Coord(10, g.sz().y - UI.scale(10)), 0, 1, "FPS: %d", (this.wnd instanceof haven.iosys.tk.BridgeToolkit.BridgeWindow) ?
			     ((haven.iosys.tk.BridgeToolkit.BridgeWindow)this.wnd).shownfps() : fps);
	if(dbtext.get())
	    drawstats(ui, g, buf);
	drawtooltip(ui, g);
	drawcursor(ui, g);
    }

    public static class Fence implements Runnable, Abortable {
	private int state = 0;

	public void run() {
	    synchronized(this) {
		state = 1;
		notifyAll();
	    }
	}

	public void abort() {
	    synchronized(this) {
		state = 2;
		notifyAll();
	    }
	}

	public boolean waitfor() throws InterruptedException {
	    synchronized(this) {
		while(state == 0)
		    wait();
		return(state == 1);
	    }
	}
    }

    public static class RenderProfile implements Runnable {
	private final CPUProfile prof;
	private RenderProfile prev;
	private CPUProfile.Frame frame;

	public RenderProfile(CPUProfile prof, RenderProfile prev, Render out) {
	    this.prof = prof;
	    this.prev = prev;
	    out.fence(this);
	}

	public void run() {
	    if(prev != null) {
		if(prev.frame != null) {
		    /* The reason frame would be null is if the
		     * environment has become invalid and the previous
		     * cycle never ran. */
		    prev.frame.fin();
		}
		prev = null;
	    }
	    frame = prof.new Frame();
	}

	public class Part implements Runnable {
	    private final String label;

	    public Part(String label, Render out) {
		this.label = label;
		out.fence(this);
	    }

	    public void run() {
		if(frame != null)
		    frame.part(label);
	    }
	}
    }

    protected class Dropper implements DropHandler {
	public Action drophover(DropHoverEvent ev) {
	    if(DropTarget.drophover(ui.root, ev.wndc(), SystemDrop.of(ev)))
		return(DropHandler.Action.COPY);
	    return(null);
	}
	public boolean dropped(DroppedEvent ev) {
	    return(DropTarget.dropthing(ui.root, ev.wndc(), SystemDrop.of(ev)));
	}
    }

    protected abstract void dispatch(UI ui);

    /* nurgling: the pop-out map window, on loops that can show one. */
    public nurgling.widgets.popout.MapPopout popout() {
	return(null);
    }

    protected AudioSystem.SinkLine audiosink() {
	return(DummyAudio.DummySink.instance);
	// return(AudioSystem.instance().sinkline(Audio.defspec()));
    }

    protected boolean bgmode() {
	return(false);
    }

    protected double framedur() {
	GSettings gp = this.ui.gprefs;
	double hz = gp.hz.val, bghz = gp.bghz.val;
	if(bgmode()) {
	    if(bghz != Double.POSITIVE_INFINITY)
		return(1.0 / bghz);
	}
	if(hz == Double.POSITIVE_INFINITY)
	    return(0.0);
	return(1.0 / hz);
    }

    private final double[] frames = new double[128], waited = new double[frames.length];
    private int fps;
    private double framelag, uidle;
    protected void updstats(Frame f) {
	int fi = (int)(f.frameno % frames.length);
	frames[fi] = f.ftime;
	waited[fi] = f.waited;
	double twait = 0;
	int i = 0, ckf = fi;
	for(; i < frames.length - 1; i++) {
	    twait += waited[ckf];
	    if(f.ftime - frames[ckf] > 1)
		break;
	    ckf = (ckf - 1 + frames.length) % frames.length;
	}
	if(f.ftime > frames[ckf]) {
	    fps = (int)Math.round(i / (f.ftime - frames[ckf]));
	    uidle = twait / (f.ftime - frames[ckf]);
	    if(f.present == null)
		nurgling.NUtils.setFps(fps); // feed nurgling's DbStatsOverlay (was on GLPanel.Loop)
	}
    }

    protected void framedone(Frame f) {
	updstats(f);
	// Use the actual clock after frame pacing, not the scheduled sleep deadline.
	double now = Utils.rtime();
	/* With a present thread, the frames shown are its frames, and it
	 * records them itself. */
	if(f.present == null) {
	    /* nurgling: through the frame bridge, the frames shown are
	     * the presenter's. */
	    haven.iosys.tk.BridgeToolkit.BridgeWindow bw = (wnd instanceof haven.iosys.tk.BridgeToolkit.BridgeWindow) ? (haven.iosys.tk.BridgeToolkit.BridgeWindow)wnd : null;
	    if(bw != null)
		bw.framedur(framedur());
	    if((f.prev == null) || (f.prev.ui != f.ui))
		f.ui.frameHistory.reset(now);
	    else if(bw != null)
		bw.recordshown(f.ui.frameHistory);
	    else
		f.ui.frameHistory.record(now);
	}
	if(f.movementTrace != null) f.movementTrace.finish(f, now);
	nurgling.sessions.commander.CommanderProbe.frame(f.ui, now);
    }

    public static class Frame {
	public final UILoop loop;
	public final long frameno;
	public final UI ui;
	public final Render out;
	/* Non-null when the present thread shows this frame's UI layer. */
	public final PresentLoop present;
	private Pipe layer = null;
	public final Fence sync = new Fence();
	public Frame prev;
	public CPUProfile.Current prof = null;
	public GPUProfile.Frame gprof = null;
	public RenderProfile rprofc = null;
	public double ttime, ftime, waited;
	public nurgling.diagnostics.MovementTrace movementTrace;
	public double[] movementSample;
	public double worldMs, graphicsMs, uiMs, drawMs, syncMs;
	private void movementPhase(String name) { if(movementTrace != null) movementTrace.phase(name); }

	public Frame(UILoop loop, UI ui, Render out, Frame prev) {
	    this.loop = loop;
	    this.frameno = loop.frameno++;
	    this.ui = ui;
	    this.out = out;
	    this.prev = prev;
	    this.present = loop.present;
	}

	protected void tick() {
	    movementPhase("ui-lock");
	    synchronized(ui) {
		CPUProfile.phase(prof, "dwait");
		if(rprofc != null) rprofc.new Part("tick", out);
		if(gprof  != null) gprof.part(out, "tick");
		movementPhase("input-dispatch");
		loop.dispatch(ui);
		CPUProfile.phase(prof, "stick");
		if(ui.sess != null) {
		    movementPhase("world-tick");
		    double start = Utils.rtime();
		    ui.sess.glob.ctick();
		    worldMs = (Utils.rtime() - start) * 1000;
		    movementPhase("graphics-tick"); start = Utils.rtime();
		    ui.sess.glob.gtick(out);
		    graphicsMs = (Utils.rtime() - start) * 1000;
		}
		CPUProfile.phase(prof, "utick");
		movementPhase("ui-tick");
		double start = Utils.rtime();
		try(nurgling.diagnostics.MovementTrace.Stage movementStage = nurgling.diagnostics.MovementTrace.stage(ui, "ui-widgets")) {
			ui.tick();
		}

		try(nurgling.diagnostics.MovementTrace.Stage movementStage = nurgling.diagnostics.MovementTrace.stage(ui, "ui-graphics")) {
			ui.gtick(out);
		}

		try(nurgling.diagnostics.MovementTrace.Stage movementStage = nurgling.diagnostics.MovementTrace.stage(ui, "ui-hover")) {
			if(ui.pointerin == null)
			    ui.mousehover(ui.mc);
		}

		Coord sz = loop.wnd.size();
		if(!ui.root.sz.equals(sz))
		    ui.root.resize(sz);
		uiMs = (Utils.rtime() - start) * 1000;
	    }
	}

	protected void display() {
	    movementPhase("draw");
	    if(movementTrace != null) movementSample = movementTrace.sample(this);
	    double start = Utils.rtime();
	    CPUProfile.phase(prof, "draw");
	    if(rprofc != null) rprofc.new Part("draw", out);
	    if(gprof  != null) gprof.part(out, "draw");
	    loop.display(ui, out, layer);
	    drawMs = (Utils.rtime() - start) * 1000;
	}

	protected void swapbuffers() {
	    movementPhase("submit-present");
	    if(rprofc != null) rprofc.new Part("swap", out);
	    if(gprof  != null) gprof.part(out, "swap");
	    loop.wnd.swapbuffers(out, ui.gprefs.vsync.val);
	    out.fence(() -> loop.framelag = Utils.rtime() - ttime);
	    if(gprof  != null) gprof.fin(out);
	}

	protected void fin() throws InterruptedException {
	    CPUProfile.phase(prof, "wait");
	    double now = Utils.rtime();
	    double fd = loop.framedur();
	    movementPhase("frame-limit background=" + loop.bgmode() + " limit_ms=" + fd * 1000);
	    if((prev != null) && (prev.ftime + fd > now)) {
		this.ftime = prev.ftime + fd;
		double start = now;
		while(this.ftime > now) {
		    // Recheck focus/limit changes instead of sleeping through a whole
		    // background frame (200 ms at 5 FPS) after the game regains focus.
		    long nanos = Math.max(1, (long)(Math.min(this.ftime - now, .010) * 1e9));
		    Thread.sleep(nanos / 1000000, (int)(nanos % 1000000));
		    now = Utils.rtime();
		    double nextfd = loop.framedur();
		    if(nextfd != fd) {
		        fd = nextfd;
		        this.ftime = Math.max(now, prev.ftime + fd);
		        movementPhase("frame-limit background=" + loop.bgmode() + " limit_ms=" + fd * 1000);
		    }
		}
		waited += now - start;
	    } else {
		this.ftime = now;
	    }
	    CPUProfile.end(prof);
	}

	protected void syncwait() throws InterruptedException {
	    movementPhase("previous-frame-wait");
	    CPUProfile.phase(prof, "dwait");
	    if(prev != null) {
		double then = Utils.rtime();
		prev.sync.waitfor();
		syncMs += (Utils.rtime() - then) * 1000;
		waited += Utils.rtime() - then;
	    }
	}

	public void run() throws InterruptedException {
	    movementTrace = nurgling.diagnostics.MovementTrace.begin(this);
	    this.prof   = profile.get() ? CPUProfile.set(loop.uprof.new Frame()) : null;
	    this.gprof  = profile.get() ? loop.gprof.new Frame(out) : null;
	    this.rprofc = profile.get() ? new RenderProfile(loop.rprof, (prev == null) ? null : prev.rprofc, out) : null;
	    SyncMode syncmode = ui.gprefs.syncmode.val;
	    boolean swapsync = (syncmode != SyncMode.FRAME);
	    boolean tickwait = (syncmode == SyncMode.FRAME) || (syncmode == SyncMode.TICK);

	    if(!swapsync) out.fence(sync);
	    if(!tickwait) syncwait();
	    ttime = Utils.rtime();
	    tick();
	    if(tickwait) syncwait();
	    if(present != null)
		layer = present.layerstate(out, ui.root.sz);
	    display();
	    CPUProfile.phase(prof, "aux");
	    if(present == null)
		swapbuffers();
	    if(swapsync) out.fence(sync);
	}
    }

    public static class GLFrame extends Frame {
	public final GLRender gl;
	private final haven.render.gl.BufferBGL.Profile frameprof = false ? new haven.render.gl.BufferBGL.Profile() : null;

	public GLFrame(UILoop loop, UI ui, GLRender out, Frame prev) {
	    super(loop, ui, out, prev);
	    this.gl = out;
	    if(frameprof != null) gl.submit(frameprof.start);
	}

	protected void swapbuffers() {
	    super.swapbuffers();
	    if(ui.gprefs.syncmode.val == SyncMode.FINISH) {
		if(rprofc != null) rprofc.new Part("finish", out);
		gl.finish();
	    }
	    if(frameprof != null) {
		gl.submit(frameprof.stop);
		gl.submit(frameprof.dump(Utils.path("frameprof")));
	    }
	}
    }

    protected Frame frame(UI ui, Render out, Frame prev) {
	if(out instanceof GLRender)
	    return(new GLFrame(this, ui, (GLRender)out, prev));
	return(new Frame(this, ui, out, prev));
    }

    private void run() {
	Render buf = null;
	try {
	    Frame prevframe = null;
	    double then = Utils.rtime();
	    while(true) {
		Environment env = wnd.env();
		if(env != this.env)
		    setenv(env);
		boolean wantpresent = canpresent() && PresentLoop.wanted();
		if(!wantpresent)
		    presentfailed = false;
		if((present != null) && present.failed()) {
		    present.stop();
		    present = null;
		    presentfailed = true;
		}
		wantpresent &= !presentfailed;
		if(wantpresent && (present == null)) {
		    present = new PresentLoop(this);
		    present.start();
		} else if(!wantpresent && (present != null)) {
		    present.stop();
		    present = null;
		}
		buf = env.render();
		try {
		    UI ui;
		    synchronized(uilock) {
			this.lockedui = ui = this.ui;
			uilock.notifyAll();
		    }
		    Debug.cycle(ui.modflags());

		    Frame curframe = frame(ui, buf, prevframe);
		    prevframe = null;
		    try {
			curframe.run();
			env.submit(buf); buf = null;
		    } finally {
			if(curframe.present != null) {
			    if(buf == null)
				curframe.present.publish(env, ui.gprefs.vsync.val, ui);
			    else
				curframe.present.abandon();
			}
		    }
		    curframe.fin();

		    framedone(curframe);
		    (prevframe = curframe).prev = null;
		} finally {
		    if(buf != null)
			buf.dispose();
		}
	    }
	} catch(InterruptedException e) {
	} finally {
	    if(present != null) {
		present.stop();
		present = null;
	    }
	    synchronized(uilock) {
		lockedui = null;
		uilock.notifyAll();
	    }
	}
    }

    public void dispose() {
	th.interrupt();
	try {
	    th.join(5000);
	} catch(InterruptedException e) {
	    Thread.currentThread().interrupt();
	}
	if(th.isAlive())
	    Warning.warn("ui thread failed to terminate");
    }

    private Map<String, Console.Command> cmdmap = new TreeMap<String, Console.Command>();
    {
	cmdmap.put("stats", (cons, args) -> {
	    dbtext.set(Utils.parsebool(args[1]));
	});
	cmdmap.put("profile", (cons, args) -> {
	    profile.set(Utils.parsebool(args[1]));
	});
	cmdmap.put("renderer", (cons, args) -> {
	    cons.out.printf("Toolkit: %s\n", UILoop.this.wnd.toolkit().description());
	    if(env != null) {
		Environment.Caps caps = env.caps();
		cons.out.printf("Rendering device: %s, %s\n", caps.vendor(), caps.device());
		cons.out.printf("Driver version: %s\n", caps.driver());
	    }
	});
    }
    public Map<String, Console.Command> findcmds() {
	return(cmdmap);
    }
}

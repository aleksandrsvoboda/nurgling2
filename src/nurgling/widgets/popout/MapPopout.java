package nurgling.widgets.popout;

import haven.*;
import haven.iosys.tk.AWTToolkit;
import haven.render.*;
import nurgling.widgets.NMapWnd;

import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * The big map in an OS window of its own, so it can sit on another monitor.
 *
 * The map widget stays where it is in the GameUI tree, so everything that finds it there keeps
 * working; {@link Widget#detached} only stops the main window from drawing it and sending it
 * input. Each frame it is drawn into a texture of the game's own render context (a second window
 * with its own context would fight the first over every shared texture), read back, and shown in
 * {@link MapPopoutFrame}. That window's input is replayed to the widget on the UI thread.
 *
 * One per client window; it shows the map of whichever session the window shows.
 */
public class MapPopout {
    public static final String PREF_OUT = "mapwnd-popout";
    /** Frames per second of the pop-out: plenty for a map, and cheap to read back. */
    private static final double PERIOD = 1.0 / 60.0;
    private static final VectorFormat FMT = new VectorFormat(4, NumberFormat.UNORM8);
    /** Where the pointer is said to be once it has left the pop-out. */
    private static final Coord AWAY = Coord.of(-100000, -100000);

    private boolean out = Utils.getprefb(PREF_OUT, false);
    private MapPopoutFrame wnd = null;
    private boolean wndshown = false;
    /** Where the next showing puts the window: the drop point of a drag out, or null. */
    private Rectangle place = null;
    /** The map shown, on the UI thread. */
    private NMapWnd shown = null;

    /* Off-screen target, touched on the UI thread only. */
    private Texture2D col, dpt;
    private Pipe.Op fb;
    private Coord tsz;
    private ByteBuffer rbuf;
    private volatile boolean inflight = false;
    private double sentat = 0, lastframe = 0;

    private Widget prevtt = null;
    private Object prevtip = null;
    private Tex tiptex = null;
    private Disposable tipfree = null;
    private Object prevcurs = null;
    private final Map<Resource, java.awt.Cursor> cursors = new WeakHashMap<>();

    /** Whether this client can open an OS window at all. */
    public static boolean available() {
        return(!java.awt.GraphicsEnvironment.isHeadless() && !nurgling.headless.Headless.isHeadless());
    }

    public boolean out() {
        return(out && available());
    }

    /** The toolbar button: pop the map out, or dock it back. */
    public void toggle() {
        setout(!out);
    }

    /** A drag of the docked map past the game window's edge, dropped at a screen point. */
    public void popoutat(Point screen) {
        place = new Rectangle(screen.x, screen.y, 0, 0);
        setout(true);
    }

    private void setout(boolean v) {
        out = v;
        Utils.setprefb(PREF_OUT, v);
    }

    /** Whether the pop-out window has the keyboard; the game is not in the background then. */
    public boolean focused() {
        return((wnd != null) && wndshown && wnd.focused());
    }

    private static NMapWnd mapof(UI ui) {
        /* ui.gui outlives its game UI (a logout), so only one still in the tree counts. */
        GameUI gui = ui.gui;
        return(((gui == null) || (gui.parent == null)) ? null : gui.mapfile);
    }

    /* ------------------------------------------------------------ input, UI thread */

    /** Called on the UI thread, with the UI locked, as the main window's input is dispatched. */
    public void dispatch(UI ui) {
        NMapWnd mw = mapof(ui);
        boolean out = out();
        if((mw != null) && (mw.detached != out)) {
            if(!out && (ui.pointerin == mw))
                ui.pointerin = null;
            mw.popped(out);
        }
        shown = mw;
        boolean want = out && (mw != null) && mw.visible();
        if(want != wndshown) {
            wndshown = want;
            if(want) {
                if(wnd == null)
                    wnd = new MapPopoutFrame();
                wnd.show(place, mw.dockedcsz());
                place = null;
            } else if(wnd != null) {
                wnd.hide();
            }
        }
        if(wnd == null)
            return;
        java.util.List<Object> evs = wnd.drain();
        if(!want) {
            if((mw != null) && (ui.pointerin == mw))
                ui.pointerin = null;
            return;
        }
        Coord cs = wnd.canvassize();
        if((cs.x > 0) && (cs.y > 0) && !cs.equals(mw.sz))
            mw.resize(cs);
        for(Object ev : evs) {
            if(ev instanceof MapPopoutFrame.CloseRequest) {
                mw.reqclose();
                return;
            } else if(ev instanceof MouseEvent) {
                mouse(ui, mw, (MouseEvent)ev);
            } else if(ev instanceof KeyEvent) {
                key(ui, mw, (KeyEvent)ev);
            }
        }
        if(ui.pointerin == mw) {
            Coord lc = ui.mc.sub(mw.rootpos());
            send(ui, mw, new Widget.MouseHoverEvent(lc));
            cursor(ui, mw, lc);
        }
    }

    private static void mods(UI ui, InputEvent ev) {
        int mod = ev.getModifiersEx();
        ui.modshift = (mod & InputEvent.SHIFT_DOWN_MASK) != 0;
        ui.modctrl = (mod & InputEvent.CTRL_DOWN_MASK) != 0;
        ui.modmeta = (mod & (InputEvent.META_DOWN_MASK | InputEvent.ALT_DOWN_MASK)) != 0;
    }

    private static int button(MouseEvent ev) {
        switch(ev.getButton()) {
        case MouseEvent.BUTTON1: return(1);
        case MouseEvent.BUTTON2: return(2);
        case MouseEvent.BUTTON3: return(3);
        default: return(0);
        }
    }

    private void mouse(UI ui, NMapWnd mw, MouseEvent ev) {
        mods(ui, ev);
        ui.lastevent = Utils.rtime();
        Coord c = Coord.of(ev.getX(), ev.getY());
        if(ev.getID() == MouseEvent.MOUSE_EXITED) {
            /* Like the main window's pointer leaving: the map drops its hover. */
            ui.mc = AWAY;
            send(ui, mw, new Widget.MouseMoveEvent(AWAY.sub(mw.rootpos())));
            return;
        }
        ui.pointerin = mw;
        ui.mc = c.add(mw.rootpos());
        switch(ev.getID()) {
        case MouseEvent.MOUSE_PRESSED: {
            int b = button(ev);
            if(b > 0) {
                ui.lcc = ui.mc;
                send(ui, mw, new Widget.MouseDownEvent(c, b));
            }
            break;
        }
        case MouseEvent.MOUSE_RELEASED: {
            int b = button(ev);
            if(b > 0)
                send(ui, mw, new Widget.MouseUpEvent(c, b));
            break;
        }
        case MouseEvent.MOUSE_MOVED:
        case MouseEvent.MOUSE_DRAGGED:
            send(ui, mw, new Widget.MouseMoveEvent(c));
            break;
        case MouseEvent.MOUSE_WHEEL: {
            MouseWheelEvent we = (MouseWheelEvent)ev;
            send(ui, mw, new Widget.MouseWheelEvent(c, we.getWheelRotation(), we.getPreciseWheelRotation()));
            break;
        }
        }
    }

    private void key(UI ui, NMapWnd mw, KeyEvent ev) {
        mods(ui, ev);
        ui.lastevent = Utils.rtime();
        if(ev.getID() == KeyEvent.KEY_PRESSED) {
            /* The map first (its search box, Escape), then the game's own hotkeys. */
            AWTToolkit.AWTKeyDownEvent tev = new AWTToolkit.AWTKeyDownEvent(ev);
            if(!send(ui, mw, new Widget.KeyDownEvent(tev)))
                ui.dispatch(ui.root, new Widget.GlobKeyEvent(tev));
        } else if(ev.getID() == KeyEvent.KEY_RELEASED) {
            send(ui, mw, new Widget.KeyUpEvent(new AWTToolkit.AWTKeyUpEvent(ev)));
        }
    }

    /**
     * UI.dispatch for the pop-out: grabs first, but only those held inside the map, so that a
     * grab in the main window (placing a building, say) does not take the pop-out's clicks.
     */
    static boolean send(UI ui, Widget to, Widget.Event ev) {
        ev.target = to;
        ev.grabbed = true;
        for(UI.Grab<?> g : ui.grabs) {
            if(((g.owner == to) || g.owner.hasparent(to)) && grabbed(g, ev))
                return(true);
        }
        ev.grabbed = false;
        return(ev.dispatch(to));
    }

    private static <E extends Widget.Event> boolean grabbed(UI.Grab<E> g, Widget.Event ev) {
        return(g.etype.isInstance(ev) && g.handler.handle(g.etype.cast(ev)));
    }

    private void cursor(UI ui, NMapWnd mw, Coord lc) {
        Widget.CursorQuery q = new Widget.CursorQuery(lc);
        send(ui, mw, q);
        Object curs = q.ret;
        if(Utils.eq(curs, prevcurs))
            return;
        prevcurs = curs;
        java.awt.Cursor ac = java.awt.Cursor.getDefaultCursor();
        if(curs instanceof Resource) {
            Resource res = (Resource)curs;
            ac = cursors.get(res);
            if(ac == null) {
                try {
                    BufferedImage img = res.flayer(Resource.imgc).img;
                    Coord hs = res.flayer(Resource.negc).cc;
                    ac = java.awt.Toolkit.getDefaultToolkit().createCustomCursor(img, new Point(hs.x, hs.y), res.name);
                } catch(Loading l) {
                    prevcurs = null;
                    return;
                }
                cursors.put(res, ac);
            }
        } else if(curs instanceof UI.Cursor) {
            ac = stdcursor((UI.Cursor)curs);
        }
        wnd.cursor(ac);
    }

    private static java.awt.Cursor stdcursor(UI.Cursor c) {
        switch(c) {
        case POINTER: case HAND: return(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
        case MOVE: return(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.MOVE_CURSOR));
        case WAIT: return(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.WAIT_CURSOR));
        case CARET: return(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.TEXT_CURSOR));
        case CROSSHAIR: return(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.CROSSHAIR_CURSOR));
        case SIZE_N: return(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.N_RESIZE_CURSOR));
        case SIZE_NE: return(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.NE_RESIZE_CURSOR));
        case SIZE_E: return(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.E_RESIZE_CURSOR));
        case SIZE_SE: return(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.SE_RESIZE_CURSOR));
        case SIZE_S: return(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.S_RESIZE_CURSOR));
        case SIZE_SW: return(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.SW_RESIZE_CURSOR));
        case SIZE_W: return(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.W_RESIZE_CURSOR));
        case SIZE_NW: return(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.NW_RESIZE_CURSOR));
        default: return(java.awt.Cursor.getDefaultCursor());
        }
    }

    /* ------------------------------------------------------------ drawing, UI thread */

    /** Called on the UI thread after the main window's interface is drawn into out. */
    public void frame(UI ui, Render out) {
        NMapWnd mw = shown;
        if((mw == null) || !mw.detached || !wndshown || (wnd == null) || !wnd.drawable())
            return;
        double now = Utils.rtime();
        if(inflight) {
            /* A read-back that never came back (the render context was replaced): move on. */
            if(now - sentat < 2.0)
                return;
            inflight = false;
        }
        if(now - lastframe < PERIOD * 0.9)
            return;
        lastframe = now;
        Coord sz = mw.sz;
        if((sz.x <= 0) || (sz.y <= 0))
            return;
        if(!sz.equals(tsz)) {
            disposetex();
            col = new Texture2D(sz, DataBuffer.Usage.STATIC, FMT, null);
            dpt = new Texture2D(sz, DataBuffer.Usage.STATIC, Texture.DEPTH, new VectorFormat(1, NumberFormat.FLOAT32), null);
            fb = Pipe.Op.compose(new FragColor<>(col.image(0)), new DepthBuffer<>(dpt.image(0)));
            rbuf = ByteBuffer.allocateDirect(sz.x * sz.y * 4).order(ByteOrder.nativeOrder());
            tsz = sz;
        }
        Area area = Area.sized(sz);
        Pipe base = new BufPipe();
        base.prep(fb).prep(FragColor.blend(new BlendMode()));
        base.prep(new States.Viewport(area)).prep(new Ortho2D(area));
        base.prep(new FrameInfo());
        out.clear(base, FragColor.fragcol, FColor.BLACK);
        out.clear(base, 1.0);
        GOut g = new GOut(out, base, sz);
        synchronized(ui) {
            mw.draw(g);
            if(ui.pointerin == mw)
                drawtip(ui, mw, g);
        }
        inflight = true;
        sentat = now;
        MapPopoutFrame w = wnd;
        out.pget(col.image(0), FMT, rbuf, data -> w.present(data, sz, () -> inflight = false));
    }

    private void drawtip(UI ui, NMapWnd mw, GOut g) {
        Coord lc = ui.mc.sub(mw.rootpos());
        Widget.TooltipQuery q = new Widget.TooltipQuery(lc, prevtt);
        send(ui, mw, q);
        prevtt = q.from;
        Object tip = q.ret;
        if(!Utils.eq(tip, prevtip)) {
            if(tipfree != null) {
                tipfree.dispose();
                tipfree = null;
            }
            tiptex = null;
            prevtip = tip;
            if(tip instanceof Text) {
                tiptex = ((Text)tip).tex();
            } else if(tip instanceof Tex) {
                tiptex = (Tex)tip;
            } else if((tip instanceof String) && !((String)tip).isEmpty()) {
                TexI t = new TexI(Text.render((String)tip).img, false);
                tiptex = t;
                tipfree = t;
            }
        }
        Tex tex = tiptex;
        if((tex == null) && (tip instanceof Indir<?>)) {
            @SuppressWarnings("unchecked")
            Indir<Tex> it = (Indir<Tex>)tip;
            try {
                tex = it.get();
            } catch(Loading l) {
                return;
            }
        }
        if(tex == null)
            return;
        Coord tsz = tex.sz();
        Coord pos = lc.sub(tsz);
        pos = Coord.of(Math.max(0, Math.min(pos.x, g.sz().x - tsz.x)), Math.max(0, Math.min(pos.y, g.sz().y - tsz.y)));
        Coord br = pos.add(tsz);
        Coord m = UI.scale(nurgling.styles.TooltipStyle.GLPANEL_MARGIN, nurgling.styles.TooltipStyle.GLPANEL_MARGIN);
        g.chcolor(nurgling.styles.TooltipStyle.COLOR_TOOLTIP_BORDER);
        g.rect2(pos.sub(m).sub(1, 1), br.add(m));
        g.chcolor(nurgling.styles.TooltipStyle.COLOR_TOOLTIP_BG);
        g.frect2(pos.sub(m), br.add(m));
        g.chcolor();
        g.image(tex, pos);
    }

    private void disposetex() {
        if(col != null) {
            col.dispose();
            dpt.dispose();
        }
        col = dpt = null;
        fb = null;
        tsz = null;
    }

    public void dispose() {
        if(wnd != null)
            wnd.dispose();
        if(tipfree != null)
            tipfree.dispose();
    }
}

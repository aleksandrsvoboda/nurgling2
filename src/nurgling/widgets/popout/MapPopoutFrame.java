package nurgling.widgets.popout;

import haven.Coord;
import haven.Utils;

import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferStrategy;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * The OS window the pop-out map is shown in: a plain AWT frame with a canvas. It collects the
 * canvas's input for the UI thread to replay, and shows the pixels the UI thread reads back.
 * Every AWT call runs on the event thread; the blit runs on a presenter thread of its own.
 */
final class MapPopoutFrame {
    static final String PREF_BOUNDS = "mapwnd-popout-bounds";
    static final String PREF_MAX = "mapwnd-popout-max";

    /** Set on the UI thread when the user asks to close the window. */
    static final class CloseRequest {}

    private final Object lock = new Object();
    private final List<Object> events = new ArrayList<>();
    private Frame frame;
    private Canvas canvas;
    private volatile Coord csize = Coord.z;
    private volatile boolean focused = false, showing = false, iconified = false;
    private java.awt.Cursor cursor = null;

    /* Presenter thread state, under lock. */
    private ByteBuffer pending = null;
    private Coord pendingsz = null;
    private Runnable pendingdone = null;
    private Thread presenter = null;
    private volatile boolean stopped = false;
    private BufferedImage img = null;
    private int[] pix = null;

    /* ------------------------------------------------------------ UI-thread side */

    boolean focused() {return(focused && showing);}

    /** Whether there is a visible, non-minimised canvas to draw for. */
    boolean drawable() {
        Coord sz = csize;
        return(showing && !iconified && (sz.x > 0) && (sz.y > 0));
    }

    Coord canvassize() {return(csize);}

    /** The input that arrived since the last call, oldest first. */
    List<Object> drain() {
        synchronized(lock) {
            if(events.isEmpty())
                return(java.util.Collections.emptyList());
            List<Object> ret = new ArrayList<>(events);
            events.clear();
            return(ret);
        }
    }

    /**
     * Shows the window.
     *
     * @param exact where to put it (a drag out of the game window), or null for the saved place,
     *              else the second monitor
     * @param defsz the content size to use when there is no saved place
     */
    void show(Rectangle exact, Coord defsz) {
        EventQueue.invokeLater(() -> {
            if(frame == null)
                create();
            Insets ins = frame.getInsets();
            int fw = defsz.x + ins.left + ins.right, fh = defsz.y + ins.top + ins.bottom;
            List<Rectangle> screens = screens();
            Rectangle primary = primary();
            boolean max = false;
            Rectangle b;
            if(exact != null) {
                b = PopoutPlacement.at(exact.getLocation(), fw, fh, ins.top, screens, primary);
            } else {
                Rectangle saved = PopoutPlacement.parse(Utils.getpref(PREF_BOUNDS, null));
                if((saved != null) && PopoutPlacement.onScreen(saved, screens)) {
                    b = saved;
                    max = Utils.getprefb(PREF_MAX, false);
                } else {
                    Rectangle sec = PopoutPlacement.secondary(screens, primary);
                    /* First time with two monitors: the map gets the other one, maximised. */
                    b = PopoutPlacement.centred((sec != null) ? sec : primary, fw, fh);
                    max = (sec != null);
                }
            }
            frame.setBounds(b);
            frame.setExtendedState(max ? Frame.MAXIMIZED_BOTH : Frame.NORMAL);
            frame.setVisible(true);
            frame.toFront();
            if(canvas.getBufferStrategy() == null)
                canvas.createBufferStrategy(2);
            canvas.requestFocus();
            showing = true;
        });
    }

    void hide() {
        EventQueue.invokeLater(() -> {
            showing = false;
            if(frame != null)
                frame.setVisible(false);
        });
    }

    void cursor(java.awt.Cursor c) {
        EventQueue.invokeLater(() -> {
            if((canvas != null) && (c != cursor)) {
                cursor = c;
                canvas.setCursor(c);
            }
        });
    }

    void dispose() {
        stopped = true;
        synchronized(lock) {
            if(presenter != null)
                presenter.interrupt();
            lock.notifyAll();
        }
        EventQueue.invokeLater(() -> {
            showing = false;
            if(frame != null) {
                frame.dispose();
                frame = null;
            }
        });
    }

    /* ------------------------------------------------------------ render-thread side */

    /**
     * Hands over one read-back frame; done runs once its buffer may be reused. A frame still
     * waiting to be shown is dropped for the newer one.
     */
    void present(ByteBuffer data, Coord sz, Runnable done) {
        synchronized(lock) {
            if(stopped) {
                done.run();
                return;
            }
            if(pendingdone != null)
                pendingdone.run();
            pending = data;
            pendingsz = sz;
            pendingdone = done;
            if(presenter == null) {
                presenter = new Thread(this::presentloop, "Map pop-out presenter");
                presenter.setDaemon(true);
                presenter.start();
            }
            lock.notifyAll();
        }
    }

    private void presentloop() {
        while(!stopped) {
            ByteBuffer data;
            Coord sz;
            Runnable done;
            synchronized(lock) {
                while((pending == null) && !stopped) {
                    try {
                        lock.wait();
                    } catch(InterruptedException e) {
                        return;
                    }
                }
                if(stopped)
                    return;
                data = pending;
                sz = pendingsz;
                done = pendingdone;
                pending = null;
                pendingdone = null;
            }
            try {
                if((img == null) || (img.getWidth() != sz.x) || (img.getHeight() != sz.y)) {
                    img = new BufferedImage(sz.x, sz.y, BufferedImage.TYPE_INT_RGB);
                    pix = ((DataBufferInt)img.getRaster().getDataBuffer()).getData();
                }
                PopoutPixels.rgbaToRgb(data, sz.x, sz.y, pix, true);
            } finally {
                done.run();
            }
            blit();
        }
    }

    private void blit() {
        Canvas c = canvas;
        BufferStrategy bs = (c == null) ? null : c.getBufferStrategy();
        if((bs == null) || !showing)
            return;
        try {
            do {
                do {
                    Graphics g = bs.getDrawGraphics();
                    try {
                        int w = c.getWidth(), h = c.getHeight();
                        g.drawImage(img, 0, 0, null);
                        g.setColor(Color.BLACK);
                        if(w > img.getWidth())
                            g.fillRect(img.getWidth(), 0, w - img.getWidth(), h);
                        if(h > img.getHeight())
                            g.fillRect(0, img.getHeight(), w, h - img.getHeight());
                    } finally {
                        g.dispose();
                    }
                } while(bs.contentsRestored());
                bs.show();
            } while(bs.contentsLost());
        } catch(IllegalStateException e) {
            /* The canvas went away (closed or re-created) between frames; the next one recovers. */
        }
    }

    /* ------------------------------------------------------------ AWT side */

    private void post(Object ev) {
        synchronized(lock) {
            events.add(ev);
        }
    }

    private void create() {
        frame = new Frame("Map – Haven & Hearth (Nurgling II)");
        frame.setBackground(Color.BLACK);
        frame.setFocusTraversalKeysEnabled(false);
        try(java.io.InputStream icon = haven.Client.class.getResourceAsStream("icon.png")) {
            if(icon != null)
                frame.setIconImage(javax.imageio.ImageIO.read(icon));
        } catch(java.io.IOException e) {
            /* Just no icon. */
        }
        canvas = new Canvas() {
                public void paint(Graphics g) {}
                public void update(Graphics g) {}
            };
        canvas.setBackground(Color.BLACK);
        canvas.setIgnoreRepaint(true);
        canvas.setFocusTraversalKeysEnabled(false);
        frame.add(canvas);

        MouseAdapter mouse = new MouseAdapter() {
                public void mousePressed(MouseEvent e) {canvas.requestFocus(); post(e);}
                public void mouseReleased(MouseEvent e) {post(e);}
                public void mouseMoved(MouseEvent e) {post(e);}
                public void mouseDragged(MouseEvent e) {post(e);}
                public void mouseExited(MouseEvent e) {post(e);}
                public void mouseWheelMoved(MouseWheelEvent e) {post(e);}
            };
        canvas.addMouseListener(mouse);
        canvas.addMouseMotionListener(mouse);
        canvas.addMouseWheelListener(mouse);
        canvas.addKeyListener(new KeyAdapter() {
                public void keyPressed(KeyEvent e) {post(e);}
                public void keyReleased(KeyEvent e) {post(e);}
            });
        canvas.addComponentListener(new ComponentAdapter() {
                public void componentResized(ComponentEvent e) {
                    csize = Coord.of(canvas.getWidth(), canvas.getHeight());
                }
            });
        frame.addComponentListener(new ComponentAdapter() {
                public void componentMoved(ComponentEvent e) {savebounds();}
                public void componentResized(ComponentEvent e) {savebounds();}
            });
        frame.addWindowListener(new WindowAdapter() {
                public void windowClosing(WindowEvent e) {post(new CloseRequest());}
                public void windowActivated(WindowEvent e) {focused = true; canvas.requestFocus();}
                public void windowDeactivated(WindowEvent e) {focused = false;}
            });
        frame.addWindowStateListener(e -> {
                iconified = (e.getNewState() & Frame.ICONIFIED) != 0;
                if(showing && !iconified)
                    Utils.setprefb(PREF_MAX, (e.getNewState() & Frame.MAXIMIZED_BOTH) == Frame.MAXIMIZED_BOTH);
            });
        frame.addNotify();
    }

    /** Remembers the restored (not maximised) place of the window. */
    private void savebounds() {
        if(!showing || (frame == null) || (frame.getExtendedState() != Frame.NORMAL))
            return;
        Utils.setpref(PREF_BOUNDS, PopoutPlacement.format(frame.getBounds()));
    }

    private static List<Rectangle> screens() {
        List<Rectangle> ret = new ArrayList<>();
        for(GraphicsDevice d : GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices())
            ret.add(d.getDefaultConfiguration().getBounds());
        return(ret);
    }

    private static Rectangle primary() {
        return(GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice().getDefaultConfiguration().getBounds());
    }
}

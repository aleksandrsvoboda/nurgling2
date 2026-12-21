package nurgling.music;

import haven.Widget;

/**
 * The game's instrument keyboard, the {@code MusicWnd} window from the {@code ui/music} resource.
 *
 * The class comes from the server, so it is found by name and its two fields are read by reflection: {@code start}
 * (wall-clock seconds when the window was made) and {@code act} (one slot per note that may sound at once). A note is
 * sent as {@code play}/{@code stop} with the note number and its time in seconds since {@code start}, which is exactly
 * what the window itself sends for a key press.
 */
public final class Keyboard {
    public static final String CLASS_NAME = "MusicWnd";

    public final Widget wnd;
    public final double start;
    public final int maxPoly;

    private Keyboard(Widget wnd, double start, int maxPoly) {
        this.wnd = wnd;
        this.start = start;
        this.maxPoly = maxPoly;
    }

    public static double now() {
        return System.currentTimeMillis() / 1000.0;
    }

    /** The open keyboard under {@code root}, or null. */
    public static Keyboard find(Widget root) {
        Widget w = findWidget(root);
        if (w == null)
            return null;
        try {
            double start = w.getClass().getField("start").getDouble(w);
            int maxPoly = ((int[]) w.getClass().getField("act").get(w)).length;
            return new Keyboard(w, start, Math.max(1, maxPoly));
        } catch (NoSuchFieldException | IllegalAccessException | ClassCastException e) {
            System.out.println("[Bard] The game's keyboard window has changed, can't read it: " + e);
            return null;
        }
    }

    private static Widget findWidget(Widget root) {
        if (root == null)
            return null;
        for (Widget w = root.child; w != null; w = w.next) {
            if (CLASS_NAME.equals(w.getClass().getSimpleName()))
                return w;
            Widget r = findWidget(w);
            if (r != null)
                return r;
        }
        return null;
    }

    public boolean isOpen() {
        return wnd.parent != null && wnd.ui != null;
    }

    /** The window's title, which the server sets (the instrument's name). */
    public String title() {
        return (wnd instanceof haven.Window && ((haven.Window) wnd).cap != null) ? ((haven.Window) wnd).cap : "";
    }

    public void play(int key, double wallTime) {
        wnd.wdgmsg("play", key, (float) (wallTime - start));
    }

    public void stop(int key, double wallTime) {
        wnd.wdgmsg("stop", key, (float) (wallTime - start));
    }

    public void close() {
        if (isOpen())
            wnd.wdgmsg("close");
    }
}

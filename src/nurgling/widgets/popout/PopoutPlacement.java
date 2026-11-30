package nurgling.widgets.popout;

import java.awt.Point;
import java.awt.Rectangle;
import java.util.List;

/** Where the pop-out map window goes on screen. Pure geometry, so it can be tested. */
public final class PopoutPlacement {
    /** How much of a saved window must still be on some screen for it to be used as is. */
    static final int MIN_VISIBLE = 100;

    private PopoutPlacement() {}

    /** The saved bounds as "x,y,w,h", or null when absent or malformed. */
    public static Rectangle parse(String s) {
        if(s == null)
            return(null);
        String[] p = s.split(",");
        if(p.length != 4)
            return(null);
        try {
            Rectangle r = new Rectangle(Integer.parseInt(p[0].trim()), Integer.parseInt(p[1].trim()),
                                        Integer.parseInt(p[2].trim()), Integer.parseInt(p[3].trim()));
            return(((r.width > 0) && (r.height > 0)) ? r : null);
        } catch(NumberFormatException e) {
            return(null);
        }
    }

    public static String format(Rectangle r) {
        return(r.x + "," + r.y + "," + r.width + "," + r.height);
    }

    /** Whether enough of r lies on one of the screens to grab its title bar. */
    public static boolean onScreen(Rectangle r, List<Rectangle> screens) {
        for(Rectangle s : screens) {
            Rectangle i = s.intersection(r);
            if((i.width >= Math.min(MIN_VISIBLE, r.width)) && (i.height >= Math.min(MIN_VISIBLE, r.height)))
                return(true);
        }
        return(false);
    }

    /** The first screen that is not the primary one, or null with a single screen. */
    public static Rectangle secondary(List<Rectangle> screens, Rectangle primary) {
        for(Rectangle s : screens) {
            if(!s.equals(primary))
                return(s);
        }
        return(null);
    }

    /** A window of the given size centred on a screen, shrunk to fit it. */
    public static Rectangle centred(Rectangle screen, int w, int h) {
        w = Math.min(w, screen.width);
        h = Math.min(h, screen.height);
        return(new Rectangle(screen.x + (screen.width - w) / 2, screen.y + (screen.height - h) / 2, w, h));
    }

    /**
     * A window dropped at the cursor: its title bar under the pointer, kept on the screen the
     * pointer is on.
     *
     * @param titleh height of the window's title bar
     */
    public static Rectangle at(Point cursor, int w, int h, int titleh, List<Rectangle> screens, Rectangle primary) {
        Rectangle screen = primary;
        for(Rectangle s : screens) {
            if(s.contains(cursor)) {
                screen = s;
                break;
            }
        }
        w = Math.min(w, screen.width);
        h = Math.min(h, screen.height);
        int x = cursor.x - (w / 2);
        int y = cursor.y - (titleh / 2);
        x = Math.max(screen.x, Math.min(x, screen.x + screen.width - w));
        y = Math.max(screen.y, Math.min(y, screen.y + screen.height - h));
        return(new Rectangle(x, y, w, h));
    }
}

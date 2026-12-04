package nurgling.equipment;

import haven.*;
import haven.res.ui.stackinv.ItemStack;
import nurgling.NGameUI;
import nurgling.widgets.NEquipory;

import java.awt.Color;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/**
 * How many arrows this session's character carries: loose or stacked in the inventory and inside
 * anything carried or worn (quivers, belts, sacks). Equipped bows show it (see NWItem). One per
 * session, ticked from NGameUI.tick, on the UI thread that owns the widgets it reads.
 */
public class AmmoCounter {
    private static final double INTERVAL = 0.25;
    /** Items inside items inside items; deeper than any real nesting. */
    private static final int MAX_DEPTH = 4;
    private static final String INVOBJS = "gfx/invobjs/";

    private final NGameUI gui;
    private double next = 0;
    private int count = 0;

    public AmmoCounter(NGameUI gui) {
        this.gui = gui;
    }

    public int count() {
        return count;
    }

    public void tick() {
        double now = Utils.rtime();
        if (now < next)
            return;
        next = now + INTERVAL;
        Inventory inv = gui.maininv;
        if (inv == null)
            return;
        Walker w = new Walker();
        w.inventory(inv, 0);
        NEquipory eq = equipory();
        if (eq != null) {
            for (WItem slot : eq.quickslots) {
                if (slot != null)
                    w.item(slot.item, 0);
            }
        }
        count = w.arrows;
    }

    private NEquipory equipory() {
        Window equwnd = gui.equwnd;
        if (equwnd == null)
            return null;
        for (Widget w = equwnd.lchild; w != null; w = w.prev) {
            if (w instanceof NEquipory)
                return (NEquipory) w;
        }
        return null;
    }

    /** Arrows inside one item, such as a quiver. */
    public static int arrowsIn(GItem item) {
        Walker w = new Walker();
        w.contents(item, 0);
        return w.arrows;
    }

    /** Outlined count, white, red when there are none. */
    public static Tex render(int n) {
        Color col = (n > 0) ? Color.WHITE : new Color(255, 90, 90);
        return new TexI(GItem.NumberInfo.numrender(n, col));
    }

    /** The item's resource name, or null while it is still loading. */
    public static String resname(GItem item) {
        try {
            Resource res = item.resource();
            return (res == null) ? null : res.name;
        } catch (Loading l) {
            return null;
        }
    }

    private static String basename(String resname) {
        return (resname == null) ? null : resname.substring(resname.lastIndexOf('/') + 1);
    }

    public static boolean isBow(String resname) {
        if (resname == null || !resname.startsWith(INVOBJS))
            return false;
        String b = basename(resname);
        return b.equals("huntersbow") || b.equals("rangersbow");
    }

    public static boolean isQuiver(String resname) {
        return resname != null && resname.startsWith(INVOBJS) && basename(resname).equals("huntersquiver");
    }

    public static boolean isArrow(String resname) {
        return resname != null && (resname.equals(INVOBJS + "arrow") || resname.startsWith(INVOBJS + "arrow-"));
    }

    private static final class Walker {
        int arrows = 0;
        /** A two-handed item sits in both hand slots; count it once. */
        private final Set<GItem> seen = Collections.newSetFromMap(new IdentityHashMap<>());

        void inventory(Inventory inv, int depth) {
            for (Widget w = inv.child; w != null; w = w.next) {
                if (w instanceof GItem)
                    item((GItem) w, depth);
            }
        }

        void item(GItem item, int depth) {
            if (item == null || !seen.add(item))
                return;
            if (!(item.contents instanceof ItemStack) && isArrow(resname(item)))
                arrows++;
            contents(item, depth);
        }

        void contents(GItem item, int depth) {
            Widget contents = item.contents;
            if (contents instanceof ItemStack) {
                for (GItem member : ((ItemStack) contents).order) {
                    if (seen.add(member) && isArrow(resname(member)))
                        arrows++;
                }
            } else if (contents instanceof Inventory && depth < MAX_DEPTH) {
                inventory((Inventory) contents, depth + 1);
            }
        }
    }
}

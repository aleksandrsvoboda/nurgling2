package nurgling.tools;

import haven.*;
import haven.res.ui.stackinv.ItemStack;
import nurgling.NGItem;
import nurgling.NGameUI;

import java.util.*;
import java.util.function.Function;

/**
 * Counts what the player carries (main inventory and belt) from UI code: draw, tick and
 * tooltips. The NInventory queries can't be used there, because they wait on NCore, which runs
 * on the UI thread. This walks the widgets instead, stacks included.
 *
 * Undercounts while item info is still loading, so the counts must only be shown, never used to
 * limit an action.
 */
public final class CarriedItems {
    private CarriedItems() {}

    /** Display name to number of carried items. */
    public static Map<String, Integer> byName(GameUI gui) {
        return count(gui, gi -> (gi instanceof NGItem) ? ((NGItem) gi).name() : null);
    }

    /** Resource name ("gfx/invobjs/leech") to number of carried items. */
    public static Map<String, Integer> byRes(GameUI gui) {
        return count(gui, CarriedItems::resName);
    }

    /** A carried item of this resource, a loose one before one in a stack; null when none is carried. */
    public static GItem firstByRes(GameUI gui, String resName) {
        GItem stacked = null;
        for (Inventory inv : inventories(gui)) {
            for (Widget w = inv.child; w != null; w = w.next) {
                if (!(w instanceof WItem))
                    continue;
                GItem item = ((WItem) w).item;
                if (item.contents instanceof ItemStack) {
                    if (stacked == null)
                        for (GItem gi : new ArrayList<>(((ItemStack) item.contents).order))
                            if (resName.equals(resName(gi))) {
                                stacked = gi;
                                break;
                            }
                } else if (resName.equals(resName(item))) {
                    return item;
                }
            }
        }
        return stacked;
    }

    private static String resName(GItem gi) {
        try {
            Resource res = gi.resource();
            return (res != null) ? res.name : null;
        } catch (Loading l) {
            return null;
        }
    }

    private static Map<String, Integer> count(GameUI gui, Function<GItem, String> key) {
        Map<String, Integer> ret = new HashMap<>();
        for (Inventory inv : inventories(gui)) {
            for (Widget w = inv.child; w != null; w = w.next) {
                if (!(w instanceof WItem))
                    continue;
                GItem item = ((WItem) w).item;
                if (item.contents instanceof ItemStack) {
                    for (GItem gi : new ArrayList<>(((ItemStack) item.contents).order))
                        add(ret, key.apply(gi));
                } else {
                    add(ret, key.apply(item));
                }
            }
        }
        return ret;
    }

    private static void add(Map<String, Integer> to, String k) {
        if (k != null)
            to.merge(k, 1, Integer::sum);
    }

    private static List<Inventory> inventories(GameUI gui) {
        List<Inventory> ret = new ArrayList<>(2);
        if (gui == null)
            return ret;
        if (gui.maininv != null)
            ret.add(gui.maininv);
        if (gui instanceof NGameUI && ((NGameUI) gui).nbp != null) {
            Inventory belt = ((NGameUI) gui).nbp.getBeltInventory();
            if (belt != null && belt != gui.maininv)
                ret.add(belt);
        }
        return ret;
    }
}

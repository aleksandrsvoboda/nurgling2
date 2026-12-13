package nurgling.actions;

import haven.Coord;
import haven.Inventory;
import haven.UI;
import haven.WItem;
import nurgling.NConfig;
import nurgling.NGItem;
import nurgling.NGameUI;
import nurgling.NInventory;
import nurgling.NUtils;
import nurgling.tasks.WaitFreeHand;
import nurgling.tasks.WaitItemInEquip;
import nurgling.tasks.WaitItemSpr;
import nurgling.tools.NAlias;
import nurgling.widgets.NEquipory;

import java.util.ArrayList;

/**
 * Quality farmers can keep the scythe out of the way while they work: {@link #stash} moves a scythe held in the
 * hands or carried on the belt into the inventory, {@link #restore} puts each one back where it came from - the
 * hands, or the belt cell it was taken from. Both do nothing unless the setting is on.
 */
public class ScytheStash {
    private static final String SCYTHE = "Scythe";
    private static final NEquipory.Slots[] HANDS = {NEquipory.Slots.HAND_LEFT, NEquipory.Slots.HAND_RIGHT};

    /** A scythe moved into the inventory: the inventory cell it lies in, and the belt cell it came from (null for the hands). */
    private static class Stashed {
        final Coord invCell;
        final Coord beltCell;

        Stashed(Coord invCell, Coord beltCell) {
            this.invCell = invCell;
            this.beltCell = beltCell;
        }
    }

    private final ArrayList<Stashed> stashed = new ArrayList<>();

    public Results stash(NGameUI gui) throws InterruptedException {
        if (!Boolean.TRUE.equals(NConfig.get(NConfig.Key.qfarmerStashScythe)))
            return Results.SUCCESS();

        WItem held = NUtils.getEquipment().findItem(NEquipory.Slots.HAND_LEFT.idx);
        if (!isScythe(held))
            held = NUtils.getEquipment().findItem(NEquipory.Slots.HAND_RIGHT.idx);
        if (isScythe(held) && !moveToInventory(gui, held, null))
            return noRoom(gui);

        NInventory belt = belt();
        if (belt != null) {
            for (WItem item : belt.getItems(new NAlias(SCYTHE))) {
                if (isScythe(item) && !moveToInventory(gui, item, item.c.div(Inventory.sqsz)))
                    return noRoom(gui);
            }
        }
        return Results.SUCCESS();
    }

    public Results restore(NGameUI gui) throws InterruptedException {
        ArrayList<Stashed> left = new ArrayList<>();
        for (Stashed s : stashed) {
            WItem item = findInInventory(gui, s.invCell);
            if (item == null) {
                System.out.println("[ScytheStash] scythe from " + (s.beltCell == null ? "the hands" : "the belt")
                        + " is no longer in the inventory");
                continue;
            }
            boolean back = s.beltCell == null ? toHands(item) : toBelt(item, s.beltCell);
            if (!back)
                left.add(s);
        }
        stashed.clear();
        if (!left.isEmpty())
            return Results.ERROR("Could not put the scythe back, it is in the inventory");
        return Results.SUCCESS();
    }

    private boolean moveToInventory(NGameUI gui, WItem item, Coord beltCell) throws InterruptedException {
        NUtils.getUI().core.addTask(new WaitItemSpr(item));
        NInventory inv = gui.getInventory();
        Coord cell = inv.findFreeCoord(item);
        if (cell == null)
            return false;
        NUtils.takeItemToHand(item);
        inv.dropOn(cell, SCYTHE);
        stashed.add(new Stashed(cell, beltCell));
        return true;
    }

    private Results noRoom(NGameUI gui) throws InterruptedException {
        Results restored = restore(gui);
        if (!restored.IsSuccess())
            return restored;
        return Results.ERROR("No room in the inventory for the scythe");
    }

    private boolean toHands(WItem item) throws InterruptedException {
        NEquipory eq = NUtils.getEquipment();
        if (eq.findItem(NEquipory.Slots.HAND_LEFT.idx) != null || eq.findItem(NEquipory.Slots.HAND_RIGHT.idx) != null) {
            System.out.println("[ScytheStash] hands are busy, the scythe stays in the inventory");
            return false;
        }
        NUtils.takeItemToHand(item);
        eq.wdgmsg("drop", -1);
        NUtils.getUI().core.addTask(new WaitItemInEquip(item, HANDS));
        return true;
    }

    private boolean toBelt(WItem item, Coord beltCell) throws InterruptedException {
        NInventory belt = belt();
        if (belt == null) {
            System.out.println("[ScytheStash] no belt, the scythe stays in the inventory");
            return false;
        }
        NUtils.getUI().core.addTask(new WaitItemSpr(item));
        Coord cell = fits(belt, beltCell, item) ? beltCell : belt.findFreeCoord(item);
        if (cell == null) {
            System.out.println("[ScytheStash] belt is full, the scythe stays in the inventory");
            return false;
        }
        NUtils.takeItemToHand(item);
        belt.dropOn(cell, SCYTHE);
        NUtils.getUI().core.addTask(new WaitFreeHand());
        return true;
    }

    /** Whether every cell the item covers, placed with its top-left corner at {@code at}, is free. */
    private static boolean fits(NInventory inv, Coord at, WItem item) {
        Coord size = item.item.spr.sz().div(UI.scale(32));
        if (at.x + size.x > inv.isz.x || at.y + size.y > inv.isz.y)
            return false;
        for (int y = 0; y < size.y; y++)
            for (int x = 0; x < size.x; x++)
                if (!inv.isSlotFree(at.add(x, y)))
                    return false;
        return true;
    }

    /** The stashed scythe: the one at the cell it was dropped in, or any scythe if it was moved since. */
    private static WItem findInInventory(NGameUI gui, Coord cell) throws InterruptedException {
        WItem any = null;
        for (WItem item : gui.getInventory().getItems(new NAlias(SCYTHE))) {
            if (!isScythe(item))
                continue;
            if (item.c.div(Inventory.sqsz).equals(cell))
                return item;
            if (any == null)
                any = item;
        }
        return any;
    }

    private static NInventory belt() throws InterruptedException {
        WItem belt = NUtils.getEquipment().findItem(NEquipory.Slots.BELT.idx);
        if (belt != null && belt.item.contents instanceof NInventory)
            return (NInventory) belt.item.contents;
        return null;
    }

    private static boolean isScythe(WItem item) {
        return item != null && SCYTHE.equals(((NGItem) item.item).name());
    }
}

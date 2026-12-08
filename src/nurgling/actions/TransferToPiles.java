package nurgling.actions;

import haven.*;
import nurgling.NGItem;
import nurgling.NGameUI;
import nurgling.NUtils;
import nurgling.tasks.*;
import nurgling.tools.Finder;
import nurgling.tools.NAlias;
import nurgling.tools.NParser;
import nurgling.tools.StackSupporter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.function.Predicate;

public class TransferToPiles implements Action{

    NAlias items;

    Pair<Coord2d,Coord2d> out;

    int th = 0;

    // When set, use exact name matching instead of NAlias substring matching
    String exactName = null;

    /** Optional: only inventory copies it accepts are piled, e.g. one kind of butter (see ItemVariants). */
    public Predicate<NGItem> filter = null;

    public TransferToPiles(Pair<Coord2d,Coord2d> out, NAlias items) {
        this.out = out;
        this.items = items;
    }

    public TransferToPiles(Pair<Coord2d,Coord2d> out, NAlias items, int th) {
        this.out = out;
        this.items = items;
        this.th = th;
    }

    public TransferToPiles(Pair<Coord2d,Coord2d> out, String exactName, int th) {
        this.out = out;
        this.exactName = exactName;
        this.items = new NAlias(exactName);
        this.th = th;
    }


    @Override
    public Results run(NGameUI gui) throws InterruptedException {
        ArrayList<WItem> witems;
        NAlias pileName;
        if (!(witems = getMatchingItems(gui)).isEmpty() ) {
                Gob target = null;
                for (Gob gob : Finder.findGobs(out, pileName = getStockpileName(items))) {
                    while (gob.ngob.getModelAttribute() != 31 && PathFinder.isAvailable(gob)) {
                            target = gob;
                            PathFinder pf = new PathFinder(target);
                            pf.isHardMode = true;
                            pf.run(gui);
                            if(NUtils.getGameUI().vhand!=null) {
                                NUtils.activateItem(target, false);
                                NUtils.addTask(new NTask() {
                                    @Override
                                    public boolean check() {
                                        return NUtils.getGameUI().vhand == null;
                                    }
                                });
                            }
                            witems = getMatchingItems(gui);
                            int size = witems.size();
                            // Only fails on horseback (OpenTargetContainer.openMounted): skip a pile it can't reach.
                            if (!new OpenTargetContainer("Stockpile", target).run(gui).IsSuccess())
                                break;
                            int target_size = Math.min(size,gui.getStockpile().getFreeSpace());
                            if(target_size>0) {
                                transfer(gui, target_size);
                            }
                            if((witems = getMatchingItems(gui)).isEmpty())
                            {
                                new CloseTargetContainer("Stockpile").run(gui);
                                return Results.SUCCESS();
                            }
                        }
                }

                while(!getMatchingItems(gui).isEmpty() && out!=null) {
                    PileMaker pm;
                    if (exactName != null) {
                        pm = new PileMaker(out, exactName, pileName, th);
                    } else {
                        pm = new PileMaker(out, items, pileName, th);
                    }
                    pm.filter = filter;
                    if(!pm.run(gui).IsSuccess())
                        return Results.FAIL();
                    Gob pile = pm.getPile();
                    while (pile.ngob.getModelAttribute() != 31) {
                        witems = getMatchingItems(gui);
                        int size = witems.size();
                        // Only fails on horseback (OpenTargetContainer.openMounted): leave this pile, make another.
                        if (!new OpenTargetContainer("Stockpile", pile).run(gui).IsSuccess())
                            break;
                        int target_size = Math.min(size, gui.getStockpile().getFreeSpace());
                        if (target_size > 0) {
                            transfer(gui, target_size);
                        }
                        else
                        {
                            break;
                        }
                    }
                }
            }
        return Results.SUCCESS();
        }

    private void transfer(NGameUI gui, int target_size) throws InterruptedException {
        ArrayList<WItem> witems;
        NUtils.addTask(new WaitStockpile(true));
        int fullSize = gui.getInventory().getItems().size();
        // Stockpile.put() lets the server pick which copies go: a filtered load goes one at a time
        // ...and so does one with a kept item in the inventory, which the server could pick
        if(th>1 || filter != null || sameCategoryItemPresent(gui) || gui.keptItems.anyHeld()) {
            for (int i = 0; i < target_size; i++) {
                {
                    witems = getMatchingItems(gui);
                    witems.sort(new Comparator<WItem>() {
                        @Override
                        public int compare(WItem o1, WItem o2) {
                            Float q1 = ((NGItem)o1.item).quality;
                            Float q2 = ((NGItem)o2.item).quality;
                            if(q1 == null || q2 == null)
                                return 0;
                            return Float.compare(q1,q2);
                        }
                    });
                    if (witems.isEmpty()) {
                        break;
                    }
                    NUtils.takeItemToHand(witems.get(0));
                    gui.getStockpile().wdgmsg("drop");
                    NUtils.addTask(new WaitFreeHand());
                }
            }
        }
        else
        {
            gui.getStockpile().put(target_size);
        }

        NUtils.getUI().core.addTask(new WaitTargetSize(NUtils.getGameUI().getInventory(), fullSize - target_size));
    }


    /**
     * Whether the inventory also holds other items of this item's stacking category. The batched
     * Stockpile.put() lets the server choose which items leave the inventory, so a mixed load has
     * to be moved one item at a time instead.
     *
     * When the caller pinned an exact name, resolve the check by exact name too - the NAlias-based
     * isSameExist() matches siblings by substring and so reports a collision for any item whose
     * name contains a sibling's name, even when the load is pure.
     */
    private boolean sameCategoryItemPresent(NGameUI gui) throws InterruptedException {
        if (exactName == null) {
            return StackSupporter.isSameExist(items, gui.getInventory());
        }
        return StackSupporter.isSameExistExact(exactName, gui.getInventory());
    }

    NAlias getStockpileName(NAlias items) {
        if (NParser.checkName(items.getDefault(), new NAlias("Soil"))) {
            return new NAlias("gfx/terobjs/stockpile-soil");
        } else if (NParser.checkName(items.getDefault(), new NAlias("board"))) {
            return new NAlias("gfx/terobjs/stockpile-board");
        } else if (NParser.checkName(items.getDefault(), new NAlias("Pumpkin Flesh"))) {
            return new NAlias("gfx/terobjs/stockpile-trash");
        } else if (NParser.checkName(items.getDefault(), new NAlias("pumpkin"))) {
            return new NAlias("gfx/terobjs/stockpile-pumpkin");
        } else if (NParser.checkName(items.getDefault(), new NAlias("Watermelon Slice"))) {
            // Checked before plain "watermelon": slices have their own pile, unlike pumpkin flesh.
            return new NAlias("gfx/terobjs/stockpile-watermelonslice");
        } else if (NParser.checkName(items.getDefault(), new NAlias("watermelon"))) {
            return new NAlias("gfx/terobjs/stockpile-watermelon");
        } else if (NParser.checkName(items.getDefault(), new NAlias("radish"))) {
            return new NAlias("gfx/terobjs/stockpile-radish");
        } else if (NParser.checkName(items.getDefault(), new NAlias("metal"))) {
            return new NAlias("gfx/terobjs/stockpile-metal");
        } else if (NParser.checkName(items.getDefault(), new NAlias("brick"))) {
            return new NAlias("gfx/terobjs/stockpile-brick");
        } else if (NParser.checkName(items.getDefault(), new NAlias("fresh leaf of pipeweed"))) {
            return new NAlias("gfx/terobjs/stockpile-pipeleaves");
        } else if (NParser.checkName(items.getDefault(), new NAlias("Hemp Cloth"))) {
            return new NAlias("gfx/terobjs/stockpile-cloth");
        } else if (NParser.checkName(items.getDefault(), new NAlias("Linen Cloth"))) {
            return new NAlias("gfx/terobjs/stockpile-cloth");
        } else if (NParser.checkName(items.getDefault(), new NAlias("coal"))) {
            return new NAlias("gfx/terobjs/stockpile-coal");
        } else if (NParser.checkName(items.getDefault(), new NAlias("onion"))) {
            return new NAlias("gfx/terobjs/stockpile-onion");
        } else if (NParser.checkName(items.getDefault(), new NAlias("bone"))) {
            return new NAlias("gfx/terobjs/stockpile-bone");
        } else
            return new NAlias("stockpile");
    }

    /**
     * Gets items from inventory, using exact name match if exactName is set,
     * otherwise uses NAlias substring matching.
     */
    private ArrayList<WItem> getMatchingItems(NGameUI gui) throws InterruptedException {
        ArrayList<WItem> allItems = gui.getInventory().getItems(items, th);
        if (exactName == null && filter == null) {
            return allItems;
        }
        ArrayList<WItem> exactMatches = new ArrayList<>();
        for (WItem witem : allItems) {
            if ((exactName == null || ((NGItem) witem.item).name().equals(exactName))
                    && (filter == null || filter.test((NGItem) witem.item))) {
                exactMatches.add(witem);
            }
        }
        return exactMatches;
    }
}

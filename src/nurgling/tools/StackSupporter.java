package nurgling.tools;

import haven.Coord;
import haven.Gob;
import haven.WItem;
import haven.Window;
import nurgling.NGItem;
import nurgling.NGameUI;
import nurgling.NInventory;
import nurgling.NUtils;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;

public class StackSupporter {

    // category -> stack size
    private static final Map<String, Integer> categorySize = new HashMap<>();

    private static final HashSet<String> catExceptions = new HashSet<>();
    private static final HashMap<String, Integer> customStackSizes = new HashMap<>();

    static {
        // Custom stack sizes for items that differ from their category defaults
        customStackSizes.put("Earthworm", 5);
        customStackSizes.put("Wolf's Claw", 4);
        customStackSizes.put("Clove of Garlic", 5);
        customStackSizes.put("Stinging Nettle", 4);
        customStackSizes.put("Yarrow", 4);
        customStackSizes.put("Reeds", 4);
        customStackSizes.put("Gooseneck Barnacle", 4);
        customStackSizes.put("River Pearl Mussel", 4);
        customStackSizes.put("Tuft of Squirrel's Finest Hair", 3);
        customStackSizes.put("Forest Lizard", 3);
        customStackSizes.put("Cavebulb", 4);
        customStackSizes.put("Dusk Fern", 4);
        customStackSizes.put("Straw", 5);
        customStackSizes.put("Standing Grass", 4);
        customStackSizes.put("Frog", 3);
        customStackSizes.put("Toad", 3);
        customStackSizes.put("Waybroad", 4);
        customStackSizes.put("Green Kelp", 4);
        customStackSizes.put("Cattail Roots", 4);
        customStackSizes.put("Heartwood Leaves", 4);
        customStackSizes.put("Oyster", 4);
        customStackSizes.put("Petrified Seashell", 3);
        customStackSizes.put("Dead Wood Scorpion", 4);
        customStackSizes.put("Odd Honeycomb", 3);
        // meat-clam + meat-jotunclam. In no VSpec category; a meat, and the server stacks it 5 deep.
        customStackSizes.put("Jotun Clam Meat", 5);
        // Registered under "Stackable Curiosities" (stack size 4), but the server stacks it 5 deep.
        customStackSizes.put("Curious Needle", 5);
        // Registered under "Stackable Curiosities" (stack size 4), but the server stacks these shallower.
        customStackSizes.put("Small Brain", 3);
        customStackSizes.put("Brain", 2);
        customStackSizes.put("Aurochs Hair", 3);
        // gfx/invobjs/peapod. In no VSpec category.
        customStackSizes.put("Peapod", 3);
        customStackSizes.put("Adder's Lying Tongue", 3);
        // Listed under "Bone Material" (stack size 4), but the server stacks it 3 deep.
        customStackSizes.put("Adder Skeleton", 3);
        // In no VSpec category; sized here rather than guessed into one.
        customStackSizes.put("Indigo Cap", 4);
        customStackSizes.put("Cave Louse Leg", 4);
        customStackSizes.put("Cruel Bee Stinger", 3);
        customStackSizes.put("Tinder Conk", 4);
        customStackSizes.put("Pearl Oyster", 4);
        customStackSizes.put("Peppercorn", 3);
        // gfx/invobjs/branch. Sits in "Wicker" for what it crafts into, but the server
        // stacks it 5 deep, not 3 like the rest of that category.
        customStackSizes.put("Branch", 5);

        putAll(3,
                "Tuber", "Onion", "Beetroot", "Carrot", "Cucumber",
                "Salad Greens", "Malted Grains", "Millable Seed", "Egg",
                "Gellant", "Stuffing", "Dried Fruit", "Flour",
                "Giant Ant", "Royal Ant", "Fishline", "Sweetener",
                "Thatching Material", "Vegetable Oil", "Solid Fat",
                "Snail", "Edible Seashell", "Candle", "Pearl",
                "Finer Plant Fibre", "Wicker", "Cloth", "Pigment",
                "Fine Clay", "Any Brick", "Clay", "Casting Material",
                "Ore", "Stone", "Lures", "Hooks", "Dried Fish",
                "Medicine", "Intestines", "Bait", "Pipeweed", "Animal Fat"
        );

        putAll(4,
                "Hide Fresh", "Prepared Animal Hide", "Bone Material",
                "Coal", "Wool", "Leaf", "Flower", "String", "Berry",
                "Edible Mushroom", "Spices", "Fruit", "Fruit or Berry",
                "Mantle", "Seed of Tree or Bush",
                "Decent-sized Conifer Cone", "Tree Bough",
                "Forageable", "Bug", "Miscellaneous",
                "Bark", "Shellfish", "Fish Fresh Water", "Fish Ocean",
                "Fish Cave", "Fish", "Cured Tea", "Stackable Curiosities",
                "Chitin", "Olive"
        );

        putAll(5,
                "Entrails", "Feather", "Fine Feather", " Meat",
                "Raw Meat", "Bollock", "Filet of ", "Raw Chevon",
                "Raw Beef", "Raw Mutton", "Raw Pork", "Raw Horsemeat",
                "Raw ", "Crab Meat", "Poultry", "Soil", "Mulch", "Nuts"
        );

        putAll(10,
                "Nugget of a Precious Metal",
                "Nugget of Bronze, Iron or Steel",
                "Nugget of Any Common Metal",
                "Nugget of Any Metal"
        );
    }

    private static void putAll(int size, String... cats) {
        for (String c : cats) {
            categorySize.put(c, size);
        }
    }

    static {
        catExceptions.add("Moose Antlers");
        catExceptions.add("Red Deer Antlers");
        catExceptions.add("Reindeer Antlers");
        catExceptions.add("Roe Deer Antlers");
        catExceptions.add("Wolf's Claw");
        catExceptions.add("Silkworm");
        catExceptions.add("Female Silkmoth");
        catExceptions.add("Male Silkmoth");
        catExceptions.add("Tick");
        catExceptions.add("Bloated Tick");
        catExceptions.add("Bog Turtle Shell");
        catExceptions.add("Mole's Pawbone");
        catExceptions.add("Lobster");
        catExceptions.add("Leech");
        catExceptions.add("Dried Filet");
        catExceptions.add("Billygoat Horn");
        catExceptions.add("Wildgoat Horn");
        catExceptions.add("Ant Chitin");
        catExceptions.add("Cave Louse Chitin");
        catExceptions.add("Driftkelp");
        catExceptions.add("A Beautiful Dream");
        catExceptions.add("Opened Oyster");
        catExceptions.add("Boiled River Pearl Mussel");
        catExceptions.add("Mammoth Tusk");
        catExceptions.add("Troll Mushrooms");
        catExceptions.add("Boreworm Beak");
    }

    private static final NAlias unstackableContainers = new NAlias(
            "Smith's Smelter", "Ore Smelter", "Herbalist Table", "Tub",
            "Oven", "Steelbox", "Frame", "Kiln", "Smoke Shed", "Stack furnace",
            "Extraction Press"
    );

    public static boolean isStackable(NInventory inv, String name) {
        Window win = inv.getparent(Window.class);
        return win != null && isStackable(win.cap, name);
    }

    /**
     * Whether the item stacks in a container with this window caption. Takes the caption rather
     * than the open inventory, so it can be asked before the container is opened.
     */
    public static boolean isStackable(String containerCap, String name) {
        if (name != null) {
            if ((containerCap != null && NParser.checkName(containerCap, unstackableContainers))
                || name.equals("Silkworm")
                || name.equals("Tick")
                || name.contains("Dried Filet")
                || catExceptions.contains(name)) {
                return false;
            } else {
                // An explicit custom stack size is itself a declaration that the item stacks.
                // Some such items (e.g. Standing Grass, whose only category "Weavable Grass" is
                // not in categorySize) would otherwise be reported unstackable and never stacked,
                // making their customStackSizes entry dead. Honor the custom size directly here.
                if (customStackSizes.containsKey(name)) {
                    return true;
                }
                ArrayList<String> categories = VSpec.getCategory(name);
                for (String cat : categories) {
                    if (categorySize.containsKey(cat)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Whether the player has item stacking switched on; with it off nothing merges into a stack. */
    private static boolean stackingOn() {
        NGameUI gui = NUtils.getGameUI();
        if (gui == null || !(gui.maininv instanceof NInventory))
            return false;
        NInventory inv = (NInventory) gui.maininv;
        return inv.bundle != null && inv.bundle.a;
    }

    /**
     * Whether a container is too full for every one of these items, judged from its fill overlay
     * before walking to it. The overlay shows full once every cell is taken, not once every stack
     * is full as well, so a full-looking container can still take an item that stacks there (its
     * stacks may be short, or items of that kind may lie single in their own cells). It is only
     * too full when none of the items stack.
     */
    public static boolean isFullFor(Gob gob, String containerCap, Collection<String> names) {
        if (gob == null || !gob.ngob.isContainerFull())
            return false;
        if (stackingOn()) {
            for (String name : names) {
                if (isStackable(containerCap, name))
                    return false;
            }
        }
        return true;
    }

    /**
     * Whether an open container can take this item now: a free spot for it, or, when it stacks
     * there, a short stack or a single item of the same name to merge it onto.
     */
    public static boolean hasRoomFor(NInventory inv, WItem item) throws InterruptedException {
        if (inv.getNumberFreeCoord(item) > 0)
            return true;
        String name = ((NGItem) item.item).name();
        if (!stackingOn() || !isStackable(inv, name))
            return false;
        return inv.findNotFullStack(name) != null || inv.findNotStack(name) != null;
    }

    public static int getFullStackSize(String name) {
        Integer custom = customStackSizes.get(name);
        if (custom != null) {
            return custom;
        }

        if (catExceptions.contains(name)) {
            return 1;
        }

        ArrayList<String> categories = VSpec.getCategory(name);
        for (String cat : categories) {
            Integer size = categorySize.get(cat);
            if (size != null) {
                return size;
            }
        }

        return 1;
    }

    public static boolean isSameExist(NAlias items, NInventory inv) throws InterruptedException {
        if (items.keys.size() > 1) {
            return false;
        }

        ArrayList<String> categories = VSpec.getCategory(items.getDefault());
        if (categories.contains("Hide Fresh"))
            categories.add("Prepared Animal Hide");
        else if (categories.contains("Prepared Animal Hide"))
            categories.add("Hide Fresh");

        for (String cat : categories) {
            ArrayList<String> categoryContent = new ArrayList<>(VSpec.getCategoryContent(cat));
            categoryContent.removeAll(items.keys);
            if (!categoryContent.isEmpty()) {
                NAlias same = new NAlias(categoryContent);
                if (!inv.getItems(same).isEmpty())
                    return true;
            }
        }
        return false;
    }

    /**
     * Exact-name variant of {@link #isSameExist}. Only counts a sibling as present when an
     * inventory item's name equals it outright.
     *
     * isSameExist() resolves siblings through NAlias, which matches by substring, so any item
     * whose name contains a sibling's name reports a collision with itself - "Pumpkin Flesh"
     * and "Pumpkin" share the "Crops - other" category, so a pure load of flesh always looked
     * like a mixed one. Callers that know the exact item name they are moving should use this.
     */
    public static boolean isSameExistExact(String name, NInventory inv) throws InterruptedException {
        if (name == null) {
            return false;
        }

        ArrayList<String> categories = VSpec.getCategory(name);
        if (categories.contains("Hide Fresh"))
            categories.add("Prepared Animal Hide");
        else if (categories.contains("Prepared Animal Hide"))
            categories.add("Hide Fresh");

        for (String cat : categories) {
            ArrayList<String> categoryContent = new ArrayList<>(VSpec.getCategoryContent(cat));
            categoryContent.remove(name);
            if (categoryContent.isEmpty())
                continue;

            // getItems() still pre-filters by substring - it is the only lookup available - so
            // re-check each hit by exact name before treating it as a real sibling.
            NAlias same = new NAlias(categoryContent);
            for (WItem item : inv.getItems(same)) {
                if (same.matchesExact(((NGItem) item.item).name()))
                    return true;
            }
        }
        return false;
    }

    /**
     * Universal method to calculate optimal item capacity considering stacking
     */
    public static int getOptimalItemCapacity(NInventory inventory, String itemName, Coord itemSize, int targetCount) throws InterruptedException {
        int freeSlots = inventory.getNumberFreeCoord(itemSize);

        if (((NInventory) NUtils.getGameUI().maininv).bundle.a && isStackable(inventory, itemName)) {
            int maxStackSize = getFullStackSize(itemName);
            int maxCapacity = freeSlots * maxStackSize;
            return Math.min(targetCount, maxCapacity);
        }

        return Math.min(targetCount, freeSlots);
    }
}

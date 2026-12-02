package nurgling.tools;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Crafting stations whose own quality goes into what is made in or with them, by gob resource. Taken
 * from the craft atlas's recipe tools (recipes.bin) and their wiki formulas: the Anvil's
 * (qIngredients*9 + qAnvil*4 + qHammer*3)/16, the Kiln's (2*qUnburnt + qFuel + qKiln)/4 and so on.
 * The Crucible is in for the Irrlights it spawns; Steel Crucible, Coinpress, Still and Tar Kiln have
 * no known formula but cost nothing unless someone inspects one. Cheese Rack (the tray counts, not the
 * rack), Drying Frame (speed only), Quern (no quality) and Glass Pane Frame (the mold counts) are out.
 */
public final class StationCatalog {
    private StationCatalog() {}

    private static final Map<String, String> NAMES = new LinkedHashMap<>();
    static {
        String[][] stations = {
            {"anvil", "Anvil"}, {"cauldron", "Cauldron"}, {"smelter", "Ore Smelter"}, {"primsmelter", "Stack Furnace"},
            {"kiln", "Kiln"}, {"oven", "Oven"}, {"fineryforge", "Finery Forge"}, {"loom", "Loom"},
            {"swheel", "Spinning Wheel"}, {"ropewalk", "Rope Walk"}, {"potterswheel", "Potter's Wheel"},
            {"churn", "Churn"}, {"curdingtub", "Curding Tub"}, {"winepress", "Extraction Press"},
            {"meatgrinder", "Meatgrinder"}, {"ttub", "Tanning Tub"}, {"htable", "Herbalist Table"},
            {"smokeshed", "Smoke Shed"}, {"gemwheel", "Gemcutter's Wheel"}, {"crucible", "Crucible"},
            {"steelcrucible", "Steel Crucible"}, {"coinpress", "Coinpress"}, {"still", "Still"}, {"tarkiln", "Tar Kiln"},
        };
        for (String[] s : stations)
            NAMES.put("gfx/terobjs/" + s[0], s[1]);
    }

    /** Build-menu icons known to exist, so station slots don't show initials. */
    private static final String[] ICONS = {"anvil", "churn", "crucible", "kiln", "loom", "meatgrinder", "potterswheel",
            "ropewalk", "swheel"};

    public static boolean isStation(String res) {
        return res != null && NAMES.containsKey(res);
    }

    /** The station's name, or null for anything else. */
    public static String name(String res) {
        return res == null ? null : NAMES.get(res);
    }

    /** Every station, resource to name, in catalog order. */
    public static Map<String, String> all() {
        return Collections.unmodifiableMap(NAMES);
    }

    /** Lets the storage window draw station icons by name. */
    public static void registerIcons() {
        for (String leaf : ICONS) {
            String name = NAMES.get("gfx/terobjs/" + leaf);
            if (name != null)
                ItemIcons.registerFallback(name, "paginae/bld/" + leaf);
        }
    }
}

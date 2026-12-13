package nurgling.tools;

import haven.GItem;
import haven.GameUI;
import haven.Loading;
import haven.Resource;
import haven.WItem;
import nurgling.widgets.NEquipory;

/**
 * Where an equipped item's contents window (creel, poacher's pouch, wicker picker...) is remembered.
 * The server gives these windows a new id every session, so the stock "cont-wndc/&lt;id&gt;" spot is
 * never found again. An equipped item is keyed by what it is and the slot it sits in instead, so the
 * left and right pouch keep separate spots even when both hold the same kind of item.
 */
public final class EquippedContentsPos {
    private EquippedContentsPos() {}

    /** Pref key for {@code item}'s window position, or null when the item isn't in the player's own
     *  equipment or its resource is still loading. */
    public static String key(GItem item) {
        if (!(item.parent instanceof NEquipory))
            return null;
        NEquipory eq = (NEquipory) item.parent;
        GameUI gui = item.getparent(GameUI.class);
        if (gui == null || gui.equwnd == null || eq.parent != gui.equwnd)
            return null;
        int slot = -1;
        for (int i = 0; i < eq.quickslots.length; i++) {
            WItem w = eq.quickslots[i];
            if (w != null && w.item == item) {
                slot = i;
                break;
            }
        }
        if (slot < 0)
            return null;
        Resource res;
        try {
            res = item.getres();
        } catch (Loading l) {
            return null;
        }
        return "cont-wndc/eq/" + slot + "/" + res.name;
    }
}

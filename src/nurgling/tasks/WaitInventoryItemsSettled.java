package nurgling.tasks;

import haven.WItem;
import haven.Widget;
import nurgling.NGItem;
import nurgling.NInventory;
import nurgling.tools.NAlias;
import nurgling.tools.NParser;

/**
 * Waits for items to reach an inventory, stack members included, with their quality: a
 * harvested or picked-up item arrives a moment after the plant or ground object is gone, and
 * TransferToPiles leaves out items whose quality isn't known yet. Ends once some are there, all
 * ready, and nothing has changed for {@code quietMs}, or after {@code capMs} (never throws).
 */
public class WaitInventoryItemsSettled extends NTask {
    private final NInventory inventory;
    private final NAlias alias;
    private final long quietMs;
    private final long capMs;
    private final long start = System.currentTimeMillis();
    private long lastChange = start;
    private long lastSignature = -1;
    private int total = 0;
    private int noQuality = 0;
    private int unnamed = 0;

    public WaitInventoryItemsSettled(NInventory inventory, NAlias alias, long quietMs, long capMs) {
        this.inventory = inventory;
        this.alias = alias;
        this.quietMs = quietMs;
        this.capMs = capMs;
    }

    @Override
    public boolean check() {
        long now = System.currentTimeMillis();
        if (inventory == null)
            return true;
        total = 0;
        noQuality = 0;
        unnamed = 0;
        synchronized (inventory.ui) {
            count(inventory.child);
        }
        long signature = ((long) total << 40) | ((long) noQuality << 20) | unnamed;
        if (signature != lastSignature) {
            lastSignature = signature;
            lastChange = now;
        }
        boolean ready = total > 0 && noQuality == 0 && unnamed == 0;
        return (ready && now - lastChange >= quietMs) || now - start >= capMs;
    }

    private void count(Widget first) {
        for (Widget widget = first; widget != null; widget = widget.next) {
            if (!(widget instanceof WItem))
                continue;
            NGItem item = (NGItem) ((WItem) widget).item;
            String name = item.name();
            if (name == null) {
                unnamed++;
                continue;
            }
            if (!NParser.checkName(name, alias))
                continue;
            if (item.contents != null) {
                count(item.contents.child);
            } else {
                total++;
                if (item.quality == null)
                    noQuality++;
            }
        }
    }

    public int total() {
        return total;
    }

    /** Matching items still without a quality when the wait ended. */
    public int noQuality() {
        return noQuality;
    }
}

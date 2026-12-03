package nurgling.overlays;

import haven.Coord3f;
import haven.Following;
import haven.GOut;
import haven.Gob;
import haven.render.Pipe;
import monitoring.StorageIconCache;
import nurgling.NInventory;
import nurgling.areas.NContext;

/**
 * The icon of what a storage gob mostly holds, drawn above it: chests, cupboards and the other
 * recorded containers, stockpiles and cisterns. The content comes from the storage database
 * through StorageIconCache, so a container nobody has opened shows nothing. Barrels get none:
 * their own text label already says what they hold.
 * The QoL setting showStorageIcons turns it off.
 */
public class NStorageIconOverlay extends NObjectTexLabel {
    private static final double TICK_EVERY = 0.5;

    private final Gob gob;
    private double acc = TICK_EVERY;
    /** StorageIconCache.shown() at the last update; a change updates on the next frame, not the next tick. */
    private boolean wasShown = false;

    public NStorageIconOverlay(Gob gob, float z) {
        super(gob);
        this.gob = gob;
        pos = new Coord3f(0, 0, z);
    }

    /**
     * How high above the gob to draw its icon, or null for a gob whose content isn't recorded.
     */
    public static Float heightFor(String res) {
        if (res == null)
            return null;
        if (res.equals("gfx/terobjs/cistern"))
            return 18f;
        if (res.startsWith("gfx/terobjs/stockpile"))
            return 9f;
        if (!NInventory.isIndexableCaption(NContext.contcaps.get(res)))
            return null;
        if (res.equals("gfx/terobjs/cupboard") || res.equals("gfx/terobjs/metalcabinet"))
            return 20f;
        if (res.equals("gfx/terobjs/largechest") || res.equals("gfx/terobjs/exquisitechest"))
            return 11f;
        return 9f;
    }

    @Override
    public boolean tick(double dt) {
        acc += dt;
        boolean shown = StorageIconCache.shown();
        if (acc < TICK_EVERY && shown == wasShown)
            return false;
        acc = 0;
        wasShown = shown;
        StorageIconCache.Entry entry = null;
        // Carried, it is nowhere; its rows move with it once it is put down.
        if (gob.ngob != null && gob.getattr(Following.class) == null)
            entry = StorageIconCache.get(gob.ngob.storageHash());
        StorageIconBadges.Badge badge = (entry == null || entry.primary == null) ? null
                : StorageIconBadges.get(entry.primary, entry.others);
        label = badge == null ? null : badge.near;
        img = badge == null ? null : badge.far;
        return false;
    }

    @Override
    public void draw(GOut g, Pipe state) {
        if ((label == null && img == null) || !StorageIconCache.shown())
            return;
        super.draw(g, state);
    }
}

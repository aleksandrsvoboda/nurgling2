package monitoring;

import haven.*;
import haven.res.ui.stackinv.ItemStack;
import nurgling.NCore;
import nurgling.NGItem;
import nurgling.NGameUI;
import nurgling.NUtils;
import nurgling.db.dao.StorageItemDao;
import nurgling.widgets.NEquipory;

import java.util.*;

/**
 * Keeps the storage index's rows of what this session's character carries: the inventory, everything
 * equipped, whatever is inside those (belt, quiver, stacks) and the curiosities being studied. The rows
 * are under {@link StorageItemDao#CHAR_TAG} + the character's name, so villagers can search for them
 * and see whom they are on, but they are never walked to or fetched.
 *
 * <p>The character is read every few seconds from the widgets the client already has; a write is
 * queued only when the rows differ from the last ones written, and at most every {@link #MIN_WRITE_MS}.
 * One per session, ticked from NGameUI.tick and flushed when the game UI goes.
 */
public class CharacterItems {
    /** Wait after login before the first read: items, equipment and the study arrive one by one. */
    private static final long START_DELAY_MS = 10_000;
    private static final long SNAPSHOT_MS = 5_000;
    private static final long MIN_WRITE_MS = 30_000;
    /** Write without items whose name never loads after this long, so one odd item can't block it. */
    private static final long UNREADY_GIVE_UP_MS = 60_000;
    /** Items inside items inside items; deeper than any real nesting. */
    private static final int MAX_DEPTH = 4;

    static final String WHERE_INVENTORY = "Inventory";
    static final String WHERE_EQUIPPED = "Equipped";
    static final String WHERE_STUDY = "Studying";

    private final NGameUI gui;
    private final long startAt;
    private long lastSnapshot = 0;
    private long lastWrite = 0;
    private long unreadySince = 0;
    private boolean flushed = false;

    public CharacterItems(NGameUI gui) {
        this.gui = gui;
        this.startAt = System.currentTimeMillis() + START_DELAY_MS;
    }

    public void tick() {
        long now = System.currentTimeMillis();
        if (now < startAt || now - lastSnapshot < SNAPSHOT_MS)
            return;
        lastSnapshot = now;
        Snapshot snap = snapshot();
        if (snap == null)
            return;
        if (!snap.complete) {
            if (unreadySince == 0)
                unreadySince = now;
            if (now - unreadySince < UNREADY_GIVE_UP_MS)
                return;
        } else {
            unreadySince = 0;
        }
        if (ItemWatcher.isWritten(key(), snap.rows))
            return;
        if (lastWrite != 0 && now - lastWrite < MIN_WRITE_MS)
            return;
        if (NCore.writeCharacterItems(gui.chrid, snap.rows))
            lastWrite = now;
    }

    /** The last change before the game UI goes, so logging out doesn't lose up to MIN_WRITE_MS of it. */
    public void flush() {
        if (flushed || System.currentTimeMillis() < startAt)
            return;
        flushed = true;
        Snapshot snap = snapshot();
        if (snap == null || !snap.complete || ItemWatcher.isWritten(key(), snap.rows))
            return;
        NCore.writeCharacterItems(gui.chrid, snap.rows);
    }

    private String key() {
        return StorageItemDao.CHAR_TAG + gui.chrid;
    }

    static final class Snapshot {
        final List<ItemWatcher.Row> rows = new ArrayList<>();
        /** False when some item had no name yet, so the rows may be missing it. */
        boolean complete = true;
    }

    /**
     * Read the character, or null when it can't be read as a whole (no inventory or equipment yet, or
     * they are already gone): writing that would delete the rows of everything it didn't see.
     */
    private Snapshot snapshot() {
        if (gui.chrid == null || gui.chrid.isEmpty())
            return null;
        Inventory inv = gui.maininv;
        NEquipory eq = equipory();
        if (inv == null || inv.parent == null || eq == null || eq.parent == null)
            return null;
        Reader r = new Reader(key());
        r.inventory(inv, WHERE_INVENTORY, 0);
        WItem[] slots = eq.quickslots;
        for (int i = 0; i < slots.length; i++) {
            if (slots[i] != null)
                r.item(slots[i].item, WHERE_EQUIPPED, Coord.of(i, 0), 0);
        }
        Inventory study = study();
        if (study != null)
            r.inventory(study, WHERE_STUDY, 0);
        return r.snap;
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

    private Inventory study() {
        if (gui.studyReportWidget != null && gui.studyReportWidget.content instanceof nurgling.widgets.NStudyReport) {
            Widget study = ((nurgling.widgets.NStudyReport) gui.studyReportWidget.content).study;
            if (study instanceof Inventory && study.parent != null)
                return (Inventory) study;
        }
        return null;
    }

    /** Walks widgets into rows. On the UI thread, which owns them. */
    static final class Reader {
        final String key;
        final Snapshot snap = new Snapshot();
        /** A two-handed item sits in both hand slots; count it once. */
        private final Set<GItem> seen = Collections.newSetFromMap(new IdentityHashMap<>());

        Reader(String key) {
            this.key = key;
        }

        void inventory(Inventory inv, String where, int depth) {
            for (Widget w = inv.child; w != null; w = w.next) {
                if (w instanceof WItem) {
                    WItem wi = (WItem) w;
                    item(wi.item, where, wi.c.div(Inventory.sqsz), depth);
                }
            }
        }

        void item(GItem g, String where, Coord c, int depth) {
            if (g == null || !seen.add(g))
                return;
            if (!(g instanceof NGItem))
                return;
            NGItem ng = (NGItem) g;
            Widget contents = g.contents;
            if (contents instanceof ItemStack) {
                // The stack itself is no item and has no quality; its members are not in the widget tree
                List<GItem> members = new ArrayList<>(((ItemStack) contents).order);
                for (int i = 0; i < members.size(); i++)
                    member(members.get(i), where, c, i);
                return;
            }
            String name = ng.name();
            if (name == null) {
                snap.complete = false;
                return;
            }
            add(name, ng.quality, where, c, -1);
            if (contents instanceof Inventory && depth < MAX_DEPTH)
                inventory((Inventory) contents, "in " + name, depth + 1);
        }

        private void member(GItem g, String where, Coord c, int index) {
            if (!(g instanceof NGItem) || !seen.add(g))
                return;
            NGItem ng = (NGItem) g;
            if (ng.name() == null) {
                snap.complete = false;
                return;
            }
            add(ng.name(), ng.quality, where, c, index);
        }

        /** Items without a positive quality are left out, as they are for containers. */
        private void add(String name, Float quality, String where, Coord c, int index) {
            if (quality == null || quality <= 0)
                return;
            double q = Double.parseDouble(Utils.odformat2(quality, 2));
            String coordinates = StorageItemDao.CHAR_TAG + where + "|" + c + (index >= 0 ? "#" + index : "");
            String hash = NUtils.calculateSHA256(key + "|" + coordinates + "|" + name + "|" + q);
            snap.rows.add(new ItemWatcher.Row(hash, name, q, coordinates));
        }
    }
}

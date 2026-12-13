package nurgling.tools;

import haven.GItem;
import haven.GameUI;
import haven.Loading;
import haven.WItem;
import haven.Widget;
import haven.res.ui.stackinv.ItemStack;
import nurgling.NGItem;
import nurgling.NUtils;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Items the player marked to keep: bots act as if a kept item isn't there, so it stays in the inventory.
 * A mark counts only while the item is in the main inventory (loose or in a stack there). It is saved per
 * character as resource, name and exact quality, because the game gives items new ids after a relog. When an
 * item comes into the main inventory and matches a saved mark no other item holds, it is kept again. One saved
 * mark holds one item at a time. The mark is forgotten only when the player releases it with Alt+middle-click.
 * Marks are read and changed on the UI thread only; bots read {@link NGItem#kept}.
 */
public class KeptItems {
    public static final String FILE = "kept_items.nurgling.json";
    /** Every session writes its own character into the one file, so writes are serialized. */
    private static final Object fileLock = new Object();

    static final class Entry {
        final String res;
        final String name;
        final Float q;
        /** The item holding this mark in this session, or null. */
        volatile NGItem holder;

        Entry(String res, String name, Float q) {
            this.res = res;
            this.name = name;
            this.q = q;
        }

        boolean matches(String res, String name, Float q) {
            return this.res.equals(res) && this.name.equals(name) && Objects.equals(this.q, q);
        }
    }

    private final String character;
    private final Path file;
    /** Changed on the UI thread; bots read it through {@link #anyHeld()}. */
    private final List<Entry> entries = new CopyOnWriteArrayList<>();

    public KeptItems(String genus, String chrid) {
        this(genus + "/" + chrid, NUtils.getDataFilePath(FILE));
    }

    KeptItems(String character, Path file) {
        this.character = character;
        this.file = file;
        load();
    }

    /** Whether bots should pass over this item. */
    public static boolean isKept(WItem item) {
        return item != null && item.item instanceof NGItem && ((NGItem) item.item).kept;
    }

    /** Whether any kept item is in the main inventory now. For actions where the server picks which items move. */
    public boolean anyHeld() {
        for (Entry e : entries) {
            if (e.holder != null)
                return true;
        }
        return false;
    }

    /** Whether the stack this item sits in also holds a kept item. */
    public static boolean stackHoldsKept(WItem item) {
        GItem holder = stackHolder(item.item);
        return holder != null && keptInStack(holder) > 0;
    }

    /** How many items of the stack this item holds are kept; 0 for an item that holds no stack. */
    public static int keptInStack(GItem item) {
        if (!(item.contents instanceof ItemStack))
            return 0;
        int n = 0;
        for (GItem child : ((ItemStack) item.contents).order) {
            if (child instanceof NGItem && ((NGItem) child).kept)
                n++;
        }
        return n;
    }

    /** The item whose stack holds this item, or null when it isn't in a stack. */
    public static GItem stackHolder(GItem item) {
        Widget p = item.parent;
        if (p instanceof ItemStack && p.parent instanceof GItem.ContentsWindow)
            return ((GItem.ContentsWindow) p.parent).cont;
        return null;
    }

    /** Whether the item sits in its owner's main inventory, loose or in a stack there. */
    public static boolean inMainInventory(GItem item) {
        GItem top = item;
        for (GItem h = stackHolder(top); h != null; h = stackHolder(top))
            top = h;
        if (top.parent == null)
            return false;
        GameUI gui = top.getparent(GameUI.class);
        return gui != null && gui.maininv != null && top.parent == gui.maininv;
    }

    /** Each tick: an item that left the main inventory lets its mark go; one that came in looks for a mark. */
    public void update(NGItem item) {
        if (!inMainInventory(item)) {
            if (item.kept)
                release(item);
            item.keptLookedUp = false;
            return;
        }
        if (item.kept || item.keptLookedUp || item.name() == null || entries.isEmpty())
            return;
        String res = resName(item);
        if (res == null)
            return;
        item.keptLookedUp = true;
        claim(item, res, item.name(), item.quality);
    }

    /** Gives the item the first saved mark that matches it and no other item holds. */
    boolean claim(NGItem item, String res, String name, Float q) {
        for (Entry e : entries) {
            if (e.holder == null && e.matches(res, name, q)) {
                e.holder = item;
                item.kept = true;
                return true;
            }
        }
        return false;
    }

    /** The item is gone: its saved mark waits for the item to come back. */
    public void release(NGItem item) {
        for (Entry e : entries) {
            if (e.holder == item)
                e.holder = null;
        }
        item.kept = false;
    }

    /**
     * Alt+middle-click: marks or releases an item in the main inventory. A stack is marked or released as a whole.
     * Returns false when the item can't be marked (not in the main inventory, or not loaded yet).
     */
    public boolean toggle(NGItem item) {
        if (!inMainInventory(item))
            return false;
        List<NGItem> targets = new ArrayList<>();
        if (item.contents instanceof ItemStack) {
            for (GItem child : ((ItemStack) item.contents).order) {
                if (child instanceof NGItem)
                    targets.add((NGItem) child);
            }
        } else {
            targets.add(item);
        }
        boolean allKept = !targets.isEmpty();
        for (NGItem t : targets) {
            if (resName(t) == null || t.name() == null)
                return false;
            allKept &= t.kept;
        }
        if (targets.isEmpty())
            return false;
        for (NGItem t : targets) {
            if (allKept)
                unmark(t);
            else if (!t.kept)
                mark(t, resName(t), t.name(), t.quality);
        }
        save();
        return true;
    }

    void mark(NGItem item, String res, String name, Float q) {
        Entry e = new Entry(res, name, q);
        e.holder = item;
        entries.add(e);
        item.kept = true;
        item.keptLookedUp = true;
    }

    void unmark(NGItem item) {
        entries.removeIf(e -> e.holder == item);
        item.kept = false;
    }

    private static String resName(NGItem item) {
        try {
            return item.res.get().name;
        } catch (Loading l) {
            return null;
        }
    }

    int size() {
        return entries.size();
    }

    private void load() {
        synchronized (fileLock) {
            JSONObject all = readAll();
            JSONArray list = all.optJSONArray(character);
            if (list == null)
                return;
            for (int i = 0; i < list.length(); i++) {
                JSONObject o = list.optJSONObject(i);
                if (o == null || !o.has("res") || !o.has("name"))
                    continue;
                Float q = o.has("q") ? (float) o.getDouble("q") : null;
                entries.add(new Entry(o.getString("res"), o.getString("name"), q));
            }
        }
    }

    void save() {
        JSONArray list = new JSONArray();
        for (Entry e : entries) {
            JSONObject o = new JSONObject();
            o.put("res", e.res);
            o.put("name", e.name);
            if (e.q != null)
                o.put("q", (double) e.q);
            list.put(o);
        }
        synchronized (fileLock) {
            JSONObject all = readAll();
            if (list.length() == 0)
                all.remove(character);
            else
                all.put(character, list);
            try {
                Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
                Files.write(tmp, all.toString(2).getBytes(StandardCharsets.UTF_8));
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException ex) {
                System.out.println("[KeptItems] could not save " + file + ": " + ex);
            }
        }
    }

    private JSONObject readAll() {
        if (!Files.exists(file))
            return new JSONObject();
        try {
            return new JSONObject(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
        } catch (IOException | JSONException ex) {
            System.out.println("[KeptItems] could not read " + file + ": " + ex);
            return new JSONObject();
        }
    }
}

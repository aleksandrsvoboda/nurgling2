package nurgling.tools;

import nurgling.NUtils;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Item name to the sprite resource the client last saw for it, kept in item_icons.nurgling.json so
 * names the offline icon catalogue lacks (e.g. "Crab Roe") still have an icon after a restart.
 * {@link ItemIcons} consults it after the catalogue, so it never replaces a catalogue icon.
 */
public final class SeenItemIcons {
    private static final String FILE = "item_icons.nurgling.json";
    private static final long SAVE_DELAY_S = 5;

    private static volatile Map<String, String> icons;
    private static final AtomicBoolean saveQueued = new AtomicBoolean(false);
    private static final ScheduledExecutorService writer = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "ItemIcons-Writer");
        t.setDaemon(true);
        return t;
    });

    private SeenItemIcons() {
    }

    /** The resource last seen for this item name, or null. */
    public static String get(String name) {
        return name == null ? null : map().get(key(name));
    }

    /** Remember the sprite an item of this name was drawn with. Cheap when nothing changed. */
    public static void seen(String name, String res) {
        if (name == null || name.isEmpty() || res == null || res.isEmpty())
            return;
        if (res.equals(map().put(key(name), res)))
            return;
        if (saveQueued.compareAndSet(false, true))
            writer.schedule(SeenItemIcons::save, SAVE_DELAY_S, TimeUnit.SECONDS);
    }

    private static String key(String name) {
        return name.trim().toLowerCase(java.util.Locale.ROOT);
    }

    private static Map<String, String> map() {
        Map<String, String> m = icons;
        if (m != null)
            return m;
        synchronized (SeenItemIcons.class) {
            if (icons == null)
                icons = load();
            return icons;
        }
    }

    private static Map<String, String> load() {
        Map<String, String> m = new ConcurrentHashMap<>();
        Path path = NUtils.getDataFilePath(FILE);
        if (!Files.exists(path))
            return m;
        try {
            JSONObject json = new JSONObject(new String(Files.readAllBytes(path), StandardCharsets.UTF_8));
            for (String name : json.keySet())
                m.put(name, json.getString(name));
        } catch (IOException | JSONException e) {
            System.err.println("[ItemIcons] could not read " + FILE + ": " + e.getMessage());
        }
        return m;
    }

    private static void save() {
        saveQueued.set(false);
        JSONObject json = new JSONObject();
        for (Map.Entry<String, String> e : map().entrySet())
            json.put(e.getKey(), e.getValue());
        Path path = NUtils.getDataFilePath(FILE);
        Path tmp = path.resolveSibling(FILE + ".tmp");
        try {
            Files.write(tmp, json.toString().getBytes(StandardCharsets.UTF_8));
            Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            System.err.println("[ItemIcons] could not write " + FILE + ": " + e.getMessage());
        }
    }
}

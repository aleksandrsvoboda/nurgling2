package nurgling.localres;

import haven.Gob;
import haven.GobIcon;
import haven.Loading;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * The localized resources, keyed by their minimap icon - the one name a node's gob, its map marker and
 * its resource timer all share. The gob resource names do not follow one pattern (only a few live under
 * {@code gfx/terobjs/map/}), so the icon is what identifies a node.
 *
 * <p>Refill intervals are what each node's Ring of Brodgar page says ("respawns 1 piece every 3 days"),
 * read 2026-12-04. A collect starts the node's timer with that length; any inspect replaces it with the
 * server's own reading. Nodes the wiki gives no interval for have 0 and fall back to the last length
 * read by inspecting that kind of node.
 */
public final class LocalResCatalog {
    private static final long DAY = 24L * 60 * 60 * 1000;

    public static final class Node {
        /** Minimap icon resource, e.g. {@code gfx/terobjs/mm/saltbasin}. */
        public final String icon;
        public final String name;
        /** Wiki refill interval in ms; 0 when the wiki has none. */
        public final long wikiIntervalMs;
        /** False for nodes that never run out (Wellspring): they get a quality but no timer. */
        public final boolean refills;

        Node(String icon, String name, long wikiIntervalMs, boolean refills) {
            this.icon = icon;
            this.name = name;
            this.wikiIntervalMs = wikiIntervalMs;
            this.refills = refills;
        }
    }

    private static final Map<String, Node> NODES;

    static {
        Map<String, Node> m = new HashMap<>();
        add(m, "saltbasin", "Salt Basin", 3 * DAY);
        add(m, "geyser", "Geyser", 3 * DAY);
        add(m, "claypit", "Clay Pit", 7 * DAY);
        add(m, "woodheart", "Heart of the Woods", 7 * DAY);
        add(m, "windthrow", "Ancient Windthrow", 9 * DAY);
        add(m, "abyssalchasm", "Abyssal Chasm", 9 * DAY);
        add(m, "icespire", "Ice Spire", 12 * DAY);
        add(m, "lilypadlotus", "Lilypad Lotus", 14 * DAY);
        add(m, "jotunmussel", "Jotun Mussel", 14 * DAY);
        add(m, "tarpit", "Tarpit", 0);
        add(m, "crystalpatch", "Crystal Rock", 0);
        add(m, "coralreef", "Coral Reef", 0);
        add(m, "fairystone", "Fairy Stone", 0);
        add(m, "caveorgan", "Great Cave Organ", 0);
        add(m, "guanopile", "Guano Pile", 0);
        add(m, "headwaters", "Headwaters", 0);
        add(m, "tidepool", "Tidepool", 0);
        m.put("gfx/terobjs/mm/wellspring", new Node("gfx/terobjs/mm/wellspring", "Wellspring", 0, false));
        NODES = Collections.unmodifiableMap(m);
    }

    private static void add(Map<String, Node> m, String icon, String name, long interval) {
        String res = "gfx/terobjs/mm/" + icon;
        m.put(res, new Node(res, name, interval, true));
    }

    private LocalResCatalog() {
    }

    /** The node behind a minimap icon resource name, or null. */
    public static Node byIcon(String iconRes) {
        return (iconRes == null) ? null : NODES.get(iconRes);
    }

    /** The node a gob is, from its minimap icon; null for any other gob and while the icon is still loading. */
    public static Node of(Gob gob) {
        String icon = iconRes(gob);
        return (icon == null) ? null : NODES.get(icon);
    }

    /** The gob's minimap icon resource name, or null when it has none or it is still loading. */
    public static String iconRes(Gob gob) {
        if(gob == null)
            return null;
        GobIcon icon = gob.getattr(GobIcon.class);
        if(icon == null)
            return null;
        try {
            return icon.res.get().name;
        } catch(Loading l) {
            return null;
        }
    }
}

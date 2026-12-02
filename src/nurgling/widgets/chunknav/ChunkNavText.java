package nurgling.widgets.chunknav;

import haven.*;
import nurgling.i18n.L10n;
import nurgling.navigation.AreaGoalSet;
import nurgling.navigation.ChunkNavData;
import nurgling.navigation.ChunkPortal;
import nurgling.styles.UIFont;
import nurgling.styles.UITheme;

import java.awt.Color;
import java.util.*;

/** Words and text textures for the ChunkNav window. */
final class ChunkNavText {
    private ChunkNavText() {}

    static final Text.Foundry body = new Text.Foundry(UIFont.regular.deriveFont((float) UI.scale(12)), UITheme.TEXT).aa(true);
    static final Text.Foundry small = new Text.Foundry(UIFont.regular.deriveFont((float) UI.scale(11)), UITheme.TEXT).aa(true);
    static final Text.Foundry head = new Text.Foundry(UIFont.semibold.deriveFont((float) UI.scale(11)), UITheme.MUTED).aa(true);
    static final Text.Foundry title = new Text.Foundry(UIFont.semibold.deriveFont((float) UI.scale(13)), UITheme.TEXT).aa(true);

    private static final Map<String, Tex> cache = new HashMap<>();

    /** A cached white-on-transparent text texture; draw it with chcolor to tint. */
    static Tex tex(String s, Color col) {
        return tex(body, s, col);
    }

    static Tex tex(Text.Foundry f, String s, Color col) {
        String key = System.identityHashCode(f) + "|" + col.getRGB() + "|" + s;
        Tex t = cache.get(key);
        if (t == null) {
            if (cache.size() > 600) {
                for (Tex old : cache.values()) old.dispose();
                cache.clear();
            }
            t = f.render(s, col).tex();
            cache.put(key, t);
        }
        return t;
    }

    static String get(String key, Object... args) {
        return L10n.get(key, args);
    }

    static String hex(long gridId) {
        return Long.toHexString(gridId);
    }

    /** +1 for a portal that goes down a level, -1 for one that goes up, 0 for a door at the same level. */
    static int direction(ChunkPortal.PortalType t) {
        if (t == null) return 0;
        switch (t) {
            case STAIRS_DOWN: case CELLAR: case MINE_ENTRANCE: case MINEHOLE: case CAVEIN: return 1;
            case STAIRS_UP: case LADDER: case CAVEOUT: return -1;
            default: return 0;
        }
    }

    static String typeName(ChunkPortal.PortalType t) {
        return get("chunknav.portal." + (t == null ? "DOOR" : t.name()).toLowerCase());
    }

    /** "Stone mansion" from gfx/terobjs/arch/stonemansion-door and the like. */
    static String gobTitle(String gobName) {
        if (gobName == null) return "?";
        String n = gobName.substring(gobName.lastIndexOf('/') + 1);
        n = n.replace("-door", "").replace("door", "").replace('-', ' ').trim();
        if (n.isEmpty()) return "?";
        String[] known = {"stonemansion", "Stone mansion", "logcabin", "Log cabin", "timberhouse", "Timber house",
                "stonestead", "Stonestead", "greathall", "Great hall", "stonetower", "Stone tower",
                "windmill", "Windmill", "primitivetent", "Primitive tent", "greenhouse", "Greenhouse",
                "thatchedhut", "Thatched hut", "minehole", "Minehole", "ladder", "Ladder", "cellar", "Cellar",
                "upstairs", "Stairs up", "downstairs", "Stairs down"};
        for (int i = 0; i < known.length; i += 2)
            if (n.startsWith(known[i])) return known[i + 1];
        return Character.toUpperCase(n.charAt(0)) + n.substring(1);
    }

    static String age(long lastUpdated) {
        long min = Math.max(0, (System.currentTimeMillis() - lastUpdated) / 60_000);
        if (min < 1) return get("chunknav.age.now");
        if (min < 60) return get("chunknav.age.min", min);
        long h = min / 60;
        if (h < 48) return get("chunknav.age.hours", h);
        return get("chunknav.age.days", h / 24);
    }

    static String layer(ChunkNavData c) {
        return c.layer == null ? "outside" : c.layer;
    }

    /** Where a linked portal leads, in words. */
    static String destination(ChunkNavModel m, ChunkPortal p) {
        if (p.connectsToGridId == -1) return get("chunknav.portal.unlinked");
        ChunkNavData to = m == null ? null : m.byId.get(p.connectsToGridId);
        if (to == null) return get("chunknav.portal.to_missing");
        return get("chunknav.portal.to", m.placeName(to));
    }

    static String portalTip(ChunkNavModel m, ChunkPortal p) {
        StringBuilder sb = new StringBuilder();
        sb.append(gobTitle(p.gobName)).append(" (").append(typeName(p.type)).append(")\n");
        sb.append(destination(m, p));
        if (p.lastTraversed > 0) sb.append("\n").append(get("chunknav.portal.used", age(p.lastTraversed)));
        if (p.connectsToGridId != -1) sb.append("\n").append(get("chunknav.portal.follow_hint"));
        return sb.toString();
    }

    static String tileTip(ChunkNavModel m, ChunkNavData c, int x, int y) {
        String state;
        if (!ChunkPaint.tileSeen(c, x, y)) state = get("chunknav.tile.unseen");
        else if (!AreaGoalSet.isTileWalkable(c, x, y)) state = get("chunknav.tile.blocked");
        else if (ChunkPaint.tilePartial(c, x, y)) state = get("chunknav.tile.partial");
        else state = get("chunknav.tile.walkable");
        String reach;
        Integer h = m == null || m.hops == null ? null : m.hops.get(c.gridId);
        if (m == null || m.hops == null) reach = get("chunknav.reach.unknown");
        else if (h == null) reach = get("chunknav.reach.island");
        else reach = get("chunknav.reach.hops", h);
        return get("chunknav.tip.tile", hex(c.gridId), x, y) + "\n" + state + " · " + reach
                + "\n" + get("chunknav.tip.updated", age(c.lastUpdated));
    }
}

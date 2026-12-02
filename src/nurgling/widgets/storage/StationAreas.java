package nurgling.widgets.storage;

import haven.Coord;
import haven.MCache;
import haven.OCache;
import nurgling.NGameUI;
import nurgling.NUtils;
import nurgling.areas.NArea;
import nurgling.db.dao.StationQualityDao;

/** Which of the player's areas an inspected station stands in, to tell two anvils apart. */
final class StationAreas {
    private StationAreas() {}

    /** The area's name, or null when the station is in none (or areas aren't loaded). */
    static String name(StationQualityDao.Station st) {
        Coord tile = tile(st.coord);
        NGameUI gui = NUtils.getGameUI();
        if (tile == null || gui == null || gui.map == null)
            return null;
        for (NArea area : gui.map.glob.map.areas.values()) {
            if (area.space == null)
                continue;
            NArea.VArea v = area.space.space.get(st.gridId);
            if (v != null && v.area != null && v.area.contains(tile))
                return area.name;
        }
        return null;
    }

    /** The tile inside its grid, from a stored "(x, y)" offset in posres units. */
    static Coord tile(String coord) {
        if (coord == null)
            return null;
        String[] parts = coord.replace("(", "").replace(")", "").replace(" ", "").split(",");
        if (parts.length != 2)
            return null;
        try {
            return Coord.of((int) Math.floor(Double.parseDouble(parts[0]) * OCache.posres.x / MCache.tilesz.x),
                    (int) Math.floor(Double.parseDouble(parts[1]) * OCache.posres.y / MCache.tilesz.y));
        } catch (NumberFormatException e) {
            return null;
        }
    }
}

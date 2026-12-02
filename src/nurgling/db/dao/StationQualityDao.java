package nurgling.db.dao;

import nurgling.db.DatabaseAdapter;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/** Inspected quality of crafting stations (station_qualities), one row per placed station. */
public class StationQualityDao {
    public static final class Station {
        public final String hash;
        public final String res;
        public final double quality;
        public final long gridId;
        public final String coord;
        public final String inspectedBy;
        public final long inspectedAt;

        public Station(String hash, String res, double quality, long gridId, String coord, String inspectedBy, long inspectedAt) {
            this.hash = hash;
            this.res = res;
            this.quality = quality;
            this.gridId = gridId;
            this.coord = coord;
            this.inspectedBy = inspectedBy;
            this.inspectedAt = inspectedAt;
        }
    }

    /**
     * Insert or overwrite: the latest inspect wins. Spelled out rather than adapter.getUpsertSql, whose
     * SQLite form is INSERT OR IGNORE and would keep the first quality forever.
     */
    public void upsert(DatabaseAdapter adapter, Station s) throws SQLException {
        adapter.executeUpdate("INSERT INTO station_qualities (hash, res, quality, grid_id, coord, inspected_by, inspected_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?) ON CONFLICT (hash) DO UPDATE SET res = EXCLUDED.res, quality = EXCLUDED.quality, "
                + "grid_id = EXCLUDED.grid_id, coord = EXCLUDED.coord, inspected_by = EXCLUDED.inspected_by, "
                + "inspected_at = EXCLUDED.inspected_at",
                s.hash, s.res, s.quality, s.gridId, s.coord, s.inspectedBy, s.inspectedAt);
    }

    public List<Station> loadAll(DatabaseAdapter adapter) throws SQLException {
        List<Station> out = new ArrayList<>();
        try (ResultSet rs = adapter.executeQuery(
                "SELECT hash, res, quality, grid_id, coord, inspected_by, inspected_at FROM station_qualities")) {
            while (rs.next()) {
                out.add(new Station(rs.getString("hash"), rs.getString("res"), rs.getDouble("quality"),
                        rs.getLong("grid_id"), rs.getString("coord"), rs.getString("inspected_by"), rs.getLong("inspected_at")));
            }
        }
        return out;
    }

    public void delete(DatabaseAdapter adapter, String hash) throws SQLException {
        adapter.executeUpdate("DELETE FROM station_qualities WHERE hash = ?", hash);
    }
}

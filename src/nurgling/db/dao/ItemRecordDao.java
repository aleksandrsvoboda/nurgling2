package nurgling.db.dao;

import nurgling.db.DatabaseAdapter;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The best quality ever seen per item name (item_records). A record is only ever raised: the
 * upsert applies only when the new quality is higher, so two clients can't lower each other's.
 */
public class ItemRecordDao {
    /** Rows per INSERT; keeps a first run's batch of everything well under parameter limits. */
    static final int CHUNK = 200;

    public static final class Record {
        public final String name;
        public final double quality;
        public final String res;
        public final String seenBy;
        public final String seenIn;
        public final long seenAt;

        public Record(String name, double quality, String res, String seenBy, String seenIn, long seenAt) {
            this.name = name;
            this.quality = quality;
            this.res = res;
            this.seenBy = seenBy;
            this.seenIn = seenIn;
            this.seenAt = seenAt;
        }
    }

    public List<Record> loadAll(DatabaseAdapter adapter) throws SQLException {
        List<Record> out = new ArrayList<>();
        try (ResultSet rs = adapter.executeQuery(
                "SELECT name, quality, res, seen_by, seen_in, seen_at FROM item_records")) {
            while (rs.next()) {
                out.add(new Record(rs.getString("name"), rs.getDouble("quality"), rs.getString("res"),
                        rs.getString("seen_by"), rs.getString("seen_in"), rs.getLong("seen_at")));
            }
        }
        return out;
    }

    /** Raise the records to these, where they are higher. Names must be distinct. */
    public void saveMany(DatabaseAdapter adapter, List<Record> records) throws SQLException {
        for (int from = 0; from < records.size(); from += CHUNK) {
            List<Record> chunk = records.subList(from, Math.min(records.size(), from + CHUNK));
            Object[] params = new Object[chunk.size() * 6];
            int i = 0;
            for (Record r : chunk) {
                params[i++] = r.name;
                params[i++] = r.quality;
                params[i++] = r.res;
                params[i++] = r.seenBy;
                params[i++] = r.seenIn;
                params[i++] = r.seenAt;
            }
            adapter.executeUpdate(upsertSql(chunk.size()), params);
        }
    }

    /** The same text works on PostgreSQL and SQLite (3.24+). */
    static String upsertSql(int rows) {
        return "INSERT INTO item_records (name, quality, res, seen_by, seen_in, seen_at) VALUES "
                + String.join(", ", Collections.nCopies(rows, "(?, ?, ?, ?, ?, ?)"))
                + " ON CONFLICT (name) DO UPDATE SET quality = EXCLUDED.quality, res = EXCLUDED.res,"
                + " seen_by = EXCLUDED.seen_by, seen_in = EXCLUDED.seen_in, seen_at = EXCLUDED.seen_at"
                + " WHERE item_records.quality < EXCLUDED.quality";
    }

    public void delete(DatabaseAdapter adapter, String name) throws SQLException {
        adapter.executeUpdate("DELETE FROM item_records WHERE name = ?", name);
    }
}

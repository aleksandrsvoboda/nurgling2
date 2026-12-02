package nurgling.db;

import nurgling.db.dao.ItemRecordDao;
import nurgling.db.dao.ItemRecordDao.Record;
import nurgling.tools.LiquidContent;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class ItemRecordDaoTest {
    private static SqliteAdapter db() throws Exception {
        Connection c = DriverManager.getConnection("jdbc:sqlite::memory:");
        SqliteAdapter a = new SqliteAdapter(c);
        a.executeUpdate("CREATE TABLE item_records (name VARCHAR(255) PRIMARY KEY, quality DOUBLE PRECISION NOT NULL, "
                + "res VARCHAR(255), seen_by VARCHAR(255), seen_in VARCHAR(64), seen_at BIGINT NOT NULL)");
        return a;
    }

    private static Map<String, Record> all(SqliteAdapter a) throws Exception {
        return new ItemRecordDao().loadAll(a).stream().collect(Collectors.toMap(r -> r.name, r -> r));
    }

    @Test
    void neverLowersARecord() throws Exception {
        SqliteAdapter a = db();
        ItemRecordDao dao = new ItemRecordDao();
        dao.saveMany(a, List.of(new Record("Carrot Seeds", 200, null, "Karasique", "inventory", 1)));
        dao.saveMany(a, List.of(new Record("Carrot Seeds", 150, null, "Zorbo", "Chest", 2),
                new Record("Carrot", 80, null, "Zorbo", "Chest", 2)));
        Map<String, Record> m = all(a);
        assertEquals(200, m.get("Carrot Seeds").quality);
        assertEquals("Karasique", m.get("Carrot Seeds").seenBy);
        assertEquals(1, m.get("Carrot Seeds").seenAt);
        assertEquals(80, m.get("Carrot").quality);
    }

    @Test
    void raisesARecordWithWhoAndWhere() throws Exception {
        SqliteAdapter a = db();
        ItemRecordDao dao = new ItemRecordDao();
        dao.saveMany(a, List.of(new Record("Carrot", 80, null, "Zorbo", "Chest", 1)));
        dao.saveMany(a, List.of(new Record("Carrot", 90.5, "gfx/invobjs/carrot", "Karasique", "inventory", 5)));
        Record r = all(a).get("Carrot");
        assertEquals(90.5, r.quality);
        assertEquals("Karasique", r.seenBy);
        assertEquals("inventory", r.seenIn);
        assertEquals("gfx/invobjs/carrot", r.res);
        assertEquals(5, r.seenAt);
    }

    @Test
    void writesMoreThanOneChunk() throws Exception {
        SqliteAdapter a = db();
        List<Record> many = new ArrayList<>();
        for (int i = 0; i < 450; i++)
            many.add(new Record("Item " + i, i + 1, null, null, "storage", 0));
        new ItemRecordDao().saveMany(a, many);
        assertEquals(450, all(a).size());
    }

    @Test
    void forgetDeletes() throws Exception {
        SqliteAdapter a = db();
        ItemRecordDao dao = new ItemRecordDao();
        dao.saveMany(a, List.of(new Record("Carrot", 80, null, null, null, 1)));
        dao.delete(a, "Carrot");
        assertTrue(all(a).isEmpty());
    }

    @Test
    void contentNamesMatchInventoryNames() {
        assertEquals("Water", LiquidContent.displayName("45.00 l of Water"));
        assertEquals("Flax Seeds", LiquidContent.displayName("1234 seeds of Flax"));
        assertNull(LiquidContent.displayName("Water"));
        assertNull(LiquidContent.displayName(null));
    }
}

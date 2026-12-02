package nurgling.db;

import nurgling.db.dao.StationQualityDao;
import nurgling.db.dao.StationQualityDao.Station;
import nurgling.tools.StationCatalog;
import org.junit.jupiter.api.Test;

import java.sql.DriverManager;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class StationQualityDaoTest {
    private static SqliteAdapter db() throws Exception {
        SqliteAdapter a = new SqliteAdapter(DriverManager.getConnection("jdbc:sqlite::memory:"));
        a.executeUpdate("CREATE TABLE station_qualities (hash VARCHAR(64) PRIMARY KEY, res VARCHAR(255) NOT NULL, "
                + "quality DOUBLE PRECISION NOT NULL, grid_id BIGINT NOT NULL, coord VARCHAR(255) NOT NULL, "
                + "inspected_by VARCHAR(255), inspected_at BIGINT NOT NULL)");
        return a;
    }

    @Test
    void latestInspectWinsWithOneRowPerStation() throws Exception {
        SqliteAdapter a = db();
        StationQualityDao dao = new StationQualityDao();
        dao.upsert(a, new Station("h1", "gfx/terobjs/anvil", 87, 5, "(1, 2)", "Karasique", 1));
        dao.upsert(a, new Station("h1", "gfx/terobjs/anvil", 40, 5, "(1, 2)", "Zorbo", 2));
        dao.upsert(a, new Station("h2", "gfx/terobjs/kiln", 60, 5, "(3, 4)", "Zorbo", 3));
        List<Station> all = dao.loadAll(a);
        assertEquals(2, all.size());
        Station anvil = all.stream().filter(s -> s.hash.equals("h1")).findFirst().orElseThrow();
        assertEquals(40, anvil.quality);
        assertEquals("Zorbo", anvil.inspectedBy);
        assertEquals(2, anvil.inspectedAt);
        dao.delete(a, "h1");
        assertEquals(1, dao.loadAll(a).size());
    }

    @Test
    void catalogHoldsTheStationsOnly() {
        for (String r : List.of("anvil", "cauldron", "smelter", "primsmelter", "kiln", "oven", "fineryforge", "loom",
                "swheel", "ropewalk", "potterswheel", "churn", "curdingtub", "winepress", "meatgrinder", "ttub",
                "htable", "smokeshed", "gemwheel", "crucible", "steelcrucible", "coinpress", "still", "tarkiln"))
            assertTrue(StationCatalog.isStation("gfx/terobjs/" + r), r);
        for (String r : List.of("cheeserack", "dframe", "quern", "glasspaneframe", "chest", "trees/oak"))
            assertFalse(StationCatalog.isStation("gfx/terobjs/" + r), r);
        assertEquals("Ore Smelter", StationCatalog.name("gfx/terobjs/smelter"));
        assertNull(StationCatalog.name(null));
    }
}

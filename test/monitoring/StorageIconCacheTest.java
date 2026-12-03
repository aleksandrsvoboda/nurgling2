package monitoring;

import nurgling.db.dao.StorageItemDao.Kind;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class StorageIconCacheTest {
    private static Kind k(String name, int count, double qs) {
        return new Kind("c", name, count, qs);
    }

    @Test
    void mostRowsWins() {
        StorageIconCache.Entry e = StorageIconCache.pickPrimary(List.of(k("Onion", 3, 30), k("Carrot", 10, 50), k("Beet", 1, 99)));
        assertEquals("Carrot", e.primary);
        assertEquals(2, e.others);
    }

    @Test
    void tieGoesToHigherQualityThenName() {
        assertEquals("Onion", StorageIconCache.pickPrimary(List.of(k("Carrot", 4, 40), k("Onion", 4, 80))).primary);
        assertEquals("Carrot", StorageIconCache.pickPrimary(List.of(k("Onion", 4, 40), k("Carrot", 4, 40))).primary);
        assertEquals("Carrot", StorageIconCache.pickPrimary(List.of(k("Carrot", 4, 40), k("Onion", 4, 40))).primary);
    }

    @Test
    void pileOrBarrelHasOneKind() {
        StorageIconCache.Entry pile = StorageIconCache.pickPrimary(List.of(k("Block of Birch", 45, 0)));
        assertEquals("Block of Birch", pile.primary);
        assertEquals(0, pile.others);
    }

    @Test
    void noRowsIsEmpty() {
        StorageIconCache.Entry e = StorageIconCache.pickPrimary(Collections.emptyList());
        assertNull(e.primary);
        assertEquals(0, e.others);
    }
}

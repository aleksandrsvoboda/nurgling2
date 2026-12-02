package nurgling.db;

import nurgling.db.dao.StorageItemDao;
import nurgling.db.dao.StorageItemDao.StorageItemData;
import nurgling.widgets.NStorageItemsWidget;
import nurgling.widgets.storage.VillageStorage;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class CharacterItemRowsTest {
    private static StorageItemData onChar(String who, String where, String name, double q) {
        return new StorageItemData("h" + who + where + name, name, q,
                StorageItemDao.CHAR_TAG + where + "|(1, 0)", StorageItemDao.CHAR_TAG + who, null);
    }

    private static StorageItemData stored(String name, double q, Long grid) {
        return new StorageItemData("h" + name + grid, name, q, "(0, 0)", "abc", grid);
    }

    @Test
    void parsesCharacterAndWhere() {
        StorageItemData r = onChar("Karasique", "in Belt", "Bone Saw", 42);
        assertTrue(r.isOnCharacter());
        assertFalse(r.isBulk());
        assertEquals("Karasique", r.getCharacter());
        assertEquals("in Belt", r.getWhere());
    }

    @Test
    void storageRowsAreNotOnCharacters() {
        StorageItemData r = stored("Bone Saw", 10, 5L);
        assertFalse(r.isOnCharacter());
        assertNull(r.getCharacter());
        assertNull(r.getWhere());
    }

    @Test
    void villageFilterKeepsCharacterRows() {
        List<StorageItemData> items = List.of(onChar("Karasique", "Inventory", "Stone", 10),
                stored("Stone", 10, 5L), stored("Stone", 11, 99L));
        List<StorageItemData> in = VillageStorage.inVillage(items, Set.of(5L));
        assertEquals(2, in.size());
        assertTrue(in.get(0).isOnCharacter());
    }

    @Test
    void storageGroupNeverMatchesCharacterRows() {
        StorageItemData mine = onChar("Karasique", "Inventory", "Stone", 10);
        StorageItemData chest = stored("Stone", 10, 5L);
        NStorageItemsWidget.GroupedItem storage = new NStorageItemsWidget.GroupedItem("Stone", 10, 1, List.of(chest));
        NStorageItemsWidget.GroupedItem carried = new NStorageItemsWidget.GroupedItem("Stone", 10, 1, List.of(mine));
        assertNull(storage.holder);
        assertEquals("Karasique", carried.holder);
        assertTrue(storage.matches(chest));
        assertFalse(storage.matches(mine));
        assertTrue(carried.matches(mine));
        assertFalse(carried.matches(chest));
        assertFalse(carried.matches(onChar("Zorbo", "Inventory", "Stone", 10)));
    }
}

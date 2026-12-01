package nurgling.widgets.storage;

import nurgling.NCore;
import nurgling.db.dao.StorageItemDao;

import java.sql.SQLException;
import java.util.*;

/**
 * How many items of each exact name the Storage Items index has in the village. Every name asked
 * about is in the result, with 0 when nothing is found. Runs a query, so call it on a database
 * thread, with a {@link VillageStorage#snapshot} taken on the UI thread.
 */
public final class StorageCounts {
    private StorageCounts() {}

    public static Map<String, Integer> count(Collection<String> names, VillageStorage storage) throws SQLException {
        Set<Long> village = storage.village();
        Map<String, Integer> counts = new HashMap<>();
        for (String n : names)
            counts.put(n, 0);
        for (StorageItemDao.LocatedItem row : NCore.databaseManager.getStorageItemService().loadByExactNames(names))
            if (VillageStorage.inVillage(row.gridId, village))
                counts.merge(row.name, 1, Integer::sum);
        return counts;
    }
}

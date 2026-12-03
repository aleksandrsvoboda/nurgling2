package nurgling.db.dao;

import nurgling.db.DatabaseAdapter;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/**
 * Data Access Object for StorageItem entities
 */
public class StorageItemDao {

    /**
     * Rows of items a character carries: container is CHAR_TAG + the character's name, coordinates
     * CHAR_TAG + where (e.g. "in Belt") + "|" + slot. They have no containers row, so every query that
     * joins containers (search highlights, trails, fetching) leaves them out.
     */
    public static final String CHAR_TAG = "#char:";

    /**
     * Storage item data class
     */
    public static class StorageItemData {
        private final String itemHash;
        private final String name;
        private final double quality;
        private final String coordinates;
        private final String container;
        private final Long gridId;

        public StorageItemData(String itemHash, String name, double quality, String coordinates, String container) {
            this(itemHash, name, quality, coordinates, container, null);
        }

        public StorageItemData(String itemHash, String name, double quality, String coordinates, String container,
                               Long gridId) {
            this.itemHash = itemHash;
            this.name = name;
            this.quality = quality;
            this.coordinates = coordinates;
            this.container = container;
            this.gridId = gridId;
        }

        public String getItemHash() { return itemHash; }
        public String getName() { return name; }
        public double getQuality() { return quality; }
        public String getCoordinates() { return coordinates; }
        public String getContainer() { return container; }
        /** Grid the container stands on; null when the container has no containers row or wasn't loaded with it. */
        public Long getGridId() { return gridId; }

        /** Stockpile items show no quality; they are stored without one and read back as 0. */
        public boolean hasQuality() { return quality > 0; }

        /** A row of an item a character carries; it can be found but not fetched. */
        public boolean isOnCharacter() {
            return container != null && container.startsWith(CHAR_TAG);
        }

        /** The character carrying it, null for storage rows. */
        public String getCharacter() {
            return isOnCharacter() ? container.substring(CHAR_TAG.length()) : null;
        }

        /** Where on the character ("Inventory", "Equipped", "in Belt"...), null for storage rows. */
        public String getWhere() {
            if (!isOnCharacter() || coordinates == null || !coordinates.startsWith(CHAR_TAG))
                return null;
            int bar = coordinates.indexOf('|');
            return coordinates.substring(CHAR_TAG.length(), bar >= 0 ? bar : coordinates.length());
        }

        /** A barrel or cistern row: one row holding an amount (see BulkStorageWindowExtension). */
        public boolean isBulk() {
            return coordinates != null && coordinates.startsWith(nurgling.widgets.BulkStorageWindowExtension.BULK_TAG);
        }

        /** "l", "seeds", ... for a bulk row, null otherwise. */
        public String getBulkUnit() {
            if (!isBulk()) return null;
            int sp = coordinates.indexOf(' ');
            return sp > 0 ? coordinates.substring(sp + 1) : "";
        }

        /** The amount of a bulk row, 0 otherwise. */
        public double getBulkAmount() {
            if (!isBulk()) return 0;
            String tag = nurgling.widgets.BulkStorageWindowExtension.BULK_TAG;
            int sp = coordinates.indexOf(' ');
            try {
                return Double.parseDouble(coordinates.substring(tag.length(), sp > 0 ? sp : coordinates.length()));
            } catch (NumberFormatException e) {
                return 0;
            }
        }
    }

    /**
     * Save or update storage item
     */
    public void saveStorageItem(DatabaseAdapter adapter, String itemHash, String name, Double quality,
                               String coordinates, String container) throws SQLException {
        // Use LinkedHashMap to preserve column order
        java.util.LinkedHashMap<String, Object> columns = new java.util.LinkedHashMap<>();
        columns.put("item_hash", itemHash);
        columns.put("name", name);
        columns.put("quality", quality);
        columns.put("coordinates", coordinates);
        columns.put("container", container);
        
        String sql = adapter.getUpsertSql("storageitems", columns, java.util.List.of("item_hash"));
        adapter.executeUpdate(sql, itemHash, name, quality, coordinates, container);
    }

    /**
     * Load all storage items, each with the grid its container stands on (same query, no extra round trip)
     */
    public List<StorageItemData> loadAllStorageItems(DatabaseAdapter adapter) throws SQLException {
        List<StorageItemData> items = new ArrayList<>();

        try (ResultSet rs = adapter.executeQuery("SELECT si.item_hash, si.name, si.quality, si.coordinates, si.container, c.grid_id " +
                                                "FROM storageitems si LEFT JOIN containers c ON c.hash = si.container")) {
            while (rs.next()) {
                String itemHash = rs.getString("item_hash");
                String name = rs.getString("name");
                double quality = rs.getDouble("quality");
                String coordinates = rs.getString("coordinates");
                String container = rs.getString("container");
                long gridId = rs.getLong("grid_id");
                items.add(new StorageItemData(itemHash, name, quality, coordinates, container,
                    rs.wasNull() ? null : gridId));
            }
        }

        return items;
    }

    /**
     * A storage row with where its container stands, for walking to it.
     */
    public static class LocatedItem {
        public final String name;
        public final String container;
        public final long gridId;
        public final String coord;

        public LocatedItem(String name, String container, long gridId, String coord) {
            this.name = name;
            this.container = container;
            this.gridId = gridId;
            this.coord = coord;
        }
    }

    /**
     * Load the non-bulk rows whose name is exactly one of names (SQL '=', never LIKE), each with
     * its container's location. Rows of a container without a containers row can't be walked to
     * and are left out by the inner join.
     */
    public List<LocatedItem> loadByExactNames(DatabaseAdapter adapter, java.util.Collection<String> names) throws SQLException {
        List<LocatedItem> items = new ArrayList<>();
        if (names.isEmpty())
            return items;
        String marks = String.join(", ", java.util.Collections.nCopies(names.size(), "?"));
        try (ResultSet rs = adapter.executeQuery("SELECT si.name, si.coordinates, si.container, c.grid_id, c.coord " +
                                                "FROM storageitems si JOIN containers c ON c.hash = si.container " +
                                                "WHERE si.name IN (" + marks + ")", names.toArray())) {
            while (rs.next()) {
                String coordinates = rs.getString("coordinates");
                if (coordinates != null && coordinates.startsWith(nurgling.widgets.BulkStorageWindowExtension.BULK_TAG))
                    continue;
                items.add(new LocatedItem(rs.getString("name"), rs.getString("container"),
                    rs.getLong("grid_id"), rs.getString("coord")));
            }
        }
        return items;
    }

    /** How many rows of one item name a container holds. */
    public static class Kind {
        public final String container;
        public final String name;
        public final int count;
        public final double qualitySum;
        /** Of those, pile rows of only the general kind the window showed (coordinates end in "?"). */
        public final int general;

        public Kind(String container, String name, int count, double qualitySum, int general) {
            this.container = container;
            this.name = name;
            this.count = count;
            this.qualitySum = qualitySum;
            this.general = general;
        }
    }

    /**
     * Count the rows of each item name in each of the given containers. A container with no rows
     * has no kinds in the result.
     */
    public List<Kind> loadKindsByContainers(DatabaseAdapter adapter, java.util.Collection<String> containers) throws SQLException {
        List<Kind> kinds = new ArrayList<>();
        if (containers.isEmpty())
            return kinds;
        String marks = String.join(", ", java.util.Collections.nCopies(containers.size(), "?"));
        try (ResultSet rs = adapter.executeQuery("SELECT container, name, COUNT(*) AS n, SUM(quality) AS qs, " +
                                                "SUM(CASE WHEN coordinates LIKE '%?' THEN 1 ELSE 0 END) AS g " +
                                                "FROM storageitems WHERE container IN (" + marks + ") " +
                                                "GROUP BY container, name", containers.toArray())) {
            while (rs.next()) {
                kinds.add(new Kind(rs.getString("container"), rs.getString("name"),
                    rs.getInt("n"), rs.getDouble("qs"), rs.getInt("g")));
            }
        }
        return kinds;
    }

    /**
     * Load storage items by container
     */
    public List<StorageItemData> loadStorageItemsByContainer(DatabaseAdapter adapter, String containerHash) throws SQLException {
        List<StorageItemData> items = new ArrayList<>();

        try (ResultSet rs = adapter.executeQuery("SELECT item_hash, name, quality, coordinates, container " +
                                                "FROM storageitems WHERE container = ?", containerHash)) {
            while (rs.next()) {
                items.add(new StorageItemData(
                    rs.getString("item_hash"),
                    rs.getString("name"),
                    rs.getDouble("quality"),
                    rs.getString("coordinates"),
                    rs.getString("container")
                ));
            }
        }

        return items;
    }

    /**
     * Load storage item by hash
     */
    public StorageItemData loadStorageItem(DatabaseAdapter adapter, String itemHash) throws SQLException {
        try (ResultSet rs = adapter.executeQuery("SELECT item_hash, name, quality, coordinates, container " +
                                                "FROM storageitems WHERE item_hash = ?", itemHash)) {
            if (rs.next()) {
                return new StorageItemData(
                    rs.getString("item_hash"),
                    rs.getString("name"),
                    rs.getDouble("quality"),
                    rs.getString("coordinates"),
                    rs.getString("container")
                );
            }
        }
        return null;
    }

    /**
     * Delete storage item
     */
    public void deleteStorageItem(DatabaseAdapter adapter, String itemHash) throws SQLException {
        adapter.executeUpdate("DELETE FROM storageitems WHERE item_hash = ?", itemHash);
    }

    /**
     * Delete all storage items for a container
     */
    public void deleteStorageItemsByContainer(DatabaseAdapter adapter, String containerHash) throws SQLException {
        adapter.executeUpdate("DELETE FROM storageitems WHERE container = ?", containerHash);
    }

    /**
     * Check if storage item exists
     */
    public boolean storageItemExists(DatabaseAdapter adapter, String itemHash) throws SQLException {
        try (ResultSet rs = adapter.executeQuery("SELECT 1 FROM storageitems WHERE item_hash = ? LIMIT 1", itemHash)) {
            return rs.next();
        }
    }
}

package nurgling.db.migration;

import nurgling.db.DatabaseAdapter;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Database migration manager that handles schema updates
 */
public class MigrationManager {
    /**
     * The highest schema version this client knows about. If the database
     * has a higher version it means a newer client has already migrated it
     * and this older client may not understand the new columns/tables; we
     * refuse to sync in that case rather than write incompatible rows.
     */
    public static final int CLIENT_MAX_SCHEMA_VERSION = 17;

    /** Version of the migration that creates kin_secrets; optional, see {@link Migration#optional}. */
    public static final int MIGRATION_KIN_SECRETS = 9;

    /** Version of the migration that creates fish_locations; optional, see {@link Migration#optional}. */
    public static final int MIGRATION_FISH_LOCATIONS = 10;

    /** Version of the migration that creates the shared map tables; optional, see {@link Migration#optional}. */
    public static final int MIGRATION_MAP_DATA = 11;

    /** Version of the migration that creates peer_positions; optional, see {@link Migration#optional}. */
    public static final int MIGRATION_PEER_POSITIONS = 12;

    /** Version of the migration that creates quest_shares; optional, see {@link Migration#optional}. */
    public static final int MIGRATION_QUEST_SHARES = 13;

    /** Version of the migration that creates timers; optional, see {@link Migration#optional}. */
    public static final int MIGRATION_TIMERS = 14;

    /** Version of the migration that creates forage_finds; optional, see {@link Migration#optional}. */
    public static final int MIGRATION_FORAGE_FINDS = 15;

    /** Version of the migration that creates item_records; optional, see {@link Migration#optional}. */
    public static final int MIGRATION_ITEM_RECORDS = 16;

    /** Version of the migration that creates station_qualities; optional, see {@link Migration#optional}. */
    public static final int MIGRATION_STATION_QUALITIES = 17;

    public static class SchemaTooNewException extends SQLException {
        public final int clientVersion;
        public final int dbVersion;
        public SchemaTooNewException(int clientVersion, int dbVersion) {
            super("Database schema version " + dbVersion + " is newer than this client supports ("
                + clientVersion + "). Update your client to sync with this database.");
            this.clientVersion = clientVersion;
            this.dbVersion = dbVersion;
        }
    }

    private final Connection connection;
    private final DatabaseAdapter adapter;

    public MigrationManager(Connection connection, DatabaseAdapter adapter) {
        this.connection = connection;
        this.adapter = adapter;
    }

    /**
     * Apply every migration the database is behind on.
     *
     * @return the optional migrations that could not be applied, as version -> reason. An empty
     *         map means the schema is fully up to date. Migrations that are not
     *         {@link Migration#optional} still throw, because the core schema has to be right
     *         before anything writes to it.
     */
    public Map<Integer, String> runMigrations() throws SQLException {
        boolean versionTableExists = checkVersionTableExists();
        int currentVersion = 0;

        if (versionTableExists) {
            currentVersion = getCurrentVersion();
        }

        if (currentVersion > CLIENT_MAX_SCHEMA_VERSION) {
            throw new SchemaTooNewException(CLIENT_MAX_SCHEMA_VERSION, currentVersion);
        }

        Map<Integer, String> skipped = new LinkedHashMap<>();
        List<Migration> migrations = getMigrations();
        System.out.println("Current schema version: " + currentVersion + ", available migrations: " + migrations.size());
        for (Migration migration : migrations) {
            if (migration.version > currentVersion) {
                System.out.println("Running migration version " + migration.version + ": " + migration.description);
                try {
                    migration.run(adapter);

                    // Create version table if it doesn't exist yet (after first migration)
                    if (!versionTableExists) {
                        ensureVersionTableExists();
                        versionTableExists = true;
                    }

                    updateVersion(migration.version);
                    connection.commit();
                    System.out.println("Migration " + migration.version + " completed successfully");
                } catch (SQLException e) {
                    connection.rollback();
                    System.err.println("Migration " + migration.version + " failed: " + e.getMessage());
                    if (!migration.optional) {
                        throw e;
                    }
                    /* An optional migration only backs one feature, so the rest of the client keeps
                     * working without it. Its version is deliberately NOT recorded, so it is retried
                     * on the next start once whatever blocked it (usually a missing DDL grant) is
                     * fixed. That is also why nothing after it may run: recording a later version
                     * would bury this one for good. */
                    skipped.put(migration.version, e.getMessage());
                    System.err.println("Migration " + migration.version + " is optional; continuing without it"
                        + ((migrations.indexOf(migration) < migrations.size() - 1)
                           ? " (later migrations deferred until it succeeds)" : ""));
                    break;
                }
            }
        }
        return skipped;
    }

    private boolean checkVersionTableExists() {
        try {
            Statement stmt = connection.createStatement();
            ResultSet rs = stmt.executeQuery("SELECT version FROM schema_version LIMIT 1");
            rs.close();
            stmt.close();
            return true;
        } catch (SQLException e) {
            try {
                connection.rollback();
            } catch (SQLException rollbackEx) {
                // Ignore rollback errors
            }
            return false;
        }
    }

    private void ensureVersionTableExists() throws SQLException {
        String createTableQuery = "CREATE TABLE schema_version (" +
                                 "version INTEGER PRIMARY KEY, " +
                                 "applied_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP" +
                                 ")";
        Statement stmt = connection.createStatement();
        stmt.executeUpdate(createTableQuery);
        stmt.close();
        grantDml(adapter, "schema_version");
        System.out.println("Created schema_version table");
    }

    private int getCurrentVersion() throws SQLException {
        String query = "SELECT MAX(version) as max_version FROM schema_version";
        try (Statement stmt = connection.createStatement();
             ResultSet rs = stmt.executeQuery(query)) {
            if (rs.next()) {
                int version = rs.getInt("max_version");
                return rs.wasNull() ? 0 : version;
            }
        }
        return 0;
    }

    private void updateVersion(int version) throws SQLException {
        String query = adapter instanceof nurgling.db.PostgresAdapter
            ? "INSERT INTO schema_version (version) VALUES (" + version + ")"
            : "INSERT INTO schema_version (version) VALUES (" + version + ")";

        try (Statement stmt = connection.createStatement()) {
            stmt.executeUpdate(query);
        }
    }

    private List<Migration> getMigrations() {
        List<Migration> migrations = new ArrayList<>();

        migrations.add(new Migration(1, "Initial migration: create base tables, favorite_recipes and UNIQUE constraints") {
            @Override
            public void run(DatabaseAdapter adapter) throws SQLException {
                /* Must come first. The ALTER TABLEs further down assume ingredients and feps exist,
                 * and on an empty database they do not: PostgreSQL raises 42P01, which is not the
                 * "already exists" code this migration forgives, so it rethrows - and migration 1 is
                 * not optional, so the whole DatabaseManager fails to initialise. That is what made
                 * etc/db/init.sql a hidden prerequisite only the compose entrypoint ever applied,
                 * and why pointing the client at a freshly installed PostgreSQL never worked. */
                ensureBaseTables(adapter);

                // Create favorite_recipes table if it doesn't exist
                if (!adapter.tableExists("favorite_recipes")) {
                    String createFavoriteRecipes = "CREATE TABLE favorite_recipes (" +
                                                  "recipe_hash VARCHAR(64) PRIMARY KEY REFERENCES recipes (recipe_hash) ON DELETE CASCADE" +
                                                  ")";
                    createTable(adapter, "favorite_recipes", createFavoriteRecipes);
                    System.out.println("Created favorite_recipes table");
                }

                // Add UNIQUE constraints for ingredients and feps
                if (adapter instanceof nurgling.db.PostgresAdapter) {
                    // For PostgreSQL, add unique constraints
                    try {
                        adapter.executeUpdate("ALTER TABLE ingredients ADD CONSTRAINT ingredients_unique UNIQUE (recipe_hash, name)");
                        System.out.println("Added UNIQUE constraint to ingredients table");
                    } catch (SQLException e) {
                        if (e.getSQLState().equals("42P07") || e.getMessage().contains("already exists")) {
                            System.out.println("UNIQUE constraint on ingredients already exists");
                        } else {
                            throw e;
                        }
                    }

                    try {
                        adapter.executeUpdate("ALTER TABLE feps ADD CONSTRAINT feps_unique UNIQUE (recipe_hash, name)");
                        System.out.println("Added UNIQUE constraint to feps table");
                    } catch (SQLException e) {
                        if (e.getSQLState().equals("42P07") || e.getMessage().contains("already exists")) {
                            System.out.println("UNIQUE constraint on feps already exists");
                        } else {
                            throw e;
                        }
                    }
                } else {
                    // For SQLite, check if constraints already exist
                    ensureSqliteUniqueConstraints(adapter);
                }
            }
        });

        migrations.add(new Migration(2, "Add resource_name column to ingredients table for layered sprites") {
            @Override
            public void run(DatabaseAdapter adapter) throws SQLException {
                // Check if column already exists using proper metadata query
                boolean columnExists = false;
                if (adapter instanceof nurgling.db.PostgresAdapter) {
                    // PostgreSQL: use information_schema with explicit schema
                    try (ResultSet rs = adapter.executeQuery(
                            "SELECT 1 FROM information_schema.columns WHERE table_schema = 'public' AND table_name = 'ingredients' AND column_name = 'resource_name'")) {
                        columnExists = rs.next();
                    }
                } else {
                    // SQLite: use pragma
                    try (ResultSet rs = adapter.executeQuery("PRAGMA table_info(ingredients)")) {
                        while (rs.next()) {
                            if ("resource_name".equals(rs.getString("name"))) {
                                columnExists = true;
                                break;
                            }
                        }
                    }
                }
                
                if (columnExists) {
                    System.out.println("resource_name column already exists in ingredients table");
                } else {
                    adapter.executeUpdate("ALTER TABLE ingredients ADD COLUMN resource_name VARCHAR(512)");
                    System.out.println("Added resource_name column to ingredients table");
                }
            }
        });

        migrations.add(new Migration(3, "Create areas table for shared area storage") {
            @Override
            public void run(DatabaseAdapter adapter) throws SQLException {
                // Create areas table if it doesn't exist
                if (!adapter.tableExists("areas")) {
                    String createAreasSql = "CREATE TABLE areas (" +
                            "id INTEGER PRIMARY KEY, " +
                            "name VARCHAR(255) NOT NULL, " +
                            "path VARCHAR(512) DEFAULT '', " +
                            "hide " + (adapter instanceof nurgling.db.PostgresAdapter ? "BOOLEAN" : "INTEGER") + " DEFAULT " + 
                                (adapter instanceof nurgling.db.PostgresAdapter ? "FALSE" : "0") + ", " +
                            "color_r INTEGER DEFAULT 194, " +
                            "color_g INTEGER DEFAULT 194, " +
                            "color_b INTEGER DEFAULT 65, " +
                            "color_a INTEGER DEFAULT 56, " +
                            "data TEXT NOT NULL, " +  // JSON data for space, in, out, spec
                            "profile VARCHAR(255) DEFAULT 'global', " +  // profile/genus for filtering
                            "updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP" +
                            ")";
                    createTable(adapter, "areas", createAreasSql);
                    System.out.println("Created areas table");

                    // Create index for faster profile-based queries
                    String createIndexSql = "CREATE INDEX idx_areas_profile ON areas (profile)";
                    adapter.executeUpdate(createIndexSql);
                    System.out.println("Created index on areas.profile");
                }
            }
        });

        migrations.add(new Migration(4, "Add version column to areas table") {
            @Override
            public void run(DatabaseAdapter adapter) throws SQLException {
                // Check if column already exists using proper metadata query
                boolean columnExists = false;
                if (adapter instanceof nurgling.db.PostgresAdapter) {
                    // PostgreSQL: use information_schema with explicit schema
                    try (ResultSet rs = adapter.executeQuery(
                            "SELECT 1 FROM information_schema.columns WHERE table_schema = 'public' AND table_name = 'areas' AND column_name = 'version'")) {
                        columnExists = rs.next();
                    }
                } else {
                    // SQLite: use pragma
                    try (ResultSet rs = adapter.executeQuery("PRAGMA table_info(areas)")) {
                        while (rs.next()) {
                            if ("version".equals(rs.getString("name"))) {
                                columnExists = true;
                                break;
                            }
                        }
                    }
                }
                
                if (columnExists) {
                    System.out.println("version column already exists in areas table");
                } else {
                    adapter.executeUpdate("ALTER TABLE areas ADD COLUMN version INTEGER DEFAULT 1");
                    System.out.println("Added version column to areas table");
                }
            }
        });

        migrations.add(new Migration(5, "Create routes table for shared route storage") {
            @Override
            public void run(DatabaseAdapter adapter) throws SQLException {
                if (!adapter.tableExists("routes")) {
                    String createRoutesSql = "CREATE TABLE routes (" +
                            "id INTEGER NOT NULL, " +
                            "name VARCHAR(255) NOT NULL, " +
                            "path VARCHAR(512) DEFAULT '', " +
                            "data TEXT NOT NULL, " +  // JSON data for waypoints, spec
                            "profile VARCHAR(255) NOT NULL, " +
                            "version INTEGER DEFAULT 1, " +
                            "updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, " +
                            "PRIMARY KEY (id, profile)" +
                            ")";
                    createTable(adapter, "routes", createRoutesSql);
                    System.out.println("Created routes table");

                    String createIndexSql = "CREATE INDEX idx_routes_profile ON routes (profile)";
                    adapter.executeUpdate(createIndexSql);
                    System.out.println("Created index on routes.profile");
                }
            }
        });

        migrations.add(new Migration(6, "Add uuid + tombstone columns to areas table for stable identity and converged deletes") {
            @Override
            public void run(DatabaseAdapter adapter) throws SQLException {
                addColumnIfMissing(adapter, "areas", "uuid", "VARCHAR(36)");
                addColumnIfMissing(adapter, "areas", "deleted_at", "TIMESTAMP");

                // Backfill uuid for any rows that lack one. Per-row generation
                // keeps this database-agnostic (no gen_random_uuid() on SQLite).
                java.util.List<Integer> pendingIds = new java.util.ArrayList<>();
                java.util.List<String> pendingProfiles = new java.util.ArrayList<>();
                try (ResultSet rs = adapter.executeQuery("SELECT id, profile FROM areas WHERE uuid IS NULL")) {
                    while (rs.next()) {
                        pendingIds.add(rs.getInt("id"));
                        pendingProfiles.add(rs.getString("profile"));
                    }
                }
                for (int i = 0; i < pendingIds.size(); i++) {
                    String uuid = java.util.UUID.randomUUID().toString();
                    adapter.executeUpdate("UPDATE areas SET uuid = ? WHERE id = ? AND profile = ?",
                        uuid, pendingIds.get(i), pendingProfiles.get(i));
                }
                if (!pendingIds.isEmpty()) {
                    System.out.println("Backfilled " + pendingIds.size() + " UUIDs for existing areas");
                }

                try {
                    adapter.executeUpdate("CREATE UNIQUE INDEX idx_areas_uuid ON areas (uuid)");
                } catch (SQLException e) {
                    if (!isAlreadyExists(e)) throw e;
                }
                try {
                    adapter.executeUpdate("CREATE INDEX idx_areas_deleted_at ON areas (deleted_at)");
                } catch (SQLException e) {
                    if (!isAlreadyExists(e)) throw e;
                }
            }
        });

        migrations.add(new Migration(7, "Add presence columns (last_touched_by, last_touched_at) to areas table") {
            @Override
            public void run(DatabaseAdapter adapter) throws SQLException {
                addColumnIfMissing(adapter, "areas", "last_touched_by", "VARCHAR(255)");
                addColumnIfMissing(adapter, "areas", "last_touched_at", "TIMESTAMP");
            }
        });

        migrations.add(new Migration(8, "Create planning_folders / planning_layers / planning_ghosts tables for Base planner") {
            @Override
            public void run(DatabaseAdapter adapter) throws SQLException {
                // NOTE: visibility intentionally NOT a column — it's a local
                // per-user preference stored alongside the DB in
                // planning_view.nurgling.json.
                if (!adapter.tableExists("planning_folders")) {
                    createTable(adapter, "planning_folders",
                        "CREATE TABLE planning_folders (" +
                        "id VARCHAR(36) PRIMARY KEY, " +
                        "name VARCHAR(255) NOT NULL, " +
                        "order_index INTEGER NOT NULL DEFAULT 0, " +
                        "profile VARCHAR(255) NOT NULL DEFAULT 'global', " +
                        "version INTEGER NOT NULL DEFAULT 1, " +
                        "updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, " +
                        "last_touched_by VARCHAR(255), " +
                        "last_touched_at TIMESTAMP, " +
                        "deleted_at TIMESTAMP" +
                        ")");
                    safeCreateIndex(adapter, "CREATE INDEX idx_pf_profile ON planning_folders (profile)");
                    safeCreateIndex(adapter, "CREATE INDEX idx_pf_deleted ON planning_folders (deleted_at)");
                    System.out.println("Created planning_folders table");
                }

                if (!adapter.tableExists("planning_layers")) {
                    createTable(adapter, "planning_layers",
                        "CREATE TABLE planning_layers (" +
                        "id VARCHAR(36) PRIMARY KEY, " +
                        "parent_folder_id VARCHAR(36), " +
                        "name VARCHAR(255) NOT NULL, " +
                        "order_index INTEGER NOT NULL DEFAULT 0, " +
                        "profile VARCHAR(255) NOT NULL DEFAULT 'global', " +
                        "version INTEGER NOT NULL DEFAULT 1, " +
                        "updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, " +
                        "last_touched_by VARCHAR(255), " +
                        "last_touched_at TIMESTAMP, " +
                        "deleted_at TIMESTAMP" +
                        ")");
                    safeCreateIndex(adapter, "CREATE INDEX idx_pl_profile ON planning_layers (profile)");
                    safeCreateIndex(adapter, "CREATE INDEX idx_pl_parent ON planning_layers (parent_folder_id)");
                    safeCreateIndex(adapter, "CREATE INDEX idx_pl_deleted ON planning_layers (deleted_at)");
                    System.out.println("Created planning_layers table");
                }

                if (!adapter.tableExists("planning_ghosts")) {
                    createTable(adapter, "planning_ghosts",
                        "CREATE TABLE planning_ghosts (" +
                        "id VARCHAR(36) PRIMARY KEY, " +
                        "layer_id VARCHAR(36) NOT NULL, " +
                        "res_name VARCHAR(512) NOT NULL, " +
                        "sdt_b64 TEXT, " +
                        "grid_id BIGINT NOT NULL, " +
                        "ox DOUBLE PRECISION NOT NULL, " +
                        "oy DOUBLE PRECISION NOT NULL, " +
                        "angle DOUBLE PRECISION NOT NULL, " +
                        "profile VARCHAR(255) NOT NULL DEFAULT 'global', " +
                        "version INTEGER NOT NULL DEFAULT 1, " +
                        "updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, " +
                        "last_touched_by VARCHAR(255), " +
                        "last_touched_at TIMESTAMP, " +
                        "deleted_at TIMESTAMP" +
                        ")");
                    safeCreateIndex(adapter, "CREATE INDEX idx_pg_profile ON planning_ghosts (profile)");
                    safeCreateIndex(adapter, "CREATE INDEX idx_pg_layer ON planning_ghosts (layer_id)");
                    safeCreateIndex(adapter, "CREATE INDEX idx_pg_deleted ON planning_ghosts (deleted_at)");
                    System.out.println("Created planning_ghosts table");
                }
            }
        });

        /* Optional: kin_secrets backs only the Kith & Kin "pull from database" button. A role
         * without CREATE on the schema (the Postgres 15 default for a non-owner) must not lose
         * area, planning and recipe sync over it. */
        migrations.add(new Migration(9, "Create kin_secrets table for shared hearth secrets", true) {
            @Override
            public void run(DatabaseAdapter adapter) throws SQLException {
                if (!adapter.tableExists("kin_secrets")) {
                    createTable(adapter, "kin_secrets",
                        "CREATE TABLE kin_secrets (" +
                        "profile VARCHAR(255) NOT NULL, " +
                        "char_name VARCHAR(255) NOT NULL, " +
                        "secret VARCHAR(255) NOT NULL, " +
                        "updated_at TIMESTAMP, " +
                        "PRIMARY KEY (profile, char_name)" +
                        ")");
                    safeCreateIndex(adapter, "CREATE INDEX idx_ks_profile ON kin_secrets (profile)");
                    System.out.println("Created kin_secrets table");
                }
            }
        });

        /* Optional: fish_locations backs only the saved-fish-spot feature, which falls back to its JSON
         * file when the table is missing. A role without CREATE on the schema must not lose area,
         * planning and recipe sync over it. */
        migrations.add(new Migration(10, "Create fish_locations table for shared fish spots", true) {
            @Override
            public void run(DatabaseAdapter adapter) throws SQLException {
                if (!adapter.tableExists("fish_locations")) {
                    createTable(adapter, "fish_locations",
                        "CREATE TABLE fish_locations (" +
                        "id VARCHAR(64) PRIMARY KEY, " +
                        "grid_id BIGINT NOT NULL, " +
                        "ox INTEGER NOT NULL, " +
                        "oy INTEGER NOT NULL, " +
                        "fish_name VARCHAR(255) NOT NULL, " +
                        "fish_res VARCHAR(512), " +
                        "percentage VARCHAR(32), " +
                        "game_time VARCHAR(32), " +
                        "moon_phase VARCHAR(64), " +
                        "rod VARCHAR(255), " +
                        "hook VARCHAR(255), " +
                        "line VARCHAR(255), " +
                        "bait VARCHAR(255), " +
                        "caught_at BIGINT, " +
                        "profile VARCHAR(255) NOT NULL DEFAULT 'global', " +
                        "version INTEGER NOT NULL DEFAULT 1, " +
                        "updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, " +
                        "last_touched_by VARCHAR(255), " +
                        "last_touched_at TIMESTAMP, " +
                        "deleted_at TIMESTAMP" +
                        ")");
                    safeCreateIndex(adapter, "CREATE INDEX idx_fl_profile ON fish_locations (profile)");
                    safeCreateIndex(adapter, "CREATE INDEX idx_fl_deleted ON fish_locations (deleted_at)");
                    safeCreateIndex(adapter, "CREATE INDEX idx_fl_grid ON fish_locations (profile, grid_id)");
                    System.out.println("Created fish_locations table");
                }
            }
        });

        /* Optional: the map_* tables back only the map window's "to database" / "from database"
         * buttons, which report themselves unavailable and leave the file-based Export/Import
         * working. A role without CREATE on the schema must not lose area, planning and recipe
         * sync over them. */
        migrations.add(new Migration(11, "Create map_grids/map_grid_placements/map_markers for shared maps", true) {
            @Override
            public void run(DatabaseAdapter adapter) throws SQLException {
                /* Postgres spells a byte array BYTEA; SQLite would give that name NUMERIC affinity
                 * and try to coerce the payload, so it gets BLOB instead. */
                String blob = (adapter instanceof nurgling.db.PostgresAdapter) ? "BYTEA" : "BLOB";

                if (!adapter.tableExists("map_grids")) {
                    /* Keyed by the server-assigned grid id, so the same physical chunk of world is
                     * one row no matter how many villagers walked it. mtime is what decides whose
                     * copy survives; see MapDataDao.upsertGrids. */
                    createTable(adapter, "map_grids",
                        "CREATE TABLE map_grids (" +
                        "profile VARCHAR(255) NOT NULL, " +
                        "gid BIGINT NOT NULL, " +
                        "mtime BIGINT NOT NULL, " +
                        "payload " + blob + " NOT NULL, " +
                        "uploader VARCHAR(255), " +
                        "updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, " +
                        "PRIMARY KEY (profile, gid)" +
                        ")");
                    System.out.println("Created map_grids table");
                }

                if (!adapter.tableExists("map_grid_placements")) {
                    /* Where one player's map puts a grid. Segment layout is per-player, so this is
                     * per-uploader - but it is a couple of dozen bytes a row, unlike the payload. */
                    createTable(adapter, "map_grid_placements",
                        "CREATE TABLE map_grid_placements (" +
                        "profile VARCHAR(255) NOT NULL, " +
                        "uploader VARCHAR(255) NOT NULL, " +
                        "gid BIGINT NOT NULL, " +
                        "segid BIGINT NOT NULL, " +
                        "sc_x INTEGER NOT NULL, " +
                        "sc_y INTEGER NOT NULL, " +
                        /* segid is part of the key because a grid legitimately appears in more
                         * than one of a player's segments - MapFile's own export emits one chunk
                         * per (segment, grid) pair, and dropping the extras would lose the very
                         * links the importer uses to merge two segments together. */
                        "PRIMARY KEY (profile, uploader, gid, segid)" +
                        ")");
                    safeCreateIndex(adapter,
                        "CREATE INDEX idx_mgp_seg ON map_grid_placements (profile, uploader, segid)");
                    System.out.println("Created map_grid_placements table");
                }

                if (!adapter.tableExists("map_markers")) {
                    createTable(adapter, "map_markers",
                        "CREATE TABLE map_markers (" +
                        "profile VARCHAR(255) NOT NULL, " +
                        "uploader VARCHAR(255) NOT NULL, " +
                        "mkey VARCHAR(128) NOT NULL, " +
                        "segid BIGINT NOT NULL, " +
                        "payload " + blob + " NOT NULL, " +
                        "updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, " +
                        "PRIMARY KEY (profile, uploader, mkey)" +
                        ")");
                    safeCreateIndex(adapter, "CREATE INDEX idx_mm_profile ON map_markers (profile)");
                    System.out.println("Created map_markers table");
                }
            }
        });

        /* Optional: peer_positions backs only the live player markers on the map. A role without
         * CREATE on the schema must not lose area, planning and recipe sync over it - the map simply
         * stops showing where everyone is. */
        migrations.add(new Migration(12, "Create peer_positions table for live player map positions", true) {
            @Override
            public void run(DatabaseAdapter adapter) throws SQLException {
                if (adapter.tableExists("peer_positions")) {
                    return;
                }
                boolean pg = (adapter instanceof nurgling.db.PostgresAdapter);

                /* This table is written far harder than anything else in the schema: one row per
                 * character, every row rewritten every few seconds, forever. Three storage choices
                 * follow from that, and all three are about keeping a table of a few dozen rows from
                 * behaving like a busy one.
                 *
                 * UNLOGGED: positions are disposable. If the server restarts and the table comes back
                 * empty it refills within one sync tick, so there is nothing worth paying a WAL write
                 * and an fsync per update for.
                 *
                 * fillfactor 70: Postgres updates a row by writing a new version and marking the old
                 * one dead. If the new version fits on the same page it can be a HOT update - the
                 * indexes are left alone and dead versions are reclaimed by opportunistic pruning,
                 * usually without autovacuum having to run at all. Packing pages full (the default
                 * 100) leaves no room for that and forces every update onto a fresh page.
                 *
                 * autovacuum thresholds: scaled off row count, a 50-row table would need to double
                 * before autovacuum looked at it, so a flat threshold is what actually triggers. */
                String storage = pg
                    ? " WITH (fillfactor = 70, autovacuum_vacuum_scale_factor = 0,"
                      + " autovacuum_vacuum_threshold = 200)"
                    : "";

                createTable(adapter, "peer_positions",
                    "CREATE " + (pg ? "UNLOGGED " : "") + "TABLE peer_positions (" +
                    "profile VARCHAR(255) NOT NULL, " +
                    "char_name VARCHAR(255) NOT NULL, " +
                    /* Server-assigned grid id plus the tile offset inside it - the only position two
                     * clients can both make sense of. See nurgling.tools.GridLocator. */
                    "gid BIGINT NOT NULL, " +
                    "ox INTEGER NOT NULL, " +
                    "oy INTEGER NOT NULL, " +
                    "angle REAL, " +
                    /* Always written as CURRENT_TIMESTAMP, never from a client clock: staleness is
                     * compared against the database's own clock so a player whose machine clock has
                     * drifted does not appear permanently stale, or permanently fresh, to everyone. */
                    "updated_at TIMESTAMP NOT NULL, " +
                    "PRIMARY KEY (profile, char_name)" +
                    ")" + storage);

                /* Deliberately no index on updated_at. It changes on every single write, and a HOT
                 * update is only possible when no indexed column changed - indexing it would disable
                 * the fast path this table is tuned for and bloat the index instead. Nothing needs it:
                 * a profile holds a few dozen rows, so the read filters by age in the query's output
                 * rather than seeking on it. The primary key never changes, so it stays HOT-friendly. */
                System.out.println("Created peer_positions table");
            }
        });

        /* Optional: quest_shares backs only the Village tab of the quest tracker. A role without CREATE
         * on the schema must not lose area, planning and recipe sync over it. */
        migrations.add(new Migration(MIGRATION_QUEST_SHARES, "Create quest_shares table for villagers' shared quests", true) {
            @Override
            public void run(DatabaseAdapter adapter) throws SQLException {
                if (adapter.tableExists("quest_shares")) {
                    return;
                }
                boolean pg = (adapter instanceof nurgling.db.PostgresAdapter);

                /* Logged, unlike peer_positions: an offline villager's quests are still real, and
                 * nobody would republish them after a server restart until that villager logs in.
                 *
                 * fillfactor 70 and no index on updated_at for the same reason as migration 12: the
                 * once-a-minute heartbeat rewrites only updated_at, and leaving room on the page keeps
                 * that a HOT update. */
                createTable(adapter, "quest_shares",
                    "CREATE TABLE quest_shares (" +
                    "profile VARCHAR(255) NOT NULL, " +
                    "char_name VARCHAR(255) NOT NULL, " +
                    /* JSON, see nurgling.widgets.quest.SharedQuests */
                    "data TEXT NOT NULL, " +
                    /* Changes with every content write, never with a heartbeat, so readers refetch
                     * data only when there is something new in it. */
                    "version INTEGER NOT NULL DEFAULT 1, " +
                    /* Written from the database's clock, in UTC on PostgreSQL; see QuestShareDao. */
                    "updated_at TIMESTAMP NOT NULL, " +
                    "PRIMARY KEY (profile, char_name)" +
                    ")" + (pg ? " WITH (fillfactor = 70)" : ""));
                System.out.println("Created quest_shares table");
            }
        });

        /* Optional: timers backs only village-shared resource timers, map pins, reminders and To-Do task
         * deadlines, which
         * stay on their JSON file when the table is missing. A role without CREATE on the schema must
         * not lose area, planning and recipe sync over it. */
        migrations.add(new Migration(MIGRATION_TIMERS, "Create timers table for shared resource timers, pins and reminders", true) {
            @Override
            public void run(DatabaseAdapter adapter) throws SQLException {
                if (adapter.tableExists("timers")) {
                    return;
                }
                createTable(adapter, "timers",
                    "CREATE TABLE timers (" +
                    /* Deterministic for resource timers (see nurgling.timers.Timer.resourceId), so two
                     * villagers timing one resource share a row; random for pins and reminders. */
                    "id VARCHAR(64) PRIMARY KEY, " +
                    "profile VARCHAR(255) NOT NULL DEFAULT 'global', " +
                    "kind VARCHAR(16) NOT NULL, " +
                    /* Server grid id plus the tile offset inside it; NULL for reminders. */
                    "grid_id BIGINT, " +
                    "ox INTEGER, " +
                    "oy INTEGER, " +
                    "res_type VARCHAR(255), " +
                    "name VARCHAR(255) NOT NULL, " +
                    "icon VARCHAR(64), " +
                    /* Epoch ms on the database's clock; clients convert with their measured offset. */
                    "started_at BIGINT NOT NULL, " +
                    "duration_ms BIGINT NOT NULL, " +
                    "repeat_ms BIGINT NOT NULL DEFAULT 0, " +
                    "set_by VARCHAR(255), " +
                    /* Task deadlines only: the To-Do item they belong to, and who it is assigned to. */
                    "task_id INTEGER, " +
                    "assignee VARCHAR(255), " +
                    "version INTEGER NOT NULL DEFAULT 1, " +
                    "updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, " +
                    "last_touched_by VARCHAR(255), " +
                    "deleted_at TIMESTAMP" +
                    ")");
                safeCreateIndex(adapter, "CREATE INDEX idx_timers_profile ON timers (profile)");
                safeCreateIndex(adapter, "CREATE INDEX idx_timers_deleted ON timers (profile, deleted_at)");
                safeCreateIndex(adapter, "CREATE INDEX idx_timers_grid ON timers (profile, grid_id)");
                System.out.println("Created timers table");
            }
        });

        /* Optional: forage_finds backs only the shared forage finds on the map, which stay on their JSON
         * file when the table is missing. A role without CREATE on the schema must not lose area,
         * planning and recipe sync over it. */
        migrations.add(new Migration(MIGRATION_FORAGE_FINDS, "Create forage_finds table for shared forageable finds", true) {
            @Override
            public void run(DatabaseAdapter adapter) throws SQLException {
                if (adapter.tableExists("forage_finds")) {
                    return;
                }
                createTable(adapter, "forage_finds",
                    "CREATE TABLE forage_finds (" +
                    /* Derived from the place and the picked gob (see nurgling.forage.ForageFind.makeId), so a
                     * retried upload of one pick stays one row. */
                    "id VARCHAR(64) PRIMARY KEY, " +
                    "profile VARCHAR(255) NOT NULL DEFAULT 'global', " +
                    /* Server grid id plus the tile offset inside it. */
                    "grid_id BIGINT NOT NULL, " +
                    "ox INTEGER NOT NULL, " +
                    "oy INTEGER NOT NULL, " +
                    "gob_res VARCHAR(255) NOT NULL, " +
                    "item_res VARCHAR(255), " +
                    "item_name VARCHAR(255) NOT NULL, " +
                    "quality DOUBLE PRECISION NOT NULL, " +
                    "amount INTEGER NOT NULL DEFAULT 1, " +
                    /* Epoch ms on the picker's clock; only ever shown as a date. */
                    "found_at BIGINT NOT NULL, " +
                    "found_by VARCHAR(255), " +
                    "version INTEGER NOT NULL DEFAULT 1, " +
                    /* Epoch ms on the database's clock, set on insert and on delete. The delta poll asks
                     * for rows changed since its last look, so a world with thousands of finds is not
                     * re-listed every few seconds. */
                    "changed_at BIGINT NOT NULL DEFAULT 0, " +
                    "deleted_by VARCHAR(255), " +
                    "deleted_at TIMESTAMP" +
                    ")");
                safeCreateIndex(adapter, "CREATE INDEX idx_forage_changed ON forage_finds (profile, changed_at)");
                safeCreateIndex(adapter, "CREATE INDEX idx_forage_grid ON forage_finds (profile, grid_id)");
                System.out.println("Created forage_finds table");
            }
        });

        /* Optional: item_records backs only the "best quality ever seen" records. Without it items are
         * simply not recorded; storage, areas and the rest keep syncing. */
        migrations.add(new Migration(MIGRATION_ITEM_RECORDS, "Create item_records table for the best quality ever seen per item", true) {
            @Override
            public void run(DatabaseAdapter adapter) throws SQLException {
                if (adapter.tableExists("item_records")) {
                    return;
                }
                createTable(adapter, "item_records",
                    "CREATE TABLE item_records (" +
                    /* The in-game item name, the key storageitems uses too. */
                    "name VARCHAR(255) PRIMARY KEY, " +
                    /* Only ever raised: see ItemRecordDao.saveMany. */
                    "quality DOUBLE PRECISION NOT NULL, " +
                    "res VARCHAR(255), " +
                    /* Character that saw it; null for rows backfilled from storage. */
                    "seen_by VARCHAR(255), " +
                    "seen_in VARCHAR(64), " +
                    /* Epoch ms on the seer's clock; only ever shown as an age. */
                    "seen_at BIGINT NOT NULL" +
                    ")");
                /* What storage holds today is the best seen so far, so the records don't start empty. */
                int rows = adapter.executeUpdate(
                    "INSERT INTO item_records (name, quality, seen_in, seen_at) " +
                    "SELECT name, MAX(quality), 'storage', ? FROM storageitems WHERE quality > 0 GROUP BY name",
                    System.currentTimeMillis());
                System.out.println("Created item_records table, " + rows + " record(s) from storage");
            }
        });

        /* Optional: station_qualities backs only the inspected quality of crafting stations. Without it
         * inspecting works as before and nothing is stored. */
        migrations.add(new Migration(MIGRATION_STATION_QUALITIES, "Create station_qualities table for inspected crafting stations", true) {
            @Override
            public void run(DatabaseAdapter adapter) throws SQLException {
                if (adapter.tableExists("station_qualities")) {
                    return;
                }
                createTable(adapter, "station_qualities",
                    "CREATE TABLE station_qualities (" +
                    /* The gob's storage hash: resource + grid + spot, as the storage index keys containers. */
                    "hash VARCHAR(64) PRIMARY KEY, " +
                    "res VARCHAR(255) NOT NULL, " +
                    /* The latest inspect wins: a station rebuilt on the same spot gets its new quality. */
                    "quality DOUBLE PRECISION NOT NULL, " +
                    /* Where it stands, like containers: to walk to it and name its area. */
                    "grid_id BIGINT NOT NULL, " +
                    "coord VARCHAR(255) NOT NULL, " +
                    "inspected_by VARCHAR(255), " +
                    /* Epoch ms on the inspector's clock; only ever shown as an age. */
                    "inspected_at BIGINT NOT NULL" +
                    ")");
                System.out.println("Created station_qualities table");
            }
        });

        return migrations;
    }

    /**
     * The tables that used to arrive only through {@code etc/db/init.sql}, as name to DDL.
     *
     * <p>Ordered: {@code ingredients} and {@code feps} carry a foreign key onto {@code recipes}, so
     * it has to exist first.
     *
     * @param postgres false for SQLite, whose autoincrement spelling differs and which cannot add a
     *                 constraint after the fact - so its UNIQUE goes inline here instead
     */
    public static java.util.LinkedHashMap<String, String> baseTableDdl(boolean postgres) {
        String serialPk = postgres ? "id SERIAL PRIMARY KEY, "
                                   : "id INTEGER PRIMARY KEY AUTOINCREMENT, ";
        String inlineUnique = postgres ? "" : ", UNIQUE (recipe_hash, name)";

        java.util.LinkedHashMap<String, String> ddl = new java.util.LinkedHashMap<>();
        ddl.put("recipes",
            "CREATE TABLE recipes (" +
            "recipe_hash VARCHAR(64) PRIMARY KEY, " +
            "item_name VARCHAR(255) NOT NULL, " +
            "resource_name VARCHAR(255) NOT NULL, " +
            "hunger FLOAT NOT NULL, " +
            "energy INT NOT NULL)");
        ddl.put("ingredients",
            "CREATE TABLE ingredients (" + serialPk +
            "recipe_hash VARCHAR(64) REFERENCES recipes (recipe_hash) ON DELETE CASCADE, " +
            "name VARCHAR(255) NOT NULL, " +
            "percentage FLOAT NOT NULL, " +
            "resource_name VARCHAR(512)" + inlineUnique + ")");
        ddl.put("feps",
            "CREATE TABLE feps (" + serialPk +
            "recipe_hash VARCHAR(64) REFERENCES recipes (recipe_hash) ON DELETE CASCADE, " +
            "name VARCHAR(255) NOT NULL, " +
            "value FLOAT NOT NULL, " +
            "weight FLOAT NOT NULL" + inlineUnique + ")");
        ddl.put("containers",
            "CREATE TABLE containers (" +
            "hash VARCHAR(64) PRIMARY KEY, " +
            "grid_id BIGINT, " +
            "coord VARCHAR(255))");
        ddl.put("storageitems",
            "CREATE TABLE storageitems (" +
            "item_hash VARCHAR(64) PRIMARY KEY, " +
            "name VARCHAR(255) NOT NULL, " +
            "quality DOUBLE PRECISION, " +
            "coordinates VARCHAR(255), " +
            "container VARCHAR(64) NOT NULL)");
        return ddl;
    }

    /**
     * Create the base tables when they are missing.
     *
     * <p>A no-op on every database that already has them, which is every village made before this
     * change. Routed through {@link #createTable} so a fresh database gets the grants as well - the
     * {@code init.sql} copies never had any, which is why no account but the owner could read them.
     */
    private static void ensureBaseTables(DatabaseAdapter adapter) throws SQLException {
        boolean postgres = adapter instanceof nurgling.db.PostgresAdapter;
        for (java.util.Map.Entry<String, String> e : baseTableDdl(postgres).entrySet()) {
            if (!adapter.tableExists(e.getKey())) {
                createTable(adapter, e.getKey(), e.getValue());
                System.out.println("Created " + e.getKey() + " table");
            }
        }
    }

    /** Every table this client expects to find once setup has finished. */
    public static java.util.List<String> expectedTables() {
        java.util.List<String> names = new java.util.ArrayList<>(baseTableDdl(true).keySet());
        java.util.Collections.addAll(names,
            "favorite_recipes", "areas", "routes",
            "planning_folders", "planning_layers", "planning_ghosts");
        return names;
    }

    /** Group role holding read/write on everything. Villagers are members of it. */
    public static final String ROLE_MEMBER = "nurgling_member";

    /** Group role holding read-only, for an ally you share a map with but not your areas. */
    public static final String ROLE_GUEST = "nurgling_guest";

    /** Grantee for a table created outside the migration list. */
    public static final String ROLE_MEMBER_OR_PUBLIC = "PUBLIC";

    /**
     * Hand out the privileges every other account on this database needs, and arrange for future
     * tables to get them without anyone remembering to ask.
     *
     * <p>Three gaps this closes, all of which force a village onto one shared superuser:
     * <ul>
     *   <li>The five tables that come from {@code etc/db/init.sql} are granted to nobody at all -
     *       they are owned by whoever ran the compose file, and PostgreSQL gives a new table nothing
     *       to anyone else. {@code information_schema} even hides them, so a second account cannot
     *       see that they exist.</li>
     *   <li>No sequence is granted anywhere. {@code ingredients} and {@code feps} use
     *       {@code SERIAL}, so inserting a recipe needs {@code USAGE} on their sequences, and PUBLIC
     *       does not get that by default.</li>
     *   <li>Grants only ever happen inside {@code CREATE TABLE}, so a role created afterwards - which
     *       is every villager added from the panel - is covered by nothing.</li>
     * </ul>
     *
     * <p>Without this, adding a villager produces a client that syncs areas, routes and the map and
     * then fails silently on containers, storage items and recipes. Partial success that looks like
     * success is worse than a clean failure, so this runs on every connect.
     *
     * <p>Idempotent, touches no row and disconnects nobody, so it is safe while people are playing.
     * A client whose role may not grant logs one line and moves on.
     */
    public static void repairPermissions(DatabaseAdapter adapter) {
        if (!(adapter instanceof nurgling.db.PostgresAdapter)) {
            return;
        }
        String role = grantee();
        if (role == null) {
            return;
        }
        Connection conn = adapter.getConnection();
        if (!guarded(conn, adapter,
                "GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO " + role)) {
            /* Every villager runs this on every connect and only the owner can grant. One line
             * beats four identical ones, and it is not an error - just not this client's job. */
            System.out.println("[MigrationManager] not permitted to repair permissions here; "
                + "the account that owns the database does this on its next connect");
            return;
        }
        guarded(conn, adapter,
            "GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO " + role);

        /* Default privileges attach to the role that CREATES an object, so the role named here has
         * to be whoever will run the next migration - never a fixed name. An existing village
         * migrates as "postgres"; naming anything else is a silent no-op that only shows up
         * releases later, as a new table no villager can read. */
        String owner = currentUser(adapter);
        if (owner != null) {
            String forRole = "ALTER DEFAULT PRIVILEGES FOR ROLE " + quoteIdent(owner) + " IN SCHEMA public ";
            guarded(conn, adapter, forRole + "GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO " + role);
            guarded(conn, adapter, forRole + "GRANT USAGE, SELECT ON SEQUENCES TO " + role);
        }

        /* The group roles only exist once somebody has used the Villagers panel. Granting here
         * rather than at creation time is what lets a role added next month get the same rights as
         * one added today, without anyone re-running anything. */
        if (roleExists(adapter, ROLE_MEMBER)) {
            guarded(conn, adapter,
                "GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO " + ROLE_MEMBER);
            guarded(conn, adapter,
                "GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO " + ROLE_MEMBER);
            if (owner != null) {
                String forRole = "ALTER DEFAULT PRIVILEGES FOR ROLE " + quoteIdent(owner) + " IN SCHEMA public ";
                guarded(conn, adapter, forRole + "GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO " + ROLE_MEMBER);
                guarded(conn, adapter, forRole + "GRANT USAGE, SELECT ON SEQUENCES TO " + ROLE_MEMBER);
            }
        }
        if (roleExists(adapter, ROLE_GUEST)) {
            guarded(conn, adapter, "GRANT SELECT ON ALL TABLES IN SCHEMA public TO " + ROLE_GUEST);
            if (owner != null) {
                guarded(conn, adapter, "ALTER DEFAULT PRIVILEGES FOR ROLE " + quoteIdent(owner)
                    + " IN SCHEMA public GRANT SELECT ON TABLES TO " + ROLE_GUEST);
            }
        }
    }

    /** Whether a role is present on this server. */
    public static boolean roleExists(DatabaseAdapter adapter, String role) {
        try (ResultSet rs = adapter.executeQuery("SELECT 1 FROM pg_roles WHERE rolname = ?", role)) {
            return rs.next();
        } catch (SQLException e) {
            return false;
        }
    }

    /** The role this connection is authenticated as, or null if it cannot be read. */
    private static String currentUser(DatabaseAdapter adapter) {
        try (ResultSet rs = adapter.executeQuery("SELECT current_user")) {
            if (rs.next()) {
                String u = rs.getString(1);
                if (u != null && !u.isEmpty()) {
                    return u;
                }
            }
        } catch (SQLException e) {
            System.err.println("[MigrationManager] could not read current_user: " + e.getMessage());
        }
        return null;
    }

    /**
     * Run one statement that is allowed to fail.
     *
     * <p>Wrapped in a savepoint because a failed statement aborts the whole PostgreSQL transaction:
     * without one, a client that merely lacks the right to grant would roll back the migration that
     * had just succeeded.
     */
    private static boolean guarded(Connection conn, DatabaseAdapter adapter, String sql) {
        java.sql.Savepoint sp = null;
        try {
            sp = conn.setSavepoint("nurgling_perm");
            adapter.executeUpdate(sql);
            conn.releaseSavepoint(sp);
            return true;
        } catch (SQLException e) {
            if (sp != null) {
                try {
                    conn.rollback(sp);
                } catch (SQLException ignore) {
                }
            }
            System.err.println("[MigrationManager] skipped (" + e.getMessage() + "): " + sql);
            return false;
        }
    }

    /** Quote a role name for DDL, where it cannot go through a bound parameter. */
    public static String quoteIdent(String ident) {
        return "\"" + ident.replace("\"", "\"\"") + "\"";
    }

    /**
     * Create a table and immediately hand out DML on it.
     * <p>
     * PostgreSQL grants nothing on a new table to anyone but its owner, so a table created by the
     * one client whose role has DDL rights would stay unusable - in fact invisible, since
     * information_schema filters by privilege - to every other role sharing the database. Granting
     * at creation time is what lets a single privileged launch set the schema up for the whole
     * village instead of someone having to run SQL by hand after every schema change.
     */
    private static void createTable(DatabaseAdapter adapter, String table, String ddl) throws SQLException {
        adapter.executeUpdate(ddl);
        grantDml(adapter, table);
    }

    /**
     * Role that gets DML on tables this client creates. Defaults to PUBLIC, i.e. every role that
     * can connect to this database, which is what a shared village database wants. Set
     * {@code dbGrantRole} in the config to a group role instead if the database also carries roles
     * that must not get write access.
     */
    private static String grantee() {
        Object cfg = null;
        try {
            cfg = nurgling.NConfig.get(nurgling.NConfig.Key.dbGrantRole);
        } catch (Exception | LinkageError ignore) {
            /* Reading a preference must never be what breaks a migration; fall back to the default. */
        }
        String role = (cfg == null) ? "" : String.valueOf(cfg).trim();
        if (role.isEmpty() || role.equalsIgnoreCase("PUBLIC")) {
            return "PUBLIC";
        }
        /* The value is an identifier spliced into DDL, so it cannot go through a parameter. Only
         * a plain unquoted identifier is accepted; anything else is refused rather than escaped. */
        if (!role.matches("[A-Za-z_][A-Za-z0-9_$]*")) {
            System.err.println("[MigrationManager] dbGrantRole '" + role
                + "' is not a plain identifier; skipping grants");
            return null;
        }
        return role;
    }

    /**
     * Grant DML on one table. Wrapped in a savepoint because a failed statement aborts the whole
     * PostgreSQL transaction, which would take the migration's own version bump down with it - and
     * a missing grant is worth a warning, not a failed migration. No-op outside PostgreSQL, which
     * is the only back end here that has grants at all.
     */
    private static void grantDml(DatabaseAdapter adapter, String table) {
        if (!(adapter instanceof nurgling.db.PostgresAdapter)) {
            return;
        }
        String role = grantee();
        if (role == null) {
            return;
        }
        Connection conn = adapter.getConnection();
        java.sql.Savepoint sp = null;
        try {
            sp = conn.setSavepoint("nurgling_grant");
            adapter.executeUpdate("GRANT SELECT, INSERT, UPDATE, DELETE ON " + table + " TO " + role);
            conn.releaseSavepoint(sp);
            System.out.println("Granted DML on " + table + " to " + role);
        } catch (SQLException e) {
            if (sp != null) {
                try {
                    conn.rollback(sp);
                } catch (SQLException ignore) {
                }
            }
            System.err.println("[MigrationManager] could not grant on " + table + " to " + role
                + " (" + e.getMessage() + "); other roles may need the grant applied by hand");
        }
    }

    private static void safeCreateIndex(DatabaseAdapter adapter, String sql) throws SQLException {
        try {
            adapter.executeUpdate(sql);
        } catch (SQLException e) {
            if (!isAlreadyExists(e)) throw e;
        }
    }

    /** Helper: ALTER TABLE ADD COLUMN unless the column already exists. */
    private static void addColumnIfMissing(DatabaseAdapter adapter, String table, String column, String type)
            throws SQLException {
        boolean exists = false;
        if (adapter instanceof nurgling.db.PostgresAdapter) {
            try (ResultSet rs = adapter.executeQuery(
                    "SELECT 1 FROM information_schema.columns WHERE table_schema = 'public' AND table_name = ? AND column_name = ?",
                    table, column)) {
                exists = rs.next();
            }
        } else {
            try (ResultSet rs = adapter.executeQuery("PRAGMA table_info(" + table + ")")) {
                while (rs.next()) {
                    if (column.equals(rs.getString("name"))) {
                        exists = true;
                        break;
                    }
                }
            }
        }
        if (!exists) {
            adapter.executeUpdate("ALTER TABLE " + table + " ADD COLUMN " + column + " " + type);
            System.out.println("Added column " + table + "." + column);
        }
    }

    private static boolean isAlreadyExists(SQLException e) {
        if (e.getSQLState() != null && (e.getSQLState().equals("42P07") || e.getSQLState().equals("42S11"))) {
            return true;
        }
        String msg = e.getMessage();
        return msg != null && msg.toLowerCase().contains("already exists");
    }

    private void ensureSqliteUniqueConstraints(DatabaseAdapter adapter) throws SQLException {
        boolean needsIngredientsMigration = checkNeedsIngredientsMigration(adapter);
        boolean needsFepsMigration = checkNeedsFepsMigration(adapter);

        if (needsIngredientsMigration) {
            recreateIngredientsTableWithConstraint(adapter);
        } else {
            System.out.println("UNIQUE constraint on ingredients already exists");
        }

        if (needsFepsMigration) {
            recreateFepsTableWithConstraint(adapter);
        } else {
            System.out.println("UNIQUE constraint on feps already exists");
        }
    }

    private boolean checkNeedsIngredientsMigration(DatabaseAdapter adapter) throws SQLException {
        try {
            adapter.executeUpdate("INSERT INTO ingredients (recipe_hash, name, percentage) VALUES ('__test__', '__test__', 0)");
            adapter.executeUpdate("INSERT INTO ingredients (recipe_hash, name, percentage) VALUES ('__test__', '__test__', 0)");
            adapter.executeUpdate("DELETE FROM ingredients WHERE recipe_hash = '__test__'");
            return true;
        } catch (SQLException e) {
            adapter.executeUpdate("DELETE FROM ingredients WHERE recipe_hash = '__test__'");
            return false;
        }
    }

    private boolean checkNeedsFepsMigration(DatabaseAdapter adapter) throws SQLException {
        try {
            adapter.executeUpdate("INSERT INTO feps (recipe_hash, name, value, weight) VALUES ('__test__', '__test__', 0, 0)");
            adapter.executeUpdate("INSERT INTO feps (recipe_hash, name, value, weight) VALUES ('__test__', '__test__', 0, 0)");
            adapter.executeUpdate("DELETE FROM feps WHERE recipe_hash = '__test__'");
            return true;
        } catch (SQLException e) {
            adapter.executeUpdate("DELETE FROM feps WHERE recipe_hash = '__test__'");
            return false;
        }
    }

    private void recreateIngredientsTableWithConstraint(DatabaseAdapter adapter) throws SQLException {
        adapter.executeUpdate("CREATE TABLE ingredients_new (" +
                             "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                             "recipe_hash VARCHAR(64) REFERENCES recipes (recipe_hash) ON DELETE CASCADE, " +
                             "name VARCHAR(255) NOT NULL, " +
                             "percentage FLOAT NOT NULL, " +
                             "resource_name VARCHAR(512), " +
                             "UNIQUE (recipe_hash, name))");

        adapter.executeUpdate("INSERT INTO ingredients_new (recipe_hash, name, percentage, resource_name) " +
                             "SELECT recipe_hash, name, MIN(percentage), resource_name FROM ingredients " +
                             "GROUP BY recipe_hash, name");

        adapter.executeUpdate("DROP TABLE ingredients");
        adapter.executeUpdate("ALTER TABLE ingredients_new RENAME TO ingredients");
        System.out.println("Added UNIQUE constraint to ingredients table");
    }

    private void recreateFepsTableWithConstraint(DatabaseAdapter adapter) throws SQLException {
        adapter.executeUpdate("CREATE TABLE feps_new (" +
                             "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                             "recipe_hash VARCHAR(64) REFERENCES recipes (recipe_hash) ON DELETE CASCADE, " +
                             "name VARCHAR(255) NOT NULL, " +
                             "value FLOAT NOT NULL, " +
                             "weight FLOAT NOT NULL, " +
                             "UNIQUE (recipe_hash, name))");

        adapter.executeUpdate("INSERT INTO feps_new (recipe_hash, name, value, weight) " +
                             "SELECT recipe_hash, name, MAX(value), MAX(weight) FROM feps " +
                             "GROUP BY recipe_hash, name");

        adapter.executeUpdate("DROP TABLE feps");
        adapter.executeUpdate("ALTER TABLE feps_new RENAME TO feps");
        System.out.println("Added UNIQUE constraint to feps table");
    }

    public abstract static class Migration {
        final int version;
        final String description;
        /**
         * True for a migration that only backs one optional feature. If it fails, the client still
         * initialises and everything else keeps syncing; the feature reports itself unavailable.
         * A migration that touches the core schema must stay required.
         */
        final boolean optional;

        Migration(int version, String description) {
            this(version, description, false);
        }

        Migration(int version, String description, boolean optional) {
            this.version = version;
            this.description = description;
            this.optional = optional;
        }

        abstract void run(DatabaseAdapter adapter) throws SQLException;
    }
}

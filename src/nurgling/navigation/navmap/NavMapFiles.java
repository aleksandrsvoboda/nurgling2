package nurgling.navigation.navmap;

import haven.Coord;
import nurgling.navigation.ChunkPortal;

import java.io.*;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

import static nurgling.navigation.ChunkNavConfig.CELLS_PER_EDGE;

/**
 * The new map's files, in their own folder next to the classic {@code chunknav/} (which is never touched):
 * <ul>
 * <li>{@code index.bin}: every chunk's layer, instance, neighbour links, portals and last-seen time, deflated.
 *     Read once when the world is loaded; rewritten when any of that changes.</li>
 * <li>{@code cells/<gridId>.bin}: one deflated file per chunk where anything was seen: section times, the 2-bit
 *     walkability and the 1-bit seen grid, bit for bit the classic layout. A chunk with nothing seen has none.</li>
 * </ul>
 * Every write goes to a temp file first and is moved into place.
 */
final class NavMapFiles {
    private static final int INDEX_MAGIC = 0x4E4D4958;   // "NMIX"
    private static final int CELLS_MAGIC = 0x4E4D434C;   // "NMCL"
    private static final short VERSION = 1;
    private static final int WALK_BYTES = CELLS_PER_EDGE * CELLS_PER_EDGE / 4;
    private static final int SEEN_BYTES = CELLS_PER_EDGE * CELLS_PER_EDGE / 8;

    final Path dir;
    private final Path cellsDir;
    private final Path index;

    NavMapFiles(Path dir) {
        this.dir = dir;
        this.cellsDir = dir.resolve("cells");
        this.index = dir.resolve("index.bin");
    }

    boolean hasIndex() {
        return Files.exists(index);
    }

    // ---- index ----

    void writeIndex(Collection<NavMapChunk> chunks) throws IOException {
        Files.createDirectories(dir);
        Path tmp = dir.resolve("index.tmp");
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(
                new DeflaterOutputStream(Files.newOutputStream(tmp), new Deflater(Deflater.BEST_SPEED), 1 << 16)))) {
            out.writeInt(INDEX_MAGIC);
            out.writeShort(VERSION);
            out.writeInt(chunks.size());
            for (NavMapChunk c : chunks) {
                out.writeLong(c.gridId);
                out.writeUTF(c.layer == null ? "outside" : c.layer);
                out.writeLong(c.instanceId);
                out.writeLong(c.north);
                out.writeLong(c.south);
                out.writeLong(c.east);
                out.writeLong(c.west);
                out.writeLong(c.lastSeen);
                out.writeBoolean(c.hasCells);
                List<ChunkPortal> ps = new ArrayList<>(c.portals);
                out.writeShort(ps.size());
                for (ChunkPortal p : ps)
                    writePortal(out, p);
            }
        }
        move(tmp, index);
    }

    /** Reads the index into the store's graph; an unreadable index is an error, never an empty map. */
    List<NavMapChunk> readIndex(NavMapStore store) throws IOException {
        List<NavMapChunk> res = new ArrayList<>();
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(
                new InflaterInputStream(Files.newInputStream(index)), 1 << 16))) {
            if (in.readInt() != INDEX_MAGIC)
                throw new IOException("not a navigation map index");
            short v = in.readShort();
            if (v > VERSION)
                throw new IOException("navigation map index version " + v + " is newer than this client");
            int n = in.readInt();
            for (int i = 0; i < n; i++) {
                NavMapChunk c = new NavMapChunk(store, in.readLong());
                c.layer = in.readUTF();
                c.instanceId = in.readLong();
                c.north = in.readLong();
                c.south = in.readLong();
                c.east = in.readLong();
                c.west = in.readLong();
                c.lastSeen = in.readLong();
                c.hasCells = in.readBoolean();
                int pc = in.readUnsignedShort();
                for (int k = 0; k < pc; k++)
                    c.portals.add(readPortal(in));
                res.add(c);
            }
        }
        return res;
    }

    private static void writePortal(DataOutputStream out, ChunkPortal p) throws IOException {
        out.writeUTF(p.gobName == null ? "" : p.gobName);
        out.writeUTF(p.gobHash == null ? "" : p.gobHash);
        out.writeUTF(p.type == null ? ChunkPortal.PortalType.DOOR.name() : p.type.name());
        out.writeBoolean(p.localCoord != null);
        if (p.localCoord != null) {
            out.writeShort(p.localCoord.x);
            out.writeShort(p.localCoord.y);
        }
        out.writeLong(p.connectsToGridId);
        out.writeBoolean(p.exitLocalCoord != null);
        if (p.exitLocalCoord != null) {
            out.writeShort(p.exitLocalCoord.x);
            out.writeShort(p.exitLocalCoord.y);
        }
        out.writeLong(p.lastTraversed);
        out.writeByte(Math.min(p.failures, 127));
        out.writeBoolean(p.missing);
    }

    private static ChunkPortal readPortal(DataInputStream in) throws IOException {
        ChunkPortal p = new ChunkPortal();
        String name = in.readUTF();
        String hash = in.readUTF();
        p.gobName = name.isEmpty() ? null : name;
        p.gobHash = hash.isEmpty() ? null : hash;
        p.type = ChunkPortal.PortalType.fromString(in.readUTF());
        if (in.readBoolean())
            p.localCoord = new Coord(in.readShort(), in.readShort());
        p.connectsToGridId = in.readLong();
        if (in.readBoolean())
            p.exitLocalCoord = new Coord(in.readShort(), in.readShort());
        p.lastTraversed = in.readLong();
        p.failures = in.readByte();
        p.missing = in.readBoolean();
        return p;
    }

    // ---- cells ----

    private Path cellsFile(long gridId) {
        return cellsDir.resolve(gridId + ".bin");
    }

    void writeCells(long gridId, NavMapChunk.Cells c) throws IOException {
        Files.createDirectories(cellsDir);
        Path tmp = cellsDir.resolve(gridId + ".tmp");
        byte[] walk = new byte[WALK_BYTES];
        byte[] seen = new byte[SEEN_BYTES];
        int i = 0;
        for (int x = 0; x < CELLS_PER_EDGE; x++) {
            for (int y = 0; y < CELLS_PER_EDGE; y++, i++) {
                walk[i >> 2] |= (byte) ((c.walk[x][y] & 3) << (6 - 2 * (i & 3)));
                if (c.isSeen(x, y))
                    seen[i >> 3] |= (byte) (1 << (7 - (i & 7)));
            }
        }
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(
                new DeflaterOutputStream(Files.newOutputStream(tmp), new Deflater(Deflater.BEST_SPEED))))) {
            out.writeInt(CELLS_MAGIC);
            out.writeShort(VERSION);
            out.writeLong(gridId);
            for (long t : c.sectionSeen)
                out.writeLong(t);
            out.write(walk);
            out.write(seen);
        }
        move(tmp, cellsFile(gridId));
    }

    NavMapChunk.Cells readCells(long gridId) throws IOException {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(
                new InflaterInputStream(Files.newInputStream(cellsFile(gridId)))))) {
            if (in.readInt() != CELLS_MAGIC)
                throw new IOException("not a navigation map cell file");
            short v = in.readShort();
            if (v > VERSION)
                throw new IOException("cell file version " + v + " is newer than this client");
            if (in.readLong() != gridId)
                throw new IOException("cell file belongs to another grid");
            NavMapChunk.Cells c = new NavMapChunk.Cells();
            for (int s = 0; s < c.sectionSeen.length; s++)
                c.sectionSeen[s] = in.readLong();
            byte[] walk = new byte[WALK_BYTES];
            byte[] seen = new byte[SEEN_BYTES];
            in.readFully(walk);
            in.readFully(seen);
            int i = 0;
            for (int x = 0; x < CELLS_PER_EDGE; x++) {
                for (int y = 0; y < CELLS_PER_EDGE; y++, i++) {
                    c.walk[x][y] = (byte) ((walk[i >> 2] >> (6 - 2 * (i & 3))) & 3);
                    if (((seen[i >> 3] >> (7 - (i & 7))) & 1) != 0)
                        c.seen[i >>> 6] |= 1L << (i & 63);
                }
            }
            c.recount();
            return c;
        }
    }

    void deleteCells(long gridId) {
        try {
            Files.deleteIfExists(cellsFile(gridId));
        } catch (IOException e) {
            System.err.println("[NavMap] could not delete cells of " + gridId + ": " + e);
        }
    }

    void deleteAll() {
        try {
            if (Files.isDirectory(cellsDir)) {
                try (DirectoryStream<Path> ds = Files.newDirectoryStream(cellsDir)) {
                    for (Path p : ds)
                        Files.deleteIfExists(p);
                }
            }
            Files.deleteIfExists(index);
        } catch (IOException e) {
            System.err.println("[NavMap] could not delete the map files: " + e);
        }
    }

    /** Leftover temp files from a save that was cut off. */
    void cleanupTemp() {
        for (Path d : new Path[] {dir, cellsDir}) {
            if (!Files.isDirectory(d))
                continue;
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(d, "*.tmp")) {
                for (Path p : ds)
                    Files.deleteIfExists(p);
            } catch (IOException ignored) {
            }
        }
    }

    private static void move(Path from, Path to) throws IOException {
        try {
            Files.move(from, to, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(from, to, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}

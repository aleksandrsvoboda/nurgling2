package nurgling.navigation;

import java.util.Collection;
import java.util.Set;

/**
 * The recorded chunks as the planner, the executor and the ChunkNav map read them. Implemented by the classic
 * {@link ChunkNavGraph} and by the new map's {@link nurgling.navigation.navmap.NavMapGraph}.
 */
public interface NavGraph {
    NavChunk getChunk(long gridId);

    boolean hasChunk(long gridId);

    /** Every recorded chunk, as a copy safe to iterate. The new map does not load cells for this. */
    Collection<? extends NavChunk> getAllChunks();

    int getChunkCount();

    /** The grid the player stands on, or -1. */
    long getPlayerChunkId();

    /** Chunk positions and walking components for one search; the new map caches it until its chunks change. */
    default ChunkLayout layout() {
        return new ChunkLayout(this);
    }

    /**
     * The recorded piece of the world holding the most of the given areas (chunks joined by walking or a portal);
     * empty when no area stands on a recorded chunk.
     */
    Set<Long> pieceWithMostAreas(Collection<? extends Collection<Long>> areaGrids);
}

package nurgling.navigation;

import haven.Coord;

import java.util.List;

import static nurgling.navigation.ChunkNavConfig.CELLS_PER_EDGE;

/**
 * What the planner, the executor and the ChunkNav map read from one recorded chunk. Implemented by the classic
 * {@link ChunkNavData} and by the new map's {@link nurgling.navigation.navmap.NavMapChunk}; the planner never sees which.
 */
public interface NavChunk {
    long gridId();

    /** "outside", "inside" or "cellar". */
    String layer();

    /** Chunks you can walk between share an instance; 0 = not known yet. */
    long instanceId();

    long neighborNorth();

    long neighborSouth();

    long neighborEast();

    long neighborWest();

    List<ChunkPortal> portals();

    /**
     * The half-tile cells, [x][y], CELLS_PER_EDGE square: 0 = walkable, anything else is not. Cells nobody has seen
     * are 2 (blocked). Callers only read it.
     */
    byte[][] cells();

    boolean isObserved(int cx, int cy);

    /** Where the grid is in this session's world tiles; null until it is seen this session. */
    Coord worldTileOrigin();

    long lastUpdated();

    /** True when every cell of the section (5x5 sections, row-major) has been seen. */
    boolean isSectionFullyObserved(int section);

    /** When cells of this section were last seen; the classic map only knows one time for the whole chunk. */
    default long sectionSeen(int section) {
        return lastUpdated();
    }

    default byte getWalkability(int cx, int cy) {
        if (cx < 0 || cx >= CELLS_PER_EDGE || cy < 0 || cy >= CELLS_PER_EDGE)
            return 2;
        return cells()[cx][cy];
    }

    default Layer getLayer() {
        return Layer.fromString(layer());
    }
}

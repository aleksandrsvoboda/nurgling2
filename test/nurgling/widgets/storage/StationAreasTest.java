package nurgling.widgets.storage;

import haven.Coord;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class StationAreasTest {
    @Test
    void posresOffsetBecomesTile() {
        // 1024 posres units per tile
        assertEquals(Coord.of(0, 0), StationAreas.tile("(0, 0)"));
        assertEquals(Coord.of(3, 7), StationAreas.tile("(3072, 7680)"));
        assertEquals(Coord.of(3, 7), StationAreas.tile("(3583, 8191)"));
        assertEquals(Coord.of(99, 99), StationAreas.tile("(102399, 102399)"));
        assertNull(StationAreas.tile("nonsense"));
        assertNull(StationAreas.tile(null));
    }
}

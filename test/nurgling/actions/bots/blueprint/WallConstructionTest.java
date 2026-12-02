package nurgling.actions.bots.blueprint;

import haven.Coord;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class WallConstructionTest
{
    @Test
    void picksExtendNeverSeal()
    {
        List<String> menu = List.of("Seal cornerpost", "Prepare for gate", "Extend wall");
        assertEquals(2, WallConstruction.pickIndex(menu, "extend"));
        assertEquals(1, WallConstruction.pickIndex(menu, "prepare gate"));
        assertEquals(-1, WallConstruction.pickIndex(menu, "build gate"));
    }

    @Test
    void buildGateIsNotPrepare()
    {
        List<String> menu = List.of("Prepare for gate", "Build gate", "Destroy");
        assertEquals(1, WallConstruction.pickIndex(menu, "build gate"));
    }

    @Test
    void segmentMenuPicks()
    {
        List<String> menu = List.of("Extend", "Place cornerpost");
        assertEquals(0, WallConstruction.pickIndex(menu, "extend"));
        assertEquals(1, WallConstruction.pickIndex(menu, "place post"));
        assertEquals(-1, WallConstruction.pickIndex(List.of("Place cornerpost"), "extend"));
    }

    @Test
    void wallextDirectionBits()
    {
        assertEquals(1, WallConstruction.dirBit(Coord.of(0, -1)));
        assertEquals(2, WallConstruction.dirBit(Coord.of(1, 0)));
        assertEquals(4, WallConstruction.dirBit(Coord.of(0, 1)));
        assertEquals(8, WallConstruction.dirBit(Coord.of(-1, 0)));
    }
}

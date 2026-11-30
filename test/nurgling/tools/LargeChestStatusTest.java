package nurgling.tools;

import nurgling.tools.MaterialFactory.Status;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LargeChestStatusTest {
    private static final String LARGE = "gfx/terobjs/largechest";

    private static Status of(int mask) {
        return MaterialFactory.getStatus(LARGE, mask);
    }

    @Test
    void lidBitsAloneAreEmpty() {
        assertEquals(Status.FREE, of(0));
        assertEquals(Status.FREE, of(1));
        assertEquals(Status.FREE, of(2));
    }

    @Test
    void topLevelIsFull() {
        assertEquals(Status.FULL, of(17));
        assertEquals(Status.FULL, of(18));
    }

    @Test
    void lowerLevelsArePartial() {
        assertEquals(Status.NOTFREE, of(5));
        assertEquals(Status.NOTFREE, of(6));
        assertEquals(Status.NOTFREE, of(9));
        assertEquals(Status.NOTFREE, of(10));
    }

    // The levels don't stack on a large chest, so a mixed value must not read as full:
    // a bot that skips full chests would otherwise pass over one it can still fill.
    @Test
    void mixedLevelsAreNotFull() {
        assertEquals(Status.NOTFREE, of(4 | 8 | 16 | 1));
    }

    @Test
    void noSpriteDataIsNotEmpty() {
        assertEquals(Status.NOTFREE, of(-1));
    }

    // The wooden chest's stacking rule is unchanged: 28 is its full mask.
    @Test
    void woodenChestUnchanged() {
        assertEquals(Status.FULL, MaterialFactory.getStatus("gfx/terobjs/chest", 29));
        assertEquals(Status.NOTFREE, MaterialFactory.getStatus("gfx/terobjs/chest", 17));
    }
}

package nurgling.equipment;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AmmoCounterTest {
    @Test
    void bowsInBothSizes() {
        assertTrue(AmmoCounter.isBow("gfx/invobjs/huntersbow"));
        assertTrue(AmmoCounter.isBow("gfx/invobjs/rangersbow"));
        assertTrue(AmmoCounter.isBow("gfx/invobjs/small/huntersbow"));
        assertTrue(AmmoCounter.isBow("gfx/invobjs/small/rangersbow"));
        assertFalse(AmmoCounter.isBow("gfx/invobjs/bowl"));
        assertFalse(AmmoCounter.isBow("gfx/terobjs/huntersbow"));
        assertFalse(AmmoCounter.isBow(null));
    }

    @Test
    void everyArrowKind() {
        assertTrue(AmmoCounter.isArrow("gfx/invobjs/arrow"));
        assertTrue(AmmoCounter.isArrow("gfx/invobjs/arrow-bone"));
        assertTrue(AmmoCounter.isArrow("gfx/invobjs/arrow-stone"));
        assertTrue(AmmoCounter.isArrow("gfx/invobjs/arrow-metal"));
        assertFalse(AmmoCounter.isArrow("gfx/invobjs/arrowhead"));
        assertFalse(AmmoCounter.isArrow("gfx/terobjs/items/arrow"));
        assertFalse(AmmoCounter.isArrow(null));
    }

    @Test
    void quiver() {
        assertTrue(AmmoCounter.isQuiver("gfx/invobjs/huntersquiver"));
        assertTrue(AmmoCounter.isQuiver("gfx/invobjs/small/huntersquiver"));
        assertFalse(AmmoCounter.isQuiver("gfx/invobjs/huntersbow"));
    }
}

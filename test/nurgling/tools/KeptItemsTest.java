package nurgling.tools;

import nurgling.NGItem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class KeptItemsTest {
    static final String RES = "gfx/invobjs/platearmor";
    static final String NAME = "Plate Armor";

    @TempDir
    Path dir;

    private static NGItem item() {
        return new NGItem(() -> null);
    }

    private KeptItems store(String character) {
        return new KeptItems(character, dir.resolve(KeptItems.FILE));
    }

    @Test
    void markSurvivesRelogAndClaimsOneItem() {
        KeptItems before = store("world/Alice");
        NGItem armour = item();
        before.mark(armour, RES, NAME, 47.3f);
        before.save();
        assertTrue(armour.kept);

        // A relog: new store, new item widgets
        KeptItems after = store("world/Alice");
        NGItem same = item(), twin = item();
        assertTrue(after.claim(same, RES, NAME, 47.3f));
        assertTrue(same.kept);
        assertFalse(after.claim(twin, RES, NAME, 47.3f), "one saved mark holds one item");
        assertFalse(twin.kept);
    }

    @Test
    void matchNeedsExactQualityNameAndResource() {
        KeptItems s = store("world/Alice");
        s.mark(item(), RES, NAME, 47.3f);
        s.save();
        KeptItems after = store("world/Alice");
        assertFalse(after.claim(item(), RES, NAME, 47.4f));
        assertFalse(after.claim(item(), RES, "Plate Armour", 47.3f));
        assertFalse(after.claim(item(), "gfx/invobjs/other", NAME, 47.3f));
        assertFalse(after.claim(item(), RES, NAME, null));
        assertTrue(after.claim(item(), RES, NAME, 47.3f));
    }

    @Test
    void releasedMarkWaitsForTheItemToComeBack() {
        KeptItems s = store("world/Alice");
        NGItem armour = item();
        s.mark(armour, RES, NAME, 47.3f);
        assertTrue(s.anyHeld());

        s.release(armour); // put in a chest
        assertFalse(armour.kept);
        assertFalse(s.anyHeld());
        assertEquals(1, s.size(), "the saved mark stays");

        assertTrue(s.claim(armour, RES, NAME, 47.3f)); // taken back out
        assertTrue(armour.kept);
    }

    @Test
    void unmarkForgetsTheMark() {
        KeptItems s = store("world/Alice");
        NGItem armour = item();
        s.mark(armour, RES, NAME, 47.3f);
        s.unmark(armour);
        s.save();
        assertFalse(armour.kept);
        assertEquals(0, store("world/Alice").size());
    }

    @Test
    void itemsWithoutQualityAndCharactersAreSeparate() {
        KeptItems alice = store("world/Alice");
        alice.mark(item(), "gfx/invobjs/waterskin", "Waterskin", null);
        alice.save();
        KeptItems bob = store("world/Bob");
        bob.mark(item(), RES, NAME, 10f);
        bob.save();

        KeptItems alice2 = store("world/Alice");
        assertEquals(1, alice2.size(), "Bob's save keeps Alice's marks");
        assertFalse(alice2.claim(item(), RES, NAME, 10f));
        assertTrue(alice2.claim(item(), "gfx/invobjs/waterskin", "Waterskin", null));
        assertEquals(1, store("world/Bob").size());
    }
}

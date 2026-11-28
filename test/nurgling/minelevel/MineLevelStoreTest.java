package nurgling.minelevel;

import nurgling.minelevel.MineLevelTracker.Portal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class MineLevelStoreTest {
    private static final long SURF = 100, A = 1, B = 2, C = 3, D = 4;

    private static MineLevelStore mem() {
        return new MineLevelStore(null, Runnable::run);
    }

    @Test
    void minehole_from_surface_is_level_one_and_each_minehole_goes_one_down() {
        MineLevelStore s = mem();
        MineLevelTracker.arrive(s, SURF, false, A, true, Portal.LADDER);
        assertEquals(1, s.level(A));
        s.relate(A, B, 0);
        assertEquals(1, s.level(B));
        MineLevelTracker.arrive(s, B, true, C, true, Portal.LADDER);
        assertEquals(2, s.level(C));
        MineLevelTracker.arrive(s, C, true, B, true, Portal.MINEHOLE);
        assertEquals(1, s.level(B));
        assertFalse(s.has(SURF));
    }

    @Test
    void any_entrance_from_the_surface_is_level_one() {
        MineLevelStore s = mem();
        MineLevelTracker.arrive(s, SURF, false, A, true, Portal.NONE);
        assertEquals(1, s.level(A));
    }

    @Test
    void unknown_start_gives_a_least_level_then_climbing_out_fixes_the_group() {
        MineLevelStore s = mem();
        s.begin(C);
        assertNull(s.level(C));
        assertEquals(1, s.minLevel(C));
        MineLevelTracker.arrive(s, C, true, B, true, Portal.MINEHOLE);
        MineLevelTracker.arrive(s, B, true, A, true, Portal.MINEHOLE);
        assertEquals(3, s.minLevel(C));
        assertNull(s.level(A));
        MineLevelTracker.arrive(s, A, true, SURF, false, Portal.MINEHOLE);
        assertEquals(1, s.level(A));
        assertEquals(2, s.level(B));
        assertEquals(3, s.level(C));
    }

    @Test
    void leaving_by_a_cave_mouth_means_level_one() {
        MineLevelStore s = mem();
        s.begin(A);
        MineLevelTracker.arrive(s, A, true, SURF, false, Portal.CAVE_SURFACE);
        assertEquals(1, s.level(A));
    }

    @Test
    void hearthing_or_dying_out_of_a_mine_proves_nothing() {
        MineLevelStore s = mem();
        s.begin(A);
        MineLevelTracker.arrive(s, A, true, SURF, false, Portal.NONE);
        assertNull(s.level(A));
    }

    @Test
    void walking_into_a_known_group_fixes_the_unknown_one() {
        MineLevelStore s = mem();
        s.anchor(A, 4);
        s.begin(B);
        MineLevelTracker.arrive(s, B, true, D, true, Portal.LADDER);
        s.relate(D, A, 0);
        assertEquals(4, s.level(D));
        assertEquals(3, s.level(B));
    }

    @Test
    void setting_a_level_by_hand_wins_over_the_group() {
        MineLevelStore s = mem();
        MineLevelTracker.arrive(s, SURF, false, A, true, Portal.LADDER);
        s.relate(A, B, 1);
        s.anchor(B, 5);
        assertEquals(5, s.level(B));
        assertEquals(4, s.level(A));
    }

    @Test
    void levels_survive_a_restart(@TempDir Path dir) {
        String path = dir.resolve("mine_levels.nurgling.json").toString();
        MineLevelStore s = new MineLevelStore(path, Runnable::run);
        MineLevelTracker.arrive(s, SURF, false, A, true, Portal.LADDER);
        MineLevelTracker.arrive(s, A, true, B, true, Portal.LADDER);
        s.begin(C);
        MineLevelStore again = new MineLevelStore(path, Runnable::run);
        assertEquals(1, again.level(A));
        assertEquals(2, again.level(B));
        assertTrue(again.has(C));
        assertNull(again.level(C));
    }

    @Test
    void two_clients_on_one_file_keep_each_others_grids(@TempDir Path dir) {
        String path = dir.resolve("mine_levels.nurgling.json").toString();
        MineLevelStore one = new MineLevelStore(path, Runnable::run);
        MineLevelStore two = new MineLevelStore(path, Runnable::run);
        one.anchor(A, 2);
        two.anchor(B, 6);
        MineLevelStore three = new MineLevelStore(path, Runnable::run);
        assertEquals(2, three.level(A));
        assertEquals(6, three.level(B));
    }

    @Test
    void portal_and_tile_names() {
        assertEquals(Portal.LADDER, MineLevelTracker.portal("gfx/terobjs/ladder"));
        assertEquals(Portal.MINEHOLE, MineLevelTracker.portal("gfx/terobjs/minehole"));
        assertEquals(Portal.CAVE_SURFACE, MineLevelTracker.portal("gfx/tiles/ridges/cavein-n"));
        assertEquals(Portal.CAVE_MINE, MineLevelTracker.portal("gfx/tiles/ridges/caveout-w"));
        assertEquals(Portal.NONE, MineLevelTracker.portal("gfx/terobjs/minecrack"));
        assertTrue(MineLevelTracker.isMineTile("gfx/tiles/rocks/basalt"));
        assertTrue(MineLevelTracker.isMineTile("gfx/tiles/cave"));
        assertTrue(MineLevelTracker.isMineTile("gfx/tiles/mine"));
        assertFalse(MineLevelTracker.isMineTile("gfx/tiles/paving/slag"));
    }
}

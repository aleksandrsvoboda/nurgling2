package nurgling.minelevel;

import haven.Coord;
import haven.Coord2d;
import nurgling.minelevel.MineLevelTracker.Portal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class LevelLinksTest {
    private static final long SURF = 100, A = 1, B = 2;
    private static final long SEG_S = 10, SEG_1 = 11, SEG_2 = 12;

    private static MineLevelStore mem() {
        return new MineLevelStore(null, Runnable::run);
    }

    @Test
    void same_spot_inside_the_grid_lines_up_with_no_shift() {
        assertEquals(Coord.of(0, 0), LevelLinks.shift(22.3, 84.1, 22.8, 84.0, 100, 3));
    }

    @Test
    void a_ladder_just_over_a_grid_border_shifts_by_one_grid() {
        assertEquals(Coord.of(1, 0), LevelLinks.shift(99.6, 50, 0.2, 50, 100, 3));
        assertEquals(Coord.of(0, -1), LevelLinks.shift(40, 0.3, 40, 99.5, 100, 3));
    }

    @Test
    void two_different_spots_do_not_line_up() {
        assertNull(LevelLinks.shift(30, 30, 60, 60, 100, 3));
    }

    @Test
    void which_way_a_trip_went() {
        assertEquals(1, MineLevelTracker.vertical(false, true, Portal.NONE));
        assertEquals(1, MineLevelTracker.vertical(true, true, Portal.LADDER));
        assertEquals(-1, MineLevelTracker.vertical(true, true, Portal.MINEHOLE));
        assertEquals(-1, MineLevelTracker.vertical(true, false, Portal.MINEHOLE));
        assertEquals(-1, MineLevelTracker.vertical(true, false, Portal.CAVE_SURFACE));
        assertEquals(0, MineLevelTracker.vertical(true, false, Portal.NONE));
        assertEquals(0, MineLevelTracker.vertical(true, true, Portal.NONE));
        assertEquals(0, MineLevelTracker.vertical(false, false, Portal.NONE));
    }

    @Test
    void trips_record_the_upper_and_lower_grid() {
        MineLevelStore s = mem();
        MineLevelTracker.link(s, SURF, Coord2d.of(22.3, 84.1), false, A, Coord2d.of(22.8, 84.0), true, Portal.LADDER);
        MineLevelTracker.link(s, B, Coord2d.of(5, 5), true, A, Coord2d.of(5.4, 5), true, Portal.MINEHOLE);
        MineLevelTracker.link(s, A, Coord2d.of(5, 5), true, SURF, Coord2d.of(70, 70), false, Portal.MINEHOLE);
        List<MineLevelStore.Link> links = s.links();
        assertEquals(2, links.size());
        assertTrue(links.stream().anyMatch(l -> l.upper == SURF && l.lower == A));
        assertTrue(links.stream().anyMatch(l -> l.upper == A && l.lower == B));
    }

    private static LevelLinks.Edge edge(long up, long low, long upSeg, Coord upSc, long lowSeg, Coord lowSc, Integer upLvl, Integer lowLvl) {
        return new LevelLinks.Edge(new MineLevelStore.Link(up, low, 0, 0), upLvl, lowLvl, upSeg, upSc, lowSeg, lowSc);
    }

    @Test
    void segments_line_up_across_two_levels() {
        List<LevelLinks.Edge> edges = Arrays.asList(
            edge(SURF, A, SEG_S, Coord.of(12, 7), SEG_1, Coord.of(-3, 40), 0, 1),
            edge(A, B, SEG_1, Coord.of(5, 5), SEG_2, Coord.of(100, 100), 1, null));
        Map<Long, LevelLinks.Node> from = LevelLinks.compute(SEG_S, edges);
        assertEquals(3, from.size());
        assertEquals(Coord.of(15, -33), from.get(SEG_1).delta);
        assertEquals(Coord.of(-80, -128), from.get(SEG_2).delta);
        assertEquals(0, from.get(SEG_S).level);
        assertEquals(1, from.get(SEG_1).level);
        assertEquals(2, from.get(SEG_2).level);
        assertEquals(2, from.get(SEG_2).depth);

        /* Seen from level 2: the surface is two levels up, shifted the other way. */
        Map<Long, LevelLinks.Node> back = LevelLinks.compute(SEG_2, edges);
        assertEquals(Coord.of(80, 128), back.get(SEG_S).delta);
        assertEquals(-2, back.get(SEG_S).depth);
        assertEquals(0, back.get(SEG_S).level);
    }

    @Test
    void a_group_with_no_known_level_still_lines_up() {
        List<LevelLinks.Edge> edges = Arrays.asList(edge(A, B, SEG_1, Coord.of(0, 0), SEG_2, Coord.of(4, 4), null, null));
        Map<Long, LevelLinks.Node> from = LevelLinks.compute(SEG_1, edges);
        assertEquals(Coord.of(-4, -4), from.get(SEG_2).delta);
        assertNull(from.get(SEG_2).level);
    }

    @Test
    void links_survive_a_restart_and_two_clients_keep_each_others(@TempDir Path dir) {
        String path = dir.resolve("mine_levels.nurgling.json").toString();
        MineLevelStore one = new MineLevelStore(path, Runnable::run);
        MineLevelStore two = new MineLevelStore(path, Runnable::run);
        one.link(SURF, A, 0, 0);
        two.link(A, B, 1, 0);
        MineLevelStore three = new MineLevelStore(path, Runnable::run);
        List<MineLevelStore.Link> links = three.links();
        assertEquals(2, links.size());
        assertTrue(links.stream().anyMatch(l -> l.upper == A && l.lower == B && l.sx == 1 && l.sy == 0));
    }
}

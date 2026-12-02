package nurgling.planning.walls;

import haven.Coord;
import haven.Coord2d;
import nurgling.planning.walls.WallKinds.Piece;
import nurgling.planning.walls.WallTopology.Part;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class WallTopologyTest
{
    private static final WallKinds.Kind PAL = WallKinds.kindOf("gfx/terobjs/arch/palisadecp");
    private static final WallKinds.Kind BRICK = WallKinds.kindOf("gfx/terobjs/arch/brickwallcp");

    private static Part post(int x, int y, boolean built)
    {
        return new Part(Piece.POST, WallTopology.centre(Coord.of(x, y)), 0, built, "p" + x + "," + y);
    }

    private static Part seg(int x, int y, boolean built)
    {
        return new Part(Piece.SEG, WallTopology.centre(Coord.of(x, y)), 0, built, "s" + x + "," + y);
    }

    /** A gate across tiles (x0..x0+w-1, y) on an east-west run, centred on the gap. */
    private static Part gateEW(int x0, int y, int w, boolean built)
    {
        Coord2d c = WallTopology.centre(Coord.of(x0, y)).add((w - 1) * WallTopology.TILE / 2, 0);
        return new Part(w == 3 ? Piece.BIGGATE : Piece.GATE, c, Math.PI / 2, built, "g" + x0);
    }

    /** Posts at the corners of [0..n]², segments between, optionally a gate on the top edge. */
    private static List<Part> square(int n, boolean gate)
    {
        List<Part> out = new ArrayList<>();
        out.add(post(0, 0, false));
        out.add(post(n, 0, false));
        out.add(post(n, n, false));
        out.add(post(0, n, false));
        for (int i = 1; i < n; i++)
        {
            out.add(seg(0, i, false));
            out.add(seg(n, i, false));
            out.add(seg(i, n, false));
        }
        if (gate)
        {
            out.add(post(2, 0, false));
            out.add(post(5, 0, false));
            out.add(seg(1, 0, false));
            out.add(gateEW(3, 0, 2, false));
            for (int i = 6; i < n; i++) out.add(seg(i, 0, false));
        } else
        {
            for (int i = 1; i < n; i++) out.add(seg(i, 0, false));
        }
        return out;
    }

    @Test
    void squareMakesFourRunsInOneComponent()
    {
        WallTopology t = new WallTopology(PAL, square(6, false));
        assertEquals(4, t.runs.size());
        assertEquals(1, t.components.size());
        assertTrue(t.runs.stream().allMatch(r -> r.problem == null && r.type == WallTopology.RunType.WALL));
        assertTrue(t.stray.isEmpty());
        assertEquals(1, t.firstPostsNeeded());
    }

    @Test
    void gateBetweenPostsIsAGateRun()
    {
        WallTopology t = new WallTopology(PAL, square(9, true));
        WallTopology.Run gate = t.runs.stream().filter(r -> r.type == WallTopology.RunType.GATE).findFirst().orElseThrow();
        assertEquals(Coord.of(2, 0), gate.a);
        assertEquals(Coord.of(5, 0), gate.b);
        assertEquals(3, gate.len);
        assertNull(gate.problem);
        assertEquals(6, t.runs.size());
    }

    @Test
    void costCountsOneFirstPost()
    {
        WallTopology t = new WallTopology(PAL, square(4, false));
        // 4 posts (one first) + 12 segments
        Map<String, Integer> cost = t.remainingCost();
        assertEquals(100 + 3 * 30 + 12 * 3, cost.get("Block of Wood"));
        assertEquals(10, cost.get("Leather"));
    }

    @Test
    void firstStepIsASeedThenGrowsFromTheBuiltPost()
    {
        List<Part> parts = new ArrayList<>(square(4, false));
        WallTopology t = new WallTopology(PAL, parts);
        WallTopology.Step s = t.next(Coord.of(-3, -3), Set.of());
        assertTrue(s.isSeed());
        assertEquals(Coord.of(0, 0), s.seedPost);

        parts.add(post(0, 0, true));
        t = new WallTopology(PAL, parts);
        s = t.next(Coord.of(-3, -3), Set.of());
        assertFalse(s.isSeed());
        assertEquals(Coord.of(0, 0), s.from);
        assertEquals(0, t.firstPostsNeeded());
    }

    @Test
    void closingRunComesAfterGrowingRuns()
    {
        List<Part> parts = new ArrayList<>(square(4, false));
        parts.add(post(0, 0, true));
        parts.add(post(4, 0, true));
        parts.add(post(4, 4, true));
        parts.add(post(0, 4, true));
        for (int i = 1; i < 4; i++)
        {
            parts.add(seg(i, 0, true));
            parts.add(seg(4, i, true));
            parts.add(seg(i, 4, true));
        }
        WallTopology t = new WallTopology(PAL, parts);
        WallTopology.Step s = t.next(Coord.of(0, 0), Set.of());
        assertNotNull(s);
        assertTrue(s.run.aBuilt && s.run.bBuilt);
        assertEquals(Coord.of(0, 1), s.from.add(s.step()));
        // the one open side done too: nothing left
        for (int i = 1; i < 4; i++) parts.add(seg(0, i, true));
        assertNull(new WallTopology(PAL, parts).next(Coord.z, Set.of()));
    }

    @Test
    void attachingToAStandingWallNeedsNoFirstPost()
    {
        List<Part> parts = new ArrayList<>();
        parts.add(post(0, 0, true));
        parts.add(post(5, 0, false));
        for (int i = 1; i < 5; i++) parts.add(seg(i, 0, false));
        WallTopology t = new WallTopology(PAL, parts);
        assertEquals(0, t.firstPostsNeeded());
        assertEquals(30 + 4 * 3, t.remainingCost().get("Block of Wood"));
    }

    @Test
    void danglingSegmentsAreStray()
    {
        List<Part> parts = new ArrayList<>();
        parts.add(post(0, 0, false));
        parts.add(seg(1, 0, false));
        parts.add(seg(2, 0, false));
        WallTopology t = new WallTopology(PAL, parts);
        assertTrue(t.runs.isEmpty());
        assertEquals(2, t.stray.size());
    }

    @Test
    void gateNotFillingTheGapIsAProblem()
    {
        List<Part> parts = new ArrayList<>();
        parts.add(post(0, 0, false));
        parts.add(post(4, 0, false));
        parts.add(seg(1, 0, false));
        parts.add(gateEW(2, 0, 2, false));
        WallTopology t = new WallTopology(PAL, parts);
        assertEquals(1, t.runs.size());
        assertNotNull(t.runs.get(0).problem);
        WallTopology.Step s = t.next(Coord.z, Set.of());
        assertTrue(s == null || s.isSeed());
    }

    @Test
    void brickWallHasNoBigGate()
    {
        List<Part> parts = new ArrayList<>();
        parts.add(post(0, 0, false));
        parts.add(post(4, 0, false));
        parts.add(gateEW(1, 0, 3, false));
        WallTopology t = new WallTopology(BRICK, parts);
        assertNotNull(t.runs.get(0).problem);
    }

    @Test
    void standingPieceWinsAndMarksGhostsDone()
    {
        Part ghost = seg(1, 0, false);
        List<Part> parts = List.of(post(0, 0, true), ghost, seg(1, 0, true), post(2, 0, true));
        WallTopology t = new WallTopology(PAL, parts);
        assertTrue(t.isDone(ghost));
        assertTrue(t.runs.get(0).done());
    }

    @Test
    void segmentAngleFollowsTheRun()
    {
        WallTopology.Run r = new WallTopology(PAL, List.of(post(0, 0, false), post(0, 3, false), seg(0, 1, false), seg(0, 2, false))).runs.get(0);
        assertEquals(Coord.of(0, 1), r.dir);
        Coord2d axis = WallTopology.runAxis(r.angle());
        assertEquals(0, axis.x, 1e-9);
        assertEquals(1, Math.abs(axis.y), 1e-9);
    }

    @Test
    void gatePlannedOverStandingSegmentsIsNotDone()
    {
        Part gate = gateEW(1, 0, 2, false);
        List<Part> parts = List.of(post(0, 0, true), seg(1, 0, true), seg(2, 0, true), post(3, 0, true), gate);
        WallTopology t = new WallTopology(PAL, parts);
        assertFalse(t.isDone(gate));
        assertTrue(t.isCovered(gate));
    }

    @Test
    void segmentUnderASplitPostCountsAsDone()
    {
        Part ghost = seg(3, 0, false);
        WallTopology t = new WallTopology(PAL, List.of(post(0, 0, true), ghost, post(3, 0, true)));
        assertTrue(t.isDone(ghost));
    }
}

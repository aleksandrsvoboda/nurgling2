package nurgling.planning.walls;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The game's wall kinds: palisade, brick wall and the two fences. A wall is a chain of 1-tile pieces
 * (cornerposts, segments, gates) laid on the tile grid along N/S/E/W. The Build button only places a
 * kind's first cornerpost; every further piece is placed from a standing cornerpost.
 * <p>
 * Costs are the wiki's (ringofbrodgar, 2026-12); null where the wiki gives none. They are only
 * estimates: the builder reads the real numbers from each construction window.
 */
public final class WallKinds
{
    /** What one wall tile is. */
    public enum Piece { POST, SEG, GATE, BIGGATE }

    public static final class Kind
    {
        public final String id;
        /** The Build menu name, also the wiki's. */
        public final String name;
        public final String post, seg, gate;
        /** The 3-wide gate's resource; null when the kind has none (brick wall). */
        public final String bigGate;
        /** Palisades and brick walls can't stand within 6 tiles of water. */
        public final boolean keepsFromWater;
        public final Map<String, Integer> firstPostCost, postCost, segCost, gateCost, bigGateCost;

        Kind(String id, String name, boolean big, boolean keepsFromWater, Map<String, Integer> firstPostCost,
             Map<String, Integer> postCost, Map<String, Integer> segCost, Map<String, Integer> gateCost,
             Map<String, Integer> bigGateCost)
        {
            this.id = id;
            this.name = name;
            this.post = "gfx/terobjs/arch/" + id + "cp";
            this.seg = "gfx/terobjs/arch/" + id + "seg";
            this.gate = "gfx/terobjs/arch/" + id + "gate";
            this.bigGate = big ? "gfx/terobjs/arch/" + id + "biggate" : null;
            this.keepsFromWater = keepsFromWater;
            this.firstPostCost = firstPostCost;
            this.postCost = postCost;
            this.segCost = segCost;
            this.gateCost = gateCost;
            this.bigGateCost = bigGateCost;
        }

        public String resOf(Piece p)
        {
            switch (p)
            {
                case POST: return post;
                case SEG: return seg;
                case GATE: return gate;
                default: return bigGate;
            }
        }

        /** "Palisade segment": English, like the game's building names. */
        public String pieceName(Piece p)
        {
            switch (p)
            {
                case POST: return name + " cornerpost";
                case SEG: return name + " segment";
                case GATE: return name + " gate";
                default: return name + " big gate";
            }
        }

        /** Gate widths this kind can build: 2, and 3 when it has a big gate. */
        public boolean hasWidth(int gap)
        {
            return gap == 2 || (gap == 3 && bigGate != null);
        }

        /** Estimated cost of one piece, or null when unknown. */
        public Map<String, Integer> costOf(Piece p)
        {
            switch (p)
            {
                case POST: return postCost;
                case SEG: return segCost;
                case GATE: return gateCost;
                default: return bigGateCost;
            }
        }
    }

    private static final List<Kind> kinds = new ArrayList<>();

    static
    {
        kinds.add(new Kind("palisade", "Palisade", true, true,
                m("Block of Wood", 100, "Leather", 10, "Bone Glue", 2, "Rope", 5),
                m("Block of Wood", 30), m("Block of Wood", 3), m("Block of Wood", 30), m("Block of Wood", 45)));
        kinds.add(new Kind("brickwall", "Brickwall", false, true,
                m("Brick", 250, "Stone", 50, "Bar of Wrought Iron", 10),
                m("Brick", 40, "Stone", 10, "Bar of Wrought Iron", 5), m("Brick", 8, "Stone", 2),
                m("Brick", 50, "Stone", 25, "Bar of Steel", 5), null));
        kinds.add(new Kind("pole", "Roundpole Fence", true, false,
                m("Branch", 10), m("Branch", 5), m("Branch", 1), m("Branch", 5), m("Branch", 10)));
        kinds.add(new Kind("drystonewall", "Dry Stone Fence", true, false, null, null, null, null, null));
    }

    private WallKinds() {}

    private static Map<String, Integer> m(Object... kv)
    {
        Map<String, Integer> out = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2)
            out.put((String) kv[i], (Integer) kv[i + 1]);
        return Collections.unmodifiableMap(out);
    }

    public static List<Kind> all()
    {
        return Collections.unmodifiableList(kinds);
    }

    /** The kind a wall piece resource belongs to, or null when it is no wall piece. */
    public static Kind kindOf(String res)
    {
        if (res == null) return null;
        for (Kind k : kinds)
            if (res.equals(k.post) || res.equals(k.seg) || res.equals(k.gate) || res.equals(k.bigGate))
                return k;
        return null;
    }

    /** The piece a wall resource is, or null when it is no wall piece. */
    public static Piece pieceOf(String res)
    {
        Kind k = kindOf(res);
        if (k == null) return null;
        if (res.equals(k.post)) return Piece.POST;
        if (res.equals(k.seg)) return Piece.SEG;
        if (res.equals(k.gate)) return Piece.GATE;
        return Piece.BIGGATE;
    }

    /** The kind whose first cornerpost this is (what its Build button places), or null. */
    public static Kind byPost(String res)
    {
        Kind k = kindOf(res);
        return (k != null && res.equals(k.post)) ? k : null;
    }

    public static boolean isWall(String res)
    {
        return kindOf(res) != null;
    }

    /** Tiles a gate piece spans: 2, or 3 for a big gate. */
    public static int gateWidth(Piece p)
    {
        return (p == Piece.BIGGATE) ? 3 : 2;
    }
}

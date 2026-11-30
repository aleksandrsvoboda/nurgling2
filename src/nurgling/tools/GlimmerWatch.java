package nurgling.tools;

import haven.Coord;
import haven.Coord2d;
import haven.Gob;
import haven.MCache;
import haven.MiniMap;
import nurgling.LabeledMarkService;
import nurgling.NGameUI;
import nurgling.widgets.LabeledMinimapMark;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.util.Collection;
import java.util.Locale;

/**
 * Marks the map when the server says "Something glimmers in the vein.": mining has passed
 * ore that is not uncovered yet. Every notice goes through {@link #onNotice}, so all mining
 * bots and hand mining are covered without each bot watching for it.
 *
 * The mark goes on the tile a bot last asked to mine (see {@link #minedAt}) when that is
 * recent and next to the player; otherwise on the tile the player faces, which is the wall
 * being mined by hand.
 */
public class GlimmerWatch {
    /** The mark's resource type in {@link LabeledMarkService}; also what ProspectKind keys on. */
    public static final String TYPE = "Glimmer";
    /** Lowercase; matched as a substring so punctuation or capitals do not matter. */
    static final String NOTICE = "glimmers in the vein";
    /** A glimmer mark already this close (in tiles) means the same spot. */
    static final int SAME_SPOT_TILES = 5;
    /** A bot's mine target older than this is not what the notice is about. */
    static final long TARGET_MAX_AGE_MS = 20_000;
    /** A bot's mine target further than this from the player is not the wall being mined. */
    static final double TARGET_MAX_DIST = 3 * MCache.tilesz.x;

    private static final BufferedImage ICON = drawIcon();
    static {
        // Before any saved file is loaded, so the saved copy of an older icon never wins.
        LabeledMinimapMark.registerIcon(TYPE, ICON);
    }

    private final NGameUI gui;
    private volatile Coord2d target;
    private volatile long targetAt;

    public GlimmerWatch(NGameUI gui) {
        this.gui = gui;
    }

    /** A bot told the server to mine at {@code pos} (world coordinates). Any thread. */
    public void minedAt(Coord2d pos) {
        if (pos == null) {
            return;
        }
        target = pos;
        targetAt = System.currentTimeMillis();
    }

    /** Every server notice, on the UI thread. */
    public void onNotice(String text) {
        if (!isGlimmer(text)) {
            return;
        }
        Gob player = gui.map == null ? null : gui.map.player();
        LabeledMarkService marks = gui.labeledMarkService;
        MiniMap.Location loc = (gui.mmap == null) ? null : gui.mmap.sessloc;
        if (player == null || marks == null || loc == null) {
            System.out.println("[Glimmer] notice seen, but no player/map to mark it on");
            return;
        }
        Coord2d botTarget = target;
        long age = System.currentTimeMillis() - targetAt;
        Coord2d spot = chooseSpot(botTarget, age, player.rc, player.a);
        boolean fromBot = spot == botTarget;
        long seg = loc.seg.id;
        Coord tc = spot.floor(MCache.tilesz).add(loc.tc);
        if (hasGlimmerNear(marks.getMarksForSegment(seg), seg, tc)) {
            System.out.println("[Glimmer] seg " + seg + " tile " + tc + ": already marked nearby");
            return;
        }
        marks.addMinedMark("", TYPE, 0, seg, tc, ICON, SAME_SPOT_TILES);
        System.out.println("[Glimmer] marked seg " + seg + " tile " + tc
                + (fromBot ? " (bot target)" : " (facing)"));
    }

    static boolean isGlimmer(String text) {
        return text != null && text.toLowerCase(Locale.ROOT).contains(NOTICE);
    }

    /**
     * The bot's target when it is fresh and next to the player (the same object is returned,
     * so callers can tell); otherwise one tile along the player's facing.
     */
    static Coord2d chooseSpot(Coord2d botTarget, long targetAgeMs, Coord2d playerRc, double playerA) {
        if (botTarget != null && targetAgeMs >= 0 && targetAgeMs <= TARGET_MAX_AGE_MS
                && botTarget.dist(playerRc) <= TARGET_MAX_DIST) {
            return botTarget;
        }
        return new Coord2d(playerRc.x + Math.cos(playerA) * MCache.tilesz.x,
                playerRc.y + Math.sin(playerA) * MCache.tilesz.y);
    }

    static boolean hasGlimmerNear(Collection<LabeledMinimapMark> marks, long seg, Coord tc) {
        for (LabeledMinimapMark mark : marks) {
            if (TYPE.equals(mark.resourceType) && mark.isNear(seg, tc, SAME_SPOT_TILES)) {
                return true;
            }
        }
        return false;
    }

    /** Grey rock chunk with a gold four-point glint, drawn on a 32-unit grid at 2x. */
    private static BufferedImage drawIcon() {
        BufferedImage img = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g.scale(2, 2);

            Path2D rock = poly(4, 22, 7, 12, 15, 7, 25, 9, 29, 18, 25, 27, 12, 28);
            g.setColor(new Color(0x7d7873));
            g.fill(rock);
            g.setColor(new Color(0x9a958f));
            g.fill(poly(7, 12, 15, 7, 25, 9, 18, 13));
            g.setColor(new Color(0x2a2826));
            g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(rock);

            Path2D glint = poly(18, 9, 19.6, 15.4, 26, 17, 19.6, 18.6, 18, 25, 16.4, 18.6, 10, 17, 16.4, 15.4);
            g.setColor(new Color(0xffd54a));
            g.fill(glint);
            g.setColor(new Color(0x7a5a00));
            g.setStroke(new BasicStroke(0.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(glint);
            g.setColor(new Color(0xfff8d0));
            g.fill(new Ellipse2D.Double(18 - 1.6, 17 - 1.6, 3.2, 3.2));
        } finally {
            g.dispose();
        }
        return img;
    }

    private static Path2D poly(double... xy) {
        Path2D p = new Path2D.Double();
        p.moveTo(xy[0], xy[1]);
        for (int i = 2; i < xy.length; i += 2) {
            p.lineTo(xy[i], xy[i + 1]);
        }
        p.closePath();
        return p;
    }
}

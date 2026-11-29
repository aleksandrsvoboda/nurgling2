package nurgling.minelevel;

import haven.*;
import nurgling.i18n.L10n;

import java.awt.Color;
import java.awt.Font;

/** The mine level label drawn in the top right corner of a map view. */
public class MineLevelBadge {
    private static final Color EXACT = new Color(240, 214, 138);
    private static final Color VAGUE = new Color(204, 204, 204);
    private static final Color BG = new Color(0, 0, 0, 176);
    private static final Color EDGE = new Color(184, 150, 62);
    /* Made on first use: haven.Text needs NConfig to be up. */
    private static Text.Foundry font;

    private String text = null;
    private Text rendered = null;
    /** Where it was last drawn, in the map's coordinates; null when it was not. */
    public Area area = null;

    /** The badge text for the character's own status, or null for no badge. */
    public static String label(MineLevelTracker.Status s) {
        if(s == null)
            return(null);
        if(s.exact)
            return(L10n.get("minelevel.badge", s.level));
        if(s.level > 1)
            return(L10n.get("minelevel.badge_min", s.level));
        return(L10n.get("minelevel.badge_unknown"));
    }

    private static Text.Foundry font() {
        if(font == null)
            font = new Text.Foundry(Text.sans.deriveFont(Font.BOLD), UI.scale(11)).aa(true);
        return(font);
    }

    /** Draws the badge with its right edge at {@code at.x} and its middle at {@code at.y}. */
    public void draw(GOut g, Coord at, MineLevelTracker.Status s) {
        String label = label(s);
        boolean exact = (s != null) && s.exact;
        if(label == null) {
            area = null;
            return;
        }
        if(!label.equals(text)) {
            text = label;
            rendered = font().render(label, exact ? EXACT : VAGUE);
        }
        Coord pad = UI.scale(6, 2);
        Coord bsz = rendered.sz().add(pad.mul(2));
        Coord ul = Coord.of(Math.max(at.x - bsz.x, 0), Math.max(at.y - bsz.y / 2, 0));
        g.chcolor(BG);
        g.frect(ul, bsz);
        g.chcolor(exact ? EDGE : Color.GRAY);
        g.rect(ul, bsz);
        g.chcolor();
        g.image(rendered.tex(), ul.add(pad));
        area = Area.sized(ul, bsz);
    }
}

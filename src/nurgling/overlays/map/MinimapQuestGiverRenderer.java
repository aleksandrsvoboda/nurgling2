package nurgling.overlays.map;

import haven.*;
import nurgling.NConfig;
import nurgling.NGameUI;
import nurgling.NStyle;
import nurgling.i18n.L10n;
import nurgling.widgets.NQuestInfo;
import nurgling.widgets.quest.GiverState;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.util.*;

/**
 * Quest status on quest giver map markers: one ring in the colour of the most urgent thing at
 * the giver (hand in, something to do there, a quest in progress), the matching verb icons as
 * badges, and a tooltip listing it all. Givers with nothing for the player can be dimmed.
 *
 * Runs on the render thread; reads {@link NQuestInfo#giverStates}, which the quest tracker
 * replaces whole on each rebuild.
 */
public final class MinimapQuestGiverRenderer {
    private static final Color HAND_IN = new Color(251, 191, 36);
    private static final Color ERRAND = new Color(56, 189, 248);
    private static final Color TRACK = new Color(0, 0, 0, 110);
    private static final int DIM_ALPHA = 110;
    /** Past this many map tiles per pixel only the ring is drawn; badges would just be noise. */
    private static final float BADGE_MAX_SCALE = 4f;
    private static final int MAX_BADGES = 3;
    private static final int SEGMENTS = 32;

    private static final Map<String, String> BADGE_RES = new HashMap<>();
    static {
        BADGE_RES.put(GiverState.HAND_IN_TAG, "nurgling/hud/quest/qcompleted");
        BADGE_RES.put("bring", "nurgling/hud/quest/qbring");
        BADGE_RES.put("greet", "nurgling/hud/quest/qgreet");
        BADGE_RES.put("wave", "nurgling/hud/quest/qwave");
        BADGE_RES.put("laugh", "nurgling/hud/quest/qlol");
        BADGE_RES.put("rage", "nurgling/hud/quest/qrage");
    }
    private static final Map<String, Tex> badges = new HashMap<>();
    private static final Map<Integer, Tex> more = new HashMap<>();

    private MinimapQuestGiverRenderer() {
    }

    /**
     * The giver states of the session this map belongs to, or null when the feature is off.
     * Not {@code NUtils.getGameUI()}: that is whichever session is on screen.
     */
    public static Map<String, GiverState> states(Widget map) {
        if(!Boolean.TRUE.equals(NConfig.get(NConfig.Key.questGiverMapStatus)))
            return null;
        NGameUI gui = map.getparent(NGameUI.class);
        if(gui == null && map.ui != null && map.ui.gui instanceof NGameUI)
            gui = (NGameUI) map.ui.gui;
        if(gui == null || gui.questinfo == null)
            return null;
        return gui.questinfo.giverStates;
    }

    /**
     * Whether to draw this giver's marker faded. Only while some giver has something going on:
     * with an empty quest log, fading every giver would just make the map darker.
     */
    public static boolean dim(Map<String, GiverState> states, String name) {
        if(states == null || states.isEmpty())
            return false;
        if(!Boolean.TRUE.equals(NConfig.get(NConfig.Key.questGiverMapDim)))
            return false;
        GiverState st = (name == null) ? null : states.get(name);
        return st == null || st.level() == GiverState.Level.NONE;
    }

    public static void beginDim(GOut g) {
        g.chcolor(255, 255, 255, DIM_ALPHA);
    }

    public static void endDim(GOut g) {
        g.chcolor();
    }

    /** Draw the ring and badges around a giver marker centred at {@code c}. */
    public static void draw(GOut g, Coord c, GiverState st, float scale) {
        GiverState.Level lvl = st.level();
        if(lvl == GiverState.Level.NONE)
            return;
        int r = UI.scale(13);
        double w = UI.scale(2.5);
        switch(lvl) {
            case HAND_IN: {
                // Slow pulse, so the one place with a reward catches the eye.
                double t = (System.currentTimeMillis() % 1600) / 1600.0;
                int a = (int) (150 + 105 * (0.5 + 0.5 * Math.cos(t * 2 * Math.PI)));
                g.chcolor(HAND_IN.getRed(), HAND_IN.getGreen(), HAND_IN.getBlue(), a);
                arc(g, c, r, 1.0, w + UI.scale(0.5));
                break;
            }
            case ERRAND:
                g.chcolor(ERRAND);
                arc(g, c, r, 1.0, w);
                break;
            case PROGRESS:
                g.chcolor(TRACK);
                arc(g, c, r, 1.0, w);
                g.chcolor(NStyle.questGiver);
                arc(g, c, r, st.progress(), w);
                break;
            default:
                break;
        }
        g.chcolor();
        if(scale <= BADGE_MAX_SCALE)
            drawBadges(g, c, r, st.badges());
    }

    /** A clockwise arc from 12 o'clock covering {@code frac} of the circle. */
    private static void arc(GOut g, Coord c, int r, double frac, double w) {
        int n = (int) Math.ceil(SEGMENTS * Math.max(0, Math.min(1, frac)));
        if(n == 0)
            return;
        double end = 2 * Math.PI * Math.min(1, frac);
        Coord prev = pt(c, r, 0);
        for(int i = 1; i <= n; i++) {
            Coord next = pt(c, r, Math.min(end, 2 * Math.PI * i / SEGMENTS));
            g.line(prev, next, w);
            prev = next;
        }
    }

    private static Coord pt(Coord c, int r, double a) {
        return c.add((int) Math.round(Math.sin(a) * r), (int) Math.round(-Math.cos(a) * r));
    }

    private static void drawBadges(GOut g, Coord c, int r, List<String> tags) {
        if(tags.isEmpty())
            return;
        int bs = UI.scale(12);
        Coord bsz = new Coord(bs, bs);
        Coord p = c.add((int) (r * 0.7), (int) (-r * 0.7));
        int shown = 0;
        for(String tag : tags) {
            if(shown == MAX_BADGES)
                break;
            Tex t = badge(tag);
            if(t == null)
                continue;
            g.aimage(t, p, 0.5, 0.5, bsz);
            p = p.add(bs + UI.scale(1), 0);
            shown++;
        }
        int rest = tags.size() - shown;
        if(rest > 0)
            g.aimage(more(rest), p.sub(bs / 2, 0), 0, 0.5);
    }

    private static Tex badge(String tag) {
        if(tag == null)
            return null;
        synchronized(badges) {
            if(badges.containsKey(tag))
                return badges.get(tag);
            String res = BADGE_RES.get(tag);
            Tex t = (res == null) ? null : Resource.loadtex(res);
            badges.put(tag, t);
            return t;
        }
    }

    private static Tex more(int n) {
        synchronized(more) {
            return more.computeIfAbsent(n, k -> NStyle.meter.render("+" + k).tex());
        }
    }

    /** Tooltip for a giver marker: the name, then hand-ins, things to do there, and progress. */
    public static Tex tooltip(String name, GiverState st) {
        List<BufferedImage> lines = new ArrayList<>();
        lines.add(Text.render(name).img);
        for(GiverState.Own o : st.own) {
            if(o.ready)
                lines.add(Text.render(L10n.get("map.quest_giver_tip_hand_in", o.title), HAND_IN).img);
        }
        for(GiverState.Errand e : st.errands) {
            String s = e.cond.desc;
            if(e.forGiver != null && !e.forGiver.equals(name))
                s += "  " + L10n.get("map.quest_giver_tip_for", e.forGiver);
            lines.add(Text.render(s, ERRAND).img);
        }
        for(GiverState.Own o : st.own) {
            if(!o.ready)
                lines.add(Text.render(String.format("%s  %d/%d", o.title, o.done, o.total), NStyle.questGiver).img);
        }
        return new TexI(ItemInfo.catimgs(0, lines.toArray(new BufferedImage[0])));
    }
}

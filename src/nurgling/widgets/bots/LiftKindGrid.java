package nurgling.widgets.bots;

import haven.*;
import nurgling.NStyle;
import nurgling.i18n.L10n;
import nurgling.tools.LiftKinds;
import nurgling.tools.LiftSeen;

import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The Carrier window's icon buttons: one toggle per {@link LiftKinds} kind, in groups, plus a "Seen
 * lifted" group for objects the player has lifted that no kind covers. Left-click toggles a button,
 * "all" on a group header toggles the group, All/None at the top switch every button, and right-click
 * on a seen-lifted button forgets it.
 */
public class LiftKindGrid extends Widget {
    private static final int COLS = 8;
    private static final int PITCH = UI.scale(38);
    private static final int BOX = PITCH - UI.scale(2);
    private static final int ICON = BOX - UI.scale(6);
    private static final int HEAD = UI.scale(18);
    private static final Color CELL_BG = new Color(16, 24, 26);
    private static final Color CELL_ON = new Color(42, 42, 28);
    private static final Color FRAME = new Color(59, 71, 72);
    private static final Color HOVER = new Color(201, 212, 210);
    private static final Color HEAD_COL = new Color(201, 212, 210);
    private static final Color DIM_TEXT = new Color(143, 163, 164);

    private static final class Entry {
        final String id;
        final String label;
        /** Icon resources to try in order; the first one that loads is used. */
        final List<String> icons;
        Coord c = Coord.z;
        /** The first letters, drawn when no icon resource has an image: off and on. */
        Tex lettersOff, lettersOn;

        Tex letters(boolean on) {
            if (lettersOff == null) {
                String l = label.length() > 2 ? label.substring(0, 2) : label;
                lettersOff = Text.render(l, DIM_TEXT).tex();
                lettersOn = Text.render(l, NStyle.border).tex();
            }
            return on ? lettersOn : lettersOff;
        }

        Entry(String id, String label, List<String> icons) {
            this.id = id;
            this.label = label;
            this.icons = icons;
        }
    }

    private static final class Section {
        final Tex title;
        final List<Entry> entries;
        Coord at = Coord.z;
        Coord allAt = Coord.z;

        Section(String title, List<Entry> entries) {
            this.title = Text.render(title, HEAD_COL).tex();
            this.entries = entries;
        }
    }

    /** Built once per icon list, off the UI thread, and shared by every grid. Null result = no icon. */
    private static final Map<String, Defer.Future<TexI[]>> icons = new HashMap<>();

    private final List<Section> sections = new ArrayList<>();
    private final Set<String> picked = new LinkedHashSet<>();
    private final Runnable onChange;
    private final Tex head;
    private final Tex allTex;
    private final Tex noneTex;
    private final Tex sepTex;
    private Coord allAt = Coord.z;
    private Coord noneAt = Coord.z;
    private Coord hover;

    public LiftKindGrid(List<String> start, Runnable onChange) {
        super(Coord.z);
        this.onChange = onChange;
        head = Text.render(L10n.get("lift.what"), HEAD_COL).tex();
        allTex = Text.render(L10n.get("lift.all"), NStyle.border).tex();
        noneTex = Text.render(L10n.get("lift.none"), NStyle.border).tex();
        sepTex = Text.render(" · ", DIM_TEXT).tex();
        for (LiftKinds.Group g : LiftKinds.GROUPS) {
            List<Entry> es = new ArrayList<>();
            for (LiftKinds.Kind k : g.kinds)
                es.add(new Entry(k.id, k.label(), List.of(k.icon)));
            sections.add(new Section(g.title(), es));
        }
        List<Entry> seen = new ArrayList<>();
        for (String res : LiftSeen.names()) {
            String base = LiftKinds.baseName(res);
            seen.add(new Entry(LiftKinds.SEEN + res, LiftKinds.seenLabel(res),
                List.of("paginae/bld/" + base, "gfx/invobjs/" + base)));
        }
        if (!seen.isEmpty())
            sections.add(new Section(L10n.get("lift.group.seen"), seen));
        if (start != null) {
            for (String id : start)
                if (find(id) != null)
                    picked.add(id);
        }
        resize(layout());
    }

    /** The picked ids, in the order they were switched on. */
    public List<String> picked() {
        return new ArrayList<>(picked);
    }

    private Entry find(String id) {
        for (Section s : sections)
            for (Entry e : s.entries)
                if (e.id.equals(id))
                    return e;
        return null;
    }

    private Coord layout() {
        int w = COLS * PITCH;
        allAt = Coord.of(w - noneTex.sz().x - sepTex.sz().x - allTex.sz().x, 0);
        noneAt = Coord.of(w - noneTex.sz().x, 0);
        int y = HEAD;
        for (Section s : sections) {
            s.at = Coord.of(0, y + UI.scale(4));
            s.allAt = Coord.of(w - allTex.sz().x, s.at.y);
            y = s.at.y + HEAD;
            for (int i = 0; i < s.entries.size(); i++)
                s.entries.get(i).c = Coord.of((i % COLS) * PITCH, y + (i / COLS) * PITCH);
            y += ((s.entries.size() + COLS - 1) / COLS) * PITCH;
        }
        return Coord.of(w, y);
    }

    @Override
    public void draw(GOut g) {
        g.image(head, Coord.z);
        g.image(allTex, allAt);
        g.image(sepTex, allAt.add(allTex.sz().x, 0));
        g.image(noneTex, noneAt);
        Entry hov = hover == null ? null : entryAt(hover);
        Coord box = Coord.of(BOX, BOX);
        for (Section s : sections) {
            g.image(s.title, s.at);
            g.image(allTex, s.allAt);
            for (Entry e : s.entries) {
                boolean on = picked.contains(e.id);
                g.chcolor(on ? CELL_ON : CELL_BG);
                g.frect(e.c, box);
                g.chcolor();
                TexI[] tex = icon(e.icons);
                if (tex != null) {
                    TexI t = on ? tex[0] : tex[1];
                    g.image(t, e.c.add(box.sub(t.sz()).div(2)));
                } else if (iconMissing(e.icons)) {
                    Tex t = e.letters(on);
                    g.image(t, e.c.add(box.sub(t.sz()).div(2)));
                }
                g.chcolor(on ? NStyle.border : (e == hov ? HOVER : FRAME));
                g.frect(e.c, Coord.of(box.x, 1));
                g.frect(e.c.add(0, box.y - 1), Coord.of(box.x, 1));
                g.frect(e.c, Coord.of(1, box.y));
                g.frect(e.c.add(box.x - 1, 0), Coord.of(1, box.y));
                g.chcolor();
            }
        }
    }

    private Entry entryAt(Coord c) {
        for (Section s : sections)
            for (Entry e : s.entries)
                if (c.isect(e.c, Coord.of(BOX, BOX)))
                    return e;
        return null;
    }

    private Section sectionAllAt(Coord c) {
        for (Section s : sections)
            if (c.isect(s.allAt, allTex.sz()))
                return s;
        return null;
    }

    @Override
    public void mousemove(MouseMoveEvent ev) {
        hover = ev.c;
        super.mousemove(ev);
    }

    @Override
    public boolean mousedown(MouseDownEvent ev) {
        Entry e = entryAt(ev.c);
        if (e != null && ev.b == 1) {
            if (!picked.remove(e.id))
                picked.add(e.id);
            changed();
            return true;
        }
        if (e != null && ev.b == 3 && e.id.startsWith(LiftKinds.SEEN)) {
            forget(e);
            return true;
        }
        if (ev.b == 1) {
            Section s = sectionAllAt(ev.c);
            if (s != null) {
                boolean all = true;
                for (Entry x : s.entries)
                    all &= picked.contains(x.id);
                for (Entry x : s.entries) {
                    if (all)
                        picked.remove(x.id);
                    else
                        picked.add(x.id);
                }
                changed();
                return true;
            }
            if (ev.c.isect(allAt, allTex.sz())) {
                for (Section x : sections)
                    for (Entry y : x.entries)
                        picked.add(y.id);
                changed();
                return true;
            }
            if (ev.c.isect(noneAt, noneTex.sz())) {
                picked.clear();
                changed();
                return true;
            }
        }
        return super.mousedown(ev);
    }

    /** Drops a seen-lifted button for good. The grid keeps its size, so the window doesn't shift. */
    private void forget(Entry e) {
        LiftSeen.forget(e.id.substring(LiftKinds.SEEN.length()));
        picked.remove(e.id);
        for (Section s : sections)
            s.entries.remove(e);
        sections.removeIf(s -> s.entries.isEmpty());
        layout();
        changed();
    }

    private void changed() {
        if (onChange != null)
            onChange.run();
    }

    @Override
    public Object tooltip(Coord c, Widget prev) {
        Entry e = entryAt(c);
        if (e == null)
            return super.tooltip(c, prev);
        return e.id.startsWith(LiftKinds.SEEN) ? L10n.get("lift.seen_tip", e.label) : e.label;
    }

    private static String key(List<String> icons) {
        return String.join("|", icons);
    }

    /** {on, off} textures, or null while loading or when none of the resources has an image. */
    private static TexI[] icon(List<String> res) {
        Defer.Future<TexI[]> f;
        synchronized (icons) {
            f = icons.computeIfAbsent(key(res), k -> Defer.later(() -> build(res)));
        }
        try {
            return f.get();
        } catch (Loading | Defer.DeferredException e) {
            return null;
        }
    }

    private static boolean iconMissing(List<String> res) {
        Defer.Future<TexI[]> f;
        synchronized (icons) {
            f = icons.get(key(res));
        }
        if (f == null || !f.done())
            return false;
        try {
            return f.get() == null;
        } catch (Loading | Defer.DeferredException e) {
            return true;
        }
    }

    private static TexI[] build(List<String> res) {
        for (String name : res) {
            BufferedImage img;
            try {
                Resource.Image l = Resource.remote().loadwait(name).layer(Resource.imgc);
                img = l == null ? null : l.img;
            } catch (Resource.LoadException | Resource.BadResourceException e) {
                img = null;
            }
            if (img == null)
                continue;
            TexI on = new TexI(scaled(img, 1f, false));
            TexI off = new TexI(scaled(img, 0.6f, true));
            on.filter(haven.render.Texture.Filter.LINEAR);
            off.filter(haven.render.Texture.Filter.LINEAR);
            return new TexI[] {on, off};
        }
        return null;
    }

    /** The icon shrunk to the button, smoothly; the "off" version is faded and mostly grey. */
    private static BufferedImage scaled(BufferedImage src, float alpha, boolean grey) {
        double k = ICON / (double) Math.max(src.getWidth(), src.getHeight());
        int w = Math.max(1, (int) Math.round(src.getWidth() * k));
        int h = Math.max(1, (int) Math.round(src.getHeight() * k));
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, alpha));
            g.drawImage(src, 0, 0, w, h, null);
        } finally {
            g.dispose();
        }
        if (grey) {
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int p = out.getRGB(x, y);
                    int r = (p >> 16) & 0xff, gr = (p >> 8) & 0xff, b = p & 0xff;
                    int l = (r * 30 + gr * 59 + b * 11) / 100;
                    r = (r * 3 + l * 7) / 10;
                    gr = (gr * 3 + l * 7) / 10;
                    b = (b * 3 + l * 7) / 10;
                    out.setRGB(x, y, (p & 0xff000000) | (r << 16) | (gr << 8) | b);
                }
            }
        }
        return out;
    }
}

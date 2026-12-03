package nurgling.overlays;

import haven.Defer;
import haven.Loading;
import haven.Resource;
import haven.TexI;
import haven.UI;
import nurgling.tools.ItemIcons;
import nurgling.tools.ItemResources;
import org.json.JSONObject;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * The badges drawn above storage gobs: an item's sprite on a dark plate with an orange frame, in
 * a near and a far size, plus a "+N" chip on the near one when the container holds N other kinds.
 * Built once per item name and chip, off the UI thread, and shared by every gob that shows them.
 * Plain TexI only: a TexL drawn from 2D code throws while it is still being prepared.
 */
final class StorageIconBadges {
    static final class Badge {
        final TexI near;
        final TexI far;

        Badge(TexI near, TexI far) {
            this.near = near;
            this.far = far;
        }
    }

    private static final Color PLATE = new Color(28, 37, 38, 235);
    private static final Color FRAME = new Color(233, 156, 84);
    private static final Color CHIP_BG = new Color(40, 52, 54);
    private static final Color CHIP_EDGE = new Color(143, 163, 164);
    private static final Color CHIP_TEXT = new Color(227, 236, 236);
    /**
     * Items that share one sprite with others and are told apart by a small mark in the corner:
     * the three milks have only the one Milk sprite, so each gets its animal's map icon.
     */
    private static final Map<String, String> MARKS = Map.of(
        "cowsmilk", "gfx/kritter/cattle/icon-aurochs",
        "goatsmilk", "gfx/kritter/goat/icon",
        "sheepsmilk", "gfx/kritter/sheep/icon-mouflon");
    /** Chips above this read "+9". */
    private static final int MAX_CHIP = 9;

    private static final Map<String, Defer.Future<Badge>> badges = new HashMap<>();
    /** Names that had no icon when first asked for, logged once each. */
    private static final Set<String> missing = new HashSet<>();

    private StorageIconBadges() {
    }

    /** The badge for this item, or null while it is being built or when the item has no icon. */
    static Badge get(String name, int others) {
        int chip = Math.min(others, MAX_CHIP);
        String key = name + "|" + chip;
        Defer.Future<Badge> future;
        synchronized (badges) {
            future = badges.get(key);
            if (future == null) {
                JSONObject descriptor = ItemIcons.descriptor(null, name, false);
                // Until the offline catalogue has loaded, a name it holds can't be told from one it lacks.
                if (descriptor == null && !ItemIcons.ready())
                    return null;
                // Not remembered as missing: an item of that name seen later registers its sprite.
                if (descriptor == null) {
                    if (missing.add(name))
                        System.out.println("[StorageIcons] no icon for \"" + name + "\" yet");
                    return null;
                }
                String mark = MARKS.get(name.trim().toLowerCase(java.util.Locale.ROOT));
                badges.put(key, future = Defer.later(() -> build(descriptor, mark, chip)));
            }
        }
        try {
            return future.get();
        } catch (Loading | Defer.DeferredException e) {
            return null;
        }
    }

    private static Badge build(JSONObject descriptor, String markRes, int chip) {
        BufferedImage icon;
        try {
            icon = ItemResources.image(descriptor);
        } catch (Resource.LoadException | Resource.BadResourceException e) {
            return null;
        }
        if (icon == null)
            return null;
        BufferedImage mark = null;
        if (markRes != null) {
            try {
                mark = ItemResources.image(new JSONObject().put("static", markRes));
            } catch (Resource.LoadException | Resource.BadResourceException e) {
                System.out.println("[StorageIcons] no mark " + markRes + ": " + e.getMessage());
            }
        }
        TexI near = new TexI(compose(icon, mark, UI.scale(26), UI.scale(2), chip));
        TexI far = new TexI(compose(icon, mark, UI.scale(16), UI.scale(1), 0));
        near.filter(haven.render.Texture.Filter.LINEAR);
        far.filter(haven.render.Texture.Filter.LINEAR);
        return new Badge(near, far);
    }

    /** A plate of side `side` with the icon inside; with a chip, room is left around it so the plate stays centred. */
    private static BufferedImage compose(BufferedImage icon, BufferedImage mark, int side, int inset, int chip) {
        int pad = chip > 0 ? UI.scale(7) : 0;
        BufferedImage out = new BufferedImage(side + 2 * pad, side + 2 * pad, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            int x0 = pad, y0 = pad;
            int arc = Math.max(3, side / 5);
            g.setColor(PLATE);
            g.fillRoundRect(x0, y0, side - 1, side - 1, arc, arc);
            g.setColor(FRAME);
            g.setStroke(new BasicStroke(1f));
            g.drawRoundRect(x0, y0, side - 1, side - 1, arc, arc);

            int room = side - 2 * (inset + 1);
            double scale = room / (double) Math.max(icon.getWidth(), icon.getHeight());
            int w = Math.max(1, (int) Math.round(icon.getWidth() * scale));
            int h = Math.max(1, (int) Math.round(icon.getHeight() * scale));
            g.drawImage(icon, x0 + (side - w) / 2, y0 + (side - h) / 2, w, h, null);

            if (mark != null) {
                // Bottom-right corner, on a dark disc so it reads over the item sprite.
                int ms = Math.max(6, side * 11 / 20);
                int mx = x0 + side - ms, my = y0 + side - ms;
                g.setColor(PLATE);
                g.fillOval(mx, my, ms - 1, ms - 1);
                g.setColor(FRAME);
                g.drawOval(mx, my, ms - 1, ms - 1);
                int mi = ms - 2;
                double ks = mi / (double) Math.max(mark.getWidth(), mark.getHeight());
                int mw = Math.max(1, (int) Math.round(mark.getWidth() * ks));
                int mh = Math.max(1, (int) Math.round(mark.getHeight() * ks));
                g.drawImage(mark, mx + (ms - mw) / 2, my + (ms - mh) / 2, mw, mh, null);
            }

            if (chip > 0) {
                String text = "+" + chip;
                g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, UI.scale(9)));
                FontMetrics fm = g.getFontMetrics();
                int cw = fm.stringWidth(text) + UI.scale(6);
                int ch = fm.getAscent() + UI.scale(2);
                int cx = out.getWidth() - cw;
                int cy = 0;
                g.setColor(CHIP_BG);
                g.fillRoundRect(cx, cy, cw - 1, ch - 1, ch, ch);
                g.setColor(CHIP_EDGE);
                g.drawRoundRect(cx, cy, cw - 1, ch - 1, ch, ch);
                g.setColor(CHIP_TEXT);
                g.drawString(text, cx + (cw - fm.stringWidth(text)) / 2, cy + fm.getAscent());
            }
        } finally {
            g.dispose();
        }
        return out;
    }
}

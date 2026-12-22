package nurgling.widgets.music;

import haven.Coord;
import haven.GOut;
import haven.Tex;
import haven.Text;
import haven.UI;
import haven.Widget;

import java.awt.Color;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

/** A 303-style rotary knob, 0..15: drag up or down, or use the mouse wheel. The label sits under it. */
public class AcidKnob extends Widget {
    private static final Color BODY = new Color(28, 32, 33), RIM = new Color(90, 100, 102), POINTER = new Color(240, 140, 50);
    private static final double SWEEP = Math.toRadians(270);
    private final IntSupplier get;
    private final IntConsumer set;
    private final Tex label;
    private final int r;
    private UI.Grab grab = null;
    private int dragY, dragStart;

    public AcidKnob(String name, IntSupplier get, IntConsumer set) {
        super(Coord.z);
        this.get = get;
        this.set = set;
        this.label = new Text.Foundry(Text.sans, 10).aa(true).render(name, Color.WHITE).tex();
        this.r = UI.scale(15);
        resize(Coord.of(Math.max(2 * r + UI.scale(6), label.sz().x), 2 * r + UI.scale(4) + label.sz().y));
    }

    @Override
    public void draw(GOut g) {
        Coord c = Coord.of(sz.x / 2, r + UI.scale(1));
        g.chcolor(RIM);
        g.fellipse(c, Coord.of(r, r));
        g.chcolor(BODY);
        g.fellipse(c, Coord.of(r - UI.scale(2), r - UI.scale(2)));
        /* From 7 o'clock (0) round to 5 o'clock (15). */
        double a = Math.toRadians(225) - SWEEP * get.getAsInt() / 15.0;
        Coord tip = c.add((int) Math.round(Math.cos(a) * (r - UI.scale(3))), (int) Math.round(-Math.sin(a) * (r - UI.scale(3))));
        g.chcolor(POINTER);
        g.line(c, tip, UI.scale(2));
        g.chcolor();
        g.image(label, Coord.of((sz.x - label.sz().x) / 2, 2 * r + UI.scale(4)));
    }

    @Override
    public boolean mousedown(MouseDownEvent ev) {
        if (ev.b != 1)
            return super.mousedown(ev);
        grab = ui.grabmouse(this);
        dragY = ev.c.y;
        dragStart = get.getAsInt();
        return true;
    }

    @Override
    public void mousemove(MouseMoveEvent ev) {
        if (grab != null)
            set.accept(Math.max(0, Math.min(15, dragStart + (dragY - ev.c.y) / UI.scale(6))));
        super.mousemove(ev);
    }

    @Override
    public boolean mouseup(MouseUpEvent ev) {
        if (grab != null && ev.b == 1) {
            grab.remove();
            grab = null;
            return true;
        }
        return super.mouseup(ev);
    }

    @Override
    public boolean mousewheel(MouseWheelEvent ev) {
        set.accept(Math.max(0, Math.min(15, get.getAsInt() - ev.a)));
        return true;
    }

    @Override
    public Object tooltip(Coord c, Widget prev) {
        return String.valueOf(get.getAsInt());
    }
}

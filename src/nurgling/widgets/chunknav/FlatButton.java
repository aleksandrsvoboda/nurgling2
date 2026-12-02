package nurgling.widgets.chunknav;

import haven.*;
import nurgling.styles.UITheme;

import java.util.function.BooleanSupplier;

/** A square, flat toggle in the nurgling look: accent edge and warm fill when on. */
class FlatButton extends Widget {
    private final String text;
    private final BooleanSupplier on;
    private final Runnable action;
    private boolean hover;

    FlatButton(Coord sz, String text, BooleanSupplier on, Runnable action) {
        super(sz);
        this.text = text;
        this.on = on;
        this.action = action;
    }

    @Override
    public void draw(GOut g) {
        boolean a = on.getAsBoolean();
        g.chcolor(a ? UITheme.SELECTED : hover ? UITheme.HOVER : UITheme.ROW);
        g.frect(Coord.z, sz);
        g.chcolor();
        ChunkNavMapView.frame(g, Coord.z, sz, a ? UITheme.ACCENT : UITheme.LINE);
        Tex t = ChunkNavText.tex(ChunkNavText.small, text, a ? UITheme.TEXT : UITheme.MUTED);
        g.aimage(t, sz.div(2), 0.5, 0.5);
    }

    @Override
    public void mousemove(MouseMoveEvent ev) {
        hover = ev.c.isect(Coord.z, sz);
        super.mousemove(ev);
    }

    @Override
    public boolean mousedown(MouseDownEvent ev) {
        if (ev.b == 1) {
            action.run();
            return true;
        }
        return super.mousedown(ev);
    }
}

package nurgling.widgets.music;

import haven.Coord;
import haven.GOut;
import haven.Text;
import haven.Widget;

import java.awt.Color;

/**
 * Coloured text wrapped to a fixed width, also after {@link #settext}. A haven Label re-renders on one line when its
 * colour or text changes, which runs long hints off the edge.
 */
public class WrapText extends Widget {
    private final int w;
    private final Color col;
    private Text text;
    public String texts = "";

    public WrapText(int w, String s, Color col) {
        super(Coord.z);
        this.w = w;
        this.col = col;
        settext(s);
    }

    public void settext(String s) {
        if (text != null && s.equals(texts))
            return;
        if (text != null)
            text.dispose();
        texts = s;
        text = Text.std.renderwrap(s, col, w);
        resize(Coord.of(w, text.sz().y));
    }

    @Override
    public void draw(GOut g) {
        g.image(text.tex(), Coord.z);
    }
}

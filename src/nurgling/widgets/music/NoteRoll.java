package nurgling.widgets.music;

import haven.Coord;
import haven.GOut;
import haven.Widget;
import nurgling.NStyle;
import nurgling.music.Song;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleSupplier;

/**
 * Notes as a strip: time left to right, pitch bottom to top (the range fits the notes shown), with a playhead. When
 * editable, a click on a note picks it and a click on empty space sets a yellow cursor; the owner does the edits.
 */
public class NoteRoll extends Widget {
    private static final Color NOTE = new Color(126, 198, 194), PICKED = Color.WHITE, DRUM = new Color(240, 140, 50);
    private List<Song.Note> notes = new ArrayList<>();
    private boolean drums = false;
    private double length = 1;
    private int lo = 48, hi = 84;
    private final DoubleSupplier playhead;
    public boolean editable = false;
    /** The picked note (an element of the shown list), or null. */
    public Song.Note picked = null;
    /** Seconds, or -1. */
    public double cursor = -1;

    /** @param playhead seconds into what is shown, or a negative number for none */
    public NoteRoll(Coord sz, DoubleSupplier playhead) {
        super(sz);
        this.playhead = playhead;
    }

    public void show(List<Song.Note> notes, double length, boolean drums) {
        this.notes = notes != null ? notes : new ArrayList<>();
        this.length = Math.max(0.1, length);
        this.drums = drums;
        lo = 127;
        hi = 0;
        for (Song.Note n : this.notes) {
            lo = Math.min(lo, n.pitch);
            hi = Math.max(hi, n.pitch);
        }
        if (lo > hi) {
            lo = 48;
            hi = 84;
        }
        lo -= 2;
        hi += 2;
        if (picked != null && !this.notes.contains(picked))
            picked = null;
    }

    public List<Song.Note> notes() {
        return notes;
    }

    @Override
    public void draw(GOut g) {
        g.chcolor(NStyle.rowEven);
        g.frect(Coord.z, sz);
        double sx = sz.x / length;
        int span = Math.max(1, hi - lo + 1);
        int kh = Math.max(2, sz.y / span);
        for (Song.Note n : notes) {
            int x = (int) (n.on * sx);
            int w = Math.max(2, (int) ((n.off - n.on) * sx));
            int y = sz.y - (n.pitch - lo + 1) * sz.y / span;
            g.chcolor(n == picked ? PICKED : drums ? DRUM : NOTE);
            g.frect(Coord.of(x, y), Coord.of(w, kh));
        }
        if (cursor >= 0) {
            g.chcolor(Color.YELLOW);
            int x = (int) (cursor * sx);
            g.line(Coord.of(x, 0), Coord.of(x, sz.y), 1);
        }
        double ph = playhead.getAsDouble();
        if (ph >= 0) {
            g.chcolor(Color.WHITE);
            int x = (int) (ph * sx);
            g.line(Coord.of(x, 0), Coord.of(x, sz.y), 1);
        }
        g.chcolor();
    }

    @Override
    public boolean mousedown(MouseDownEvent ev) {
        if (!editable || ev.b != 1)
            return super.mousedown(ev);
        double t = ev.c.x * length / sz.x;
        int span = Math.max(1, hi - lo + 1);
        int pitch = lo - 1 + (sz.y - ev.c.y) * span / sz.y;
        Song.Note best = null;
        for (Song.Note n : notes)
            if (Math.abs(n.pitch - pitch) <= 1 && t >= n.on - 0.05 && t <= n.off + 0.05)
                if (best == null || Math.abs(n.pitch - pitch) < Math.abs(best.pitch - pitch))
                    best = n;
        picked = best;
        if (best == null)
            cursor = Math.max(0, t);
        return true;
    }
}

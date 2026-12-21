package nurgling.widgets.bots;

import haven.Button;
import haven.Coord;
import haven.GOut;
import haven.Label;
import haven.Listbox;
import haven.UI;
import haven.Window;
import nurgling.NStyle;
import nurgling.i18n.L10n;
import nurgling.music.Keyboard;
import nurgling.music.MidiWriter;
import nurgling.music.NoteListener;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** What the Ear bot has heard, one row per take; a take can be saved as a song. */
public class EarWnd extends Window {
    public final NoteListener listener = new NoteListener();
    public volatile boolean closed = false;
    private List<NoteListener.Take> rows = new ArrayList<>();
    private final Listbox<NoteListener.Take> list;
    private final Label info;

    public EarWnd() {
        super(UI.scale(new Coord(380, 300)), L10n.get("ear.wnd_title"));
        Label hint = add(new Label(L10n.get("ear.hint"), UI.scale(380)), Coord.z);
        list = add(new Listbox<NoteListener.Take>(UI.scale(380), 10, UI.scale(18)) {
            @Override protected NoteListener.Take listitem(int i) { return rows.get(i); }
            @Override protected int listitems() { return rows.size(); }
            @Override protected void drawitem(GOut g, NoteListener.Take t, int i) {
                int ago = (int) Math.max(0, Keyboard.now() - t.lastHeard());
                g.text(t.label() + " · " + L10n.get("ear.row", t.size(), ago), Coord.of(UI.scale(3), UI.scale(2)));
            }
        }, hint.pos("bl").add(UI.scale(0, 6)));
        info = add(new Label(""), list.pos("bl").add(UI.scale(0, 4)));
        info.setcolor(NStyle.border);
        Button save = add(new Button(UI.scale(120), L10n.get("ear.save"), this::save), info.pos("bl").add(UI.scale(0, 6)));
        Button del = add(new Button(UI.scale(120), L10n.get("ear.forget"), this::forget), save.pos("ur").add(UI.scale(6, 0)));
        add(new Button(UI.scale(120), L10n.get("ear.forget_all"), () -> {
            listener.clear();
            list.sel = null;
        }), del.pos("ur").add(UI.scale(6, 0)));
        pack();
    }

    @Override
    public void tick(double dt) {
        super.tick(dt);
        rows = listener.takes();
    }

    private void save() {
        NoteListener.Take t = list.sel;
        if (t == null) {
            info.settext(L10n.get("ear.pick_first"));
            return;
        }
        File f = MidiWriter.freeName(t.who + " " + MidiWriter.stamp());
        try {
            MidiWriter.write(f, t.label(), t.toNotes());
            info.settext(L10n.get("ear.saved", f.getName()));
        } catch (IOException e) {
            info.settext(e.getMessage());
        }
    }

    private void forget() {
        if (list.sel != null) {
            listener.remove(list.sel);
            list.sel = null;
        }
    }

    @Override
    public void wdgmsg(String msg, Object... args) {
        if (msg.equals("close")) {
            closed = true;
            hide();
        }
        super.wdgmsg(msg, args);
    }
}

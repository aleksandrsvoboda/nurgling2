package nurgling.widgets.bots;

import haven.Button;
import haven.Coord;
import haven.GOut;
import haven.Label;
import haven.Listbox;
import haven.TextEntry;
import haven.UI;
import haven.Window;
import nurgling.NStyle;
import nurgling.i18n.L10n;
import nurgling.music.SongLibrary;

import javax.sound.midi.InvalidMidiDataException;
import java.awt.Color;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Ticks songs and combines them into one song, a part for each, so a band can play them together: for example an acid
 * line and its drums saved from the Acid Sequencer one at a time.
 */
public class CombineSongsWnd extends Window {
    private static final Color TICK = new Color(240, 140, 50);
    private final List<String> songs = SongLibrary.list();
    /** Ticked songs, in the order they were ticked: that is the order of the parts. */
    private final Set<String> picked = new LinkedHashSet<>();
    private final TextEntry name;
    private final Label info;
    private final Consumer<String> done;

    /** @param done told the new song's file name after a combine */
    public CombineSongsWnd(Consumer<String> done) {
        super(UI.scale(new Coord(320, 300)), L10n.get("combine.wnd_title"));
        this.done = done;
        Label hint = add(new Label(L10n.get("combine.hint"), UI.scale(300)), Coord.z);
        Listbox<String> list = add(new Listbox<String>(UI.scale(300), 12, UI.scale(18)) {
            @Override protected String listitem(int i) { return songs.get(i); }
            @Override protected int listitems() { return songs.size(); }
            @Override protected void drawitem(GOut g, String item, int i) {
                int n = new ArrayList<>(picked).indexOf(item);
                if (n >= 0) {
                    g.chcolor(TICK);
                    g.text((n + 1) + ".", Coord.of(UI.scale(3), UI.scale(2)));
                    g.chcolor();
                }
                g.text(item.replaceFirst("(?i)\\.midi?$", ""), Coord.of(UI.scale(24), UI.scale(2)));
            }
            @Override public void change(String item) {
                if (item != null && !picked.remove(item))
                    picked.add(item);
                info.settext(L10n.get("combine.picked", picked.size()));
            }
        }, hint.pos("bl").add(UI.scale(0, 6)));
        Label nl = add(new Label(L10n.get("acidseq.song_name")), list.pos("bl").add(UI.scale(0, 10)));
        name = add(new TextEntry(UI.scale(180), L10n.get("combine.default_name")), nl.pos("ur").add(UI.scale(8, 0)));
        info = add(new Label(L10n.get("combine.picked", 0)), nl.pos("bl").add(UI.scale(0, 8)));
        info.setcolor(NStyle.border);
        add(new Button(UI.scale(120), L10n.get("combine.button"), this::combine), info.pos("bl").add(UI.scale(0, 8)));
        pack();
    }

    private void combine() {
        if (picked.size() < 2) {
            info.settext(L10n.get("combine.need_two"));
            return;
        }
        String n = name.text().trim().isEmpty() ? L10n.get("combine.default_name") : name.text().trim();
        try {
            String file = SongLibrary.combine(new ArrayList<>(picked), n);
            done.accept(file);
            destroy();
        } catch (IOException | InvalidMidiDataException e) {
            info.settext(L10n.get("bard.cant_read", e.getMessage()));
        }
    }

    @Override
    public void wdgmsg(String msg, Object... args) {
        if (msg.equals("close")) {
            destroy();
            return;
        }
        super.wdgmsg(msg, args);
    }
}

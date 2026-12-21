package nurgling.widgets.bots;

import haven.Button;
import haven.CheckBox;
import haven.Coord;
import haven.Dropbox;
import haven.GOut;
import haven.Label;
import haven.Listbox;
import haven.TextEntry;
import haven.UI;
import haven.Widget;
import haven.Window;
import nurgling.NStyle;
import nurgling.i18n.L10n;
import nurgling.music.Arranger;
import nurgling.music.BardSettings;
import nurgling.music.Instruments;
import nurgling.music.MidiSongReader;
import nurgling.music.PreviewPlayer;
import nurgling.music.Song;
import nurgling.music.SongLibrary;

import javax.sound.midi.InvalidMidiDataException;
import java.awt.Color;
import java.awt.Desktop;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Picks a song and how to play it; Play hands the choice to the Bard bot. */
public class BardWnd extends Window implements Checkable {
    private static final Color FOLDED = new Color(240, 170, 60);
    private static final Color NOTE = new Color(126, 198, 194);

    /** The choice, or null when the window was closed. */
    public BardSettings result = null;
    private boolean ready = false;

    private final BardSettings set = BardSettings.load();
    private final PreviewPlayer preview = new PreviewPlayer();
    private List<String> songs = new ArrayList<>();
    private final List<PartItem> parts = new ArrayList<>();
    private Song song = null;
    private Arranger.Arrangement arr = null;

    private final Listbox<String> songList;
    private final Dropbox<PartItem> partBox;
    private final Dropbox<String> instBox;
    private final TextEntry transposeEntry;
    private final TextEntry tempoEntry;
    private final Roll roll;
    private final Label info;
    private final Button previewBtn;

    private static final class PartItem {
        final String id;
        final String text;

        PartItem(String id, String text) {
            this.id = id;
            this.text = text;
        }
    }

    public BardWnd() {
        super(UI.scale(new Coord(560, 360)), L10n.get("bard.wnd_title"));
        int listW = UI.scale(220), rowH = UI.scale(18), colX = listW + UI.scale(25), colW = UI.scale(300);

        Widget prev = add(new Label(L10n.get("bard.songs")), Coord.z);
        songList = add(new Listbox<String>(listW, 12, rowH) {
            @Override protected String listitem(int i) { return songs.get(i); }
            @Override protected int listitems() { return songs.size(); }
            @Override protected void drawitem(GOut g, String item, int i) {
                g.text(item.replaceFirst("(?i)\\.midi?$", ""), Coord.of(UI.scale(3), UI.scale(2)));
            }
            @Override public void change(String item) {
                super.change(item);
                if (item != null && !item.equals(set.song)) {
                    set.song = item;
                    set.part = BardSettings.PART_AUTO;
                    set.transpose = null;
                    transposeEntry.settext("auto");
                    loadSong();
                }
            }
        }, prev.pos("bl").add(UI.scale(0, 4)));

        prev = add(new Label(L10n.get("bard.instrument")), Coord.of(colX, 0));
        instBox = add(new Dropbox<String>(colW, 9, rowH) {
            @Override protected String listitem(int i) { return INSTRUMENTS.get(i); }
            @Override protected int listitems() { return INSTRUMENTS.size(); }
            @Override protected void drawitem(GOut g, String item, int i) { g.text(item, Coord.of(UI.scale(3), UI.scale(1))); }
            @Override public void change(String item) {
                super.change(item);
                set.instrument = item;
                arrange();
            }
        }, prev.pos("bl").add(UI.scale(0, 4)));
        int inst = INSTRUMENTS.indexOf(set.instrument);
        instBox.sel = INSTRUMENTS.get(Math.max(0, inst));

        prev = add(new Label(L10n.get("bard.part")), instBox.pos("bl").add(UI.scale(0, 8)));
        partBox = add(new Dropbox<PartItem>(colW, 10, rowH) {
            @Override protected PartItem listitem(int i) { return parts.get(i); }
            @Override protected int listitems() { return parts.size(); }
            @Override protected void drawitem(GOut g, PartItem item, int i) { g.text(item.text, Coord.of(UI.scale(3), UI.scale(1))); }
            @Override public void change(PartItem item) {
                super.change(item);
                if (item != null) {
                    set.part = item.id;
                    arrange();
                }
            }
        }, prev.pos("bl").add(UI.scale(0, 4)));

        prev = add(new Label(L10n.get("bard.transpose")), partBox.pos("bl").add(UI.scale(0, 8)));
        transposeEntry = add(new TextEntry(UI.scale(60), set.transpose == null ? "auto" : String.valueOf(set.transpose)) {
            @Override protected void changed() {
                super.changed();
                set.transpose = BardSettings.parseTranspose(text());
                arrange();
            }
        }, prev.pos("ur").add(UI.scale(8, 0)));
        Label tempoLbl = add(new Label(L10n.get("bard.tempo")), transposeEntry.pos("ur").add(UI.scale(16, 0)));
        tempoEntry = add(new TextEntry(UI.scale(50), String.valueOf(set.tempo)) {
            @Override protected void changed() {
                super.changed();
                try {
                    set.tempo = BardSettings.clampTempo(Integer.parseInt(text().trim().replace("%", "")));
                    arrange();
                } catch (NumberFormatException ignored) {
                }
            }
        }, tempoLbl.pos("ur").add(UI.scale(8, 0)));

        prev = add(new CheckBox(L10n.get("bard.loop")).changed(a -> set.loop = a), prev.pos("bl").add(UI.scale(0, 12)));
        ((CheckBox) prev).a = set.loop;
        prev = add(new CheckBox(L10n.get("bard.play_all")).changed(a -> set.playAll = a), prev.pos("bl").add(UI.scale(0, 6)));
        ((CheckBox) prev).a = set.playAll;
        add(new Label(L10n.get("bard.hint"), colW), prev.pos("bl").add(UI.scale(0, 10)));

        roll = add(new Roll(Coord.of(colX + colW, UI.scale(36 * 3 + 2))), songList.pos("bl").add(UI.scale(0, 10)));
        info = add(new Label(""), roll.pos("bl").add(UI.scale(0, 4)));
        info.setcolor(NStyle.border);

        prev = add(new Button(UI.scale(110), L10n.get("bard.open_folder"), this::openFolder), info.pos("bl").add(UI.scale(0, 8)));
        prev = add(new Button(UI.scale(80), L10n.get("bard.refresh"), this::refresh), prev.pos("ur").add(UI.scale(6, 0)));
        previewBtn = add(new Button(UI.scale(110), L10n.get("bard.preview"), this::togglePreview), prev.pos("ur").add(UI.scale(6, 0)));
        add(new Button(UI.scale(110), L10n.get("bard.play"), this::play), previewBtn.pos("ur").add(UI.scale(6, 0)));
        pack();
        refresh();
    }

    private static final List<String> INSTRUMENTS = instrumentNames();

    private static List<String> instrumentNames() {
        List<String> l = new ArrayList<>();
        l.add(Instruments.ANY);
        l.addAll(Instruments.NAMES);
        return l;
    }

    private void refresh() {
        songs = SongLibrary.list();
        if (!songs.contains(set.song))
            set.song = songs.isEmpty() ? "" : songs.get(0);
        /* The list marks its selection by identity: use the list's own string. */
        songList.sel = set.song.isEmpty() ? null : songs.get(songs.indexOf(set.song));
        if (songList.sel != null)
            songList.display(songList.sel);
        loadSong();
    }

    private void loadSong() {
        preview.stop();
        song = null;
        parts.clear();
        if (!set.song.isEmpty()) {
            try {
                song = SongLibrary.load(set.song);
            } catch (IOException | InvalidMidiDataException e) {
                info.settext(L10n.get("bard.cant_read", e.getMessage()));
            }
        }
        if (song != null) {
            Song.Part melody = Arranger.pickMelody(song);
            parts.add(new PartItem(BardSettings.PART_AUTO, L10n.get("bard.part_auto") + (melody != null ? " (" + melody.label + ")" : "")));
            parts.add(new PartItem(BardSettings.PART_ALL, L10n.get("bard.part_all")));
            for (int i = 0; i < song.parts.size(); i++) {
                Song.Part p = song.parts.get(i);
                String kind = p.drums ? L10n.get("bard.drums") : MidiSongReader.family(p.program);
                parts.add(new PartItem(String.valueOf(i), (i + 1) + ". " + p.label + " · " + kind + " · " + p.notes.size()));
            }
        }
        partBox.sel = null;
        for (PartItem p : parts)
            if (p.id.equals(set.part))
                partBox.sel = p;
        if (partBox.sel == null && !parts.isEmpty()) {
            partBox.sel = parts.get(0);
            set.part = BardSettings.PART_AUTO;
        }
        arrange();
    }

    private void arrange() {
        if (roll == null || info == null)
            return;
        arr = (song == null) ? null : Arranger.arrange(set.notesOf(song), set.options(Instruments.assumedPoly(set.instrument)));
        roll.arr = arr;
        if (song != null)
            info.settext(arr.summary());
        else if (set.song.isEmpty())
            info.settext(L10n.get("bard.no_songs"));
    }

    private void togglePreview() {
        if (preview.playing()) {
            preview.stop();
            return;
        }
        if (arr == null || arr.notes.isEmpty())
            return;
        String err = preview.play(arr, set.instrument);
        if (err != null)
            info.settext(err);
    }

    private void openFolder() {
        java.io.File dir = SongLibrary.folder();
        if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
            try {
                Desktop.getDesktop().open(dir);
                return;
            } catch (IOException e) {
                System.out.println("[Bard] could not open " + dir + ": " + e);
            }
        }
        info.settext(dir.getAbsolutePath());
    }

    private void play() {
        if (song == null || arr == null || arr.notes.isEmpty())
            return;
        preview.stop();
        set.save();
        result = set;
        ready = true;
    }

    @Override
    public void tick(double dt) {
        super.tick(dt);
        previewBtn.change(L10n.get(preview.playing() ? "bard.stop_preview" : "bard.preview"));
        roll.playhead = preview.playing() ? preview.position() : -1;
    }

    @Override
    public boolean check() {
        return ready;
    }

    @Override
    public void wdgmsg(String msg, Object... args) {
        if (msg.equals("close")) {
            preview.stop();
            ready = true;
            hide();
        }
        super.wdgmsg(msg, args);
    }

    @Override
    public void destroy() {
        preview.stop();
        super.destroy();
    }

    /** The arranged notes: time left to right, the 36 keys bottom to top, notes moved by an octave in orange. */
    private static class Roll extends Widget {
        Arranger.Arrangement arr = null;
        double playhead = -1;

        Roll(Coord sz) {
            super(sz);
        }

        @Override
        public void draw(GOut g) {
            g.chcolor(NStyle.rowEven);
            g.frect(Coord.z, sz);
            g.chcolor(NStyle.separator);
            for (int oct = 1; oct < 3; oct++) {
                int y = sz.y - 1 - (sz.y * oct * 12) / Arranger.KEYS;
                g.line(Coord.of(0, y), Coord.of(sz.x, y), 1);
            }
            if (arr != null && arr.length > 0) {
                double sx = sz.x / arr.length;
                int kh = Math.max(1, sz.y / Arranger.KEYS);
                for (Arranger.PlayNote n : arr.notes) {
                    int x = (int) (n.on * sx);
                    int w = Math.max(1, (int) ((n.off - n.on) * sx));
                    int y = sz.y - (n.key + 1) * sz.y / Arranger.KEYS;
                    g.chcolor(n.folded ? FOLDED : NOTE);
                    g.frect(Coord.of(x, y), Coord.of(w, kh));
                }
                if (playhead >= 0) {
                    int x = (int) (playhead * sx);
                    g.chcolor(Color.WHITE);
                    g.line(Coord.of(x, 0), Coord.of(x, sz.y), 1);
                }
            }
            g.chcolor();
        }
    }
}

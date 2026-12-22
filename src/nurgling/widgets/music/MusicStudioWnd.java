package nurgling.widgets.music;

import haven.Button;
import haven.Coord;
import haven.Dropbox;
import haven.GOut;
import haven.Label;
import haven.Listbox;
import haven.OptWnd;
import haven.Text;
import haven.TextEntry;
import haven.UI;
import haven.Widget;
import haven.Window;
import nurgling.NConfig;
import nurgling.NGameUI;
import nurgling.NStyle;
import nurgling.i18n.L10n;
import nurgling.music.Arranger;
import nurgling.music.BandConductor;
import nurgling.music.BardSettings;
import nurgling.music.Instruments;
import nurgling.music.Keyboard;
import nurgling.music.MidiSongReader;
import nurgling.music.MidiWriter;
import nurgling.music.NoteListener;
import nurgling.music.PreviewPlayer;
import nurgling.music.Song;
import nurgling.music.SongLibrary;
import nurgling.music.acid.AcidKnobs;
import nurgling.music.acid.AcidOutgoing;
import nurgling.music.studio.Stage;
import nurgling.sessions.SessionContext;
import nurgling.widgets.NSettingsWindow;

import javax.sound.midi.InvalidMidiDataException;
import java.awt.Color;
import java.awt.Desktop;
import java.awt.event.KeyEvent;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The Music window: <b>Play</b> (the stage: who plays which part on which instrument, tempo, key, repeat, the queue),
 * <b>Library</b> (your songs: preview, play, queue, rename, delete, open in the Track studio) and <b>Listen</b> (takes of
 * everyone playing nearby). It never blocks: playing runs in the background, and the status bar always shows what is
 * playing and whether you sound as acid. Making music (the synth, the Track studio) lives in Settings, Music.
 */
public class MusicStudioWnd extends Window {
    private static final int W = UI.scale(600);
    private static final Color DIM = new Color(150, 150, 150);

    private final NGameUI gui;
    private final Stage stage;
    private final List<Button> tabs = new ArrayList<>();
    private final List<Widget> pages = new ArrayList<>();
    private int tab = 0;
    private final Label statusLeft, statusRight;
    private final PreviewPlayer preview = new PreviewPlayer();
    private final Map<String, Song> songCache = new HashMap<>();
    private List<String> songs = SongLibrary.list();

    private final PlayPage play;
    private final LibraryPage library;
    private final ListenPage listen;

    public MusicStudioWnd(NGameUI gui) {
        super(UI.scale(new Coord(600, 480)), L10n.get("music.wnd_title"));
        this.gui = gui;
        this.stage = Stage.of(gui);
        String[] names = {L10n.get("music.tab.play"), L10n.get("music.tab.library"), L10n.get("music.tab.listen")};
        int x = 0;
        for (int i = 0; i < names.length; i++) {
            final int t = i;
            Button b = add(new Button(UI.scale(110), names[i], () -> tab(t)), Coord.of(x, 0));
            tabs.add(b);
            x = b.pos("ur").x + UI.scale(4);
        }
        add(new Button(UI.scale(130), L10n.get("music.make_tracks"), () -> openSettings(gui, true, null)), Coord.of(W - UI.scale(130), 0));
        int top = tabs.get(0).pos("bl").y + UI.scale(8);
        pages.add(play = add(new PlayPage(), Coord.of(0, top)));
        pages.add(library = add(new LibraryPage(), Coord.of(0, top)));
        pages.add(listen = add(new ListenPage(), Coord.of(0, top)));
        int bottom = 0;
        for (Widget p : pages)
            bottom = Math.max(bottom, p.pos("bl").y);
        statusLeft = add(new Label(""), Coord.of(0, bottom + UI.scale(6)));
        statusRight = add(new Label(""), Coord.of(W - UI.scale(220), bottom + UI.scale(6)));
        statusLeft.setcolor(NStyle.border);
        tab(0);
        pack();
    }

    private void tab(int t) {
        tab = t;
        for (int i = 0; i < pages.size(); i++) {
            pages.get(i).visible = i == t;
            tabs.get(i).change(tabs.get(i).text.text, i == t ? StepGrid.NOTE : Color.WHITE);
        }
        if (t == 1)
            library.refresh();
    }

    Song song(String file) {
        if (file == null || file.isEmpty())
            return null;
        Song s = songCache.get(file);
        if (s == null) {
            try {
                s = SongLibrary.load(file);
                songCache.put(file, s);
            } catch (IOException | InvalidMidiDataException e) {
                return null;
            }
        }
        return s;
    }

    void rescan() {
        songs = SongLibrary.list();
        songCache.clear();
    }

    /** Opens Settings at Music (the Track studio when {@code studio}, else the Synth), optionally loading a song there. */
    public static void openSettings(NGameUI gui, boolean studio, String importSong) {
        if (gui.opts == null || !(gui.opts.nqolwnd instanceof OptWnd.NSettingsPanel))
            return;
        gui.opts.show();
        gui.opts.raise();
        gui.opts.chpanel(gui.opts.nqolwnd);
        NSettingsWindow sw = ((OptWnd.NSettingsPanel) gui.opts.nqolwnd).settingsWindow;
        if (sw != null)
            sw.openMusic(studio, importSong);
    }

    private int shownTab = -1;
    private String shownLeft = "", shownRight = "";

    @Override
    public void tick(double dt) {
        super.tick(dt);
        String left;
        String now = stage.nowPlaying();
        BandConductor.Pass p = stage.passNow();
        if (!now.isEmpty() && p != null) {
            int pos = (int) Math.max(0, Keyboard.now() - p.start);
            left = String.format(Locale.ROOT, "%s %s  %d:%02d / %d:%02d", "\u25B6", now, pos / 60, pos % 60, (int) p.length / 60, (int) p.length % 60);
        } else if (!now.isEmpty()) {
            left = L10n.get("music.status.starting", now);
        } else if (stage.problem() != null) {
            left = stage.problem();
        } else {
            left = L10n.get("music.status.idle");
        }
        AcidKnobs k = AcidKnobs.current();
        String right = AcidOutgoing.enabled()
                ? L10n.get("music.status.acid_on", k.v[0], k.v[1], k.v[2], k.v[3], k.v[4])
                : L10n.get("music.status.acid_off");
        if (!left.equals(shownLeft)) {
            shownLeft = left;
            statusLeft.settext(left);
        }
        if (!right.equals(shownRight)) {
            shownRight = right;
            statusRight.settext(right);
            statusRight.c = Coord.of(W - statusRight.sz.x, statusRight.c.y);
        }
    }

    @Override
    public boolean keydown(KeyDownEvent ev) {
        /* Space starts and stops, unless a text field is taking the typing. */
        Widget f = this;
        while (f.focused != null)
            f = f.focused;
        if (ev.code == KeyEvent.VK_SPACE && !(f instanceof TextEntry) && tab == 0) {
            play.toggle();
            return true;
        }
        return super.keydown(ev);
    }

    @Override
    public void wdgmsg(String msg, Object... args) {
        if (msg.equals("close")) {
            /* Closing hides the window; anything playing keeps playing until Stop. */
            preview.stop();
            hide();
            return;
        }
        super.wdgmsg(msg, args);
    }

    /* ------------------------------------------------------------------ Play */

    private static final class PartItem {
        final String id;
        final String text;

        PartItem(String id, String text) {
            this.id = id;
            this.text = text;
        }
    }

    private static List<PartItem> parts(Song s) {
        List<PartItem> out = new ArrayList<>();
        Song.Part melody = s == null ? null : Arranger.pickMelody(s);
        out.add(new PartItem(BardSettings.PART_AUTO, L10n.get("bard.part_auto") + (melody != null ? " (" + melody.label + ")" : "")));
        out.add(new PartItem(BardSettings.PART_ALL, L10n.get("bard.part_all")));
        if (s != null)
            for (int i = 0; i < s.parts.size(); i++) {
                Song.Part p = s.parts.get(i);
                out.add(new PartItem(String.valueOf(i), p.label + (p.drums ? " \u00B7 " + L10n.get("bard.drums") : "")));
            }
        return out;
    }

    private static final List<String> INSTRUMENTS = new ArrayList<>();

    static {
        INSTRUMENTS.add(Instruments.ANY);
        INSTRUMENTS.addAll(Instruments.NAMES);
    }

    /** The instrument a part suggests by its name or kind: drums on a Drum, chords on a Lute, a bass or drone on a Bagpipe. */
    static String suggestInstrument(Song.Part p) {
        if (p == null)
            return Instruments.ANY;
        String l = p.label.toLowerCase(Locale.ROOT);
        if (p.drums || l.contains("drum") || l.contains("909") || l.contains("kick") || l.contains("clap"))
            return "Drum & Sticks";
        if (l.contains("chord") || l.contains("lute") || l.contains("stab"))
            return "Lute";
        if (l.contains("bass") || l.contains("drone") || l.contains("bagpipe"))
            return "Bagpipe";
        if (l.contains("fiddle") || l.contains("harmony"))
            return "Fiddle & Bow";
        return Instruments.ANY;
    }

    class PlayPage extends Widget {
        private final Dropbox<String> songBox;
        private final TextEntry tempoEntry, keyEntry;
        private final Widget rows;
        private final NoteRoll roll;
        private final Button playBtn, nextBtn;
        private final Label queueLabel;
        private String rowsFor = null;
        private int rowsCount = -1;

        PlayPage() {
            super(Coord.of(W, UI.scale(400)));
            Label sl = add(new Label(L10n.get("band.song")), Coord.z);
            songBox = add(new Dropbox<String>(UI.scale(260), 14, UI.scale(18)) {
                @Override protected String listitem(int i) { return songs.get(i); }
                @Override protected int listitems() { return songs.size(); }
                @Override protected void drawitem(GOut g, String item, int i) { g.text(item.replaceFirst("(?i)\\.(midi?|abc)$", ""), Coord.of(UI.scale(3), UI.scale(1))); }
                @Override public void change(String item) {
                    /* The list closed without a pick: keep what was picked. */
                    if (item == null)
                        return;
                    super.change(item);
                    pick(item);
                }
            }, sl.pos("ur").add(UI.scale(8, -2)));
            Label tl = add(new Label(L10n.get("bard.tempo")), songBox.pos("ur").add(UI.scale(14, 2)));
            tempoEntry = add(new TextEntry(UI.scale(44), String.valueOf(stage.tempo)) {
                @Override protected void changed() {
                    super.changed();
                    try {
                        stage.tempo = BardSettings.clampTempo(Integer.parseInt(text().trim().replace("%", "")));
                    } catch (NumberFormatException ignored) {
                    }
                }
            }, tl.pos("ur").add(UI.scale(6, -2)));
            Label kl = add(new Label(L10n.get("music.key")), tempoEntry.pos("ur").add(UI.scale(12, 2)));
            keyEntry = add(new TextEntry(UI.scale(44), "auto") {
                @Override protected void changed() {
                    super.changed();
                    stage.transpose = BardSettings.parseTranspose(text());
                }
            }, kl.pos("ur").add(UI.scale(6, -2)));
            Label rl = add(new Label(L10n.get("music.repeat")), sl.pos("bl").add(UI.scale(0, 12)));
            Dropbox<Stage.Repeat> rep = add(new Dropbox<Stage.Repeat>(UI.scale(130), 3, UI.scale(18)) {
                @Override protected Stage.Repeat listitem(int i) { return Stage.Repeat.values()[i]; }
                @Override protected int listitems() { return 3; }
                @Override protected void drawitem(GOut g, Stage.Repeat item, int i) { g.text(L10n.get("music.repeat." + item.name().toLowerCase(Locale.ROOT)), Coord.of(UI.scale(3), UI.scale(1))); }
                @Override public void change(Stage.Repeat item) {
                    /* The list closed without a pick: keep what was picked. */
                    if (item == null)
                        return;
                    super.change(item);
                    stage.repeat = item;
                }
            }, rl.pos("ur").add(UI.scale(8, -2)));
            rep.sel = stage.repeat;

            Label head = add(new Label(L10n.get("music.stage")), rl.pos("bl").add(UI.scale(0, 14)));
            rows = add(new Widget(Coord.of(W, UI.scale(10))), head.pos("bl").add(UI.scale(0, 4)));
            roll = add(new NoteRoll(Coord.of(W, UI.scale(70)), this::playhead), Coord.of(0, UI.scale(250)));
            playBtn = add(new Button(UI.scale(110), L10n.get("bard.play"), this::toggle), roll.pos("bl").add(UI.scale(0, 10)));
            nextBtn = add(new Button(UI.scale(90), L10n.get("music.next"), stage::next), playBtn.pos("ur").add(UI.scale(6, 0)));
            add(new Button(UI.scale(110), L10n.get("music.clear_queue"), stage.queue::clear), nextBtn.pos("ur").add(UI.scale(6, 0)));
            queueLabel = add(new Label(""), playBtn.pos("bl").add(UI.scale(0, 8)));
            queueLabel.setcolor(DIM);

            String last = stage.song.isEmpty() ? BardSettings.load().song : stage.song;
            if (!songs.contains(last) && !songs.isEmpty())
                last = songs.get(0);
            if (songs.contains(last)) {
                songBox.sel = songs.get(songs.indexOf(last));
                pick(songBox.sel);
            }
        }

        void pick(String file) {
            if (file == null)
                return;
            if (!file.equals(stage.song)) {
                stage.song = file;
                for (Stage.Slot s : stage.slots) {
                    s.part = BardSettings.PART_AUTO;
                    s.instrument = Instruments.ANY;
                }
                suggest();
                BardSettings b = BardSettings.load();
                b.song = file;
                b.save();
            }
            Song s = song(file);
            roll.show(s == null ? null : Arranger.merged(s), s == null ? 1 : s.length, false);
            rowsFor = null;
        }

        /** Spreads the song's parts over the players: you the melody, the others the next parts in turn. */
        private void suggest() {
            Song s = song(stage.song);
            if (s == null)
                return;
            List<Stage.Slot> slots = stage.slots;
            if (slots.size() == 1)
                return;
            int next = 0;
            for (Stage.Slot slot : slots) {
                if (next >= s.parts.size())
                    break;
                slot.part = String.valueOf(next);
                slot.instrument = suggestInstrument(s.parts.get(next));
                next++;
            }
        }

        double playhead() {
            BandConductor.Pass p = stage.passNow();
            if (p == null)
                return -1;
            return ((Keyboard.now() - p.start) % Math.max(0.01, p.length)) * (stage.tempo / 100.0);
        }

        void toggle() {
            if (stage.isPlaying())
                stage.stop();
            else
                stage.play();
        }

        /** Rebuilds the player rows when the stage or the song changed. */
        private void rebuild() {
            for (Widget w = rows.child; w != null; ) {
                Widget n = w.next;
                w.destroy();
                w = n;
            }
            Song s = song(stage.song);
            List<PartItem> items = parts(s);
            int y = 0;
            int rowH = UI.scale(26);
            for (Stage.Slot slot : stage.slots) {
                final Stage.Slot sl = slot;
                boolean me = slot == stage.slots.get(0);
                rows.add(new Label(slot.who + (me ? " " + L10n.get("music.you") : "")), Coord.of(0, y + UI.scale(3)));
                Dropbox<PartItem> pb = rows.add(new Dropbox<PartItem>(UI.scale(220), 12, UI.scale(18)) {
                    @Override protected PartItem listitem(int i) { return items.get(i); }
                    @Override protected int listitems() { return items.size(); }
                    @Override protected void drawitem(GOut g, PartItem item, int i) { g.text(item.text, Coord.of(UI.scale(3), UI.scale(1))); }
                    @Override public void change(PartItem item) {
                        /* The list closed without a pick: keep what was picked. */
                        if (item == null)
                            return;
                        super.change(item);
                        sl.part = item.id;
                    }
                }, Coord.of(UI.scale(150), y));
                for (PartItem it : items)
                    if (it.id.equals(slot.part))
                        pb.sel = it;
                if (pb.sel == null && !items.isEmpty())
                    pb.sel = items.get(0);
                Dropbox<String> ib = rows.add(new Dropbox<String>(UI.scale(130), 9, UI.scale(18)) {
                    @Override protected String listitem(int i) { return INSTRUMENTS.get(i); }
                    @Override protected int listitems() { return INSTRUMENTS.size(); }
                    @Override protected void drawitem(GOut g, String item, int i) { g.text(item, Coord.of(UI.scale(3), UI.scale(1))); }
                    @Override public void change(String item) {
                        /* The list closed without a pick: keep what was picked. */
                        if (item == null)
                            return;
                        super.change(item);
                        sl.instrument = item;
                    }
                }, pb.pos("ur").add(UI.scale(8, 0)));
                ib.sel = INSTRUMENTS.get(Math.max(0, INSTRUMENTS.indexOf(slot.instrument)));
                rows.add(new StateLabel(sl), ib.pos("ur").add(UI.scale(8, 3)));
                if (!me)
                    rows.add(new Button(UI.scale(24), "\u2715", () -> {
                        stage.remove(sl);
                        rowsFor = null;
                    }), Coord.of(W - UI.scale(26), y));
                y += rowH;
            }
            List<SessionContext> others = stage.others();
            if (!others.isEmpty()) {
                rows.add(new Dropbox<SessionContext>(UI.scale(220), Math.min(8, others.size()), UI.scale(18)) {
                    @Override protected SessionContext listitem(int i) { return others.get(i); }
                    @Override protected int listitems() { return others.size(); }
                    @Override protected void drawitem(GOut g, SessionContext item, int i) { g.text(item.getDisplayName(), Coord.of(UI.scale(3), UI.scale(1))); }
                    @Override public void draw(GOut g) {
                        super.draw(g);
                        if (sel == null)
                            g.text(L10n.get("music.add_player"), Coord.of(UI.scale(3), UI.scale(1)));
                    }
                    @Override public void change(SessionContext item) {
                        if (item == null)
                            return;
                        stage.add(item);
                        suggest();
                        rowsFor = null;
                    }
                }, Coord.of(0, y));
                y += rowH;
            }
            rows.resize(Coord.of(W, Math.max(UI.scale(10), y)));
        }

        @Override
        public void tick(double dt) {
            super.tick(dt);
            String sig = stage.song + "|" + stage.slots.size() + "|" + stage.others().size();
            if (!sig.equals(rowsFor)) {
                rowsFor = sig;
                rebuild();
            }
            boolean on = stage.isPlaying();
            String pt = L10n.get(on ? "acidseq.stop" : "bard.play");
            if (!pt.equals(playBtn.text.text))
                playBtn.change(pt);
            StringBuilder q = new StringBuilder();
            for (String f : stage.queue) {
                if (q.length() > 0)
                    q.append(" \u2192 ");
                q.append(f.replaceFirst("(?i)\\.(midi?|abc)$", ""));
            }
            String ql = q.length() == 0 ? L10n.get("music.queue_empty") : L10n.get("music.queue", q);
            if (!ql.equals(queueLabel.texts))
                queueLabel.settext(ql);
            if (on && songBox.sel != null && !stage.song.equals(songBox.sel) && songs.contains(stage.song)) {
                /* The queue moved on: show the song now playing. */
                songBox.sel = songs.get(songs.indexOf(stage.song));
                Song s = song(stage.song);
                roll.show(s == null ? null : Arranger.merged(s), s == null ? 1 : s.length, false);
                rowsFor = null;
            }
        }
    }

    /** A player's state on the stage: grey when idle, green while playing, orange for a problem. */
    private static class StateLabel extends Widget {
        private final Stage.Slot slot;
        private String shown = null;
        private Text text;

        StateLabel(Stage.Slot slot) {
            super(Coord.of(UI.scale(120), UI.scale(16)));
            this.slot = slot;
        }

        @Override
        public void draw(GOut g) {
            String s = slot.state;
            if (!s.equals(shown)) {
                shown = s;
                Color c = s.equals("playing") || s.equals("ready") ? new Color(126, 198, 194)
                        : s.isEmpty() || s.equals("done") || s.equals("stopped") || s.equals("getting ready") ? DIM : NStyle.border;
                text = Text.std.render(s.isEmpty() ? "-" : s, c);
            }
            g.image(text.tex(), Coord.z);
        }
    }

    /* --------------------------------------------------------------- Library */

    class LibraryPage extends Widget {
        private final TextEntry search;
        private final Listbox<String> list;
        private final Listbox<String> partList;
        private final NoteRoll roll;
        private final Label info;
        private final TextEntry nameEntry;
        private final Button previewBtn, deleteBtn;
        private List<String> shown = new ArrayList<>();
        private List<String> partLines = new ArrayList<>();
        private String picked = null;
        private double deleteArmed = 0;

        LibraryPage() {
            super(Coord.of(W, UI.scale(400)));
            int lw = UI.scale(210);
            search = add(new TextEntry(lw, "") {
                @Override protected void changed() {
                    super.changed();
                    filter();
                }
            }, Coord.z);
            list = add(new Listbox<String>(lw, 15, UI.scale(18)) {
                @Override protected String listitem(int i) { return shown.get(i); }
                @Override protected int listitems() { return shown.size(); }
                @Override protected void drawitem(GOut g, String item, int i) { g.text(item.replaceFirst("(?i)\\.(midi?|abc)$", ""), Coord.of(UI.scale(3), UI.scale(2))); }
                @Override public void change(String item) {
                    /* The list closed without a pick: keep what was picked. */
                    if (item == null)
                        return;
                    super.change(item);
                    open(item);
                }
            }, search.pos("bl").add(UI.scale(0, 6)));
            Button folder = add(new Button(UI.scale(100), L10n.get("bard.open_folder"), this::openFolder), list.pos("bl").add(UI.scale(0, 8)));
            add(new Button(UI.scale(100), L10n.get("bard.refresh"), () -> {
                rescan();
                refresh();
            }), folder.pos("ur").add(UI.scale(6, 0)));

            int rx = lw + UI.scale(16), rw = W - rx;
            Label pl = add(new Label(L10n.get("music.parts")), Coord.of(rx, 0));
            partList = add(new Listbox<String>(rw, 6, UI.scale(18)) {
                @Override protected String listitem(int i) { return partLines.get(i); }
                @Override protected int listitems() { return partLines.size(); }
                @Override protected void drawitem(GOut g, String item, int i) { g.text(item, Coord.of(UI.scale(3), UI.scale(2))); }
            }, pl.pos("bl").add(UI.scale(0, 4)));
            roll = add(new NoteRoll(Coord.of(rw, UI.scale(70)), () -> preview.playing() ? preview.position() : -1), partList.pos("bl").add(UI.scale(0, 8)));
            info = add(new Label(""), roll.pos("bl").add(UI.scale(0, 4)));
            info.setcolor(DIM);
            previewBtn = add(new Button(UI.scale(110), L10n.get("bard.preview"), this::togglePreview), info.pos("bl").add(UI.scale(0, 8)));
            Button playThis = add(new Button(UI.scale(110), L10n.get("music.play_this"), () -> {
                if (picked == null)
                    return;
                play.songBox.sel = picked;
                play.pick(picked);
                tab(0);
            }), previewBtn.pos("ur").add(UI.scale(6, 0)));
            add(new Button(UI.scale(130), L10n.get("music.add_queue"), () -> {
                if (picked != null)
                    stage.queue.add(picked);
            }), playThis.pos("ur").add(UI.scale(6, 0)));
            Button studio = add(new Button(UI.scale(200), L10n.get("music.open_studio"), () -> {
                if (picked != null)
                    openSettings(gui, true, picked);
            }), previewBtn.pos("bl").add(UI.scale(0, 8)));
            nameEntry = add(new TextEntry(UI.scale(170), ""), studio.pos("bl").add(UI.scale(0, 12)));
            Button rename = add(new Button(UI.scale(90), L10n.get("music.rename"), this::rename), nameEntry.pos("ur").add(UI.scale(6, -3)));
            deleteBtn = add(new Button(UI.scale(110), L10n.get("music.delete"), this::delete), rename.pos("ur").add(UI.scale(6, 0)));
            filter();
        }

        void refresh() {
            filter();
            if (picked != null && !songs.contains(picked))
                picked = null;
            if (picked == null && !shown.isEmpty()) {
                list.sel = shown.get(0);
                open(shown.get(0));
            }
        }

        private void filter() {
            String q = search.text().trim().toLowerCase(Locale.ROOT);
            List<String> out = new ArrayList<>();
            for (String s : songs)
                if (q.isEmpty() || s.toLowerCase(Locale.ROOT).contains(q))
                    out.add(s);
            shown = out;
        }

        private void open(String file) {
            preview.stop();
            picked = file;
            Song s = song(file);
            partLines = new ArrayList<>();
            if (s == null) {
                info.settext(L10n.get("bard.cant_read", file));
                roll.show(null, 1, false);
                return;
            }
            for (Song.Part p : s.parts)
                partLines.add(p.label + "  \u00B7  " + (p.drums ? L10n.get("bard.drums") : MidiSongReader.family(p.program)) + "  \u00B7  " + p.notes.size() + " " + L10n.get("music.notes"));
            roll.show(Arranger.merged(s), s.length, false);
            int len = (int) Math.round(s.length);
            String knobs = AcidKnobs.fromText(s.text) != null ? "  \u00B7  " + L10n.get("music.has_knobs") : "";
            info.settext(String.format(Locale.ROOT, "%d:%02d  \u00B7  %s%s", len / 60, len % 60, L10n.get("music.parts_n", s.parts.size()), knobs));
            nameEntry.settext(file.replaceFirst("(?i)\\.(midi?|abc)$", ""));
        }

        private void togglePreview() {
            if (preview.playing()) {
                preview.stop();
                return;
            }
            if (picked == null)
                return;
            String err = preview.playFile(new File(SongLibrary.folder(), picked));
            if (err != null)
                info.settext(err);
        }

        private void rename() {
            if (picked == null)
                return;
            String n = nameEntry.text().trim();
            if (n.isEmpty())
                return;
            File from = new File(SongLibrary.folder(), picked);
            /* An ABC song stays ABC text. */
            File to = picked.toLowerCase(java.util.Locale.ROOT).endsWith(".abc")
                    ? new File(SongLibrary.folder(), n.replaceAll("[\\\\/:*?\"<>|]", "_") + ".abc")
                    : MidiWriter.freeName(n);
            if (to.exists() && !to.equals(from)) {
                info.settext(L10n.get("music.name_taken"));
                return;
            }
            if (from.renameTo(to)) {
                if (stage.song.equals(picked))
                    stage.song = to.getName();
                rescan();
                picked = to.getName();
                filter();
                list.sel = picked;
                open(picked);
            } else {
                info.settext(L10n.get("music.cant_rename"));
            }
        }

        /** Deleting asks for a second click within three seconds. */
        private void delete() {
            if (picked == null)
                return;
            if (Keyboard.now() > deleteArmed) {
                deleteArmed = Keyboard.now() + 3;
                deleteBtn.change(L10n.get("music.delete_sure"), NStyle.border);
                return;
            }
            deleteArmed = 0;
            if (new File(SongLibrary.folder(), picked).delete()) {
                stage.queue.remove(picked);
                rescan();
                picked = null;
                refresh();
            }
        }

        private void openFolder() {
            File dir = SongLibrary.folder();
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                try {
                    Desktop.getDesktop().open(dir);
                    return;
                } catch (IOException e) {
                    System.out.println("[Music] could not open " + dir + ": " + e);
                }
            }
            info.settext(dir.getAbsolutePath());
        }

        @Override
        public void tick(double dt) {
            super.tick(dt);
            String pt = L10n.get(preview.playing() ? "bard.stop_preview" : "bard.preview");
            if (!pt.equals(previewBtn.text.text))
                previewBtn.change(pt);
            if (deleteArmed > 0 && Keyboard.now() > deleteArmed) {
                deleteArmed = 0;
                deleteBtn.change(L10n.get("music.delete"));
            }
        }
    }

    /* ---------------------------------------------------------------- Listen */

    class ListenPage extends Widget {
        private final NoteListener listener = new NoteListener();
        private final Listbox<NoteListener.Take> list;
        private final Button recordBtn;
        private final Label info;
        private List<NoteListener.Take> rows = new ArrayList<>();
        private boolean recording = true;
        private double scanAt = 0;

        ListenPage() {
            super(Coord.of(W, UI.scale(400)));
            recordBtn = add(new Button(UI.scale(130), "", () -> recording = !recording), Coord.z);
            Label hint = add(new Label(L10n.get("music.listen_hint"), W - UI.scale(150)), recordBtn.pos("ur").add(UI.scale(10, 2)));
            list = add(new Listbox<NoteListener.Take>(W, 12, UI.scale(18)) {
                @Override protected NoteListener.Take listitem(int i) { return rows.get(i); }
                @Override protected int listitems() { return rows.size(); }
                @Override protected void drawitem(GOut g, NoteListener.Take t, int i) {
                    int ago = (int) Math.max(0, Keyboard.now() - t.lastHeard());
                    g.text(t.label() + "  \u00B7  " + L10n.get("ear.row", t.size(), ago), Coord.of(UI.scale(3), UI.scale(2)));
                }
            }, Coord.of(0, Math.max(recordBtn.pos("bl").y, hint.pos("bl").y) + UI.scale(8)));
            Button save = add(new Button(UI.scale(130), L10n.get("music.save_library"), this::save), list.pos("bl").add(UI.scale(0, 8)));
            Button pv = add(new Button(UI.scale(100), L10n.get("bard.preview"), this::preview), save.pos("ur").add(UI.scale(6, 0)));
            Button forget = add(new Button(UI.scale(110), L10n.get("ear.forget"), () -> {
                if (list.sel != null) {
                    listener.remove(list.sel);
                    list.sel = null;
                }
            }), pv.pos("ur").add(UI.scale(6, 0)));
            add(new Button(UI.scale(110), L10n.get("ear.forget_all"), () -> {
                listener.clear();
                list.sel = null;
            }), forget.pos("ur").add(UI.scale(6, 0)));
            info = add(new Label(""), save.pos("bl").add(UI.scale(0, 8)));
            info.setcolor(NStyle.border);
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
                rescan();
            } catch (IOException e) {
                info.settext(e.getMessage());
            }
        }

        private void preview() {
            NoteListener.Take t = list.sel;
            if (t == null)
                return;
            Arranger.Arrangement arr = Arranger.arrange(t.toNotes(), new Arranger.Options());
            String err = preview.play(arr, Instruments.ANY);
            if (err != null)
                info.settext(err);
        }

        @Override
        public void tick(double dt) {
            super.tick(dt);
            String rl = L10n.get(recording ? "music.recording" : "music.record");
            if (!rl.equals(recordBtn.text.text))
                recordBtn.change(rl, recording ? NStyle.border : Color.WHITE);
            /* Records while the window is open, whichever tab shows. */
            if (recording && MusicStudioWnd.this.visible && Keyboard.now() >= scanAt) {
                scanAt = Keyboard.now() + 0.05;
                listener.scan(gui);
            }
            rows = listener.takes();
        }
    }
}

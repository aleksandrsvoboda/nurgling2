package nurgling.widgets.bots;

import haven.Button;
import haven.Coord;
import haven.Dropbox;
import haven.GOut;
import haven.Label;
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
import nurgling.music.Song;
import nurgling.music.SongLibrary;
import nurgling.sessions.SessionContext;
import nurgling.sessions.SessionManager;

import javax.sound.midi.InvalidMidiDataException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Picks a song and which character plays which part on which instrument. */
public class BandWnd extends Window implements Checkable {
    public static final String SIT_OUT = "-";

    /** One character's place in the band. */
    public static final class Seat {
        public final SessionContext ctx;
        public final String who;
        public final BardSettings play;

        Seat(SessionContext ctx, String who, BardSettings play) {
            this.ctx = ctx;
            this.who = who;
            this.play = play;
        }
    }

    public static final class Plan {
        public final String song;
        public final Integer transpose;
        public final int tempo;
        public final boolean repeat;
        public final List<Seat> seats;

        Plan(String song, Integer transpose, int tempo, boolean repeat, List<Seat> seats) {
            this.song = song;
            this.transpose = transpose;
            this.tempo = tempo;
            this.repeat = repeat;
            this.seats = seats;
        }
    }

    private static final class PartItem {
        final String id;
        final String text;

        PartItem(String id, String text) {
            this.id = id;
            this.text = text;
        }
    }

    private final class Row {
        final SessionContext ctx;
        final String who;
        PartItem part;
        String instrument = Instruments.ANY;

        Row(SessionContext ctx, String who) {
            this.ctx = ctx;
            this.who = who;
        }
    }

    public Plan result = null;
    private boolean ready = false;
    private final List<String> songs;
    private String song;
    private final List<PartItem> parts = new ArrayList<>();
    private final List<Row> rows = new ArrayList<>();
    private final TextEntry transposeEntry;
    private final TextEntry tempoEntry;
    private final haven.CheckBox repeatBox;
    private final Label info;

    public BandWnd() {
        super(UI.scale(new Coord(520, 300)), L10n.get("band.wnd_title"));
        int rowH = UI.scale(18);
        songs = SongLibrary.list();
        BardSettings last = BardSettings.load();
        song = songs.contains(last.song) ? songs.get(songs.indexOf(last.song)) : (songs.isEmpty() ? null : songs.get(0));

        Widget prev = add(new Label(L10n.get("band.song")), Coord.z);
        Dropbox<String> songBox = add(new Dropbox<String>(UI.scale(300), 12, rowH) {
            @Override protected String listitem(int i) { return songs.get(i); }
            @Override protected int listitems() { return songs.size(); }
            @Override protected void drawitem(GOut g, String item, int i) {
                g.text(item.replaceFirst("(?i)\\.midi?$", ""), Coord.of(UI.scale(3), UI.scale(1)));
            }
            @Override public void change(String item) {
                super.change(item);
                song = item;
                loadParts();
            }
        }, prev.pos("ur").add(UI.scale(8, 0)));
        songBox.sel = song;

        prev = add(new Label(L10n.get("bard.transpose")), prev.pos("bl").add(UI.scale(0, 12)));
        transposeEntry = add(new TextEntry(UI.scale(60), "auto"), prev.pos("ur").add(UI.scale(8, 0)));
        Label tl = add(new Label(L10n.get("bard.tempo")), transposeEntry.pos("ur").add(UI.scale(16, 0)));
        tempoEntry = add(new TextEntry(UI.scale(50), "100"), tl.pos("ur").add(UI.scale(8, 0)));
        repeatBox = add(new haven.CheckBox(L10n.get("band.repeat")), tempoEntry.pos("ur").add(UI.scale(16, 2)));

        prev = add(new Label(L10n.get("band.members")), prev.pos("bl").add(UI.scale(0, 14)));
        boolean first = true;
        for (SessionContext ctx : SessionManager.getInstance().getAllSessions()) {
            if (ctx.getGameUI() == null)
                continue;
            Row row = new Row(ctx, ctx.getDisplayName());
            rows.add(row);
            Label name = add(new Label(row.who), prev.pos("bl").add(UI.scale(0, 8)));
            final boolean melody = first;
            first = false;
            Dropbox<PartItem> pb = add(new Dropbox<PartItem>(UI.scale(250), 12, rowH) {
                @Override protected PartItem listitem(int i) { return parts.get(i); }
                @Override protected int listitems() { return parts.size(); }
                @Override protected void drawitem(GOut g, PartItem item, int i) { g.text(item.text, Coord.of(UI.scale(3), UI.scale(1))); }
                @Override public void change(PartItem item) {
                    super.change(item);
                    row.part = item;
                }
            }, Coord.of(UI.scale(110), name.c.y));
            row.part = null;
            Dropbox<String> ib = add(new Dropbox<String>(UI.scale(140), 9, rowH) {
                @Override protected String listitem(int i) { return i == 0 ? Instruments.ANY : Instruments.NAMES.get(i - 1); }
                @Override protected int listitems() { return Instruments.NAMES.size() + 1; }
                @Override protected void drawitem(GOut g, String item, int i) { g.text(item, Coord.of(UI.scale(3), UI.scale(1))); }
                @Override public void change(String item) {
                    super.change(item);
                    row.instrument = item;
                }
            }, pb.pos("ur").add(UI.scale(8, 0)));
            ib.sel = Instruments.ANY;
            rowBoxes.add(pb);
            rowDefaults.add(melody);
            prev = name;
        }
        if (rows.isEmpty())
            prev = add(new Label(L10n.get("band.no_sessions")), prev.pos("bl").add(UI.scale(0, 8)));

        Label hint = add(new Label(L10n.get("band.hint"), UI.scale(500)), prev.pos("bl").add(UI.scale(0, 16)));
        info = add(new Label(""), hint.pos("bl").add(UI.scale(0, 6)));
        info.setcolor(NStyle.border);
        add(new Button(UI.scale(120), L10n.get("bard.play"), this::play), info.pos("bl").add(UI.scale(0, 8)));
        pack();
        loadParts();
    }

    private final List<Dropbox<PartItem>> rowBoxes = new ArrayList<>();
    private final List<Boolean> rowDefaults = new ArrayList<>();

    /** The song's parts, and each character's default: the first plays the melody, the rest sit out. */
    private void loadParts() {
        parts.clear();
        parts.add(new PartItem(SIT_OUT, L10n.get("band.sit_out")));
        if (song != null) {
            try {
                Song s = SongLibrary.load(song);
                Song.Part melody = Arranger.pickMelody(s);
                parts.add(new PartItem(BardSettings.PART_AUTO, L10n.get("bard.part_auto") + (melody != null ? " (" + melody.label + ")" : "")));
                parts.add(new PartItem(BardSettings.PART_ALL, L10n.get("bard.part_all")));
                for (int i = 0; i < s.parts.size(); i++) {
                    Song.Part p = s.parts.get(i);
                    String kind = p.drums ? L10n.get("bard.drums") : MidiSongReader.family(p.program);
                    parts.add(new PartItem(String.valueOf(i), (i + 1) + ". " + p.label + " · " + kind));
                }
                info.settext("");
            } catch (IOException | InvalidMidiDataException e) {
                info.settext(L10n.get("bard.cant_read", e.getMessage()));
            }
        }
        for (int i = 0; i < rows.size(); i++) {
            PartItem def = (rowDefaults.get(i) && parts.size() > 1) ? parts.get(1) : parts.get(0);
            rows.get(i).part = def;
            rowBoxes.get(i).sel = def;
        }
    }

    private void play() {
        if (song == null)
            return;
        Integer transpose = BardSettings.parseTranspose(transposeEntry.text());
        int tempo;
        try {
            tempo = BardSettings.clampTempo(Integer.parseInt(tempoEntry.text().trim().replace("%", "")));
        } catch (NumberFormatException e) {
            tempo = 100;
        }
        List<Seat> seats = new ArrayList<>();
        for (Row r : rows) {
            if (r.part == null || SIT_OUT.equals(r.part.id))
                continue;
            BardSettings s = new BardSettings();
            s.song = song;
            s.part = r.part.id;
            s.instrument = r.instrument;
            s.tempo = tempo;
            seats.add(new Seat(r.ctx, r.who, s));
        }
        if (seats.isEmpty()) {
            info.settext(L10n.get("band.nobody"));
            return;
        }
        result = new Plan(song, transpose, tempo, repeatBox.a, seats);
        ready = true;
    }

    @Override
    public boolean check() {
        return ready;
    }

    @Override
    public void wdgmsg(String msg, Object... args) {
        if (msg.equals("close")) {
            ready = true;
            hide();
        }
        super.wdgmsg(msg, args);
    }
}

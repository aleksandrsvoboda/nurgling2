package nurgling.widgets.bots;

import haven.Button;
import haven.CheckBox;
import haven.Coord;
import haven.Dropbox;
import haven.GOut;
import haven.Label;
import haven.Tex;
import haven.Text;
import haven.TextEntry;
import haven.UI;
import haven.Widget;
import haven.Window;
import nurgling.NConfig;
import nurgling.NStyle;
import nurgling.i18n.L10n;
import nurgling.music.Instruments;
import nurgling.music.acid.AcidPattern;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * A 303-style step sequencer: four patterns of 16 steps (note, octave up/down, accent, slide), a tempo, and Play. The
 * Acid Sequencer bot loops the pattern on your instrument while this window is open.
 */
public class AcidSequencerWnd extends Window {
    private static final String[] NOTE_NAMES = {"C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B"};
    private static final Color CELL = new Color(40, 52, 54), CELL_ALT = new Color(52, 66, 68), OFF = new Color(30, 34, 35);
    private static final Color SHARP_ROW = new Color(30, 38, 40);
    private static final Color NOTE = new Color(240, 140, 50), ACCENT = new Color(255, 80, 60), TOGGLE = new Color(126, 198, 194);

    public volatile boolean closed = false;
    public volatile boolean playing = false;
    private final AcidPattern[] patterns = new AcidPattern[4];
    private volatile int slot = 0;
    private volatile int bpm;
    private volatile String instrument = Instruments.ANY;
    /** Set by the bot: when the current bar started (wall clock) and its tempo, for the playhead. */
    private volatile double barStart = -1, barBpm = 120;

    private final Label status;
    private final Button playBtn;
    private final TextEntry lengthEntry;
    private final List<Button> slotButtons = new ArrayList<>();

    public AcidSequencerWnd() {
        super(UI.scale(new Coord(480, 360)), L10n.get("acidseq.wnd_title"));
        load();
        Grid grid = add(new Grid(), Coord.z);

        Widget prev = add(new Label(L10n.get("acidseq.pattern")), grid.pos("bl").add(UI.scale(0, 10)));
        for (int i = 0; i < patterns.length; i++) {
            final int s = i;
            Button b = add(new Button(UI.scale(30), String.valueOf((char) ('A' + i)), () -> pick(s)), prev.pos("ur").add(UI.scale(6, -3)));
            slotButtons.add(b);
            prev = b;
        }
        prev = add(new Button(UI.scale(90), L10n.get("acidseq.random"), () -> {
            patterns[slot] = AcidPattern.random(new Random());
            save();
        }), prev.pos("ur").add(UI.scale(12, 0)));
        add(new Button(UI.scale(70), L10n.get("acidseq.clear"), () -> {
            patterns[slot] = new AcidPattern();
            save();
        }), prev.pos("ur").add(UI.scale(6, 0)));

        prev = add(new Label(L10n.get("acidseq.bpm")), grid.pos("bl").add(UI.scale(0, 44)));
        TextEntry bpmEntry = add(new TextEntry(UI.scale(50), String.valueOf(bpm)) {
            @Override protected void changed() {
                super.changed();
                try {
                    bpm = Math.max(40, Math.min(220, Integer.parseInt(text().trim())));
                    save();
                } catch (NumberFormatException ignored) {
                }
            }
        }, prev.pos("ur").add(UI.scale(8, 0)));
        Label ll = add(new Label(L10n.get("acidseq.steps")), bpmEntry.pos("ur").add(UI.scale(16, 0)));
        lengthEntry = add(new TextEntry(UI.scale(40), String.valueOf(patterns[slot].length)) {
            @Override protected void changed() {
                super.changed();
                try {
                    patterns[slot].length = Math.max(1, Math.min(AcidPattern.STEPS, Integer.parseInt(text().trim())));
                    save();
                } catch (NumberFormatException ignored) {
                }
            }
        }, ll.pos("ur").add(UI.scale(8, 0)));
        Label il = add(new Label(L10n.get("bard.instrument")), lengthEntry.pos("ur").add(UI.scale(16, 0)));
        Dropbox<String> inst = add(new Dropbox<String>(UI.scale(130), 9, UI.scale(18)) {
            @Override protected String listitem(int i) { return i == 0 ? Instruments.ANY : Instruments.NAMES.get(i - 1); }
            @Override protected int listitems() { return Instruments.NAMES.size() + 1; }
            @Override protected void drawitem(GOut g, String item, int i) { g.text(item, Coord.of(UI.scale(3), UI.scale(1))); }
            @Override public void change(String item) {
                super.change(item);
                instrument = item;
            }
        }, il.pos("ur").add(UI.scale(8, 0)));
        inst.sel = Instruments.ANY;

        CheckBox acid = add(new CheckBox(L10n.get("acid.play_as_acid")), prev.pos("bl").add(UI.scale(0, 14)));
        acid.a = Boolean.TRUE.equals(NConfig.get(NConfig.Key.acidInstruments));
        acid.changed(a -> NConfig.set(NConfig.Key.acidInstruments, a));
        playBtn = add(new Button(UI.scale(110), L10n.get("bard.play"), () -> playing = !playing), acid.pos("bl").add(UI.scale(0, 10)));
        status = add(new Label(L10n.get("acidseq.hint"), UI.scale(460)), playBtn.pos("bl").add(UI.scale(0, 8)));
        status.setcolor(NStyle.border);
        pack();
    }

    private void pick(int s) {
        slot = s;
        lengthEntry.settext(String.valueOf(patterns[s].length));
    }

    /** The pattern to play next; the bot reads it at every bar, so edits are heard at the next bar. */
    public AcidPattern pattern() {
        return patterns[slot];
    }

    public int bpm() {
        return bpm;
    }

    public String instrument() {
        return instrument;
    }

    public void barStarted(double wallStart, double bpm) {
        this.barStart = wallStart;
        this.barBpm = bpm;
    }

    public void stopped(String why) {
        playing = false;
        barStart = -1;
        if (why != null)
            status.settext(why);
    }

    private void load() {
        Object b = NConfig.get(NConfig.Key.acidBpm);
        bpm = b instanceof Number ? Math.max(40, Math.min(220, ((Number) b).intValue())) : 125;
        Object raw = NConfig.get(NConfig.Key.acidPatterns);
        JSONArray arr = null;
        if (raw instanceof String && !((String) raw).isEmpty()) {
            try {
                arr = new JSONArray((String) raw);
            } catch (JSONException e) {
                System.out.println("[Acid] bad saved patterns: " + e.getMessage());
            }
        }
        for (int i = 0; i < patterns.length; i++) {
            JSONObject o = arr != null ? arr.optJSONObject(i) : null;
            patterns[i] = o != null ? AcidPattern.fromJson(o) : (i == 0 ? AcidPattern.demo() : AcidPattern.random(new Random(i * 31L)));
        }
    }

    private void save() {
        JSONArray arr = new JSONArray();
        for (AcidPattern p : patterns)
            arr.put(p.toJson());
        NConfig.set(NConfig.Key.acidPatterns, arr.toString());
        NConfig.set(NConfig.Key.acidBpm, bpm);
    }

    private int shownSlot = -1;
    private Boolean shownPlaying = null;

    @Override
    public void tick(double dt) {
        super.tick(dt);
        if (shownPlaying == null || shownPlaying != playing) {
            shownPlaying = playing;
            playBtn.change(L10n.get(playing ? "acidseq.stop" : "bard.play"));
        }
        if (shownSlot != slot) {
            shownSlot = slot;
            /* The pattern being edited and played: its letter in orange. */
            for (int i = 0; i < slotButtons.size(); i++)
                slotButtons.get(i).change(String.valueOf((char) ('A' + i)), i == slot ? NOTE : Color.WHITE);
        }
    }

    @Override
    public void wdgmsg(String msg, Object... args) {
        if (msg.equals("close")) {
            closed = true;
            playing = false;
            hide();
        }
        super.wdgmsg(msg, args);
    }

    /**
     * The step grid, a small piano roll: step numbers on top, 12 note rows (B at the top; sharps shaded like black keys),
     * then the Up, Down, Accent and Slide rows. Click a note cell to give the step that note, click it again for a rest.
     */
    private class Grid extends Widget {
        final int labelW = UI.scale(54), cellW = UI.scale(24), headH = UI.scale(14), noteH = UI.scale(14), gapH = UI.scale(6), toggleH = UI.scale(16);
        final String[] toggles = {L10n.get("acidseq.up"), L10n.get("acidseq.down"), L10n.get("acidseq.accent"), L10n.get("acidseq.slide")};
        final Color[] toggleOn = {new Color(126, 198, 194), new Color(96, 150, 200), ACCENT, new Color(230, 200, 70)};
        final Tex[] noteLabels = new Tex[12], toggleLabels = new Tex[4], stepLabels = new Tex[AcidPattern.STEPS];
        final boolean[] sharp = {false, true, false, true, false, false, true, false, true, false, true, false};

        Grid() {
            super(Coord.z);
            resize(Coord.of(labelW + AcidPattern.STEPS * cellW, headH + 12 * noteH + gapH + 4 * toggleH));
            Text.Foundry f = new Text.Foundry(Text.sans, 11).aa(true);
            for (int i = 0; i < 12; i++)
                noteLabels[i] = f.render(NOTE_NAMES[i], sharp[i] ? new Color(150, 150, 150) : Color.WHITE).tex();
            for (int i = 0; i < 4; i++)
                toggleLabels[i] = f.render(toggles[i], Color.WHITE).tex();
            for (int i = 0; i < AcidPattern.STEPS; i++)
                stepLabels[i] = f.render(String.valueOf(i + 1), i % 4 == 0 ? Color.WHITE : new Color(130, 130, 130)).tex();
        }

        int playStep() {
            double bs = barStart;
            if (!playing || bs < 0)
                return -1;
            double step = 60.0 / barBpm / 4;
            double t = System.currentTimeMillis() / 1000.0 - bs;
            /* The bot announces a bar just before it starts: until then, show the end of the last one. */
            return Math.floorMod((int) Math.floor(t / step), Math.max(1, pattern().length));
        }

        private void label(GOut g, Tex t, int y, int h) {
            /* The last cell's colour would tint the label. */
            g.chcolor();
            g.image(t, Coord.of(labelW - t.sz().x - UI.scale(6), y + (h - t.sz().y) / 2));
        }

        @Override
        public void draw(GOut g) {
            AcidPattern p = pattern();
            int head = playStep();
            /* Step numbers; the playing step's number is marked. */
            for (int i = 0; i < AcidPattern.STEPS; i++) {
                int x = labelW + i * cellW;
                if (i == head) {
                    g.chcolor(NOTE);
                    g.frect(Coord.of(x + 1, 0), Coord.of(cellW - 2, headH - 1));
                }
                g.chcolor();
                Tex t = stepLabels[i];
                g.image(t, Coord.of(x + (cellW - t.sz().x) / 2, (headH - t.sz().y) / 2));
            }
            for (int row = 0; row < 12; row++) {
                int n = 11 - row;
                int y = headH + row * noteH;
                label(g, noteLabels[n], y, noteH);
                for (int i = 0; i < AcidPattern.STEPS; i++) {
                    int x = labelW + i * cellW;
                    Color bg = i >= p.length ? OFF : sharp[n] ? SHARP_ROW : ((i / 4) % 2 == 0 ? CELL : CELL_ALT);
                    g.chcolor(bg);
                    g.frect(Coord.of(x + 1, y + 1), Coord.of(cellW - 2, noteH - 2));
                    if (p.on[i] && p.note[i] == n && i < p.length) {
                        g.chcolor(p.accent[i] ? ACCENT : NOTE);
                        g.frect(Coord.of(x + 2, y + 2), Coord.of(cellW - 4, noteH - 4));
                    }
                }
            }
            int ty = headH + 12 * noteH + gapH;
            for (int r = 0; r < 4; r++) {
                int y = ty + r * toggleH;
                label(g, toggleLabels[r], y, toggleH);
                for (int i = 0; i < AcidPattern.STEPS; i++) {
                    int x = labelW + i * cellW;
                    boolean v = r == 0 ? p.octave[i] == 1 : r == 1 ? p.octave[i] == -1 : r == 2 ? p.accent[i] : p.slide[i];
                    g.chcolor(i >= p.length ? OFF : (v ? toggleOn[r] : CELL));
                    g.frect(Coord.of(x + 1, y + 1), Coord.of(cellW - 2, toggleH - 2));
                }
            }
            /* The playing step: an outline down the whole column, so the cells stay readable. */
            if (head >= 0 && head < p.length) {
                g.chcolor(Color.WHITE);
                int x = labelW + head * cellW;
                g.rect(Coord.of(x, headH), Coord.of(cellW, sz.y - headH));
            }
            g.chcolor();
        }

        @Override
        public boolean mousedown(MouseDownEvent ev) {
            if (ev.b != 1 || ev.c.x < labelW || ev.c.y < headH)
                return super.mousedown(ev);
            int i = (ev.c.x - labelW) / cellW;
            if (i < 0 || i >= AcidPattern.STEPS)
                return true;
            AcidPattern p = pattern();
            int ty = headH + 12 * noteH + gapH;
            if (ev.c.y < headH + 12 * noteH) {
                int n = 11 - (ev.c.y - headH) / noteH;
                if (p.on[i] && p.note[i] == n) {
                    p.on[i] = false;
                } else {
                    p.note[i] = n;
                    p.on[i] = true;
                }
            } else if (ev.c.y >= ty) {
                int r = (ev.c.y - ty) / toggleH;
                if (r == 0) p.octave[i] = p.octave[i] == 1 ? 0 : 1;
                else if (r == 1) p.octave[i] = p.octave[i] == -1 ? 0 : -1;
                else if (r == 2) p.accent[i] = !p.accent[i];
                else if (r == 3) p.slide[i] = !p.slide[i];
            } else {
                return true;
            }
            save();
            return true;
        }
    }
}

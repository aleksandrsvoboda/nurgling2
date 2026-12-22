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
import nurgling.NGameUI;
import nurgling.NStyle;
import nurgling.NUtils;
import nurgling.actions.Action;
import nurgling.actions.Results;
import nurgling.i18n.L10n;
import nurgling.music.Arranger;
import nurgling.music.Instruments;
import nurgling.music.Keyboard;
import nurgling.music.MidiWriter;
import nurgling.music.OpenKeyboard;
import nurgling.music.Performer;
import nurgling.music.Song;
import nurgling.music.acid.AcidKnobs;
import nurgling.music.acid.AcidPattern;
import nurgling.sessions.BotExecutor;
import nurgling.tasks.WaitUntilTime;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.awt.Color;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * A 303-style step sequencer and the 303's knobs. Four patterns of 16 steps (note, octave up/down, accent, slide), a
 * chain of patterns, a tempo. It is a window of its own: Play starts a background player that loops the chain (or the
 * pattern being edited) on your instrument, Stop ends it. Save as song writes the chain into the songs folder, with
 * accents, slides and the knobs, for Bard and Band to play later.
 */
public class AcidSequencerWnd extends Window {
    private static final String[] NOTE_NAMES = {"C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B"};
    private static final Color CELL = new Color(40, 52, 54), CELL_ALT = new Color(52, 66, 68), OFF = new Color(30, 34, 35);
    private static final Color SHARP_ROW = new Color(30, 38, 40);
    private static final Color NOTE = new Color(240, 140, 50), ACCENT = new Color(255, 80, 60);
    /** How long before a bar starts to build it and start sending it. */
    private static final double PREPARE = 0.35;

    public volatile boolean playing = false;
    private final AcidPattern[] patterns = new AcidPattern[4];
    private volatile int slot = 0;
    private volatile int bpm;
    private volatile String instrument = Instruments.ANY;
    private volatile String chain;
    private final AcidKnobs knobs = AcidKnobs.current();
    /** Set by the player: when the current bar started (wall clock), its tempo and which pattern it plays, for the playhead. */
    private volatile double barStart = -1, barBpm = 120;
    private volatile int barSlot = -1;
    private Thread player = null;

    private final StatusText status;
    private final Button playBtn, waveBtn;
    private final TextEntry lengthEntry, nameEntry, repeatEntry;
    private final List<Button> slotButtons = new ArrayList<>();

    public AcidSequencerWnd() {
        super(UI.scale(new Coord(480, 360)), L10n.get("acidseq.wnd_title"));
        load();
        Grid grid = add(new Grid(), Coord.z);

        /* The 303's knobs, heard by you at once and by Nurgling listeners within a few notes. */
        Widget prev = null;
        String[] knobNames = {L10n.get("acidseq.cutoff"), L10n.get("acidseq.resonance"), L10n.get("acidseq.envmod"), L10n.get("acidseq.decay"), L10n.get("acidseq.accent")};
        for (int k = 0; k < AcidKnobs.COUNT; k++) {
            final int knob = k;
            AcidKnob w = new AcidKnob(knobNames[k], () -> knobs.v[knob], v -> {
                knobs.set(knob, v);
                knobs.save();
            });
            prev = add(w, prev == null ? grid.pos("bl").add(UI.scale(4, 10)) : prev.pos("ur").add(UI.scale(14, 0)));
        }
        waveBtn = add(new Button(UI.scale(80), "", () -> {
            knobs.square = !knobs.square;
            knobs.save();
            showWave();
        }), prev.pos("ur").add(UI.scale(18, 6)));
        showWave();
        Widget knobRow = prev;

        /* Patterns: the buttons share one row. */
        Label pl = add(new Label(L10n.get("acidseq.pattern")), Coord.of(0, knobRow.pos("bl").y + UI.scale(14)));
        int by = pl.c.y - UI.scale(4);
        int bx = pl.pos("ur").x + UI.scale(6);
        for (int i = 0; i < patterns.length; i++) {
            final int s = i;
            Button b = add(new Button(UI.scale(30), String.valueOf((char) ('A' + i)), () -> pick(s)), Coord.of(bx, by));
            slotButtons.add(b);
            bx = b.pos("ur").x + UI.scale(6);
        }
        Button rnd = add(new Button(UI.scale(90), L10n.get("acidseq.random"), () -> {
            patterns[slot] = AcidPattern.random(new Random());
            save();
        }), Coord.of(bx + UI.scale(8), by));
        add(new Button(UI.scale(70), L10n.get("acidseq.clear"), () -> {
            patterns[slot] = new AcidPattern();
            save();
        }), rnd.pos("ur").add(UI.scale(6, 0)));

        prev = add(new Label(L10n.get("acidseq.bpm")), Coord.of(0, by + UI.scale(36)));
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

        /* The chain: pattern letters played in turn, e.g. AABA. Empty plays the pattern being edited. */
        prev = add(new Label(L10n.get("acidseq.chain")), prev.pos("bl").add(UI.scale(0, 14)));
        TextEntry chainEntry = add(new TextEntry(UI.scale(120), chain) {
            @Override protected void changed() {
                super.changed();
                chain = cleanChain(text());
                NConfig.set(NConfig.Key.acidChain, chain);
            }
        }, prev.pos("ur").add(UI.scale(8, 0)));
        add(new Label(L10n.get("acidseq.chain_hint")), chainEntry.pos("ur").add(UI.scale(10, 0)));

        /* Save the chain as a song for Bard and Band. */
        prev = add(new Label(L10n.get("acidseq.song_name")), prev.pos("bl").add(UI.scale(0, 14)));
        nameEntry = add(new TextEntry(UI.scale(150), L10n.get("acidseq.default_name")), prev.pos("ur").add(UI.scale(8, 0)));
        Label rl = add(new Label(L10n.get("acidseq.repeat")), nameEntry.pos("ur").add(UI.scale(12, 0)));
        repeatEntry = add(new TextEntry(UI.scale(36), "4"), rl.pos("ur").add(UI.scale(6, 0)));
        add(new Button(UI.scale(110), L10n.get("bard.save_edit"), this::saveSong), repeatEntry.pos("ur").add(UI.scale(10, -4)));

        CheckBox acid = add(new CheckBox(L10n.get("acid.play_as_acid")), prev.pos("bl").add(UI.scale(0, 16)));
        acid.a = Boolean.TRUE.equals(NConfig.get(NConfig.Key.acidInstruments));
        acid.changed(a -> NConfig.set(NConfig.Key.acidInstruments, a));
        playBtn = add(new Button(UI.scale(110), L10n.get("bard.play"), this::togglePlay), acid.pos("bl").add(UI.scale(0, 10)));
        status = add(new StatusText(grid.sz.x, L10n.get("acidseq.hint")), playBtn.pos("bl").add(UI.scale(0, 8)));
        pack();
    }

    private void showWave() {
        waveBtn.change(L10n.get(knobs.square ? "acidseq.square" : "acidseq.saw"));
    }

    private void pick(int s) {
        slot = s;
        lengthEntry.settext(String.valueOf(patterns[s].length));
    }

    /** The pattern being edited. */
    private AcidPattern pattern() {
        return patterns[slot];
    }

    static String cleanChain(String s) {
        StringBuilder b = new StringBuilder();
        for (char c : s.toUpperCase(Locale.ROOT).toCharArray())
            if (c >= 'A' && c <= 'D')
                b.append(c);
        return b.toString();
    }

    /** The pattern slot for bar number {@code bar}: from the chain, or the pattern being edited. */
    private int slotFor(int bar) {
        String c = chain;
        return (c == null || c.isEmpty()) ? slot : c.charAt(bar % c.length()) - 'A';
    }

    private void togglePlay() {
        if (player != null && player.isAlive()) {
            player.interrupt();
            player = null;
            playing = false;
            barStart = -1;
            return;
        }
        playing = true;
        player = BotExecutor.runAsync(L10n.get("acidseq.wnd_title"), new Player());
        if (player == null)
            playing = false;
    }

    /** Loops the chain on the instrument, bar after bar on one clock, until Stop or the window closes. */
    private class Player implements Action {
        @Override
        public Results run(NGameUI gui) throws InterruptedException {
            Keyboard kb = null;
            try {
                OpenKeyboard open = new OpenKeyboard(instrument);
                if (!open.run(gui).IsSuccess())
                    return Results.FAIL();
                kb = open.keyboard;
                double t0 = Keyboard.now() + Performer.START_DELAY;
                for (int bar = 0; playing && kb.isOpen(); bar++) {
                    int s = slotFor(bar);
                    AcidPattern p = patterns[s];
                    int tempo = bpm;
                    Arranger.Arrangement arr = Arranger.exact(p.bar(tempo), kb.maxPoly);
                    barStart = t0;
                    barBpm = tempo;
                    barSlot = s;
                    if (!Performer.performBar(kb, arr, t0))
                        break;
                    t0 += p.barLength(tempo);
                    double next = t0;
                    NUtils.addTask(new WaitUntilTime(next - PREPARE, () -> playing));
                }
                return Results.SUCCESS();
            } finally {
                playing = false;
                barStart = -1;
                if (kb != null)
                    kb.close();
            }
        }
    }

    /** Writes the chain (or the pattern being edited), repeated, with its accents, slides and knobs, into the songs folder. */
    private void saveSong() {
        int repeat;
        try {
            repeat = Math.max(1, Math.min(64, Integer.parseInt(repeatEntry.text().trim())));
        } catch (NumberFormatException e) {
            repeat = 4;
        }
        String c = chain;
        int bars = ((c == null || c.isEmpty()) ? 1 : c.length()) * repeat;
        double spb = 60.0 / bpm;
        double t = 0;
        List<Song.Note> notes = new ArrayList<>();
        for (int bar = 0; bar < bars; bar++) {
            AcidPattern p = patterns[slotFor(bar)];
            for (Arranger.PlayNote n : p.bar(bpm)) {
                /* A slide is written as an overlap, which Bard plays as a tie. */
                double off = n.tieNext ? n.off + 0.02 : n.off;
                notes.add(new Song.Note(n.key + Arranger.LOW_PITCH, t + n.on, t + off, n.accent ? 115 : 90));
            }
            t += p.barLength(bpm);
        }
        if (notes.isEmpty()) {
            status.settext(L10n.get("bard.nothing_to_save"));
            return;
        }
        File f = MidiWriter.freeName(nameEntry.text().trim().isEmpty() ? L10n.get("acidseq.default_name") : nameEntry.text().trim());
        try {
            /* Times kept and the loop end marked, so a pattern that starts or ends with a rest loops in time. */
            MidiWriter.write(f, "303 line", notes, knobs.toText(), t, false);
            status.settext(L10n.get("bard.saved_as", f.getName()));
        } catch (IOException e) {
            status.settext(e.getMessage());
        }
    }

    private void load() {
        Object b = NConfig.get(NConfig.Key.acidBpm);
        bpm = b instanceof Number ? Math.max(40, Math.min(220, ((Number) b).intValue())) : 125;
        Object ch = NConfig.get(NConfig.Key.acidChain);
        chain = ch instanceof String ? cleanChain((String) ch) : "";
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
        if (player != null && !player.isAlive()) {
            player = null;
            playing = false;
        }
        if (shownPlaying == null || shownPlaying != playing) {
            shownPlaying = playing;
            playBtn.change(L10n.get(playing ? "acidseq.stop" : "bard.play"));
        }
        if (shownSlot != slot) {
            shownSlot = slot;
            /* The pattern being edited: its letter in orange. */
            for (int i = 0; i < slotButtons.size(); i++)
                slotButtons.get(i).change(String.valueOf((char) ('A' + i)), i == slot ? NOTE : Color.WHITE);
        }
    }

    @Override
    public void wdgmsg(String msg, Object... args) {
        if (msg.equals("close")) {
            if (player != null && player.isAlive())
                player.interrupt();
            playing = false;
            hide();
            return;
        }
        super.wdgmsg(msg, args);
    }

    /**
     * Orange text wrapped to a fixed width, also after {@link #settext}. (A haven Label re-renders on one line when its
     * colour or text changes, which widened the window to the hint's full length.)
     */
    private static class StatusText extends Widget {
        private final int w;
        private Text text;

        StatusText(int w, String s) {
            super(Coord.z);
            this.w = w;
            settext(s);
        }

        void settext(String s) {
            if (text != null && s.equals(text.text))
                return;
            if (text != null)
                text.dispose();
            text = Text.std.renderwrap(s, NStyle.border, w);
            resize(Coord.of(w, text.sz().y));
        }

        @Override
        public void draw(GOut g) {
            g.image(text.tex(), Coord.z);
        }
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
            if (!playing || bs < 0 || barSlot != slot)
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

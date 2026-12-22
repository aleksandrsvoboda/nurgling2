package nurgling.widgets.music;

import haven.Coord;
import haven.GOut;
import haven.Tex;
import haven.Text;
import haven.UI;
import haven.Widget;
import nurgling.i18n.L10n;
import nurgling.music.acid.AcidPattern;
import nurgling.music.acid.Drum909;

import java.awt.Color;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/**
 * A 16-step pattern editor. In 303 mode: twelve note rows (B at the top; sharps shaded like black keys), then Up, Down,
 * Accent and Slide; click a note cell to give the step that note, again for a rest. In drum mode: a row per drum machine
 * voice (kick at the bottom), any number of them on a step (the step's note is a mask of voices), then Accent.
 */
public class StepGrid extends Widget {
    public enum Mode { SYNTH, DRUMS }

    static final String[] NOTE_NAMES = {"C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B"};
    static final Color CELL = new Color(54, 68, 70), CELL_ALT = new Color(66, 82, 84), OFF = new Color(30, 34, 35);
    static final Color SHARP_ROW = new Color(30, 38, 40);
    static final Color NOTE = new Color(240, 140, 50), ACCENT = new Color(255, 80, 60);
    private static final Color[] TOGGLE_ON = {new Color(126, 198, 194), new Color(96, 150, 200), ACCENT, new Color(230, 200, 70)};
    private static final boolean[] SHARP = {false, true, false, true, false, false, true, false, true, false, true, false};

    private final Supplier<AcidPattern> pattern;
    private final Runnable edited;
    private final IntSupplier playStep;
    private Mode mode = Mode.SYNTH;

    final int labelW = UI.scale(54), cellW = UI.scale(24), headH = UI.scale(14), gapH = UI.scale(6), toggleH = UI.scale(16);
    private final Tex[] noteLabels = new Tex[12], stepLabels = new Tex[AcidPattern.STEPS];
    private final Tex[] synthToggles, drumRows;

    /**
     * @param pattern  the pattern shown and edited (read every frame, so switching patterns needs no rebuild)
     * @param edited   told after every click that changed the pattern
     * @param playStep the step playing now, or -1
     */
    public StepGrid(Supplier<AcidPattern> pattern, Runnable edited, IntSupplier playStep) {
        super(Coord.z);
        this.pattern = pattern;
        this.edited = edited;
        this.playStep = playStep;
        Text.Foundry f = new Text.Foundry(Text.sans, 11).aa(true);
        for (int i = 0; i < 12; i++)
            noteLabels[i] = f.render(NOTE_NAMES[i], SHARP[i] ? new Color(150, 150, 150) : Color.WHITE).tex();
        for (int i = 0; i < AcidPattern.STEPS; i++)
            stepLabels[i] = f.render(String.valueOf(i + 1), i % 4 == 0 ? Color.WHITE : new Color(130, 130, 130)).tex();
        String[] t = {L10n.get("acidseq.up"), L10n.get("acidseq.down"), L10n.get("acidseq.accent"), L10n.get("acidseq.slide")};
        synthToggles = new Tex[t.length];
        for (int i = 0; i < t.length; i++)
            synthToggles[i] = f.render(t[i], Color.WHITE).tex();
        drumRows = new Tex[Drum909.VOICES];
        for (int i = 0; i < drumRows.length; i++)
            drumRows[i] = f.render(L10n.get("music.drum.v" + i), Color.WHITE).tex();
        mode(Mode.SYNTH);
    }

    public void mode(Mode m) {
        mode = m;
        resize(Coord.of(labelW + AcidPattern.STEPS * cellW, headH + rowsH() + gapH + toggles() * toggleH));
    }

    private int noteH() {
        return UI.scale(14);
    }

    private int rows() {
        return mode == Mode.SYNTH ? 12 : Drum909.VOICES;
    }

    private int rowsH() {
        return rows() * noteH();
    }

    private int toggles() {
        return mode == Mode.SYNTH ? 4 : 1;
    }

    private void label(GOut g, Tex t, int y, int h) {
        g.chcolor();
        g.image(t, Coord.of(labelW - t.sz().x - UI.scale(6), y + (h - t.sz().y) / 2));
    }

    @Override
    public void draw(GOut g) {
        AcidPattern p = pattern.get();
        if (p == null)
            return;
        int head = playStep.getAsInt();
        int noteH = noteH();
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
        for (int row = 0; row < rows(); row++) {
            int n = rows() - 1 - row;
            int y = headH + row * noteH;
            label(g, mode == Mode.SYNTH ? noteLabels[n] : drumRows[n], y, noteH);
            for (int i = 0; i < AcidPattern.STEPS; i++) {
                int x = labelW + i * cellW;
                Color bg = i >= p.length ? OFF : (mode == Mode.SYNTH && SHARP[n]) ? SHARP_ROW : ((i / 4) % 2 == 0 ? CELL : CELL_ALT);
                g.chcolor(bg);
                g.frect(Coord.of(x + 1, y + 1), Coord.of(cellW - 2, noteH - 2));
                boolean lit = mode == Mode.SYNTH ? p.note[i] == n : (p.note[i] & (1 << n)) != 0;
                if (p.on[i] && lit && i < p.length) {
                    g.chcolor(p.accent[i] ? ACCENT : NOTE);
                    g.frect(Coord.of(x + 2, y + 2), Coord.of(cellW - 4, noteH - 4));
                }
            }
        }
        int ty = headH + rowsH() + gapH;
        for (int r = 0; r < toggles(); r++) {
            int y = ty + r * toggleH;
            int kind = mode == Mode.SYNTH ? r : 2;
            label(g, mode == Mode.SYNTH ? synthToggles[r] : synthToggles[2], y, toggleH);
            for (int i = 0; i < AcidPattern.STEPS; i++) {
                int x = labelW + i * cellW;
                boolean v = kind == 0 ? p.octave[i] == 1 : kind == 1 ? p.octave[i] == -1 : kind == 2 ? p.accent[i] : p.slide[i];
                g.chcolor(i >= p.length ? OFF : (v ? TOGGLE_ON[kind] : CELL));
                g.frect(Coord.of(x + 1, y + 1), Coord.of(cellW - 2, toggleH - 2));
            }
        }
        if (head >= 0 && head < p.length) {
            g.chcolor(Color.WHITE);
            g.rect(Coord.of(labelW + head * cellW, headH), Coord.of(cellW, sz.y - headH));
        }
        g.chcolor();
    }

    @Override
    public boolean mousedown(MouseDownEvent ev) {
        if (ev.b != 1 || ev.c.x < labelW || ev.c.y < headH)
            return super.mousedown(ev);
        AcidPattern p = pattern.get();
        int i = (ev.c.x - labelW) / cellW;
        if (p == null || i < 0 || i >= AcidPattern.STEPS)
            return true;
        int ty = headH + rowsH() + gapH;
        if (ev.c.y < headH + rowsH()) {
            int n = rows() - 1 - (ev.c.y - headH) / noteH();
            if (mode == Mode.DRUMS) {
                int m = p.on[i] ? p.note[i] : 0;
                m ^= 1 << n;
                p.note[i] = m;
                p.on[i] = m != 0;
            } else if (p.on[i] && p.note[i] == n) {
                p.on[i] = false;
            } else {
                p.note[i] = n;
                p.on[i] = true;
            }
        } else if (ev.c.y >= ty) {
            int r = (ev.c.y - ty) / toggleH;
            int kind = mode == Mode.SYNTH ? r : 2;
            if (kind == 0) p.octave[i] = p.octave[i] == 1 ? 0 : 1;
            else if (kind == 1) p.octave[i] = p.octave[i] == -1 ? 0 : -1;
            else if (kind == 2) p.accent[i] = !p.accent[i];
            else if (kind == 3) p.slide[i] = !p.slide[i];
        } else {
            return true;
        }
        edited.run();
        return true;
    }
}

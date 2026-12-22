package nurgling.widgets.music;

import haven.Coord;
import haven.GOut;
import haven.Tex;
import haven.Text;
import haven.UI;
import haven.Widget;
import nurgling.music.Arranger;
import nurgling.music.Song;
import nurgling.music.acid.Drum909;
import nurgling.music.acid.DrumMap;
import nurgling.music.studio.TrackProject;

import javax.sound.midi.MidiChannel;
import javax.sound.midi.MidiSystem;
import javax.sound.midi.MidiUnavailableException;
import javax.sound.midi.Synthesizer;
import java.awt.Color;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleSupplier;

/**
 * The piano roll of a melody track: bars left to right (scrolling), pitches bottom to top.
 * <ul>
 * <li>Click empty space: a new note of the last used length; drag to make it longer. Click a note: pick it, drag it
 * to move it, drag its right end to change its length. Right-click a note: delete it.</li>
 * <li>Drag on the bar numbers: pick bars (for copy, duplicate, delete); a click there also sets the cursor.</li>
 * <li>Wheel: up and down; Shift+wheel: along the song; Ctrl+wheel: zoom.</li>
 * <li>Keys: Delete removes the picked note, Up/Down move it a semitone (Shift: an octave), Left/Right a grid step.</li>
 * </ul>
 * Notes snap to the grid. The keys the game's instruments have (three octaves) are lighter; notes outside them are
 * moved into range when played.
 */
public class PianoRoll extends Widget {
    static final Color BG = new Color(26, 32, 33), ROW = new Color(40, 50, 52), ROW_BLACK = new Color(33, 41, 43);
    static final Color OUT_ROW = new Color(30, 30, 33), BEAT = new Color(58, 70, 72), BAR = new Color(110, 125, 128);
    static final Color NOTE = new Color(126, 198, 194), ACCENTED = new Color(240, 140, 50), PICKED = Color.WHITE;
    static final Color AFTER = new Color(0, 0, 0, 110), SEL = new Color(240, 140, 50, 50);
    private static final boolean[] BLACK = {false, true, false, true, false, false, true, false, true, false, true, false};
    private static final String[] NAMES = {"C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B"};

    private final DoubleSupplier playhead;
    private final Runnable edited;
    private TrackProject project;
    private TrackProject.Track track;

    final int keyW = UI.scale(40), rulerH = UI.scale(14), barH = UI.scale(8);
    private final int rowH = UI.scale(9);
    private double pxPerSec = UI.scale(60);
    private double scrollX = 0; // seconds at the left edge
    private int topPitch = 86;

    /** Grid step, in beats. */
    public double snapBeats = 0.5;
    private double lastLen = -1;
    /** The picked note (an element of the track's list), or null. */
    public Song.Note picked = null;
    /** Seconds, or -1: where pasting goes. */
    public double cursor = -1;
    /** Picked bars, [from, to), or -1. */
    public int selFrom = -1, selTo = -1;

    private enum Drag { NONE, MOVE, RESIZE, BARS, SCROLL }
    private Drag drag = Drag.NONE;
    private UI.Grab grab = null;
    private double grabOn, grabT;
    private int grabBar;
    private boolean changed;

    private final Text.Foundry font = new Text.Foundry(Text.sans, 9).aa(true);
    private final Tex[] cLabels = new Tex[11];
    private final Tex[] drumLabels = new Tex[Drum909.VOICES];
    private final List<Tex> barLabels = new ArrayList<>();

    public PianoRoll(Coord sz, DoubleSupplier playhead, Runnable edited) {
        super(sz);
        this.playhead = playhead;
        this.edited = edited;
        setcanfocus(true);
        for (int o = 0; o < cLabels.length; o++)
            cLabels[o] = font.render("C" + (o - 1), Color.WHITE).tex();
        for (int v = 0; v < drumLabels.length; v++)
            drumLabels[v] = font.render(Drum909.NAMES[v], Color.WHITE).tex();
    }

    public void show(TrackProject p, TrackProject.Track t) {
        boolean other = t != track;
        project = p;
        track = t;
        if (picked != null && (t == null || !t.notes.contains(picked)))
            picked = null;
        if (other) {
            scrollX = 0;
            selFrom = selTo = -1;
            cursor = -1;
            fitPitch();
        }
    }

    /** Scrolls to the notes (or the game's range when there are none). */
    public void fitPitch() {
        int lo = 127, hi = 0;
        if (track != null)
            for (Song.Note n : track.notes) {
                lo = Math.min(lo, n.pitch);
                hi = Math.max(hi, n.pitch);
            }
        if (lo > hi) {
            lo = Arranger.LOW_PITCH + 6;
            hi = Arranger.LOW_PITCH + 30;
        }
        topPitch = Math.min(127, Math.max(rows() - 1, (lo + hi) / 2 + rows() / 2));
    }

    private int rows() {
        return Math.max(1, (sz.y - rulerH - barH) / rowH);
    }

    private double beat() {
        return project == null ? 0.5 : project.beatSeconds();
    }

    private double bar() {
        return 4 * beat();
    }

    private double snap() {
        return snapBeats * beat();
    }

    private double snapT(double t) {
        double s = snap();
        return Math.max(0, Math.round(t / s) * s);
    }

    private double floorT(double t) {
        double s = snap();
        return Math.max(0, Math.floor(t / s + 1e-6) * s);
    }

    private int gridW() {
        return sz.x - keyW;
    }

    private int x(double t) {
        return keyW + (int) Math.round((t - scrollX) * pxPerSec);
    }

    private double t(int x) {
        return scrollX + (x - keyW) / pxPerSec;
    }

    private int y(int pitch) {
        return rulerH + (topPitch - pitch) * rowH;
    }

    private int pitch(int y) {
        return topPitch - Math.floorDiv(y - rulerH, rowH);
    }

    private double length() {
        return track == null ? 0 : Math.max(bar(), track.length);
    }

    private boolean inGame(int p) {
        return p >= Arranger.LOW_PITCH && p < Arranger.LOW_PITCH + Arranger.KEYS;
    }

    @Override
    public void draw(GOut g) {
        g.chcolor(BG);
        g.frect(Coord.z, sz);
        if (track == null) {
            g.chcolor();
            return;
        }
        int bottom = sz.y - barH;
        /* Rows. */
        for (int r = 0; r < rows(); r++) {
            int p = topPitch - r;
            int yy = rulerH + r * rowH;
            g.chcolor(!inGame(p) ? OUT_ROW : BLACK[Math.floorMod(p, 12)] ? ROW_BLACK : ROW);
            g.frect(Coord.of(keyW, yy), Coord.of(gridW(), rowH - 1));
            Tex label = null;
            if (track.drums) {
                int v = DrumMap.voiceOfGm(p);
                if (v >= 0 && p == DrumMap.GM[v])
                    label = drumLabels[v];
            } else if (Math.floorMod(p, 12) == 0 && p / 12 < cLabels.length) {
                label = cLabels[p / 12];
            }
            g.chcolor(BLACK[Math.floorMod(p, 12)] ? new Color(20, 20, 20) : new Color(200, 200, 200));
            g.frect(Coord.of(0, yy), Coord.of(keyW - 2, rowH - 1));
            if (label != null) {
                g.chcolor(Color.BLACK);
                g.frect(Coord.of(0, yy), Coord.of(Math.min(keyW - 2, label.sz().x + 2), rowH - 1));
                g.chcolor();
                g.image(label, Coord.of(1, yy + (rowH - label.sz().y) / 2));
            }
        }
        /* Beats and bars. */
        double b = beat();
        int firstBeat = (int) Math.floor(scrollX / b);
        for (int k = firstBeat; ; k++) {
            int xx = x(k * b);
            if (xx > sz.x)
                break;
            if (xx < keyW)
                continue;
            boolean isBar = k % 4 == 0;
            g.chcolor(isBar ? BAR : BEAT);
            g.line(Coord.of(xx, isBar ? 0 : rulerH), Coord.of(xx, bottom), 1);
            if (isBar) {
                int n = k / 4;
                while (barLabels.size() <= n)
                    barLabels.add(font.render(String.valueOf(barLabels.size() + 1), Color.WHITE).tex());
                g.chcolor();
                g.image(barLabels.get(n), Coord.of(xx + 2, 1));
            }
        }
        /* Picked bars. */
        if (selFrom >= 0 && selTo > selFrom) {
            int x0 = Math.max(keyW, x(selFrom * bar())), x1 = Math.min(sz.x, x(selTo * bar()));
            if (x1 > x0) {
                g.chcolor(SEL);
                g.frect(Coord.of(x0, 0), Coord.of(x1 - x0, bottom));
            }
        }
        /* Notes. */
        for (Song.Note n : track.notes) {
            int x0 = x(n.on), x1 = x(n.off);
            int yy = y(n.pitch);
            if (x1 < keyW || x0 > sz.x || yy < rulerH || yy >= bottom - rowH + 1)
                continue;
            x0 = Math.max(keyW, x0);
            g.chcolor(n == picked ? PICKED : n.velocity >= 100 ? ACCENTED : NOTE);
            g.frect(Coord.of(x0, yy), Coord.of(Math.max(2, x1 - x0 - 1), rowH - 1));
        }
        /* Past the track's end. */
        int end = x(length());
        if (end < sz.x) {
            g.chcolor(AFTER);
            g.frect(Coord.of(Math.max(keyW, end), rulerH), Coord.of(sz.x - Math.max(keyW, end), bottom - rulerH));
            g.chcolor(BAR);
            if (end >= keyW)
                g.line(Coord.of(end, 0), Coord.of(end, bottom), 2);
        }
        if (cursor >= 0 && x(cursor) >= keyW) {
            g.chcolor(Color.YELLOW);
            g.line(Coord.of(x(cursor), 0), Coord.of(x(cursor), bottom), 1);
        }
        double ph = playhead.getAsDouble();
        if (ph >= 0 && x(ph) >= keyW) {
            g.chcolor(Color.WHITE);
            g.line(Coord.of(x(ph), 0), Coord.of(x(ph), bottom), 1);
        }
        /* Scroll bar. */
        double total = Math.max(length() + bar(), scrollX + gridW() / pxPerSec);
        g.chcolor(new Color(20, 24, 25));
        g.frect(Coord.of(keyW, bottom), Coord.of(gridW(), barH));
        int bx = keyW + (int) (scrollX / total * gridW());
        int bw = Math.max(UI.scale(16), (int) (gridW() / pxPerSec / total * gridW()));
        g.chcolor(BAR);
        g.frect(Coord.of(bx, bottom + 1), Coord.of(Math.min(bw, sz.x - bx), barH - 2));
        g.chcolor();
    }

    private Song.Note noteAt(Coord c) {
        if (track == null)
            return null;
        int p = pitch(c.y);
        double t = t(c.x);
        Song.Note best = null;
        for (Song.Note n : track.notes)
            if (n.pitch == p && t >= n.on && t <= n.off)
                best = n;
        return best;
    }

    private void replace(Song.Note from, Song.Note to) {
        List<Song.Note> out = new ArrayList<>(track.notes);
        int i = out.indexOf(from);
        if (i < 0)
            return;
        if (to == null)
            out.remove(i);
        else
            out.set(i, to);
        track.notes = out;
        picked = to;
        changed = true;
    }

    private void add(Song.Note n) {
        List<Song.Note> out = new ArrayList<>(track.notes);
        out.add(n);
        out.sort((a, b) -> Double.compare(a.on, b.on));
        track.notes = out;
        picked = n;
        changed = true;
    }

    /** The track grows to whole bars covering its notes. */
    private void grow() {
        double end = 0;
        for (Song.Note n : track.notes)
            end = Math.max(end, n.off);
        if (end > track.length - 1e-6)
            track.length = Math.ceil(end / bar() - 1e-6) * bar();
    }

    @Override
    public boolean mousedown(MouseDownEvent ev) {
        if (track == null)
            return super.mousedown(ev);
        if (parent != null)
            parent.setfocus(this);
        Coord c = ev.c;
        int bottom = sz.y - barH;
        changed = false;
        if (c.y >= bottom && c.x >= keyW) {
            drag = Drag.SCROLL;
            grabT = c.x;
            grabOn = scrollX;
        } else if (c.y < rulerH && c.x >= keyW) {
            int b = Math.max(0, (int) Math.floor(t(c.x) / bar()));
            cursor = snapT(t(c.x));
            selFrom = b;
            selTo = b + 1;
            grabBar = b;
            drag = Drag.BARS;
        } else if (c.x >= keyW) {
            Song.Note n = noteAt(c);
            if (ev.b == 3) {
                if (n != null) {
                    replace(n, null);
                    finish();
                }
                return true;
            }
            if (ev.b != 1)
                return true;
            if (n != null) {
                picked = n;
                boolean edge = x(n.off) - c.x <= UI.scale(5) && x(n.off) - x(n.on) > UI.scale(8);
                drag = edge ? Drag.RESIZE : Drag.MOVE;
                grabOn = n.on;
                grabT = t(c.x);
                audition(n.pitch);
            } else {
                double on = floorT(t(c.x));
                double len = lastLen > 0 ? lastLen : snap();
                Song.Note nn = new Song.Note(pitch(c.y), on, on + len, 90);
                add(nn);
                drag = Drag.RESIZE;
                grabOn = on;
                grabT = t(c.x);
                audition(nn.pitch);
            }
        } else {
            return true;
        }
        grab = ui.grabmouse(this);
        return true;
    }

    @Override
    public void mousemove(MouseMoveEvent ev) {
        super.mousemove(ev);
        if (grab == null || track == null)
            return;
        Coord c = ev.c;
        switch (drag) {
            case SCROLL: {
                double total = Math.max(length() + bar(), scrollX + gridW() / pxPerSec);
                scrollX = Math.max(0, grabOn + (c.x - grabT) / gridW() * total);
                break;
            }
            case BARS: {
                int b = Math.max(0, (int) Math.floor(t(c.x) / bar()));
                selFrom = Math.min(grabBar, b);
                selTo = Math.max(grabBar, b) + 1;
                break;
            }
            case MOVE: {
                if (picked == null)
                    break;
                double on = snapT(grabOn + t(c.x) - grabT);
                int p = Math.max(0, Math.min(127, pitch(c.y)));
                if (on != picked.on || p != picked.pitch) {
                    if (p != picked.pitch)
                        audition(p);
                    replace(picked, new Song.Note(p, on, on + (picked.off - picked.on), picked.velocity));
                }
                break;
            }
            case RESIZE: {
                if (picked == null)
                    break;
                double off = Math.max(picked.on + snap(), snapT(t(c.x)));
                if (Math.abs(off - picked.off) > 1e-6)
                    replace(picked, new Song.Note(picked.pitch, picked.on, off, picked.velocity));
                break;
            }
            default:
                break;
        }
    }

    @Override
    public boolean mouseup(MouseUpEvent ev) {
        if (grab != null) {
            grab.remove();
            grab = null;
            if ((drag == Drag.MOVE || drag == Drag.RESIZE) && picked != null)
                lastLen = picked.off - picked.on;
            drag = Drag.NONE;
            finish();
            return true;
        }
        return super.mouseup(ev);
    }

    private void finish() {
        if (changed) {
            grow();
            changed = false;
            edited.run();
        }
    }

    @Override
    public boolean mousewheel(MouseWheelEvent ev) {
        if (ui.modctrl) {
            double at = t(ev.c.x);
            pxPerSec = Math.max(UI.scale(8), Math.min(UI.scale(600), pxPerSec * (ev.a < 0 ? 1.25 : 0.8)));
            scrollX = Math.max(0, at - (ev.c.x - keyW) / pxPerSec);
        } else if (ui.modshift) {
            scrollX = Math.max(0, scrollX + ev.a * beat());
        } else {
            topPitch = Math.max(rows() - 1, Math.min(127, topPitch - ev.a * 3));
        }
        return true;
    }

    @Override
    public boolean keydown(KeyDownEvent ev) {
        if (picked == null || track == null)
            return super.keydown(ev);
        Song.Note n = picked;
        switch (ev.code) {
            case KeyEvent.VK_DELETE:
            case KeyEvent.VK_BACK_SPACE:
                replace(n, null);
                break;
            case KeyEvent.VK_UP:
            case KeyEvent.VK_DOWN: {
                int by = (ev.code == KeyEvent.VK_UP ? 1 : -1) * (ui.modshift ? 12 : 1);
                int p = Math.max(0, Math.min(127, n.pitch + by));
                replace(n, new Song.Note(p, n.on, n.off, n.velocity));
                audition(p);
                break;
            }
            case KeyEvent.VK_LEFT:
            case KeyEvent.VK_RIGHT: {
                double by = (ev.code == KeyEvent.VK_RIGHT ? 1 : -1) * snap();
                double on = Math.max(0, n.on + by);
                replace(n, new Song.Note(n.pitch, on, on + (n.off - n.on), n.velocity));
                break;
            }
            default:
                return super.keydown(ev);
        }
        finish();
        return true;
    }

    /** Scrolls so that {@code t} seconds is in view. */
    public void reveal(double t) {
        double w = gridW() / pxPerSec;
        if (t < scrollX || t > scrollX + w * 0.9)
            scrollX = Math.max(0, t - w * 0.1);
    }

    /* ------------------------------------------------------ hearing a note */

    private static Synthesizer synth = null;
    private static boolean noSynth = false;
    private int sounding = -1;
    private double soundingFor = 0;

    /** A short note on the PC's MIDI synth, so placing a note is heard. */
    private void audition(int pitch) {
        if (track == null || track.drums || noSynth)
            return;
        try {
            if (synth == null) {
                synth = MidiSystem.getSynthesizer();
                synth.open();
            }
            MidiChannel ch = synth.getChannels()[0];
            if (sounding >= 0)
                ch.noteOff(sounding);
            ch.noteOn(pitch, 80);
            sounding = pitch;
            soundingFor = 0.35;
        } catch (MidiUnavailableException e) {
            noSynth = true;
        }
    }

    @Override
    public void tick(double dt) {
        super.tick(dt);
        if (sounding >= 0 && (soundingFor -= dt) <= 0 && synth != null) {
            synth.getChannels()[0].noteOff(sounding);
            sounding = -1;
        }
    }
}

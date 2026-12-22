package nurgling.widgets.music;

import haven.Button;
import haven.Coord;
import haven.Dropbox;
import haven.GOut;
import haven.Label;
import haven.TextEntry;
import haven.UI;
import haven.Widget;
import nurgling.NConfig;
import nurgling.NGameUI;
import nurgling.NStyle;
import nurgling.NUtils;
import nurgling.i18n.L10n;
import nurgling.music.BandConductor;
import nurgling.music.Instruments;
import nurgling.music.Keyboard;
import nurgling.music.Song;
import nurgling.music.SongLibrary;
import nurgling.music.acid.AcidKnobs;
import nurgling.music.acid.AcidPattern;
import nurgling.music.acid.AcidPreview;
import nurgling.music.acid.Drum909;
import nurgling.music.studio.Stage;
import nurgling.music.studio.TrackProject;
import nurgling.widgets.nsettings.Panel;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import javax.sound.midi.InvalidMidiDataException;
import java.awt.Color;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Settings, Music, Track studio: make songs out of tracks. A 303 track or a drum track is four 16-step patterns and a
 * chain; any part of any song can come in as a track (that is how songs are combined). Projects save themselves after
 * every change; Save to Library writes the playable song. Preview plays it on this PC; Loop in game plays it on the
 * characters of the Music window's stage, one track each, and edits are heard from the next pass.
 */
public class TrackStudioPanel extends Panel {
    private TrackProject project;
    private TrackProject.Track track;
    private List<String> projects = new ArrayList<>();
    private List<String> songs = new ArrayList<>();
    private List<String> importParts = new ArrayList<>();
    private Song importSong = null;

    private final Dropbox<String> projectBox;
    private final TextEntry nameEntry, bpmEntry, swingEntry, trackName, chainEntry;
    private final Button muteBtn, soloBtn;
    private TextEntry stepsEntry;
    private final Widget trackRow, patternRow, notesRow, melodyRow;
    private final TextEntry barsEntry, abcEntry;
    private final Dropbox<String> snapBox;
    private List<Song.Note> clipboard = new ArrayList<>();
    private double clipboardLen = 0;
    private String shownBars = null;
    /** Grid steps: name and length in beats. */
    private static final String[] SNAP_NAMES = {"1/4", "1/8", "1/16", "1/8 T", "1/16 T"};
    private static final double[] SNAP_BEATS = {1, 0.5, 0.25, 1.0 / 3, 1.0 / 6};
    private final List<Button> slotButtons = new ArrayList<>();
    private final StepGrid grid;
    private final PianoRoll roll;
    private final Dropbox<String> importSongBox;
    private final Dropbox<String> importPartBox;
    private final WrapText status;
    private final Button previewBtn, loopBtn;
    private final AcidPreview preview = new AcidPreview();
    /** The preview with Play as acid off: the instruments' own (stand-in) sounds. */
    private final nurgling.music.PreviewPlayer plain = new nurgling.music.PreviewPlayer();
    private String shownTracks = null;
    private int shownSlot = -2;
    private boolean shownSolo = false;

    public TrackStudioPanel() {
        super(L10n.get("music.studio.title"));
        int x = UI.scale(10);
        /* Song (project) row. */
        Label sl = add(new Label(L10n.get("band.song")), Coord.of(x, UI.scale(42)));
        projectBox = add(new Dropbox<String>(UI.scale(170), 12, UI.scale(18)) {
            @Override protected String listitem(int i) { return projects.get(i); }
            @Override protected int listitems() { return projects.size(); }
            @Override protected void drawitem(GOut g, String item, int i) { g.text(item, Coord.of(UI.scale(3), UI.scale(1))); }
            @Override public void change(String item) {
                super.change(item);
                if (item != null)
                    openProject(item);
            }
        }, sl.pos("ur").add(UI.scale(6, -2)));
        Button nw = add(new Button(UI.scale(64), L10n.get("music.studio.new"), this::newProject), projectBox.pos("ur").add(UI.scale(6, -3)));
        Label bl = add(new Label(L10n.get("acidseq.bpm")), nw.pos("ur").add(UI.scale(14, 3)));
        bpmEntry = add(new TextEntry(UI.scale(40), "125") {
            @Override protected void changed() {
                super.changed();
                try {
                    project.setBpm(Integer.parseInt(text().trim()));
                    edited();
                } catch (NumberFormatException ignored) {
                }
            }
        }, bl.pos("ur").add(UI.scale(4, 0)));
        Label swl = add(new Label(L10n.get("music.studio.swing")), bpmEntry.pos("ur").add(UI.scale(12, 0)));
        swingEntry = add(new TextEntry(UI.scale(32), "0") {
            @Override protected void changed() {
                super.changed();
                try {
                    project.swing = Math.max(0, Math.min(50, Integer.parseInt(text().trim())));
                    edited();
                } catch (NumberFormatException ignored) {
                }
            }
        }, swl.pos("ur").add(UI.scale(4, 0)));
        Label nl = add(new Label(L10n.get("acidseq.song_name")), Coord.of(x, UI.scale(74)));
        nameEntry = add(new TextEntry(UI.scale(200), ""), nl.pos("ur").add(UI.scale(6, -2)));
        add(new Button(UI.scale(130), L10n.get("music.save_library"), this::saveToLibrary), nameEntry.pos("ur").add(UI.scale(6, -3)));

        /* Tracks row: rebuilt when tracks change. */
        trackRow = add(new Widget(Coord.of(UI.scale(560), UI.scale(26))), Coord.of(x, UI.scale(104)));

        /* Track name, remove, import a part of a song. */
        trackName = add(new TextEntry(UI.scale(120), "") {
            @Override protected void changed() {
                super.changed();
                if (track != null && !text().trim().isEmpty()) {
                    track.name = text().trim();
                    shownTracks = null;
                    edited();
                }
            }
        }, Coord.of(x, UI.scale(138)));
        Button rm = add(new Button(UI.scale(80), L10n.get("music.studio.remove"), this::removeTrack), trackName.pos("ur").add(UI.scale(4, -3)));
        /* Jam: mute and solo, heard from the next pass, in game and on the PC. */
        muteBtn = add(new Button(UI.scale(64), L10n.get("music.studio.mute"), () -> {
            if (track != null) {
                track.muted = !track.muted;
                shownTracks = null;
                edited();
            }
        }), rm.pos("ur").add(UI.scale(12, 0)));
        soloBtn = add(new Button(UI.scale(64), L10n.get("music.studio.solo"), () -> {
            if (track != null) {
                track.solo = !track.solo;
                shownTracks = null;
                edited();
            }
        }), muteBtn.pos("ur").add(UI.scale(4, 0)));
        Label il = add(new Label(L10n.get("music.studio.import")), Coord.of(x, UI.scale(170)));
        importSongBox = add(new Dropbox<String>(UI.scale(180), 12, UI.scale(18)) {
            @Override protected String listitem(int i) { return songs.get(i); }
            @Override protected int listitems() { return songs.size(); }
            @Override protected void drawitem(GOut g, String item, int i) { g.text(item.replaceFirst("(?i)\\.(midi?|abc)$", ""), Coord.of(UI.scale(3), UI.scale(1))); }
            @Override public void change(String item) {
                super.change(item);
                pickImportSong(item);
            }
        }, il.pos("ur").add(UI.scale(4, -2)));
        importPartBox = add(new Dropbox<String>(UI.scale(150), 10, UI.scale(18)) {
            @Override protected String listitem(int i) { return importParts.get(i); }
            @Override protected int listitems() { return importParts.size(); }
            @Override protected void drawitem(GOut g, String item, int i) { g.text(item, Coord.of(UI.scale(3), UI.scale(1))); }
        }, importSongBox.pos("ur").add(UI.scale(4, 0)));
        add(new Button(UI.scale(56), L10n.get("music.studio.add"), this::importPart), importPartBox.pos("ur").add(UI.scale(4, -3)));

        /* Pattern row (303 and drum tracks). */
        patternRow = add(new Widget(Coord.of(UI.scale(560), UI.scale(26))), Coord.of(x, UI.scale(200)));
        Label pl = patternRow.add(new Label(L10n.get("acidseq.pattern")), Coord.of(0, UI.scale(3)));
        int bx = pl.pos("ur").x + UI.scale(6);
        for (int i = 0; i < 4; i++) {
            final int s = i;
            Button b = patternRow.add(new Button(UI.scale(28), String.valueOf((char) ('A' + i)), () -> {
                if (track != null) {
                    track.slot = s;
                    stepsEntry.settext(String.valueOf(track.pattern().length));
                    edited();
                }
            }), Coord.of(bx, 0));
            slotButtons.add(b);
            bx = b.pos("ur").x + UI.scale(4);
        }
        Label cl = patternRow.add(new Label(L10n.get("acidseq.chain")), Coord.of(bx + UI.scale(8), UI.scale(3)));
        chainEntry = patternRow.add(new TextEntry(UI.scale(70), "") {
            @Override protected void changed() {
                super.changed();
                if (track != null) {
                    track.chain = cleanChain(text());
                    edited();
                }
            }
        }, cl.pos("ur").add(UI.scale(4, -3)));
        Label stl = patternRow.add(new Label(L10n.get("acidseq.steps")), chainEntry.pos("ur").add(UI.scale(8, 3)));
        stepsEntry = patternRow.add(new TextEntry(UI.scale(32), "16") {
            @Override protected void changed() {
                super.changed();
                try {
                    if (track != null) {
                        track.pattern().length = Math.max(1, Math.min(AcidPattern.STEPS, Integer.parseInt(text().trim())));
                        edited();
                    }
                } catch (NumberFormatException ignored) {
                }
            }
        }, stl.pos("ur").add(UI.scale(4, -3)));
        Button rnd = patternRow.add(new Button(UI.scale(72), L10n.get("acidseq.random"), this::randomise), stepsEntry.pos("ur").add(UI.scale(6, -3)));
        patternRow.add(new Button(UI.scale(56), L10n.get("acidseq.clear"), () -> {
            if (track != null) {
                track.patterns[track.slot] = new AcidPattern();
                edited();
            }
        }), rnd.pos("ur").add(UI.scale(4, 0)));

        /* Melody tracks: grid step, length in bars, notes typed as ABC. */
        melodyRow = add(new Widget(Coord.of(UI.scale(560), UI.scale(26))), Coord.of(x, UI.scale(200)));
        Label snl = melodyRow.add(new Label(L10n.get("music.studio.snap")), Coord.of(0, UI.scale(3)));
        List<String> snaps = java.util.Arrays.asList(SNAP_NAMES);
        snapBox = melodyRow.add(new Dropbox<String>(UI.scale(64), 5, UI.scale(18)) {
            @Override protected String listitem(int i) { return snaps.get(i); }
            @Override protected int listitems() { return snaps.size(); }
            @Override protected void drawitem(GOut g, String item, int i) { g.text(item, Coord.of(UI.scale(3), UI.scale(1))); }
            @Override public void change(String item) {
                if (item == null)
                    return;
                super.change(item);
                roll.snapBeats = SNAP_BEATS[snaps.indexOf(item)];
            }
        }, snl.pos("ur").add(UI.scale(4, 0)));
        snapBox.sel = SNAP_NAMES[1];
        Label bal = melodyRow.add(new Label(L10n.get("music.studio.bars")), snapBox.pos("ur").add(UI.scale(12, 0)));
        barsEntry = melodyRow.add(new TextEntry(UI.scale(36), "") {
            @Override protected void changed() {
                super.changed();
                try {
                    int bars = Math.max(1, Math.min(999, Integer.parseInt(text().trim())));
                    if (track != null && track.kind == TrackProject.Kind.NOTES) {
                        track.length = bars * project.barSeconds();
                        shownBars = text();
                        edited();
                    }
                } catch (NumberFormatException ignored) {
                }
            }
        }, bal.pos("ur").add(UI.scale(4, 0)));
        Label abl = melodyRow.add(new Label(L10n.get("music.studio.type")), barsEntry.pos("ur").add(UI.scale(12, 0)));
        abcEntry = melodyRow.add(new TextEntry(UI.scale(196), "") {
            @Override public void activate(String text) {
                addTyped();
            }
        }, abl.pos("ur").add(UI.scale(4, 0)));
        melodyRow.add(new Button(UI.scale(50), L10n.get("music.studio.add"), this::addTyped), abcEntry.pos("ur").add(UI.scale(4, -3)));

        /* Editor: the step grid, or the piano roll for melody tracks. */
        grid = add(new StepGrid(() -> track == null || track.kind == TrackProject.Kind.NOTES ? null : track.pattern(), this::edited, this::playStep), Coord.of(x, UI.scale(232)));
        roll = add(new PianoRoll(Coord.of(UI.scale(560), UI.scale(212)), this::playTime, this::edited), Coord.of(x, UI.scale(230)));
        roll.tooltip = haven.RichText.render(L10n.get("music.studio.roll_help"), UI.scale(300));
        notesRow = add(new Widget(Coord.of(UI.scale(560), UI.scale(26))), Coord.of(x, UI.scale(448)));
        Widget nb = notesRow.add(new Button(UI.scale(56), L10n.get("music.studio.copy"), this::copyBars), Coord.z);
        nb = notesRow.add(new Button(UI.scale(56), L10n.get("music.studio.paste"), this::pasteBars), nb.pos("ur").add(UI.scale(3, 0)));
        nb = notesRow.add(new Button(UI.scale(76), L10n.get("music.studio.duplicate"), this::duplicateBars), nb.pos("ur").add(UI.scale(3, 0)));
        nb = notesRow.add(new Button(UI.scale(76), L10n.get("music.studio.insert_bar"), this::insertBar), nb.pos("ur").add(UI.scale(3, 0)));
        nb = notesRow.add(new Button(UI.scale(84), L10n.get("music.studio.delete_bars"), this::deleteBars), nb.pos("ur").add(UI.scale(3, 0)));
        nb = notesRow.add(new Button(UI.scale(56), L10n.get("music.studio.oct_up"), () -> octave(12)), nb.pos("ur").add(UI.scale(10, 0)));
        nb = notesRow.add(new Button(UI.scale(56), L10n.get("music.studio.oct_down"), () -> octave(-12)), nb.pos("ur").add(UI.scale(3, 0)));
        notesRow.add(new Button(UI.scale(64), L10n.get("music.studio.accent"), this::accent), nb.pos("ur").add(UI.scale(3, 0)));

        /* Hearing it. */
        previewBtn = add(new Button(UI.scale(130), L10n.get("music.studio.preview"), this::togglePreview), Coord.of(x, UI.scale(492)));
        loopBtn = add(new Button(UI.scale(130), L10n.get("music.studio.loop"), this::toggleLoop), previewBtn.pos("ur").add(UI.scale(6, 0)));
        add(new WrapText(UI.scale(290), L10n.get("music.studio.loop_hint"), new Color(150, 150, 150)), loopBtn.pos("ur").add(UI.scale(8, 0)));
        status = add(new WrapText(UI.scale(560), "", NStyle.border), previewBtn.pos("bl").add(UI.scale(0, 14)));
        load();
    }

    static String cleanChain(String s) {
        StringBuilder b = new StringBuilder();
        for (char c : s.toUpperCase(Locale.ROOT).toCharArray())
            if (c >= 'A' && c <= 'D')
                b.append(c);
        return b.toString();
    }

    /* -------------------------------------------------------------- projects */

    @Override
    public void load() {
        songs = SongLibrary.list();
        projects = TrackProject.list();
        if (projects.isEmpty()) {
            TrackProject first = migrate();
            try {
                first.save();
            } catch (IOException e) {
                status.settext(e.getMessage());
            }
            projects = TrackProject.list();
        }
        if (project == null && !projects.isEmpty()) {
            Object last = NConfig.get(NConfig.Key.musicProject);
            String name = last instanceof String && projects.contains(last) ? (String) last : projects.get(0);
            openProject(name);
        }
    }

    /** The first project: a starter, carrying over the patterns and chain of the old Acid Sequencer if there are any. */
    private TrackProject migrate() {
        TrackProject p = TrackProject.starter(L10n.get("music.studio.first_name"));
        Object raw = NConfig.get(NConfig.Key.acidPatterns);
        if (raw instanceof String && !((String) raw).isEmpty()) {
            try {
                JSONArray arr = new JSONArray((String) raw);
                TrackProject.Track synth = p.tracks.get(0);
                for (int i = 0; i < Math.min(4, arr.length()); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o != null)
                        synth.patterns[i] = AcidPattern.fromJson(o);
                }
                Object ch = NConfig.get(NConfig.Key.acidChain);
                if (ch instanceof String)
                    synth.chain = cleanChain((String) ch);
                Object b = NConfig.get(NConfig.Key.acidBpm);
                if (b instanceof Number)
                    p.bpm = ((Number) b).intValue();
            } catch (JSONException e) {
                System.out.println("[Music] old sequencer patterns unreadable: " + e.getMessage());
            }
        }
        return p;
    }

    private void openProject(String name) {
        try {
            project = TrackProject.load(name);
        } catch (IOException e) {
            status.settext(e.getMessage());
            return;
        }
        NConfig.set(NConfig.Key.musicProject, name);
        projectBox.sel = projects.contains(name) ? projects.get(projects.indexOf(name)) : null;
        nameEntry.settext(project.name);
        bpmEntry.settext(String.valueOf(project.bpm));
        swingEntry.settext(String.valueOf(project.swing));
        pickTrack(project.tracks.isEmpty() ? null : project.tracks.get(0));
    }

    private void newProject() {
        String base = L10n.get("music.studio.new_name");
        String name = base;
        for (int i = 2; projects.contains(name); i++)
            name = base + " " + i;
        project = TrackProject.starter(name);
        autosave();
        projects = TrackProject.list();
        openProject(name);
    }

    /**
     * Opens a library song for editing: its project if the Track studio made it, otherwise a new project with every
     * part as an imported track.
     */
    public void openSong(String file) {
        String name = file.replaceFirst("(?i)\\.(midi?|abc)$", "");
        projects = TrackProject.list();
        if (projects.contains(name)) {
            openProject(name);
            return;
        }
        Song s;
        try {
            s = SongLibrary.load(file);
        } catch (IOException | InvalidMidiDataException e) {
            status.settext(L10n.get("bard.cant_read", file));
            return;
        }
        TrackProject p = new TrackProject(name);
        for (int i = 0; i < s.parts.size(); i++)
            p.importPart(s, i);
        project = p;
        autosave();
        projects = TrackProject.list();
        openProject(name);
    }

    private void saveToLibrary() {
        if (project == null)
            return;
        String n = nameEntry.text().trim();
        if (!n.isEmpty() && !n.equals(project.name)) {
            TrackProject.delete(project.name);
            project.name = n;
        }
        try {
            String file = project.save();
            projects = TrackProject.list();
            projectBox.sel = projects.contains(project.name) ? projects.get(projects.indexOf(project.name)) : null;
            NConfig.set(NConfig.Key.musicProject, project.name);
            status.settext(L10n.get("bard.saved_as", file));
        } catch (IOException e) {
            status.settext(e.getMessage());
        }
    }

    /** Projects keep themselves: every edit is written to the project file (the library song only on Save). */
    private void autosave() {
        if (project == null)
            return;
        try {
            java.nio.file.Files.writeString(new java.io.File(TrackProject.projectsFolder(), project.name.replaceAll("[\\\\/:*?\"<>|]", "_").trim() + ".json").toPath(),
                    project.toJson().toString(2), java.nio.charset.StandardCharsets.UTF_8);
        } catch (IOException e) {
            status.settext(e.getMessage());
        }
    }

    private void edited() {
        autosave();
        if (plain.playing() && project != null)
            plain.refresh(project.toSong(), instruments());
    }

    /* ---------------------------------------------------------------- tracks */

    private void pickTrack(TrackProject.Track t) {
        track = t;
        shownTracks = null;
        boolean notes = t != null && t.kind == TrackProject.Kind.NOTES;
        grid.visible = t != null && !notes;
        patternRow.visible = t != null && !notes;
        roll.visible = notes;
        notesRow.visible = notes;
        melodyRow.visible = notes;
        if (t == null)
            return;
        trackName.settext(t.name);
        if (notes) {
            roll.show(project, t);
            shownBars = null;
        } else {
            grid.mode(t.kind == TrackProject.Kind.DRUMS ? StepGrid.Mode.DRUMS : StepGrid.Mode.SYNTH);
            chainEntry.settext(t.chain);
            stepsEntry.settext(String.valueOf(t.pattern().length));
        }
    }

    private void rebuildTracks() {
        for (Widget w = trackRow.child; w != null; ) {
            Widget n = w.next;
            w.destroy();
            w = n;
        }
        Label tl = trackRow.add(new Label(L10n.get("music.studio.tracks")), Coord.of(0, UI.scale(3)));
        int bx = tl.pos("ur").x + UI.scale(6);
        /* Track buttons share what the add buttons leave. */
        int n = project == null ? 1 : Math.max(1, project.tracks.size());
        int tw = Math.max(UI.scale(56), Math.min(UI.scale(100), (UI.scale(560) - bx - UI.scale(210)) / n - UI.scale(4)));
        if (project != null)
            for (TrackProject.Track t : project.tracks) {
                final TrackProject.Track tr = t;
                int chars = Math.max(5, tw / UI.scale(7));
                String label = t.name.length() > chars ? t.name.substring(0, chars - 1) + "\u2026" : t.name;
                Button b = trackRow.add(new Button(tw, label, () -> pickTrack(tr)), Coord.of(bx, 0));
                /* Picked: orange; muted (or silenced by another's solo): grey; soloed: yellow. */
                if (t == track)
                    b.change(label, StepGrid.NOTE);
                else if (!project.audible(t))
                    b.change(label, new Color(110, 110, 110));
                else if (t.solo)
                    b.change(label, new Color(230, 200, 70));
                bx = b.pos("ur").x + UI.scale(4);
            }
        Button a = trackRow.add(new Button(UI.scale(56), L10n.get("music.studio.add303"), () -> addTrack(TrackProject.Kind.SYNTH)), Coord.of(bx + UI.scale(6), 0));
        a = trackRow.add(new Button(UI.scale(68), L10n.get("music.studio.adddrums"), () -> addTrack(TrackProject.Kind.DRUMS)), a.pos("ur").add(UI.scale(3, 0)));
        trackRow.add(new Button(UI.scale(74), L10n.get("music.studio.addmelody"), () -> addTrack(TrackProject.Kind.NOTES)), a.pos("ur").add(UI.scale(3, 0)));
    }

    private void addTrack(TrackProject.Kind kind) {
        if (project == null)
            return;
        pickTrack(project.addTrack(kind));
        edited();
    }

    private void removeTrack() {
        if (project == null || track == null || project.tracks.size() <= 1)
            return;
        project.tracks.remove(track);
        pickTrack(project.tracks.get(0));
        edited();
    }

    private void pickImportSong(String file) {
        importParts = new ArrayList<>();
        importSong = null;
        importPartBox.sel = null;
        if (file == null)
            return;
        try {
            importSong = SongLibrary.load(file);
        } catch (IOException | InvalidMidiDataException e) {
            status.settext(L10n.get("bard.cant_read", file));
            return;
        }
        for (Song.Part p : importSong.parts)
            importParts.add(p.label);
        if (!importParts.isEmpty())
            importPartBox.sel = importParts.get(0);
    }

    private void importPart() {
        if (project == null || importSong == null || importPartBox.sel == null)
            return;
        int i = importParts.indexOf(importPartBox.sel);
        if (i < 0)
            return;
        pickTrack(project.importPart(importSong, i));
        edited();
    }

    private void randomise() {
        if (track == null)
            return;
        Random r = new Random();
        AcidPattern p = track.kind == TrackProject.Kind.DRUMS ? randomBeat(r) : AcidPattern.random(r);
        track.patterns[track.slot] = p;
        edited();
    }

    /** A beat to start from: four on the floor, claps on 2 and 4, hats between, the rest by chance. */
    static AcidPattern randomBeat(Random r) {
        AcidPattern p = new AcidPattern();
        for (int s = 0; s < AcidPattern.STEPS; s++) {
            int m = 0;
            if (s % 4 == 0 || r.nextInt(10) == 0) m |= 1 << Drum909.KICK;
            if (s % 8 == 4) m |= 1 << (r.nextBoolean() ? Drum909.CLAP : Drum909.SNARE);
            if (s % 4 == 2) m |= 1 << (r.nextInt(3) == 0 ? Drum909.HAT_CLOSED : Drum909.HAT_OPEN);
            else if (r.nextInt(3) > 0) m |= 1 << Drum909.HAT_CLOSED;
            if (s > 12 && r.nextInt(5) == 0) m |= 1 << (Drum909.TOM_LO + r.nextInt(3));
            if (r.nextInt(14) == 0) m |= 1 << Drum909.RIM;
            if (s == 0 && r.nextInt(3) == 0) m |= 1 << Drum909.CRASH;
            p.note[s] = m;
            p.on[s] = m != 0;
            p.accent[s] = s % 8 == 0 || r.nextInt(8) == 0;
        }
        return p;
    }

    /* --------------------------------------------------------- note editing */

    /** Notes of the picked bars (moved to start at 0), or of the whole track when none are picked. */
    private int[] selection() {
        int bars = (int) Math.max(1, Math.round(track.length / project.barSeconds()));
        if (roll.selFrom >= 0 && roll.selTo > roll.selFrom)
            return new int[]{roll.selFrom, roll.selTo};
        return new int[]{0, bars};
    }

    private boolean melody() {
        return track != null && project != null && track.kind == TrackProject.Kind.NOTES;
    }

    private void copyBars() {
        if (!melody())
            return;
        int[] sel = selection();
        double from = sel[0] * project.barSeconds(), to = sel[1] * project.barSeconds();
        clipboard = new ArrayList<>();
        for (Song.Note n : track.notes)
            if (n.on >= from - 1e-6 && n.on < to - 1e-6)
                clipboard.add(new Song.Note(n.pitch, n.on - from, Math.min(n.off, to) - from, n.velocity));
        clipboardLen = to - from;
        status.settext(L10n.get("music.studio.copied", sel[1] - sel[0]));
    }

    /** Pastes over the bar at the cursor (or after the last bar), adding to what is there. */
    private void pasteBars() {
        if (!melody() || clipboardLen <= 0)
            return;
        double bar = project.barSeconds();
        double at = roll.cursor >= 0 ? Math.floor(roll.cursor / bar + 1e-6) * bar : track.length;
        List<Song.Note> out = new ArrayList<>(track.notes);
        for (Song.Note n : clipboard)
            out.add(new Song.Note(n.pitch, n.on + at, n.off + at, n.velocity));
        out.sort((a, b) -> Double.compare(a.on, b.on));
        track.notes = out;
        track.length = Math.max(track.length, at + clipboardLen);
        roll.cursor = at + clipboardLen;
        roll.reveal(roll.cursor);
        edited();
    }

    /** Inserts a copy of the picked bars right after them. */
    private void duplicateBars() {
        if (!melody())
            return;
        int[] sel = selection();
        double bar = project.barSeconds();
        double from = sel[0] * bar, to = sel[1] * bar, len = to - from;
        List<Song.Note> out = new ArrayList<>();
        for (Song.Note n : track.notes) {
            if (n.on >= to - 1e-6)
                out.add(new Song.Note(n.pitch, n.on + len, n.off + len, n.velocity));
            else
                out.add(n);
            if (n.on >= from - 1e-6 && n.on < to - 1e-6)
                out.add(new Song.Note(n.pitch, n.on + len, Math.min(n.off, to) + len, n.velocity));
        }
        out.sort((a, b) -> Double.compare(a.on, b.on));
        track.notes = out;
        track.length += len;
        roll.selFrom = sel[1];
        roll.selTo = sel[1] + (sel[1] - sel[0]);
        roll.reveal(to);
        edited();
    }

    /** An empty bar before the picked bars (or at the cursor, or at the end). */
    private void insertBar() {
        if (!melody())
            return;
        double bar = project.barSeconds();
        double at = roll.selFrom >= 0 ? roll.selFrom * bar : roll.cursor >= 0 ? Math.floor(roll.cursor / bar + 1e-6) * bar : track.length;
        List<Song.Note> out = new ArrayList<>();
        for (Song.Note n : track.notes)
            out.add(n.on >= at - 1e-6 ? new Song.Note(n.pitch, n.on + bar, n.off + bar, n.velocity) : n);
        track.notes = out;
        track.length += bar;
        edited();
    }

    private void deleteBars() {
        if (!melody() || roll.selFrom < 0)
            return;
        double bar = project.barSeconds();
        double from = roll.selFrom * bar, to = roll.selTo * bar, len = to - from;
        List<Song.Note> out = new ArrayList<>();
        for (Song.Note n : track.notes) {
            if (n.on >= from - 1e-6 && n.on < to - 1e-6)
                continue;
            if (n.on >= to - 1e-6)
                out.add(new Song.Note(n.pitch, n.on - len, n.off - len, n.velocity));
            else
                out.add(new Song.Note(n.pitch, n.on, n.off > from ? Math.max(n.on + 0.01, from) : n.off, n.velocity));
        }
        track.notes = out;
        track.length = Math.max(bar, track.length - len);
        roll.selFrom = roll.selTo = -1;
        roll.picked = null;
        edited();
    }

    /** The picked note, else every note of the picked bars, an octave up or down. */
    private void octave(int by) {
        if (!melody())
            return;
        changeNotes(n -> new Song.Note(Math.max(0, Math.min(127, n.pitch + by)), n.on, n.off, n.velocity));
    }

    /** Accent on or off (a harder note; on a 303 an accent). */
    private void accent() {
        if (!melody())
            return;
        changeNotes(n -> new Song.Note(n.pitch, n.on, n.off, n.velocity >= 100 ? 90 : 115));
    }

    private void changeNotes(java.util.function.UnaryOperator<Song.Note> f) {
        double bar = project.barSeconds();
        List<Song.Note> out = new ArrayList<>();
        Song.Note picked = null;
        for (Song.Note n : track.notes) {
            boolean hit = roll.picked != null ? n == roll.picked
                    : roll.selFrom >= 0 && n.on >= roll.selFrom * bar - 1e-6 && n.on < roll.selTo * bar - 1e-6;
            Song.Note m = hit ? f.apply(n) : n;
            if (n == roll.picked)
                picked = m;
            out.add(m);
        }
        track.notes = out;
        roll.picked = picked;
        edited();
    }

    /** Notes typed as ABC go in at the cursor (or after the last note), and the track grows to fit. */
    private void addTyped() {
        if (!melody())
            return;
        String text = abcEntry.text().trim();
        if (text.isEmpty())
            return;
        Song s;
        try {
            s = nurgling.music.AbcReader.fragment(text, project.bpm);
        } catch (IOException e) {
            status.settext(L10n.get("music.studio.abc_bad", e.getMessage()));
            return;
        }
        double beat = project.beatSeconds();
        double at = roll.cursor;
        if (at < 0) {
            at = 0;
            for (Song.Note n : track.notes)
                at = Math.max(at, n.off);
            at = Math.ceil(at / beat - 1e-6) * beat;
        }
        List<Song.Note> out = new ArrayList<>(track.notes);
        double end = at;
        for (Song.Part p : s.parts)
            for (Song.Note n : p.notes) {
                out.add(new Song.Note(n.pitch, n.on + at, n.off + at, n.velocity));
                end = Math.max(end, n.off + at);
            }
        out.sort((a, b) -> Double.compare(a.on, b.on));
        track.notes = out;
        double bar = project.barSeconds();
        track.length = Math.max(track.length, Math.ceil(end / bar - 1e-6) * bar);
        roll.cursor = end;
        roll.reveal(at);
        roll.fitPitch();
        abcEntry.settext("");
        status.settext(L10n.get("music.studio.abc_added", countNotes(s)));
        edited();
    }

    private static int countNotes(Song s) {
        int n = 0;
        for (Song.Part p : s.parts)
            n += p.notes.size();
        return n;
    }

    /* --------------------------------------------------------------- hearing */

    /**
     * Plays the project on this PC as the game will sound to you: with Play as acid on, on the 303 and the drum
     * machine; with it off, on stand-ins for the real instruments.
     */
    private void togglePreview() {
        if (preview.playing() || plain.playing()) {
            preview.stop();
            plain.stop();
            return;
        }
        if (project == null)
            return;
        TrackProject p = project;
        if (nurgling.music.acid.AcidOutgoing.enabled()) {
            preview.live(p::toSong, AcidKnobs::current, AcidKnobs::drums);
        } else {
            String err = plain.loop(p.toSong(), instruments());
            if (err != null)
                status.settext(err);
        }
    }

    /** The instrument each track would be played on: its stage character's pick, else a Drum or a Flute. */
    private List<String> instruments() {
        List<String> out = new ArrayList<>();
        Stage st = stage();
        for (int i = 0; i < project.tracks.size(); i++) {
            String pick = st != null && i < st.slots.size() ? st.slots.get(i).instrument : null;
            if (pick == null || pick.equals(Instruments.ANY))
                pick = TrackProject.isDrums(project.tracks.get(i)) ? "Drum & Sticks" : "Flute";
            out.add(pick);
        }
        return out;
    }

    private Stage stage() {
        NGameUI gui = NUtils.getGameUI();
        return gui == null ? null : Stage.of(gui);
    }

    private boolean looping() {
        Stage st = stage();
        return st != null && st.isPlaying() && project != null && project.name.equals(st.nowPlaying());
    }

    /** Plays the project on the stage's characters, track i on character i, and keeps it looping with every edit. */
    private void toggleLoop() {
        Stage st = stage();
        if (st == null || project == null)
            return;
        if (looping()) {
            st.stop();
            return;
        }
        int n = Math.min(st.slots.size(), project.tracks.size());
        for (int i = 0; i < n; i++) {
            Stage.Slot s = st.slots.get(i);
            s.part = String.valueOf(i);
            s.instrument = TrackProject.isDrums(project.tracks.get(i)) ? "Drum & Sticks" : Instruments.ANY;
        }
        if (project.tracks.size() > st.slots.size())
            status.settext(L10n.get("music.studio.more_players", project.tracks.size() - st.slots.size()));
        TrackProject p = project;
        st.loop(p.name, p::toSong);
    }

    /** Seconds into the current pass, for the note roll's playhead. */
    private double playTime() {
        if (preview.playing() && project != null && project.length() > 0)
            return preview.position() % project.length();
        if (plain.playing() && project != null && project.length() > 0)
            return plain.position() % project.length();
        Stage st = stage();
        if (!looping() || st == null)
            return -1;
        BandConductor.Pass p = st.passNow();
        return p == null ? -1 : (Keyboard.now() - p.start);
    }

    /** The step of the edited pattern that is sounding, or -1 when another pattern of the chain is. */
    private int playStep() {
        if (track == null || project == null || track.kind == TrackProject.Kind.NOTES)
            return -1;
        double t = playTime();
        if (t < 0)
            return -1;
        double step = project.stepSeconds();
        /* A short loop repeats under a longer song. */
        double own = project.length(track);
        if (own > 0)
            t = t % own;
        int steps = (int) Math.floor(t / step);
        int len = Math.max(1, track.pattern().length);
        int bar = steps / len;
        if (track.slotFor(bar) != track.slot)
            return -1;
        return steps % len;
    }

    @Override
    public void tick(double dt) {
        super.tick(dt);
        StringBuilder sig = new StringBuilder();
        if (project != null)
            for (TrackProject.Track t : project.tracks)
                sig.append(t.name).append(t.muted ? 'm' : '-').append(t.solo ? 's' : '-').append('|');
        sig.append(track == null ? "" : track.name).append(track == null ? 0 : System.identityHashCode(track));
        if (!sig.toString().equals(shownTracks)) {
            shownTracks = sig.toString();
            rebuildTracks();
        }
        String mt = L10n.get(track != null && track.muted ? "music.studio.unmute" : "music.studio.mute");
        if (!mt.equals(muteBtn.text.text))
            muteBtn.change(mt);
        boolean solo = track != null && track.solo;
        if (solo != shownSolo) {
            shownSolo = solo;
            soloBtn.change(L10n.get("music.studio.solo"), solo ? new Color(230, 200, 70) : Color.WHITE);
        }
        if (melody() && barsEntry.parent != null && !barsEntry.hasfocus) {
            String b = String.valueOf((int) Math.max(1, Math.round(track.length / project.barSeconds())));
            if (!b.equals(shownBars)) {
                shownBars = b;
                barsEntry.settext(b);
            }
        }
        int slot = track == null ? -1 : track.slot;
        if (slot != shownSlot) {
            shownSlot = slot;
            for (int i = 0; i < slotButtons.size(); i++)
                slotButtons.get(i).change(String.valueOf((char) ('A' + i)), i == slot ? StepGrid.NOTE : Color.WHITE);
        }
        String pt = L10n.get(preview.playing() || plain.playing() ? "bard.stop_preview" : "music.studio.preview");
        if (!pt.equals(previewBtn.text.text))
            previewBtn.change(pt);
        String lt = L10n.get(looping() ? "acidseq.stop" : "music.studio.loop");
        if (!lt.equals(loopBtn.text.text))
            loopBtn.change(lt);
        if (preview.error() != null && !preview.error().equals(status.texts))
            status.settext(preview.error());
    }

    @Override
    public void hide() {
        preview.stop();
        plain.stop();
        super.hide();
    }
}

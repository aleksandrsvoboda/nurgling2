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
    private final Widget trackRow, patternRow, notesRow;
    private final List<Button> slotButtons = new ArrayList<>();
    private final StepGrid grid;
    private final NoteRoll roll;
    private final Dropbox<String> importSongBox;
    private final Dropbox<String> importPartBox;
    private final WrapText status;
    private final Button previewBtn, loopBtn;
    private final AcidPreview preview = new AcidPreview();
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
                    project.bpm = Math.max(40, Math.min(220, Integer.parseInt(text().trim())));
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
            @Override protected void drawitem(GOut g, String item, int i) { g.text(item.replaceFirst("(?i)\\.midi?$", ""), Coord.of(UI.scale(3), UI.scale(1))); }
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

        /* Editor: the step grid, or the note roll for imported tracks. */
        grid = add(new StepGrid(() -> track == null || track.kind == TrackProject.Kind.NOTES ? null : track.pattern(), this::edited, this::playStep), Coord.of(x, UI.scale(232)));
        roll = add(new NoteRoll(Coord.of(UI.scale(550), UI.scale(180)), this::playTime), Coord.of(x, UI.scale(232)));
        roll.editable = true;
        notesRow = add(new Widget(Coord.of(UI.scale(560), UI.scale(26))), Coord.of(x, UI.scale(420)));
        Widget nb = notesRow.add(new Button(UI.scale(96), L10n.get("bard.octave_up"), () -> moveOctave(12)), Coord.z);
        nb = notesRow.add(new Button(UI.scale(96), L10n.get("bard.octave_down"), () -> moveOctave(-12)), nb.pos("ur").add(UI.scale(4, 0)));
        nb = notesRow.add(new Button(UI.scale(96), L10n.get("bard.delete_note"), this::deleteNote), nb.pos("ur").add(UI.scale(4, 0)));
        nb = notesRow.add(new Button(UI.scale(96), L10n.get("bard.cut_before"), () -> cut(true)), nb.pos("ur").add(UI.scale(4, 0)));
        notesRow.add(new Button(UI.scale(96), L10n.get("bard.cut_after"), () -> cut(false)), nb.pos("ur").add(UI.scale(4, 0)));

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
        String name = file.replaceFirst("(?i)\\.midi?$", "");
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
        if (t == null)
            return;
        trackName.settext(t.name);
        if (notes) {
            roll.picked = null;
            roll.cursor = -1;
            roll.show(t.notes, t.length, t.drums);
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
        if (project != null)
            for (TrackProject.Track t : project.tracks) {
                final TrackProject.Track tr = t;
                String label = t.name.length() > 14 ? t.name.substring(0, 13) + "\u2026" : t.name;
                Button b = trackRow.add(new Button(UI.scale(100), label, () -> pickTrack(tr)), Coord.of(bx, 0));
                /* Picked: orange; muted (or silenced by another's solo): grey; soloed: yellow. */
                if (t == track)
                    b.change(label, StepGrid.NOTE);
                else if (!project.audible(t))
                    b.change(label, new Color(110, 110, 110));
                else if (t.solo)
                    b.change(label, new Color(230, 200, 70));
                bx = b.pos("ur").x + UI.scale(4);
            }
        Button a = trackRow.add(new Button(UI.scale(64), L10n.get("music.studio.add303"), () -> addTrack(TrackProject.Kind.SYNTH)), Coord.of(bx + UI.scale(6), 0));
        trackRow.add(new Button(UI.scale(72), L10n.get("music.studio.adddrums"), () -> addTrack(TrackProject.Kind.DRUMS)), a.pos("ur").add(UI.scale(4, 0)));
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

    private void replaceNote(Song.Note from, Song.Note to) {
        int i = track.notes.indexOf(from);
        if (i < 0)
            return;
        List<Song.Note> n = new ArrayList<>(track.notes);
        if (to == null)
            n.remove(i);
        else
            n.set(i, to);
        track.notes = n;
        roll.show(track.notes, track.length, track.drums);
        roll.picked = to;
        edited();
    }

    private void moveOctave(int by) {
        Song.Note n = roll.picked;
        if (track == null || n == null)
            return;
        replaceNote(n, new Song.Note(Math.max(0, Math.min(127, n.pitch + by)), n.on, n.off, n.velocity));
    }

    private void deleteNote() {
        if (track != null && roll.picked != null)
            replaceNote(roll.picked, null);
    }

    private void cut(boolean before) {
        if (track == null || roll.cursor < 0)
            return;
        double at = roll.cursor;
        List<Song.Note> out = new ArrayList<>();
        for (Song.Note n : track.notes) {
            if (before ? n.off <= at : n.on >= at)
                continue;
            out.add(before ? new Song.Note(n.pitch, Math.max(0, n.on - at), n.off - at, n.velocity)
                    : new Song.Note(n.pitch, n.on, Math.min(n.off, at), n.velocity));
        }
        track.notes = out;
        track.length = before ? Math.max(0.1, track.length - at) : at;
        roll.cursor = before ? 0 : at;
        roll.show(track.notes, track.length, track.drums);
        edited();
    }

    /* --------------------------------------------------------------- hearing */

    private void togglePreview() {
        if (preview.playing()) {
            preview.stop();
            return;
        }
        if (project == null)
            return;
        TrackProject p = project;
        preview.live(p::toSong, AcidKnobs::current, AcidKnobs::drums);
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
        int slot = track == null ? -1 : track.slot;
        if (slot != shownSlot) {
            shownSlot = slot;
            for (int i = 0; i < slotButtons.size(); i++)
                slotButtons.get(i).change(String.valueOf((char) ('A' + i)), i == slot ? StepGrid.NOTE : Color.WHITE);
        }
        String pt = L10n.get(preview.playing() ? "bard.stop_preview" : "music.studio.preview");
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
        super.hide();
    }
}

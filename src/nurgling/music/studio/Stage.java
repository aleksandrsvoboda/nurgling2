package nurgling.music.studio;

import nurgling.NGameUI;
import nurgling.NUtils;
import nurgling.actions.Action;
import nurgling.actions.Results;
import nurgling.music.Arranger;
import nurgling.music.BandConductor;
import nurgling.music.BandMember;
import nurgling.music.BardSettings;
import nurgling.music.Instruments;
import nurgling.music.Keyboard;
import nurgling.music.Song;
import nurgling.music.SongLibrary;
import nurgling.sessions.BotExecutor;
import nurgling.sessions.SessionContext;
import nurgling.sessions.SessionManager;
import nurgling.tasks.WaitCondition;

import javax.sound.midi.InvalidMidiDataException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;

/**
 * Who plays what, and the playing itself: the Music window's Play tab and the Track studio's "Loop in game" both drive
 * this. One per game window. A solo is a stage of one; every song goes through a {@link BandConductor}, one pass at a
 * time, with each character's part played by a {@link BandMember} in that character's own session.
 */
public final class Stage {
    public enum Repeat { OFF, SONG, QUEUE }

    public static final class Slot {
        public final SessionContext ctx;
        public final String who;
        public volatile String part = BardSettings.PART_AUTO;
        public volatile String instrument = Instruments.ANY;
        /** What this player is doing, for the stage: empty when idle. */
        public volatile String state = "";

        Slot(SessionContext ctx, String who) {
            this.ctx = ctx;
            this.who = who;
        }
    }

    private static final Map<NGameUI, Stage> STAGES = new WeakHashMap<>();

    /** The stage of this game window, made with you on it the first time. */
    public static Stage of(NGameUI gui) {
        synchronized (STAGES) {
            return STAGES.computeIfAbsent(gui, Stage::new);
        }
    }

    private final NGameUI gui;
    public final List<Slot> slots = new CopyOnWriteArrayList<>();
    public final List<String> queue = new CopyOnWriteArrayList<>();
    public volatile String song = "";
    public volatile int tempo = 100;
    public volatile Integer transpose = null;
    public volatile Repeat repeat = Repeat.OFF;

    /** Set while a Track studio project loops: played instead of {@link #song}, rendered fresh every pass. */
    private volatile Supplier<Song> live = null;
    private volatile String liveName = null;

    private volatile Thread leader = null;
    private volatile BandConductor conductor = null;
    private volatile boolean stopping = false, skipping = false;
    private volatile String playing = null;
    private volatile String problem = null;

    private Stage(NGameUI gui) {
        this.gui = gui;
        SessionContext me = SessionManager.getInstance().findByUI(gui.ui);
        slots.add(new Slot(me, me != null ? me.getDisplayName() : "You"));
    }

    /** Your other logged-in characters who are not on the stage yet. */
    public List<SessionContext> others() {
        List<SessionContext> out = new ArrayList<>();
        for (SessionContext ctx : SessionManager.getInstance().getAllSessions()) {
            if (ctx.getGameUI() == null)
                continue;
            boolean on = false;
            for (Slot s : slots)
                on |= s.ctx == ctx;
            if (!on)
                out.add(ctx);
        }
        return out;
    }

    public Slot add(SessionContext ctx) {
        Slot s = new Slot(ctx, ctx.getDisplayName());
        slots.add(s);
        return s;
    }

    public void remove(Slot s) {
        if (slots.indexOf(s) > 0)
            slots.remove(s);
    }

    public boolean isPlaying() {
        Thread t = leader;
        return t != null && t.isAlive();
    }

    /** What is playing ("" when nothing), and the last problem, for the status bar. */
    public String nowPlaying() {
        return playing != null ? playing : "";
    }

    public String problem() {
        return problem;
    }

    /** The pass sounding now, for a playhead; null when nothing plays. */
    public BandConductor.Pass passNow() {
        BandConductor c = conductor;
        return c == null ? null : c.passAt(Keyboard.now());
    }

    /** Plays {@link #song} (then the queue), from the UI thread. */
    public void play() {
        if (isPlaying())
            return;
        live = null;
        liveName = null;
        start();
    }

    /** Loops a Track studio project, rendered fresh every pass so edits are heard on the next one. */
    public void loop(String name, Supplier<Song> project) {
        stop();
        live = project;
        liveName = name;
        start();
    }

    private void start() {
        stopping = false;
        skipping = false;
        problem = null;
        leader = BotExecutor.runAsync("Music", new Leader());
    }

    public void stop() {
        stopping = true;
        BandConductor c = conductor;
        if (c != null)
            c.cancel();
        Thread t = leader;
        if (t != null)
            t.interrupt();
    }

    /** Ends the song now and goes on with the queue. */
    public void next() {
        skipping = true;
        BandConductor c = conductor;
        if (c != null)
            c.cancel();
    }

    /** Runs the songs one after another, each through a conductor. */
    private final class Leader implements Action {
        @Override
        public Results run(NGameUI g) throws InterruptedException {
            List<Thread> threads = new ArrayList<>();
            try {
                String file = song;
                while (!stopping) {
                    Supplier<Song> source = live;
                    Song first;
                    String title;
                    if (source != null) {
                        first = source.get();
                        title = liveName;
                    } else {
                        if (file == null || file.isEmpty()) {
                            problem = "pick a song";
                            break;
                        }
                        try {
                            first = SongLibrary.load(file);
                        } catch (IOException | InvalidMidiDataException e) {
                            problem = "can't read " + file;
                            break;
                        }
                        title = first.name;
                    }
                    BandConductor c = band(first, source);
                    conductor = c;
                    playing = title;
                    skipping = false;
                    threads.clear();
                    for (Slot s : slots) {
                        if (s.ctx == null || s.ctx.ui == null) {
                            c.failed(s.who, "not logged in");
                            s.state = "not logged in";
                            continue;
                        }
                        BandMember m = new BandMember(c, s.who, settings(s, first), st -> s.state = st);
                        Thread t;
                        synchronized (s.ctx.ui) {
                            t = BotExecutor.runOn(s.ctx, "Music", m);
                        }
                        if (t == null) {
                            c.failed(s.who, "no game window");
                            s.state = "no game window";
                        } else {
                            threads.add(t);
                        }
                    }
                    NUtils.addTask(new WaitCondition(c::allDone));
                    if (!c.problems().isEmpty() && c.start() == null)
                        problem = String.join("; ", c.problems());
                    if (stopping || source != null)
                        break;
                    /* Repeat SONG loops inside the band, so only Next ends it on purpose; if it ended by itself
                     * (keyboards closed, characters left) there is nothing to loop. */
                    if (repeat == Repeat.SONG && !skipping)
                        break;
                    if (repeat == Repeat.QUEUE)
                        queue.add(file);
                    if (queue.isEmpty())
                        break;
                    file = queue.remove(0);
                    song = file;
                }
            } finally {
                BandConductor c = conductor;
                if (c != null)
                    c.cancel();
                for (Thread t : threads)
                    t.interrupt();
                conductor = null;
                playing = null;
                for (Slot s : slots)
                    if (!s.state.startsWith("no ") && !s.state.contains("didn't") && !s.state.startsWith("can't"))
                        s.state = "";
            }
            return Results.SUCCESS();
        }
    }

    private BandConductor band(Song first, Supplier<Song> source) {
        boolean loop = source != null || repeat == Repeat.SONG;
        BandConductor.Source next = source != null ? source::get : () -> first;
        return new BandConductor(slots.size(), first, next, loop, tempo / 100.0);
    }

    /** What a player plays: its part and instrument, the stage's tempo, and one key for the whole band. */
    private BardSettings settings(Slot s, Song first) {
        BardSettings b = new BardSettings();
        b.song = song;
        b.part = s.part;
        b.instrument = s.instrument;
        b.tempo = tempo;
        b.transpose = transpose != null ? transpose : bandKey(first);
        return b;
    }

    /** The shift that keeps the most notes of everyone's parts on the keyboard; drum parts don't count. */
    private int bandKey(Song song) {
        List<Song.Note> all = new ArrayList<>();
        for (Slot s : slots) {
            BardSettings b = new BardSettings();
            b.part = s.part;
            Song.Part p = b.partOf(song);
            if (p != null && p.drums)
                continue;
            all.addAll(b.notesOf(song));
        }
        return Arranger.bestTranspose(all);
    }
}

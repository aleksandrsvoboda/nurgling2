package nurgling.music;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Starts a band together and hands out its passes. Every member opens its keyboard and says it is ready (or that it
 * failed); when all have answered, or {@link #READY_TIMEOUT} has passed with at least one ready, the conductor sets one
 * wall-clock start a little ahead. All sessions run in this one client, so they share that clock exactly.
 *
 * A pass is one time through the song: the song as it is then (a Track studio project can change between passes)
 * and its start. Pass k+1 starts when pass k ends, so every member plays the same song from the same moment however
 * long the band loops. A band that does not repeat has one pass.
 */
public final class BandConductor {
    static final double COUNT_IN = 1.5;
    static final double READY_TIMEOUT = 30.0;

    /** Where passes after the first get their song: a file read once, or a project rendered fresh. */
    public interface Source {
        Song song();
    }

    public static final class Pass {
        public final Song song;
        public final double start;
        /** In wall-clock seconds, at the band's tempo. */
        public final double length;

        Pass(Song song, double start, double length) {
            this.song = song;
            this.start = start;
            this.length = length;
        }
    }

    private final int expected;
    private final Source source;
    private final boolean repeat;
    private final double speed;
    private final double created = Keyboard.now();
    private int ready = 0, failed = 0, finished = 0;
    private Double start = null;
    private boolean cancelled = false;
    private final List<String> problems = new ArrayList<>();
    private final Map<Integer, Pass> passes = new HashMap<>();
    private final Song first;

    /**
     * @param first  the song for the first pass (members arrange their parts from it while getting ready)
     * @param source where later passes get their song
     * @param repeat loop until cancelled
     * @param speed  tempo factor (1.0 = the song's own tempo)
     */
    public BandConductor(int expected, Song first, Source source, boolean repeat, double speed) {
        this.expected = expected;
        this.first = first;
        this.source = source;
        this.repeat = repeat;
        this.speed = speed > 0 ? speed : 1.0;
    }

    public synchronized void ready() {
        ready++;
    }

    /** A member that won't play: counts as answered and as finished. */
    public synchronized void failed(String who, String why) {
        failed++;
        finished++;
        problems.add(who + ": " + why);
    }

    public synchronized void finished() {
        finished++;
    }

    public synchronized void cancel() {
        cancelled = true;
    }

    public synchronized boolean cancelled() {
        return cancelled;
    }

    public Song first() {
        return first;
    }

    public boolean repeating() {
        return repeat;
    }

    /** The shared start, or null while members are still getting ready. */
    public synchronized Double start() {
        if (start == null && ready > 0 && (ready + failed >= expected || Keyboard.now() - created > READY_TIMEOUT))
            start = Keyboard.now() + COUNT_IN;
        return start;
    }

    /** Waiting is over: the band started, or can't. */
    public synchronized boolean released() {
        return cancelled || start() != null || failed >= expected;
    }

    /** Pass {@code k}, or null when there is none (not repeating, cancelled, or not started). */
    public synchronized Pass pass(int k) {
        if (start == null || cancelled || k < 0 || (k > 0 && !repeat))
            return null;
        Pass p = passes.get(k);
        if (p != null)
            return p;
        Song song;
        double at;
        if (k == 0) {
            song = first;
            at = start;
        } else {
            Pass prev = pass(k - 1);
            if (prev == null)
                return null;
            Song next = source != null ? source.song() : null;
            song = next != null ? next : prev.song;
            at = prev.start + prev.length;
        }
        p = new Pass(song, at, song.length / speed);
        passes.put(k, p);
        passes.remove(k - 3);
        return p;
    }

    /** The pass sounding at wall-clock time {@code t}, for a playhead; null before the start. */
    public synchronized Pass passAt(double t) {
        Pass best = null;
        for (Pass p : passes.values())
            if (p.start <= t && (best == null || p.start > best.start))
                best = p;
        return best;
    }

    public synchronized boolean allDone() {
        return finished >= expected;
    }

    public synchronized List<String> problems() {
        return new ArrayList<>(problems);
    }
}

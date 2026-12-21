package nurgling.music;

import java.util.ArrayList;
import java.util.List;

/**
 * Starts a band together. Every member opens its keyboard and says it is ready (or that it failed); when all have
 * answered, or {@link #READY_TIMEOUT} has passed with at least one ready, the conductor sets one wall-clock start time
 * a little ahead. All sessions run in this one client, so they share that clock exactly.
 */
public final class BandConductor {
    static final double COUNT_IN = 1.5;
    static final double READY_TIMEOUT = 30.0;

    private final int expected;
    private final double created = Keyboard.now();
    private int ready = 0, failed = 0, finished = 0;
    private Double start = null;
    private boolean cancelled = false;
    private final List<String> problems = new ArrayList<>();

    public BandConductor(int expected) {
        this.expected = expected;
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

    public synchronized boolean allDone() {
        return finished >= expected;
    }

    public synchronized List<String> problems() {
        return new ArrayList<>(problems);
    }
}

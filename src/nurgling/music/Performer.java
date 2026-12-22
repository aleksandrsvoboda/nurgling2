package nurgling.music;

import nurgling.NUtils;
import nurgling.music.acid.AcidOutgoing;
import nurgling.tasks.WaitUntilTime;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Plays an arrangement on the game's keyboard.
 *
 * Every note is stamped with its time in the song, not with the time it is sent, so listeners hear even timing even
 * when this thread wakes late. Notes go out up to {@link #LEAD} seconds early, in batches; the game's own keyboard
 * stamps key presses 0.15 s ahead, so the server takes stamps a little in the future. A listener re-syncs on notes
 * stamped more than a second ahead, so the lead stays well under that.
 */
public final class Performer {
    static final double LEAD = 0.25;
    public static final double START_DELAY = 0.6;
    /** Further behind than this (a lag spike), the song clock jumps forward instead of sending a burst of late notes. */
    static final double RESYNC = 0.5;

    private Performer() {
    }

    /** @return true when the song played to the end, false when the keyboard closed first. */
    public static boolean perform(Keyboard kb, Arranger.Arrangement arr) throws InterruptedException {
        return perform(kb, arr, Keyboard.now() + START_DELAY, false, true);
    }

    /**
     * Plays in a band: the song starts at the shared wall-clock time {@code t0}, and the clock never moves. Notes this
     * player is too late for are skipped, so it stays with the others.
     */
    public static boolean performInBand(Keyboard kb, Arranger.Arrangement arr, double t0) throws InterruptedException {
        return perform(kb, arr, t0, true, true);
    }

    /**
     * One bar of a loop starting at wall-clock {@code t0}: keeps time like a band, and returns as soon as the bar's last
     * message is sent, so the next bar can follow seamlessly at {@code t0 + bar length}.
     */
    public static boolean performBar(Keyboard kb, Arranger.Arrangement arr, double t0) throws InterruptedException {
        return perform(kb, arr, t0, true, false);
    }

    private static boolean perform(Keyboard kb, Arranger.Arrangement arr, double t0, boolean keepTime, boolean waitEnd) throws InterruptedException {
        List<Arranger.Event> ev = arr.events;
        Set<Integer> held = new HashSet<>();
        int i = 0, resyncs = 0;
        double lastStamp = 0;
        try {
            while (i < ev.size()) {
                if (!kb.isOpen())
                    return false;
                double now = Keyboard.now();
                double late = now - (t0 + ev.get(i).t);
                if (late > RESYNC) {
                    resyncs++;
                    if (keepTime) {
                        /* Skip the notes that are long past; release what they leave held at once. */
                        while (i < ev.size() && now - (t0 + ev.get(i).t) > RESYNC) {
                            Arranger.Event e = ev.get(i++);
                            if (!e.play && held.remove(e.key))
                                kb.stop(e.key, Math.max(now, lastStamp + 0.01));
                        }
                        continue;
                    }
                    t0 += late;
                }
                while (i < ev.size() && t0 + ev.get(i).t <= now + LEAD) {
                    Arranger.Event e = ev.get(i++);
                    double at = t0 + e.t;
                    lastStamp = at;
                    if (e.play) {
                        if (e.accent)
                            AcidOutgoing.accentNext();
                        kb.play(e.key, at);
                        held.add(e.key);
                    } else {
                        if (e.tie)
                            AcidOutgoing.tieNext();
                        kb.stop(e.key, at);
                        held.remove(e.key);
                    }
                }
                if (i < ev.size())
                    NUtils.addTask(new WaitUntilTime(t0 + ev.get(i).t - LEAD, kb::isOpen));
            }
            /* Let the last note finish before the next song or the window closes. */
            if (waitEnd)
                NUtils.addTask(new WaitUntilTime(t0 + arr.length + 0.2, kb::isOpen));
            return kb.isOpen();
        } finally {
            if (!held.isEmpty() && kb.isOpen()) {
                double at = Math.max(Keyboard.now(), lastStamp + 0.01);
                for (int key : held)
                    kb.stop(key, at);
            }
            if (resyncs > 0)
                System.out.println("[Bard] fell behind and skipped ahead " + resyncs + " time(s)");
        }
    }
}

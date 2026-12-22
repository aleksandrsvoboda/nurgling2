package nurgling.music.acid;

import haven.UI;
import haven.Widget;
import nurgling.NConfig;
import nurgling.music.Keyboard;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Tags this client's instrument notes as acid (see {@link AcidTag}) when "Play as acid" is on. Called from
 * {@code UI.wdgmsg} for every outgoing message; it only touches {@code play} and {@code stop} from the game's keyboard
 * window, whether a person or a bot pressed the key.
 *
 * Bots say more about the next note than a key press can: {@link #accentNext()} before a play, {@link #tieNext()}
 * before the stop of a note that slides into the next. Both are per thread and used up by the next message.
 */
public final class AcidOutgoing {
    private static final ThreadLocal<Boolean> ACCENT = new ThreadLocal<>();
    private static final ThreadLocal<Boolean> TIE = new ThreadLocal<>();
    /** Probe: how many notes per window to log, sent times next to what the tag made of them. */
    private static final int PROBE_NOTES = 40;

    private static final class WndState {
        final AcidTagger tagger = new AcidTagger(AcidKnobs::current);
        int logged = 0;
    }

    private static final Map<Widget, WndState> STATE = new WeakHashMap<>();

    private AcidOutgoing() {
    }

    public static boolean enabled() {
        return Boolean.TRUE.equals(NConfig.get(NConfig.Key.acidInstruments));
    }

    public static void accentNext() {
        ACCENT.set(Boolean.TRUE);
    }

    public static void tieNext() {
        TIE.set(Boolean.TRUE);
    }

    public static void filter(UI ui, Widget sender, String msg, Object[] args) {
        if (sender == null || args == null || args.length < 2 || !(args[1] instanceof Float))
            return;
        boolean play = "play".equals(msg);
        if (!play && !"stop".equals(msg))
            return;
        if (!Keyboard.CLASS_NAME.equals(sender.getClass().getSimpleName()))
            return;
        boolean accent = Boolean.TRUE.equals(ACCENT.get());
        boolean tie = Boolean.TRUE.equals(TIE.get());
        if (play)
            ACCENT.remove();
        else
            TIE.remove();
        if (!enabled() || !(args[0] instanceof Integer))
            return;
        int key = (Integer) args[0];
        double t = (Float) args[1];
        WndState st;
        synchronized (STATE) {
            st = STATE.computeIfAbsent(sender, k -> new WndState());
        }
        synchronized (st) {
            double sent = play ? st.tagger.play(key, t, accent) : st.tagger.stop(key, t, tie);
            float out = (float) sent;
            args[1] = out;
            if (st.logged < PROBE_NOTES * 2) {
                st.logged++;
                System.out.printf(java.util.Locale.ROOT, "[AcidProbe] sent %s key=%d t=%.6f -> %.6f%s%s%n",
                        msg, key, t, (double) out, accent ? " accent" : "", tie ? " tie" : "");
            }
        }
    }
}

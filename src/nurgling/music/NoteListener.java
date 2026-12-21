package nurgling.music;

import haven.Gob;
import haven.OCache;
import haven.Sprite;
import nurgling.NGameUI;
import nurgling.NUtils;
import nurgling.sessions.SessionContext;
import nurgling.sessions.SessionManager;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Hears instrument notes on the characters around: each note is an overlay on the player's gob, a
 * {@code NoteOverlay} sprite (from {@code ui/music}) made from data {@code [uint8 key][int32 base id][float start]
 * [float end]}. The end arrives later as an update, so it is read from the sprite's {@code ne} field while the note is
 * on the gob. You hear yourself the same way: the keyboard window makes no sound of its own.
 */
public final class NoteListener {
    /** Silence longer than this starts a new take. */
    static final double TAKE_GAP = 8.0;
    static final String NOTE_CLASS = "NoteOverlay";

    public static final class Take {
        public final long gobid;
        public final String who;
        public final int number;
        public String instrument = "";
        final List<Heard> notes = new ArrayList<>();
        double lastWall;

        Take(long gobid, String who, int number) {
            this.gobid = gobid;
            this.who = who;
            this.number = number;
        }

        public synchronized int size() {
            return notes.size();
        }

        public double lastHeard() {
            return lastWall;
        }

        /** The notes as MIDI pitches, timed in the player's own seconds. */
        public synchronized List<Song.Note> toNotes() {
            List<Song.Note> out = new ArrayList<>(notes.size());
            for (Heard h : notes) {
                double end = h.ne > h.ns ? h.ne : h.ns + 0.25;
                out.add(new Song.Note(h.key + Arranger.LOW_PITCH, h.ns, end));
            }
            out.sort((a, b) -> Double.compare(a.on, b.on));
            return out;
        }

        public String label() {
            return who + (number > 1 ? " #" + number : "") + (instrument.isEmpty() ? "" : " (" + instrument + ")");
        }
    }

    static final class Heard {
        final int key;
        final double ns;
        double ne;
        final double seenWall;

        Heard(int key, double ns, double ne, double seenWall) {
            this.key = key;
            this.ns = ns;
            this.ne = ne;
            this.seenWall = seenWall;
        }
    }

    private final List<Take> takes = new ArrayList<>();
    private final Map<Long, Take> current = new HashMap<>();
    private final Map<Long, Integer> takeCount = new HashMap<>();
    private final Map<Gob.Overlay, Heard> live = new IdentityHashMap<>();
    private final Map<Gob.Overlay, Long> liveGob = new IdentityHashMap<>();

    public synchronized List<Take> takes() {
        return new ArrayList<>(takes);
    }

    public synchronized void remove(Take t) {
        takes.remove(t);
        current.values().remove(t);
    }

    public synchronized void clear() {
        takes.clear();
        current.clear();
    }

    /** Looks at every gob once; call it often (every tick or so) while listening. */
    public void scan(NGameUI gui) {
        double now = Keyboard.now();
        Map<Gob.Overlay, Gob> seen = new IdentityHashMap<>();
        synchronized (gui.ui.sess.glob.oc) {
            for (Gob gob : gui.ui.sess.glob.oc) {
                if (gob instanceof OCache.Virtual)
                    continue;
                for (Gob.Overlay ol : gob.ols) {
                    if (ol.spr != null && isNote(ol.spr.getClass()))
                        seen.put(ol, gob);
                }
            }
        }
        synchronized (this) {
            for (Map.Entry<Gob.Overlay, Gob> e : seen.entrySet()) {
                Gob.Overlay ol = e.getKey();
                Heard h = live.get(ol);
                if (h == null) {
                    int key = noteKey(ol);
                    if (key < 0)
                        continue;
                    h = new Heard(key, field(ol.spr, "ns"), field(ol.spr, "ne"), now);
                    live.put(ol, h);
                    liveGob.put(ol, e.getValue().id);
                    take(gui, e.getValue(), ol.spr, now).notes.add(h);
                } else {
                    double ne = field(ol.spr, "ne");
                    if (ne > 0)
                        h.ne = ne;
                }
            }
            /* A note gone from its gob has ended; with no end time sent, it lasted about as long as it was there. */
            for (Iterator<Map.Entry<Gob.Overlay, Heard>> it = live.entrySet().iterator(); it.hasNext(); ) {
                Map.Entry<Gob.Overlay, Heard> e = it.next();
                if (seen.containsKey(e.getKey()))
                    continue;
                Heard h = e.getValue();
                if (h.ne <= h.ns)
                    h.ne = h.ns + Math.max(0.05, now - h.seenWall);
                liveGob.remove(e.getKey());
                it.remove();
            }
        }
    }

    private Take take(NGameUI gui, Gob gob, Sprite spr, double now) {
        Take t = current.get(gob.id);
        if (t == null || now - t.lastWall > TAKE_GAP) {
            int n = takeCount.merge(gob.id, 1, Integer::sum);
            t = new Take(gob.id, who(gui, gob), n);
            if (spr.res != null)
                t.instrument = instrumentOf(spr.res.name);
            System.out.println("[Ear] new take: " + t.label() + ", note sprite " + (spr.res == null ? "?" : spr.res.name));
            takes.add(t);
            current.put(gob.id, t);
        }
        t.lastWall = now;
        return t;
    }

    /** "sfx/.../flute" style names: the last path part, capitalised. */
    private static String instrumentOf(String res) {
        String base = res.substring(res.lastIndexOf('/') + 1);
        return base.isEmpty() ? "" : Character.toUpperCase(base.charAt(0)) + base.substring(1);
    }

    static String who(NGameUI gui, Gob gob) {
        if (gob.id == NUtils.playerID())
            return "You";
        for (SessionContext ctx : SessionManager.getInstance().getAllSessions()) {
            NGameUI g = ctx.getGameUI();
            if (g != null && g != gui && g.map != null && g.map.plgob == gob.id)
                return ctx.getDisplayName();
        }
        String kin = NGameUI.gobIdToKinName.get(gob.id);
        return kin != null ? kin : "Player " + gob.id;
    }

    static boolean isNote(Class<?> c) {
        for (; c != null; c = c.getSuperclass())
            if (NOTE_CLASS.equals(c.getSimpleName()))
                return true;
        return false;
    }

    private static int noteKey(Gob.Overlay ol) {
        if (!(ol.sm instanceof Sprite.Mill.FromRes))
            return -1;
        byte[] sdt = ((Sprite.Mill.FromRes) ol.sm).sdt;
        return (sdt == null || sdt.length == 0) ? -1 : (sdt[0] & 0xff);
    }

    private static final Map<Class<?>, Map<String, Field>> FIELDS = new HashMap<>();

    private static double field(Object o, String name) {
        Field f;
        synchronized (FIELDS) {
            f = FIELDS.computeIfAbsent(o.getClass(), k -> new HashMap<>()).computeIfAbsent(name, n -> {
                try {
                    return o.getClass().getField(n);
                } catch (NoSuchFieldException e) {
                    System.out.println("[Ear] note sprite has no field " + n);
                    return null;
                }
            });
        }
        if (f == null)
            return 0;
        try {
            return f.getDouble(o);
        } catch (IllegalAccessException | IllegalArgumentException e) {
            return 0;
        }
    }
}

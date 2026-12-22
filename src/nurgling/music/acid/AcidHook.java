package nurgling.music.acid;

import haven.Gob;
import haven.Glob;
import haven.Message;
import haven.MessageBuf;
import haven.Resource;
import haven.Sprite;
import nurgling.NGameUI;
import nurgling.sessions.SessionContext;
import nurgling.sessions.SessionManager;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Plays instrument notes as acid for players who chose it. Called from {@code Sprite.create} for sprites made by the
 * game's music decoder ({@code ui/music}); everything else goes to the game untouched.
 *
 * A note's data is {@code [uint8 key][int32 base id][float start][float end]}; key 255 is the player's base overlay,
 * which stays the game's. Each note is checked for the acid tag (see {@link AcidTag}) once the next note arrives,
 * since only then is its end known. A player who is acid gets {@link AcidNote}s that feed one {@link AcidVoice};
 * everyone else gets the game's own notes. You (and your other characters) are acid whenever "Play as acid" is on.
 */
public final class AcidHook {
    private static final Map<Class<?>, Boolean> MUSIC = new HashMap<>();
    private static final Map<Glob, Map<Long, Player>> PLAYERS = new WeakHashMap<>();

    private AcidHook() {
    }

    /** The game's music decoder, by its base class name (it comes from the server, so it can't be named in code). */
    public static boolean isMusic(Sprite.Factory f) {
        synchronized (MUSIC) {
            return MUSIC.computeIfAbsent(f.getClass(), c -> {
                for (Class<?> k = c; k != null; k = k.getSuperclass())
                    if (k.getName().equals("haven.res.ui.music.Decoder"))
                        return true;
                return false;
            });
        }
    }

    static final class Player {
        final AcidDetector detector = new AcidDetector();
        double prevStart = Double.NaN;
        boolean burstAccent = false;
        /** The last note: an AcidNote, or the game's note sprite (its end is the public field "ne"). */
        Object prev = null;
        double prevNoteStart = Double.NaN;
        int prevKey = -1;
        AcidVoice voice = null;
    }

    public static Sprite create(Sprite.Factory f, Sprite.Owner owner, Resource res, Message sdt) {
        byte[] data = sdt.bytes();
        int key, bid;
        double ns, ne;
        Gob gob;
        try {
            Message m = new MessageBuf(data);
            key = m.uint8();
            if (key == 255)
                return f.create(owner, res, new MessageBuf(data));
            bid = m.int32();
            ns = m.float32();
            ne = m.eom() ? 0 : m.float32();
            gob = owner.context(Gob.class);
        } catch (Message.BinError | haven.OwnerContext.NoContext e) {
            /* Not the note data we know (the game's music code changed?): let the game have it. */
            return f.create(owner, res, new MessageBuf(data));
        }

        Player p;
        synchronized (PLAYERS) {
            p = PLAYERS.computeIfAbsent(gob.glob, g -> new HashMap<>()).computeIfAbsent(gob.id, id -> new Player());
        }
        synchronized (p) {
            boolean own = isOwn(gob);
            checkPrevious(p, ns, own);
            boolean drums = AcidPreset.of(res.name).drums;
            /* A drum burst: the notes right after the first are more hits of the same moment. */
            boolean member = !Double.isNaN(p.prevStart) && ns >= p.prevStart && ns - p.prevStart < DrumMap.BURST;
            boolean accent;
            double hit = ns;
            if (member) {
                accent = p.burstAccent;
                hit = p.prevStart;
            } else {
                accent = !Double.isNaN(p.prevStart) && AcidTag.decodeAccent(p.prevStart, ns);
                p.burstAccent = accent;
            }
            /* A chord on a 303: keep the top note. */
            boolean chordLower = !drums && member && Math.abs(ns - p.prevStart) < AcidTag.TIE && key < p.prevKey;
            if (!member)
                p.prevStart = ns;
            boolean acid = own ? AcidOutgoing.enabled() : p.detector.acid();
            if (!audible(gob)) {
                /* Each logged-in session hears every player; only the one on screen plays the sound, or every note
                 * would sound once per session, a few milliseconds apart. */
                AcidNote n = new AcidNote(owner, res, null, key, ns);
                if (ne > 0)
                    n.end(ne);
                p.prev = n;
                p.prevNoteStart = ns;
                p.prevKey = key;
                return n;
            }
            if (acid) {
                AcidVoice v = voice(p, gob, res, bid);
                AcidNote n = new AcidNote(owner, res, chordLower ? null : v, key, ns);
                if (ne > 0)
                    n.end(ne);
                if (!chordLower) {
                    v.knobs(own ? (drums ? AcidKnobs.drums() : AcidKnobs.current()) : p.detector.knobs());
                    v.noteOn(key, drums ? hit : ns, accent);
                    p.prevKey = key;
                }
                p.prev = n;
                p.prevNoteStart = ns;
                return n;
            }
            Sprite s = f.create(owner, res, new MessageBuf(data));
            p.prev = s;
            p.prevNoteStart = ns;
            p.prevKey = key;
            return s;
        }
    }

    /** The previous note has ended by now (or is tied to this one): read its length tag. */
    private static void checkPrevious(Player p, double ns, boolean own) {
        if (p.prev == null)
            return;
        double pe = (p.prev instanceof AcidNote) ? ((AcidNote) p.prev).ne : AcidVoice.field(p.prev, "ne");
        p.prev = null;
        boolean was = p.detector.acid();
        int code = p.detector.observe(p.prevNoteStart, pe, ns);
        if (p.detector.acid() != was)
            System.out.println(was ? "[Acid] a player stopped playing acid" : "[Acid] a player is playing acid");
    }

    private static AcidVoice voice(Player p, Gob gob, Resource res, int bid) {
        if (p.voice != null && p.voice.bid == bid && !p.voice.dead)
            return p.voice;
        Gob.Overlay base = gob.findol(bid);
        double start = (base != null && base.spr != null) ? AcidVoice.field(base.spr, "start") : Double.NaN;
        if (Double.isNaN(start))
            start = System.currentTimeMillis() / 1000.0;
        AcidPreset preset = AcidPreset.of(res.name);
        System.out.println("[Acid] voice for " + res.name + (preset.drums ? " (909 kit)" : ""));
        double own = ownKeyboardStart(gob);
        if (!Double.isNaN(own))
            System.out.printf(Locale.ROOT, "[Acid] own keyboard: base overlay %.3f s after the window%n", start - own);
        AcidVoice v = new AcidVoice(gob, res, bid, preset, start, own);
        gob.addol(new Gob.Overlay(gob, v), true);
        p.voice = v;
        return v;
    }

    /** Whether the gob is in the session on screen (or there is no other session to choose). */
    static boolean audible(Gob gob) {
        SessionContext active = SessionManager.getInstance().getActiveSession();
        if (active == null || active.ui == null || active.ui.sess == null)
            return true;
        return active.ui.sess.glob == gob.glob;
    }

    /** The start (wall clock) of the open keyboard of whichever of this client's characters is {@code gob}, or NaN. */
    static double ownKeyboardStart(Gob gob) {
        for (SessionContext ctx : SessionManager.getInstance().getAllSessions()) {
            NGameUI g = ctx.getGameUI();
            if (g != null && g.map != null && g.map.plgob == gob.id) {
                nurgling.music.Keyboard kb = nurgling.music.Keyboard.find(g);
                return kb != null ? kb.start : Double.NaN;
            }
        }
        return Double.NaN;
    }

    /** One of this client's characters, in any session. */
    static boolean isOwn(Gob gob) {
        for (SessionContext ctx : SessionManager.getInstance().getAllSessions()) {
            NGameUI g = ctx.getGameUI();
            if (g != null && g.map != null && g.map.plgob == gob.id)
                return true;
        }
        return false;
    }
}

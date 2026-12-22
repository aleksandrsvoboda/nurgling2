package nurgling.music;

import nurgling.NConfig;

import java.util.List;

/** What the Bard window picked, kept in the config between runs. */
public final class BardSettings {
    public static final String PART_AUTO = "";
    public static final String PART_ALL = "*";

    public String song = "";
    /** {@link #PART_AUTO}, {@link #PART_ALL}, or a part's index in the song. */
    public String part = PART_AUTO;
    public String instrument = Instruments.ANY;
    /** null = pick automatically. */
    public Integer transpose = null;
    public int tempo = 100;
    public boolean loop = false;
    public boolean playAll = false;

    public static BardSettings load() {
        BardSettings s = new BardSettings();
        s.song = str(NConfig.Key.bardSong, "");
        s.part = str(NConfig.Key.bardPart, PART_AUTO);
        s.instrument = str(NConfig.Key.bardInstrument, Instruments.ANY);
        s.transpose = parseTranspose(str(NConfig.Key.bardTranspose, "auto"));
        Object t = NConfig.get(NConfig.Key.bardTempo);
        s.tempo = clampTempo(t instanceof Number ? ((Number) t).intValue() : 100);
        s.loop = Boolean.TRUE.equals(NConfig.get(NConfig.Key.bardLoop));
        s.playAll = Boolean.TRUE.equals(NConfig.get(NConfig.Key.bardPlayAll));
        return s;
    }

    public void save() {
        NConfig.set(NConfig.Key.bardSong, song);
        NConfig.set(NConfig.Key.bardPart, part);
        NConfig.set(NConfig.Key.bardInstrument, instrument);
        NConfig.set(NConfig.Key.bardTranspose, transpose == null ? "auto" : String.valueOf(transpose));
        NConfig.set(NConfig.Key.bardTempo, tempo);
        NConfig.set(NConfig.Key.bardLoop, loop);
        NConfig.set(NConfig.Key.bardPlayAll, playAll);
    }

    private static String str(NConfig.Key key, String def) {
        Object v = NConfig.get(key);
        return v instanceof String ? (String) v : def;
    }

    /** "auto", blank or junk = null; otherwise semitones, kept within four octaves. */
    public static Integer parseTranspose(String s) {
        if (s == null)
            return null;
        String t = s.trim();
        if (t.startsWith("+"))
            t = t.substring(1);
        try {
            return Math.max(-48, Math.min(48, Integer.parseInt(t)));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public static int clampTempo(int t) {
        return Math.max(25, Math.min(400, t));
    }

    /** The single part this setting picks, or null for the automatic melody or all parts. */
    public Song.Part partOf(Song song) {
        if (PART_AUTO.equals(part) || PART_ALL.equals(part))
            return null;
        try {
            int i = Integer.parseInt(part);
            return (i >= 0 && i < song.parts.size()) ? song.parts.get(i) : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** The notes this setting picks from a song. */
    public List<Song.Note> notesOf(Song song) {
        if (PART_ALL.equals(part))
            return Arranger.merged(song);
        if (!PART_AUTO.equals(part)) {
            try {
                int i = Integer.parseInt(part);
                if (i >= 0 && i < song.parts.size())
                    return song.parts.get(i).notes;
            } catch (NumberFormatException ignored) {
            }
        }
        Song.Part p = Arranger.pickMelody(song);
        return p != null ? p.notes : Arranger.merged(song);
    }

    public Arranger.Options options(int maxPoly) {
        Arranger.Options o = new Arranger.Options();
        o.transpose = transpose;
        o.tempo = tempo / 100.0;
        o.maxPoly = maxPoly;
        return o;
    }
}

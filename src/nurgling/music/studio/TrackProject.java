package nurgling.music.studio;

import nurgling.music.Arranger;
import nurgling.music.MidiWriter;
import nurgling.music.Song;
import nurgling.music.SongLibrary;
import nurgling.music.acid.AcidKnobs;
import nurgling.music.acid.AcidPattern;
import nurgling.music.acid.Drum909;
import nurgling.music.acid.DrumMap;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * A song being made in the Track studio: a tempo and several tracks. A 303 or drum track is four 16-step patterns and
 * a chain; a melody track (written in the piano roll, typed as ABC, or imported from a song) is plain notes of any
 * length. Tracks shorter than the longest loop under it. Saved as JSON in {@code <songs>/projects}, and as a playable multi-part
 * song ({@code <songs>/<name>.mid}) that Bard, Band and the Play tab use like any other song.
 */
public final class TrackProject {
    public enum Kind { SYNTH, DRUMS, NOTES }

    /** A drum track's step holds a mask of drum machine voices (bit v = {@link Drum909} voice v). */

    public static final class Track {
        public String name;
        public Kind kind;
        public final AcidPattern[] patterns = new AcidPattern[4];
        public String chain = "";
        public int slot = 0;
        /** For melody tracks: notes in seconds at the project's tempo (rescaled when it changes). */
        public List<Song.Note> notes = new ArrayList<>();
        /** For imported tracks: where they loop. */
        public double length = 0;
        /** For imported tracks: a drum part (its notes pick drum sounds). */
        public boolean drums = false;
        /** Jam: a muted track plays nothing; when any track is soloed, only soloed tracks play. */
        public boolean muted = false, solo = false;

        Track(String name, Kind kind) {
            this.name = name;
            this.kind = kind;
            for (int i = 0; i < patterns.length; i++)
                patterns[i] = new AcidPattern();
        }

        public AcidPattern pattern() {
            return patterns[slot];
        }

        /** The pattern slot for bar {@code bar}: from the chain, else the one being edited. */
        public int slotFor(int bar) {
            return chain.isEmpty() ? slot : chain.charAt(bar % chain.length()) - 'A';
        }

        public int bars() {
            return chain.isEmpty() ? 1 : chain.length();
        }
    }

    public String name;
    public int bpm = 125;
    /** Swing, 0-50: how far each off-beat sixteenth is late, in percent of a step. */
    public int swing = 0;
    public final List<Track> tracks = new ArrayList<>();

    public TrackProject(String name) {
        this.name = name;
    }

    /** A fresh project: a 303 line with a demo pattern and a four-on-the-floor drum track. */
    public static TrackProject starter(String name) {
        TrackProject p = new TrackProject(name);
        Track synth = p.addTrack(Kind.SYNTH);
        synth.patterns[0] = AcidPattern.demo();
        for (int i = 1; i < 4; i++)
            synth.patterns[i] = AcidPattern.random(new Random(i * 31L));
        Track drums = p.addTrack(Kind.DRUMS);
        AcidPattern d = drums.patterns[0];
        for (int s = 0; s < AcidPattern.STEPS; s += 2) {
            d.on[s] = true;
            d.note[s] = (s % 4 == 0) ? 1 << Drum909.KICK : 1 << Drum909.HAT_CLOSED;
            if (s == 4 || s == 12)
                d.note[s] |= 1 << Drum909.CLAP;
            d.accent[s] = s == 0;
        }
        return p;
    }

    public Track addTrack(Kind kind) {
        int n = 1;
        for (Track t : tracks)
            if (t.kind == kind)
                n++;
        String base = kind == Kind.SYNTH ? "303 line" : kind == Kind.DRUMS ? "Drums" : "Melody";
        Track t = new Track(n == 1 ? base : base + " " + n, kind);
        if (kind == Kind.NOTES)
            t.length = 4 * barSeconds();
        tracks.add(t);
        return t;
    }

    /** A part of a song as an imported track, keeping its timing. */
    public Track importPart(Song song, int part) {
        Song.Part p = song.parts.get(part);
        Track t = addTrack(Kind.NOTES);
        t.name = song.parts.size() == 1 ? song.name : song.name + ": " + p.label;
        t.notes = new ArrayList<>(p.notes);
        t.length = song.length;
        t.drums = p.drums;
        return t;
    }

    public static boolean isDrums(Track t) {
        return t.kind == Kind.DRUMS || (t.kind == Kind.NOTES && t.drums);
    }

    public double stepSeconds() {
        return 60.0 / bpm / 4;
    }

    public double beatSeconds() {
        return 60.0 / bpm;
    }

    /** A bar of four beats. */
    public double barSeconds() {
        return 4 * beatSeconds();
    }

    /** A new tempo: melody tracks keep their notes on the same beats. */
    public void setBpm(int newBpm) {
        newBpm = Math.max(40, Math.min(220, newBpm));
        if (newBpm == bpm)
            return;
        double k = bpm / (double) newBpm;
        for (Track t : tracks)
            if (t.kind == Kind.NOTES) {
                List<Song.Note> out = new ArrayList<>(t.notes.size());
                for (Song.Note n : t.notes)
                    out.add(new Song.Note(n.pitch, n.on * k, n.off * k, n.velocity));
                t.notes = out;
                t.length *= k;
            }
        bpm = newBpm;
    }

    /** A track's notes repeated to fill {@code total} seconds: a short loop under a long melody keeps playing. */
    public List<Song.Note> filled(Track t, double total) {
        List<Song.Note> one = notes(t);
        double len = length(t);
        if (len <= 0.05 || len >= total - 0.01)
            return one;
        List<Song.Note> out = new ArrayList<>();
        for (double at = 0; at < total - 0.01; at += len)
            for (Song.Note n : one)
                if (at + n.on < total - 0.001)
                    out.add(new Song.Note(n.pitch, at + n.on, Math.min(total, at + n.off), n.velocity));
        return out;
    }

    /** How long one pass of a track lasts. */
    public double length(Track t) {
        if (t.kind == Kind.NOTES)
            return t.length;
        double len = 0;
        for (int bar = 0; bar < t.bars(); bar++)
            len += t.patterns[t.slotFor(bar)].barLength(bpm);
        return len;
    }

    /** The song loops when its longest track ends. */
    public double length() {
        double len = 0;
        for (Track t : tracks)
            len = Math.max(len, length(t));
        return len;
    }

    /** A track's notes for one pass, as MIDI pitches in seconds. Slides overlap the next note, as Bard reads them. */
    public List<Song.Note> notes(Track t) {
        if (t.kind == Kind.NOTES)
            return t.notes;
        List<Song.Note> out = new ArrayList<>();
        double at = 0, step = stepSeconds();
        for (int bar = 0; bar < t.bars(); bar++) {
            AcidPattern p = t.patterns[t.slotFor(bar)];
            int len = Math.max(1, Math.min(AcidPattern.STEPS, p.length));
            if (t.kind == Kind.DRUMS) {
                /* General MIDI drum notes, as any drum machine or DAW reads them. */
                for (int i = 0; i < len; i++)
                    if (p.on[i] && p.note[i] != 0) {
                        double on = at + i * step + swing(i);
                        for (int v = 0; v < Drum909.VOICES; v++)
                            if ((p.note[i] & (1 << v)) != 0)
                                out.add(new Song.Note(DrumMap.GM[v], on, on + step * 0.5, p.accent[i] ? 115 : 90));
                    }
            } else {
                for (Arranger.PlayNote n : p.bar(bpm)) {
                    double off = n.tieNext ? n.off + 0.02 : n.off;
                    double sw = swing((int) Math.round(n.on / step));
                    out.add(new Song.Note(n.key + Arranger.LOW_PITCH, at + n.on + sw, at + off + sw, n.accent ? 115 : 90));
                }
            }
            at += p.barLength(bpm);
        }
        return out;
    }

    /** How late step {@code i} sounds: off-beat sixteenths are pushed back by the swing. */
    double swing(int i) {
        return (i % 2 == 1) ? stepSeconds() * swing / 100.0 : 0;
    }

    /** Whether a track sounds in a jam: not muted, and soloed if any track is. */
    public boolean audible(Track t) {
        boolean anySolo = false;
        for (Track x : tracks)
            anySolo |= x.solo;
        return !t.muted && (!anySolo || t.solo);
    }

    /** The project as a playable song, rendered now: what the Play stage and Loop in game play. Muted tracks are silent. */
    public Song toSong() {
        List<Song.Part> parts = new ArrayList<>();
        for (Track t : tracks)
            parts.add(new Song.Part(t.name, isDrums(t) ? 116 : 81, isDrums(t), audible(t) ? filled(t, length()) : new ArrayList<>()));
        return new Song(name, parts, AcidKnobs.current().toText(), length());
    }

    /** Writes the project (JSON) and its playable song ({@code name.mid}) into the songs folder. */
    public String save() throws IOException {
        File dir = projectsFolder();
        Files.writeString(new File(dir, safe(name) + ".json").toPath(), toJson().toString(2), StandardCharsets.UTF_8);
        List<String> names = new ArrayList<>();
        List<List<Song.Note>> parts = new ArrayList<>();
        List<Boolean> drums = new ArrayList<>();
        for (Track t : tracks) {
            names.add(t.name);
            parts.add(filled(t, length()));
            drums.add(isDrums(t));
        }
        File f = new File(SongLibrary.folder(), safe(name) + ".mid");
        MidiWriter.writeParts(f, names, parts, drums, AcidKnobs.current().toText(), length());
        return f.getName();
    }

    public static File projectsFolder() {
        File dir = new File(SongLibrary.folder(), "projects");
        if (!dir.isDirectory() && !dir.mkdirs())
            System.out.println("[Music] could not make " + dir);
        return dir;
    }

    public static List<String> list() {
        String[] names = projectsFolder().list((d, n) -> n.toLowerCase(Locale.ROOT).endsWith(".json"));
        List<String> out = new ArrayList<>();
        for (String n : names == null ? new String[0] : names)
            out.add(n.substring(0, n.length() - 5));
        out.sort(String.CASE_INSENSITIVE_ORDER);
        return out;
    }

    public static TrackProject load(String name) throws IOException {
        File f = new File(projectsFolder(), safe(name) + ".json");
        try {
            return fromJson(new JSONObject(Files.readString(f.toPath(), StandardCharsets.UTF_8)));
        } catch (JSONException e) {
            throw new IOException("bad project " + f.getName() + ": " + e.getMessage());
        }
    }

    public static boolean delete(String name) {
        return new File(projectsFolder(), safe(name) + ".json").delete();
    }

    static String safe(String s) {
        String c = s.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
        return c.isEmpty() ? "Untitled" : c;
    }

    public JSONObject toJson() {
        JSONObject o = new JSONObject();
        o.put("name", name);
        o.put("bpm", bpm);
        o.put("swing", swing);
        JSONArray ts = new JSONArray();
        for (Track t : tracks) {
            JSONObject j = new JSONObject();
            j.put("name", t.name);
            j.put("kind", t.kind.name());
            j.put("chain", t.chain);
            j.put("slot", t.slot);
            j.put("muted", t.muted);
            j.put("solo", t.solo);
            if (t.kind == Kind.DRUMS)
                j.put("kit", "machine");
            if (t.kind == Kind.NOTES) {
                JSONArray ns = new JSONArray();
                for (Song.Note n : t.notes)
                    ns.put(new JSONArray(Arrays.asList(n.pitch, n.on, n.off, n.velocity)));
                j.put("notes", ns);
                j.put("length", t.length);
                j.put("drums", t.drums);
            } else {
                JSONArray ps = new JSONArray();
                for (AcidPattern p : t.patterns)
                    ps.put(p.toJson());
                j.put("patterns", ps);
            }
            ts.put(j);
        }
        o.put("tracks", ts);
        return o;
    }

    public static TrackProject fromJson(JSONObject o) {
        TrackProject p = new TrackProject(o.optString("name", "Untitled"));
        p.bpm = Math.max(40, Math.min(220, o.optInt("bpm", 125)));
        p.swing = Math.max(0, Math.min(50, o.optInt("swing", 0)));
        JSONArray ts = o.optJSONArray("tracks");
        for (int i = 0; ts != null && i < ts.length(); i++) {
            JSONObject j = ts.optJSONObject(i);
            if (j == null)
                continue;
            Kind kind;
            try {
                kind = Kind.valueOf(j.optString("kind", "SYNTH"));
            } catch (IllegalArgumentException e) {
                kind = Kind.SYNTH;
            }
            Track t = new Track(j.optString("name", "Track"), kind);
            t.chain = j.optString("chain", "");
            t.slot = Math.max(0, Math.min(3, j.optInt("slot", 0)));
            t.muted = j.optBoolean("muted", false);
            t.solo = j.optBoolean("solo", false);
            if (kind == Kind.NOTES) {
                JSONArray ns = j.optJSONArray("notes");
                for (int k = 0; ns != null && k < ns.length(); k++) {
                    JSONArray n = ns.optJSONArray(k);
                    if (n != null && n.length() >= 3)
                        t.notes.add(new Song.Note(n.optInt(0), n.optDouble(1), n.optDouble(2), n.optInt(3, 90)));
                }
                t.length = j.optDouble("length", 0);
                t.drums = j.optBoolean("drums", false);
            } else {
                JSONArray ps = j.optJSONArray("patterns");
                for (int k = 0; ps != null && k < Math.min(4, ps.length()); k++) {
                    JSONObject pj = ps.optJSONObject(k);
                    if (pj != null)
                        t.patterns[k] = AcidPattern.fromJson(pj);
                }
                /* Drum tracks from before the drum machine had one sound per step: kick, hat, clap. */
                if (kind == Kind.DRUMS && !"machine".equals(j.optString("kit")))
                    for (AcidPattern pat : t.patterns)
                        for (int k = 0; k < AcidPattern.STEPS; k++)
                            pat.note[k] = pat.note[k] == 1 ? 1 << Drum909.HAT_CLOSED : pat.note[k] == 2 ? 1 << Drum909.CLAP : 1 << Drum909.KICK;
            }
            p.tracks.add(t);
        }
        return p;
    }
}

package nurgling.music;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads ABC notation, the plain-text way folk tunes are written ({@code C D E F | G2 G2 |}), into a {@link Song}.
 * <p>
 * Understood: the header (T: title, M: meter, L: unit length, Q: tempo, K: key with modes), notes with accidentals,
 * octave marks and lengths, rests, chords {@code [CEG]}, ties, broken rhythm ({@code > <}), tuplets {@code (3},
 * repeats {@code |: :| ::} with first and second endings, voices (V:, each a part), and inline fields
 * {@code [K:G]}. Skipped: chord symbols and annotations in quotes, decorations, grace notes, lyrics. Only the first
 * tune of a file is read.
 */
public final class AbcReader {
    private static final int[] LETTER = {9, 11, 0, 2, 4, 5, 7}; // A..G
    private static final String SHARP_ORDER = "FCGDAEB", FLAT_ORDER = "BEADGCF";
    private static final Pattern TEMPO = Pattern.compile("(\\d+)\\s*/\\s*(\\d+)\\s*=\\s*(\\d+(?:\\.\\d+)?)");

    private AbcReader() {
    }

    public static Song read(File f) throws IOException {
        String name = f.getName().replaceFirst("(?i)\\.abc$", "");
        return parse(Files.readString(f.toPath(), StandardCharsets.UTF_8), name);
    }

    /** A whole tune (header and body). {@code name} is used when it has no title. */
    public static Song parse(String text, String name) throws IOException {
        Tune t = new Tune();
        boolean inHeader = true, seenX = false;
        for (String raw : text.split("\\r?\\n")) {
            String line = stripComment(raw);
            if (line.trim().isEmpty())
                continue;
            boolean field = line.length() >= 2 && line.charAt(1) == ':' && Character.isLetter(line.charAt(0))
                    && !(line.length() > 2 && (line.charAt(2) == '|' || line.charAt(2) == ':'));
            if (field) {
                char f = line.charAt(0);
                String v = line.substring(2).trim();
                if (f == 'X') {
                    if (seenX && !inHeader)
                        break;
                    seenX = true;
                    continue;
                }
                if (f == 'T' && t.title == null) {
                    t.title = v;
                    continue;
                }
                if (f == 'w' || f == 'W')
                    continue;
                t.field(f, v);
                if (f == 'K')
                    inHeader = false;
                continue;
            }
            /* Music: the body has started, even without a K: line. */
            inHeader = false;
            t.body(line);
        }
        Song s = t.song(t.title != null && !t.title.isEmpty() ? t.title : name);
        if (s.parts.isEmpty())
            throw new IOException("no notes in that ABC");
        return s;
    }

    /**
     * Notes typed into the Track studio: a body only, read with K:C, L:1/8 and a quarter note per beat at
     * {@code bpm}, unless the text sets them inline ({@code [K:G] [L:1/4]}). Times start at 0.
     */
    public static Song fragment(String body, int bpm) throws IOException {
        return parse("X:1\nM:4/4\nL:1/8\nQ:1/4=" + bpm + "\nK:C\n" + body, "typed");
    }

    /** {@code 3/4} as 0.75; -1 when it is not a fraction. */
    static double fraction(String v) {
        Matcher m = Pattern.compile("(\\d+)\\s*/\\s*(\\d+)").matcher(v);
        if (!m.find())
            return -1;
        double d = Double.parseDouble(m.group(2));
        return d == 0 ? -1 : Double.parseDouble(m.group(1)) / d;
    }

    private static String stripComment(String line) {
        if (line.startsWith("%%"))
            return "";
        int i = line.indexOf('%');
        while (i > 0 && line.charAt(i - 1) == '\\')
            i = line.indexOf('%', i + 1);
        return i >= 0 ? line.substring(0, i) : line;
    }

    /** Everything about the tune being read. */
    private static final class Tune {
        String title = null;
        double meter = 1.0; // a bar in whole notes
        double unit = -1; // L:, in whole notes
        double wholeSec = 2.0; // seconds per whole note (Q: 1/4=120)
        final Map<Character, Integer> key = new HashMap<>();
        final Map<String, Voice> voices = new LinkedHashMap<>();
        Voice cur = null;

        double unit() {
            return unit > 0 ? unit : (meter < 0.75 ? 1.0 / 16 : 1.0 / 8);
        }

        void field(char f, String v) {
            switch (f) {
                case 'M':
                    meter = meter(v);
                    break;
                case 'L': {
                    double u = fraction(v);
                    if (u > 0)
                        unit = u;
                    break;
                }
                case 'Q':
                    tempo(v);
                    break;
                case 'K':
                    key(v);
                    if (cur != null)
                        cur.key = new HashMap<>(key);
                    break;
                case 'V': {
                    String id = v.split("\\s+")[0];
                    Matcher m = Pattern.compile("(?:name|nm)\\s*=\\s*\"?([^\"]+)\"?").matcher(v);
                    String label = m.find() ? m.group(1).trim() : id;
                    cur = voices.computeIfAbsent(id, k -> new Voice(label, key));
                    break;
                }
                default:
                    break;
            }
        }

        double meter(String v) {
            v = v.trim();
            if (v.equals("C"))
                return 1.0;
            if (v.equals("C|"))
                return 1.0;
            double m = fraction(v);
            return m > 0 ? m : 1.0;
        }

        void tempo(String v) {
            Matcher m = TEMPO.matcher(v);
            if (m.find()) {
                double beat = Double.parseDouble(m.group(1)) / Double.parseDouble(m.group(2));
                double bpm = Double.parseDouble(m.group(3));
                if (beat > 0 && bpm > 0)
                    wholeSec = 60.0 / bpm / beat;
                return;
            }
            Matcher n = Pattern.compile("(\\d+(?:\\.\\d+)?)").matcher(v);
            if (n.find()) {
                double bpm = Double.parseDouble(n.group(1));
                if (bpm > 0)
                    wholeSec = 60.0 / bpm / 0.25;
            }
        }

        void key(String v) {
            key.clear();
            String s = v.trim();
            if (s.isEmpty() || s.toLowerCase(Locale.ROOT).startsWith("none") || s.startsWith("H"))
                return;
            int i = 0;
            char tonic = Character.toUpperCase(s.charAt(0));
            if (tonic < 'A' || tonic > 'G')
                return;
            i++;
            int fifths = "FCGDAEB".indexOf(tonic) - 1;
            if (i < s.length() && s.charAt(i) == '#') { fifths += 7; i++; }
            else if (i < s.length() && s.charAt(i) == 'b') { fifths -= 7; i++; }
            String rest = s.substring(i).trim().toLowerCase(Locale.ROOT);
            String mode = rest.split("\\s+")[0];
            if (mode.startsWith("mix")) fifths -= 1;
            else if (mode.startsWith("dor")) fifths -= 2;
            else if (mode.startsWith("aeo") || mode.startsWith("min") || mode.equals("m")) fifths -= 3;
            else if (mode.startsWith("phr")) fifths -= 4;
            else if (mode.startsWith("loc")) fifths -= 5;
            else if (mode.startsWith("lyd")) fifths += 1;
            for (int k = 0; k < Math.min(7, Math.abs(fifths)); k++)
                key.put(fifths > 0 ? SHARP_ORDER.charAt(k) : FLAT_ORDER.charAt(k), fifths > 0 ? 1 : -1);
            /* Explicit accidentals after the mode: K:D ^g _b */
            Matcher m = Pattern.compile("([\\^_=])([a-gA-G])").matcher(rest);
            while (m.find()) {
                char l = Character.toUpperCase(m.group(2).charAt(0));
                key.put(l, m.group(1).equals("^") ? 1 : m.group(1).equals("_") ? -1 : 0);
            }
        }

        Voice voice() {
            if (cur == null)
                cur = voices.computeIfAbsent("1", k -> new Voice("Melody", key));
            return cur;
        }

        void body(String line) {
            new Parser(this, line).run();
        }

        Song song(String name) {
            List<Song.Part> parts = new ArrayList<>();
            double len = 0;
            for (Voice v : voices.values()) {
                if (v.notes.isEmpty())
                    continue;
                v.notes.sort((a, b) -> Double.compare(a.on, b.on));
                parts.add(new Song.Part(v.label, 0, false, v.notes));
                len = Math.max(len, v.time);
            }
            return new Song(name, parts, null, len);
        }
    }

    /** One voice: its notes and where it is. */
    private static final class Voice {
        final String label;
        Map<Character, Integer> key;
        final List<Song.Note> notes = new ArrayList<>();
        double time = 0; // seconds
        /** Accidentals written in the current bar, by note name with octave. */
        final Map<String, Integer> barAcc = new HashMap<>();
        /** Notes of the last note or chord, and whether a tie runs from them. */
        List<Integer> lastIdx = new ArrayList<>();
        boolean tie = false;
        double lastDur = 0;
        double nextFactor = 1;
        /** Tuplet: notes left and their factor. */
        int tupletLeft = 0;
        double tupletFactor = 1;
        /** Repeats: where the section started (note index, time), and where its first ending started. */
        int repIdx = 0, end1Idx = -1;
        double repTime = 0, end1Time = 0;

        Voice(String label, Map<Character, Integer> key) {
            this.label = label;
            this.key = new HashMap<>(key);
        }
    }

    /** Reads one body line into the current voice. */
    private static final class Parser {
        final Tune t;
        final String s;
        int i = 0;

        Parser(Tune t, String s) {
            this.t = t;
            this.s = s;
        }

        char peek(int k) {
            return i + k < s.length() ? s.charAt(i + k) : '\0';
        }

        void run() {
            while (i < s.length()) {
                char c = s.charAt(i);
                Voice v = t.voice();
                if (c == '"') {
                    int j = s.indexOf('"', i + 1);
                    i = j < 0 ? s.length() : j + 1;
                } else if (c == '!' || c == '+') {
                    int j = s.indexOf(c, i + 1);
                    i = j < 0 ? i + 1 : j + 1;
                } else if (c == '{') {
                    int j = s.indexOf('}', i + 1);
                    i = j < 0 ? s.length() : j + 1;
                } else if (c == '[' && i + 2 < s.length() && Character.isLetter(peek(1)) && peek(2) == ':') {
                    int j = s.indexOf(']', i);
                    String f = s.substring(i + 3, j < 0 ? s.length() : j);
                    t.field(peek(1), f.trim());
                    i = j < 0 ? s.length() : j + 1;
                } else if (c == '[' && Character.isDigit(peek(1))) {
                    i++;
                    ending(v);
                } else if (c == '[' && peek(1) == '|') {
                    i += 2;
                    bar(v);
                } else if (c == '[') {
                    i++;
                    chord(v);
                } else if (c == '|' || c == ':') {
                    barline(v);
                } else if (c == '(' && Character.isDigit(peek(1))) {
                    tuplet(v);
                } else if (c == '-') {
                    v.tie = true;
                    i++;
                } else if (c == '>' || c == '<') {
                    int n = 0;
                    while (peek(n) == c)
                        n++;
                    i += n;
                    double f = 1 - Math.pow(0.5, n); // 0.5, 0.75, 0.875
                    broken(v, c == '>' ? 1 + f : 1 - f, c == '>' ? 1 - f : 1 + f);
                } else if (isNote(c) || c == 'z' || c == 'x' || c == 'Z' || c == 'X') {
                    single(v);
                } else {
                    i++;
                }
            }
        }

        boolean isNote(char c) {
            return c == '^' || c == '_' || c == '=' || (c >= 'A' && c <= 'G') || (c >= 'a' && c <= 'g');
        }

        /** {@code [1}, {@code |1}, {@code :|2}: an ending. */
        void ending(Voice v) {
            int n = 0;
            while (Character.isDigit(peek(0))) {
                n = n * 10 + (peek(0) - '0');
                i++;
            }
            while (peek(0) == ',' || peek(0) == '-' || Character.isDigit(peek(0)))
                i++;
            if (n == 1) {
                v.end1Idx = v.notes.size();
                v.end1Time = v.time;
            } else {
                v.end1Idx = -1;
                v.repIdx = v.notes.size();
                v.repTime = v.time;
            }
        }

        void barline(Voice v) {
            int start = i;
            while (peek(0) == '|' || peek(0) == ':' || peek(0) == ']')
                i++;
            String b = s.substring(start, i);
            boolean endRep = b.startsWith(":");
            boolean startRep = b.endsWith(":");
            if (b.equals("::")) {
                endRep = true;
                startRep = true;
            }
            if (endRep)
                repeat(v);
            bar(v);
            if (startRep || b.equals("||") || b.equals("|]")) {
                v.repIdx = v.notes.size();
                v.repTime = v.time;
                v.end1Idx = -1;
            }
            if (Character.isDigit(peek(0)))
                ending(v);
        }

        void bar(Voice v) {
            v.barAcc.clear();
        }

        /** {@code :|}: plays the section again (without its first ending) and goes on from here. */
        void repeat(Voice v) {
            int to = v.end1Idx >= 0 ? v.end1Idx : v.notes.size();
            double toTime = v.end1Idx >= 0 ? v.end1Time : v.time;
            double shift = v.time - v.repTime;
            List<Song.Note> again = new ArrayList<>();
            for (int k = v.repIdx; k < to; k++) {
                Song.Note n = v.notes.get(k);
                again.add(new Song.Note(n.pitch, n.on + shift, n.off + shift, n.velocity));
            }
            v.notes.addAll(again);
            v.time += toTime - v.repTime;
            v.lastIdx = new ArrayList<>();
            v.tie = false;
            v.repIdx = v.notes.size();
            v.repTime = v.time;
        }

        void tuplet(Voice v) {
            i++;
            int p = num();
            int q = -1, r = p;
            if (peek(0) == ':') {
                i++;
                if (Character.isDigit(peek(0)))
                    q = num();
                if (peek(0) == ':') {
                    i++;
                    if (Character.isDigit(peek(0)))
                        r = num();
                }
            }
            if (q < 0)
                q = (p == 3 || p == 6) ? 2 : (p == 2 || p == 4 || p == 8) ? 3 : 2;
            if (p > 0) {
                v.tupletLeft = r;
                v.tupletFactor = q / (double) p;
            }
        }

        int num() {
            int n = 0;
            while (Character.isDigit(peek(0))) {
                n = n * 10 + (peek(0) - '0');
                i++;
            }
            return n;
        }

        /** A length multiplier: {@code 2}, {@code /2}, {@code /}, {@code 3/2}, {@code //}. */
        double length() {
            double num = 1, den = 1;
            if (Character.isDigit(peek(0)))
                num = num();
            while (peek(0) == '/') {
                i++;
                if (Character.isDigit(peek(0)))
                    den *= num();
                else
                    den *= 2;
            }
            return num / den;
        }

        /** A pitch at i, or Integer.MIN_VALUE for a rest; i moves past it (not its length). */
        int pitch(Voice v) {
            int acc = 0;
            boolean hasAcc = false;
            while (peek(0) == '^' || peek(0) == '_' || peek(0) == '=') {
                char a = peek(0);
                hasAcc = true;
                acc += a == '^' ? 1 : a == '_' ? -1 : 0;
                i++;
            }
            char c = peek(0);
            i++;
            char up = Character.toUpperCase(c);
            int p = 60 + LETTER[up - 'A'] + (Character.isLowerCase(c) ? 12 : 0);
            while (peek(0) == '\'' || peek(0) == ',') {
                p += peek(0) == '\'' ? 12 : -12;
                i++;
            }
            String id = up + ":" + p;
            if (hasAcc)
                v.barAcc.put(id, acc);
            Integer a = v.barAcc.get(id);
            if (a == null)
                a = v.key.getOrDefault(up, 0);
            return p + a;
        }

        double unitSec() {
            return t.unit() * t.wholeSec;
        }

        double factor(Voice v) {
            double f = v.nextFactor;
            v.nextFactor = 1;
            if (v.tupletLeft > 0) {
                f *= v.tupletFactor;
                v.tupletLeft--;
            }
            return f;
        }

        void single(Voice v) {
            char c = peek(0);
            if (c == 'Z' || c == 'X') {
                i++;
                int bars = Character.isDigit(peek(0)) ? num() : 1;
                v.time += bars * t.meter * t.wholeSec;
                v.lastIdx = new ArrayList<>();
                v.tie = false;
                return;
            }
            if (c == 'z' || c == 'x') {
                i++;
                double d = length() * unitSec() * factor(v);
                v.time += d;
                v.lastDur = d;
                v.lastIdx = new ArrayList<>();
                v.tie = false;
                return;
            }
            int p = pitch(v);
            double d = length() * unitSec() * factor(v);
            List<Integer> pitches = new ArrayList<>();
            pitches.add(p);
            place(v, pitches, d);
        }

        void chord(Voice v) {
            List<Integer> pitches = new ArrayList<>();
            double inner = -1;
            while (i < s.length() && peek(0) != ']') {
                char c = peek(0);
                if (isNote(c)) {
                    pitches.add(pitch(v));
                    double l = length();
                    if (inner < 0)
                        inner = l;
                } else if (c == '"') {
                    int j = s.indexOf('"', i + 1);
                    i = j < 0 ? s.length() : j + 1;
                } else {
                    i++;
                }
            }
            i++;
            double outer = length();
            if (pitches.isEmpty())
                return;
            double d = (inner < 0 ? 1 : inner) * outer * unitSec() * factor(v);
            place(v, pitches, d);
        }

        /** Notes (a note or a chord) at the voice's time; tied ones lengthen the notes they continue. */
        void place(Voice v, List<Integer> pitches, double d) {
            List<Integer> idx = new ArrayList<>();
            for (int p : pitches) {
                int tied = -1;
                if (v.tie)
                    for (int k : v.lastIdx)
                        if (v.notes.get(k).pitch == p)
                            tied = k;
                if (tied >= 0) {
                    Song.Note o = v.notes.get(tied);
                    v.notes.set(tied, new Song.Note(o.pitch, o.on, v.time + d, o.velocity));
                    idx.add(tied);
                } else {
                    v.notes.add(new Song.Note(p, v.time, v.time + d, 90));
                    idx.add(v.notes.size() - 1);
                }
            }
            v.lastIdx = idx;
            v.tie = false;
            v.lastDur = d;
            v.time += d;
        }

        /** {@code A>B}: the note before gets {@code before} of its length, the next {@code after}. */
        void broken(Voice v, double before, double after) {
            double extra = v.lastDur * (before - 1);
            for (int k : v.lastIdx) {
                Song.Note o = v.notes.get(k);
                v.notes.set(k, new Song.Note(o.pitch, o.on, o.off + extra, o.velocity));
            }
            v.time += extra;
            v.nextFactor = after;
        }
    }
}

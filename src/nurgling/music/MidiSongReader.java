package nurgling.music;

import javax.sound.midi.InvalidMidiDataException;
import javax.sound.midi.MetaMessage;
import javax.sound.midi.MidiEvent;
import javax.sound.midi.MidiMessage;
import javax.sound.midi.MidiSystem;
import javax.sound.midi.Sequence;
import javax.sound.midi.ShortMessage;
import javax.sound.midi.Track;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Reads a Standard MIDI File into a {@link Song}: one part per (track, channel) that has notes. */
public final class MidiSongReader {
    private static final int META_TEXT = 0x01;
    /** A marker; "loop end" marks where a song loops (see {@link MidiWriter}). */
    private static final int META_MARKER = 0x06;
    public static final String LOOP_END = "loop end";
    private static final int META_TRACK_NAME = 0x03;
    private static final int META_TEMPO = 0x51;
    private static final int DRUM_CHANNEL = 9;

    /** General MIDI program families, 8 programs each. */
    private static final String[] FAMILIES = {
            "Piano", "Chromatic percussion", "Organ", "Guitar", "Bass", "Strings", "Ensemble", "Brass",
            "Reed", "Pipe", "Synth lead", "Synth pad", "Synth effects", "Ethnic", "Percussive", "Sound effects"
    };

    private MidiSongReader() {
    }

    public static String family(int program) {
        return FAMILIES[Math.max(0, Math.min(127, program)) / 8];
    }

    public static Song read(File file) throws IOException, InvalidMidiDataException {
        Sequence seq = MidiSystem.getSequence(file);
        String name = file.getName().replaceFirst("(?i)\\.midi?$", "");
        return read(name, seq);
    }

    public static Song read(String name, Sequence seq) {
        TickClock clock = new TickClock(seq);
        int[] program = new int[16];
        List<Song.Part> parts = new ArrayList<>();
        String text = null;
        double loopEnd = -1;
        Track[] tracks = seq.getTracks();
        for (int ti = 0; ti < tracks.length; ti++) {
            Track track = tracks[ti];
            String trackName = null;
            Map<Integer, List<Song.Note>> byChannel = new TreeMap<>();
            Map<Integer, Integer> firstProgram = new HashMap<>();
            Map<Integer, ArrayDeque<Long>> open = new HashMap<>();
            long lastTick = 0;
            for (int i = 0; i < track.size(); i++) {
                MidiEvent ev = track.get(i);
                MidiMessage msg = ev.getMessage();
                long tick = ev.getTick();
                lastTick = Math.max(lastTick, tick);
                if (msg instanceof MetaMessage) {
                    MetaMessage mm = (MetaMessage) msg;
                    if (mm.getType() == META_MARKER && LOOP_END.equals(new String(mm.getData(), StandardCharsets.ISO_8859_1).trim()))
                        loopEnd = Math.max(loopEnd, clock.seconds(tick));
                    if (mm.getType() == META_TEXT && text == null)
                        text = new String(mm.getData(), StandardCharsets.ISO_8859_1).trim();
                    if (mm.getType() == META_TRACK_NAME && trackName == null) {
                        String s = new String(mm.getData(), StandardCharsets.ISO_8859_1).trim();
                        if (!s.isEmpty())
                            trackName = s;
                    }
                    continue;
                }
                if (!(msg instanceof ShortMessage))
                    continue;
                ShortMessage sm = (ShortMessage) msg;
                int ch = sm.getChannel();
                int cmd = sm.getCommand();
                if (cmd == ShortMessage.PROGRAM_CHANGE) {
                    program[ch] = sm.getData1();
                } else if (cmd == ShortMessage.NOTE_ON && sm.getData2() > 0) {
                    firstProgram.putIfAbsent(ch, program[ch]);
                    open.computeIfAbsent(ch * 128 + sm.getData1(), k -> new ArrayDeque<>()).addLast((tick << 7) | sm.getData2());
                } else if (cmd == ShortMessage.NOTE_OFF || cmd == ShortMessage.NOTE_ON) {
                    ArrayDeque<Long> q = open.get(ch * 128 + sm.getData1());
                    if (q != null && !q.isEmpty()) {
                        long packed = q.pollFirst();
                        long on = packed >>> 7;
                        byChannel.computeIfAbsent(ch, k -> new ArrayList<>())
                                .add(new Song.Note(sm.getData1(), clock.seconds(on), clock.seconds(tick), (int) (packed & 127)));
                    }
                }
            }
            /* A note never released lasts to the end of its track. Open notes are kept as (tick << 7) | velocity. */
            for (Map.Entry<Integer, ArrayDeque<Long>> e : open.entrySet()) {
                int ch = e.getKey() / 128, pitch = e.getKey() % 128;
                for (long packed : e.getValue()) {
                    long on = packed >>> 7;
                    byChannel.computeIfAbsent(ch, k -> new ArrayList<>())
                            .add(new Song.Note(pitch, clock.seconds(on), clock.seconds(Math.max(on + 1, lastTick)), (int) (packed & 127)));
                }
            }
            for (Map.Entry<Integer, List<Song.Note>> e : byChannel.entrySet()) {
                int ch = e.getKey();
                List<Song.Note> notes = e.getValue();
                notes.sort((a, b) -> a.on != b.on ? Double.compare(a.on, b.on) : Integer.compare(b.pitch, a.pitch));
                String label = (trackName != null ? trackName : "Track " + (ti + 1));
                if (byChannel.size() > 1)
                    label += " (ch " + (ch + 1) + ")";
                parts.add(new Song.Part(label, firstProgram.getOrDefault(ch, 0), ch == DRUM_CHANNEL, notes));
            }
        }
        return new Song(name, parts, text, loopEnd);
    }

    /** MIDI ticks to seconds, following every tempo change in the file. */
    static final class TickClock {
        private final long[] ticks;
        private final double[] secs;
        private final double[] secPerTick;
        private final double smpteSecPerTick;

        TickClock(Sequence seq) {
            if (seq.getDivisionType() != Sequence.PPQ) {
                smpteSecPerTick = 1.0 / (seq.getDivisionType() * seq.getResolution());
                ticks = new long[0];
                secs = new double[0];
                secPerTick = new double[0];
                return;
            }
            smpteSecPerTick = 0;
            TreeMap<Long, Integer> tempos = new TreeMap<>();
            for (Track t : seq.getTracks()) {
                for (int i = 0; i < t.size(); i++) {
                    MidiMessage m = t.get(i).getMessage();
                    if (m instanceof MetaMessage && ((MetaMessage) m).getType() == META_TEMPO) {
                        byte[] d = ((MetaMessage) m).getData();
                        if (d.length >= 3)
                            tempos.put(t.get(i).getTick(), ((d[0] & 0xff) << 16) | ((d[1] & 0xff) << 8) | (d[2] & 0xff));
                    }
                }
            }
            tempos.putIfAbsent(0L, 500000);
            int n = tempos.size();
            ticks = new long[n];
            secs = new double[n];
            secPerTick = new double[n];
            int i = 0;
            double res = seq.getResolution();
            for (Map.Entry<Long, Integer> e : tempos.entrySet()) {
                ticks[i] = e.getKey();
                secPerTick[i] = e.getValue() / 1e6 / res;
                secs[i] = (i == 0) ? ticks[0] * secPerTick[0] : secs[i - 1] + (ticks[i] - ticks[i - 1]) * secPerTick[i - 1];
                i++;
            }
        }

        double seconds(long tick) {
            if (ticks.length == 0)
                return tick * smpteSecPerTick;
            int i = Arrays.binarySearch(ticks, tick);
            if (i < 0)
                i = Math.max(0, -i - 2);
            return secs[i] + (tick - ticks[i]) * secPerTick[i];
        }
    }
}

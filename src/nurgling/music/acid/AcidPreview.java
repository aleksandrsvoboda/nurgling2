package nurgling.music.acid;

import nurgling.music.Song;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;
import java.util.ArrayList;
import java.util.List;

/**
 * Plays parts on this PC through the same 303 and 909 engines listeners use, so the Track studio and the Synth page
 * sound like the game will. Renders on its own thread, then streams to the sound card in small blocks so Stop is quick.
 */
public final class AcidPreview {
    private static final float FS = 44100f;
    private volatile Thread thread = null;
    private volatile boolean stop = false;
    private volatile double position = 0;
    private volatile String error = null;

    /**
     * Plays {@code parts} (drum parts on the 909 kit, the rest on a 303 with {@code knobs}), {@code loops} times, each
     * {@code length} seconds long. Replaces whatever was playing.
     */
    public synchronized void play(List<Song.Part> parts, double length, int loops, AcidKnobs knobs) {
        play(parts, length, loops, knobs, AcidKnobs.drums());
    }

    /** As above, with the drum machine's knobs given. */
    public synchronized void play(List<Song.Part> parts, double length, int loops, AcidKnobs knobs, AcidKnobs drumKnobs) {
        stop();
        stop = false;
        error = null;
        position = 0;
        List<Song.Part> ps = new ArrayList<>(parts);
        Thread t = new Thread(() -> run(ps, length, loops, knobs, drumKnobs), "Acid preview");
        t.setDaemon(true);
        thread = t;
        t.start();
    }

    /**
     * Plays a song that keeps changing, pass after pass, until stopped: each pass is rendered from what {@code song}
     * gives then, so edits are heard from the next pass (the jam). Each pass's ringing tail carries into the next.
     */
    public synchronized void live(java.util.function.Supplier<Song> song, java.util.function.Supplier<AcidKnobs> knobs,
                                  java.util.function.Supplier<AcidKnobs> drumKnobs) {
        stop();
        stop = false;
        error = null;
        position = 0;
        Thread t = new Thread(() -> runLive(song, knobs, drumKnobs), "Acid preview");
        t.setDaemon(true);
        thread = t;
        t.start();
    }

    private void runLive(java.util.function.Supplier<Song> song, java.util.function.Supplier<AcidKnobs> knobs,
                         java.util.function.Supplier<AcidKnobs> drumKnobs) {
        SourceDataLine line = open();
        if (line == null)
            return;
        float[] carry = new float[0];
        long written = 0, passStart = 0;
        while (!stop) {
            Song s = song.get();
            double length = Math.max(0.25, s.length);
            float[] buf = render(s.parts, length, 1, knobs.get(), drumKnobs.get());
            for (int i = 0; i < carry.length && i < buf.length; i++)
                buf[i] += carry[i];
            int pass = (int) Math.round(length * FS);
            pass = Math.min(pass, buf.length);
            carry = java.util.Arrays.copyOfRange(buf, pass, buf.length);
            passStart = written;
            int i = 0;
            byte[] block = new byte[2048];
            while (i < pass && !stop) {
                int n = 0;
                for (; n < block.length && i < pass; n += 2, i++) {
                    int v = Math.max(-32768, Math.min(32767, Math.round(buf[i] * 32767)));
                    block[n] = (byte) v;
                    block[n + 1] = (byte) (v >> 8);
                }
                line.write(block, 0, n);
                written += n / 2;
                /* Where the listener is: what the sound card has played, from this pass's start. */
                position = Math.max(0, line.getLongFramePosition() / (double) FS - passStart / (double) FS);
            }
        }
        line.stop();
        line.close();
    }

    private SourceDataLine open() {
        AudioFormat fmt = new AudioFormat(FS, 16, 1, true, false);
        try {
            SourceDataLine line = AudioSystem.getSourceDataLine(fmt);
            line.open(fmt, (int) FS / 5 * 2);
            line.start();
            return line;
        } catch (LineUnavailableException | IllegalArgumentException e) {
            error = "no sound output: " + e.getMessage();
            return null;
        }
    }

    public synchronized void stop() {
        stop = true;
        Thread t = thread;
        thread = null;
        if (t != null)
            t.interrupt();
    }

    public boolean playing() {
        Thread t = thread;
        return t != null && t.isAlive();
    }

    /** Seconds into the preview. */
    public double position() {
        return position;
    }

    /** Why the last preview could not play, or null. */
    public String error() {
        return error;
    }

    private void run(List<Song.Part> parts, double length, int loops, AcidKnobs knobs, AcidKnobs drumKnobs) {
        float[] buf = render(parts, length, loops, knobs, drumKnobs);
        AudioFormat fmt = new AudioFormat(FS, 16, 1, true, false);
        SourceDataLine line;
        try {
            line = AudioSystem.getSourceDataLine(fmt);
            line.open(fmt, (int) FS / 5 * 2);
        } catch (LineUnavailableException | IllegalArgumentException e) {
            error = "no sound output: " + e.getMessage();
            return;
        }
        line.start();
        byte[] block = new byte[2048];
        int i = 0;
        while (i < buf.length && !stop) {
            int n = 0;
            for (; n < block.length && i < buf.length; n += 2, i++) {
                int v = Math.max(-32768, Math.min(32767, Math.round(buf[i] * 32767)));
                block[n] = (byte) v;
                block[n + 1] = (byte) (v >> 8);
            }
            line.write(block, 0, n);
            position = (i - line.available() / 2.0) / FS;
        }
        if (!stop)
            line.drain();
        line.stop();
        line.close();
    }

    /** Mono samples of the parts, looped. */
    static float[] render(List<Song.Part> parts, double length, int loops, AcidKnobs knobs, AcidKnobs drumKnobs) {
        int len = (int) ((length * loops + 0.5) * FS);
        float[] mix = new float[len];
        for (Song.Part p : parts) {
            List<double[]> ev = new ArrayList<>(); // {time, on(1)/off(0), pitch, accent, legato}
            List<Song.Note> src = p.notes;
            if (p.drums) {
                /* The machine's own view: voices as keys, a burst per moment. */
                src = new ArrayList<>();
                for (nurgling.music.Arranger.PlayNote n : DrumMap.arrange(p.notes, true, 1.0, 1).notes)
                    src.add(new Song.Note(n.key, n.on, n.off, n.accent ? 115 : 90));
            }
            for (int l = 0; l < loops; l++) {
                double at = l * length;
                Song.Note prev = null;
                for (Song.Note n : src) {
                    boolean legato = prev != null && prev.off > n.on + 0.001;
                    ev.add(new double[]{at + n.on, 1, n.pitch, n.velocity >= 100 ? 1 : 0, legato ? 1 : 0});
                    ev.add(new double[]{at + n.off, 0, n.pitch, 0, 0});
                    prev = n;
                }
            }
            ev.sort((a, b) -> a[0] != b[0] ? Double.compare(a[0], b[0]) : Double.compare(a[1], b[1]));
            Acid303 synth = null;
            Drum909 kit = null;
            if (p.drums) {
                kit = new Drum909(FS);
                kit.knobs(drumKnobs);
                kit.gain = 0.6f;
            } else {
                synth = new Acid303(FS, 2);
                AcidPreset.of("flute").apply(synth);
                knobs.apply(synth);
                synth.gain = 0.55f;
            }
            int e = 0, current = -1;
            for (int i = 0; i < len; i++) {
                double t = i / (double) FS;
                while (e < ev.size() && ev.get(e)[0] <= t) {
                    double[] x = ev.get(e++);
                    int pitch = (int) x[2];
                    if (x[1] == 1) {
                        if (kit != null) {
                            kit.trigger(DrumMap.voiceOfKey(pitch), x[3] == 1);
                        } else {
                            synth.trigger(pitch - 12, x[3] == 1, x[4] == 1);
                            current = pitch;
                        }
                    } else if (synth != null && pitch == current) {
                        /* A slide's end meets the next start: keep the gate up. */
                        boolean tied = e < ev.size() && ev.get(e)[1] == 1 && ev.get(e)[4] == 1 && ev.get(e)[0] - x[0] < 0.03;
                        if (!tied) {
                            synth.release();
                            current = -1;
                        }
                    }
                }
                mix[i] += kit != null ? kit.tick() : synth.tick();
            }
        }
        return mix;
    }
}

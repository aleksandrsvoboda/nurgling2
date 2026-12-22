package nurgling.music;

import javax.sound.midi.InvalidMidiDataException;
import javax.sound.midi.MidiEvent;
import javax.sound.midi.MidiSystem;
import javax.sound.midi.MidiUnavailableException;
import javax.sound.midi.Sequence;
import javax.sound.midi.Sequencer;
import javax.sound.midi.ShortMessage;
import javax.sound.midi.Track;

/**
 * Plays an arrangement on the computer's own MIDI synth, so it can be judged before a character performs it. A General
 * MIDI instrument stands in for each game instrument; the game sounds different, but range, timing and dropped notes
 * are the same.
 */
public final class PreviewPlayer {
    /** 1 tick = 1 ms at the default 120 bpm. */
    private static final int PPQ = 500;
    private Sequencer seq = null;

    /** @return null when it started, or why not. */
    public synchronized String play(Arranger.Arrangement arr, String instrument) {
        stop();
        try {
            Sequence s = new Sequence(Sequence.PPQ, PPQ);
            Track t = s.createTrack();
            t.add(new MidiEvent(new ShortMessage(ShortMessage.PROGRAM_CHANGE, 0, Instruments.previewProgram(instrument), 0), 0));
            for (Arranger.PlayNote n : arr.notes) {
                int pitch = n.key + Arranger.LOW_PITCH;
                t.add(new MidiEvent(new ShortMessage(ShortMessage.NOTE_ON, 0, pitch, 90), Math.round(n.on * 1000)));
                t.add(new MidiEvent(new ShortMessage(ShortMessage.NOTE_OFF, 0, pitch, 0), Math.round(n.off * 1000)));
            }
            seq = MidiSystem.getSequencer();
            seq.open();
            seq.setSequence(s);
            seq.start();
            return null;
        } catch (MidiUnavailableException | InvalidMidiDataException e) {
            stop();
            return "No MIDI synth for the preview: " + e.getMessage();
        }
    }

    /** Plays a song file as it is, every part, on the computer's MIDI synth. @return null when it started, or why not. */
    public synchronized String playFile(java.io.File f) {
        stop();
        try {
            seq = MidiSystem.getSequencer();
            seq.open();
            seq.setSequence(MidiSystem.getSequence(f));
            seq.start();
            return null;
        } catch (MidiUnavailableException | InvalidMidiDataException | java.io.IOException e) {
            stop();
            return "Can't preview: " + e.getMessage();
        }
    }

    public synchronized boolean playing() {
        return seq != null && seq.isRunning();
    }

    /** Seconds into the arrangement. */
    public synchronized double position() {
        return seq == null ? 0 : seq.getMicrosecondPosition() / 1e6;
    }

    public synchronized void stop() {
        if (seq != null) {
            if (seq.isOpen()) {
                seq.stop();
                seq.close();
            }
            seq = null;
        }
    }
}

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
            seq.setSequence(MidiSystem.getSequence(asMidi(f)));
            seq.start();
            return null;
        } catch (MidiUnavailableException | InvalidMidiDataException | java.io.IOException e) {
            stop();
            return "Can't preview: " + e.getMessage();
        }
    }

    /** The file as MIDI: an ABC tune is written to a temporary MIDI file first. */
    private static java.io.File asMidi(java.io.File f) throws java.io.IOException {
        if (!f.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".abc"))
            return f;
        Song s = AbcReader.read(f);
        java.util.List<String> names = new java.util.ArrayList<>();
        java.util.List<java.util.List<Song.Note>> parts = new java.util.ArrayList<>();
        java.util.List<Boolean> drums = new java.util.ArrayList<>();
        for (Song.Part p : s.parts) {
            names.add(p.label);
            parts.add(p.notes);
            drums.add(p.drums);
        }
        java.io.File tmp = java.io.File.createTempFile("abc-preview", ".mid");
        tmp.deleteOnExit();
        MidiWriter.writeParts(tmp, names, parts, drums, null, s.length);
        return tmp;
    }

    /**
     * Plays every part of a song with a General MIDI stand-in for its game instrument (drum parts on the drum
     * channel), looping until stopped. @return null when it started, or why not.
     */
    public synchronized String loop(Song song, java.util.List<String> instruments) {
        stop();
        try {
            seq = MidiSystem.getSequencer();
            seq.open();
            load(song, instruments);
            seq.start();
            return null;
        } catch (MidiUnavailableException | InvalidMidiDataException e) {
            stop();
            return "No MIDI synth for the preview: " + e.getMessage();
        }
    }

    /** A new version of the looping song, from the same place: edits are heard as they are made. */
    public synchronized void refresh(Song song, java.util.List<String> instruments) {
        if (seq == null || !seq.isRunning())
            return;
        try {
            long at = seq.getTickPosition();
            load(song, instruments);
            seq.setTickPosition(Math.min(at, Math.max(0, seq.getLoopEndPoint() - 1)));
            if (!seq.isRunning())
                seq.start();
        } catch (InvalidMidiDataException e) {
            System.out.println("[Music] preview could not take the edit: " + e.getMessage());
        }
    }

    private void load(Song song, java.util.List<String> instruments) throws InvalidMidiDataException {
        Sequence s = new Sequence(Sequence.PPQ, PPQ);
        long end = Math.max(1, Math.round(song.length * 1000));
        int channel = 0;
        for (int i = 0; i < song.parts.size(); i++) {
            Song.Part p = song.parts.get(i);
            Track t = s.createTrack();
            int ch;
            java.util.List<Song.Note> notes = p.notes;
            if (p.drums) {
                ch = 9;
                /* Older drum parts put kick, hat and clap on plain keys: as General MIDI drums. */
                if (!nurgling.music.acid.DrumMap.looksGm(notes)) {
                    java.util.List<Song.Note> gm = new java.util.ArrayList<>();
                    for (Song.Note n : notes) {
                        int v = nurgling.music.acid.DrumMap.voiceOfLegacyKey(n.pitch - Arranger.LOW_PITCH);
                        gm.add(new Song.Note(nurgling.music.acid.DrumMap.GM[v], n.on, n.off, n.velocity));
                    }
                    notes = gm;
                }
            } else {
                ch = channel == 9 ? ++channel : channel;
                channel = Math.min(15, channel + 1);
                String inst = i < instruments.size() ? instruments.get(i) : Instruments.ANY;
                t.add(new MidiEvent(new ShortMessage(ShortMessage.PROGRAM_CHANGE, ch, Instruments.previewProgram(inst), 0), 0));
            }
            for (Song.Note n : notes) {
                long on = Math.round(n.on * 1000), off = Math.min(end, Math.round(n.off * 1000));
                if (on >= end || n.pitch < 0 || n.pitch > 127)
                    continue;
                t.add(new MidiEvent(new ShortMessage(ShortMessage.NOTE_ON, ch, n.pitch, Math.min(127, n.velocity)), on));
                t.add(new MidiEvent(new ShortMessage(ShortMessage.NOTE_OFF, ch, n.pitch, 0), Math.max(on + 1, off)));
            }
        }
        /* The loop needs the sequence to reach its end. */
        s.createTrack().add(new MidiEvent(new javax.sound.midi.MetaMessage(0x06, "loop end".getBytes(java.nio.charset.StandardCharsets.US_ASCII), 8), end));
        seq.setSequence(s);
        seq.setLoopStartPoint(0);
        seq.setLoopEndPoint(end);
        seq.setLoopCount(Sequencer.LOOP_CONTINUOUSLY);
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

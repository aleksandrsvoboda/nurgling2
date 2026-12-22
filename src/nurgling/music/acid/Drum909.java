package nurgling.music.acid;

/**
 * A small 909-style kit for the Drum: kick (a sine with a falling pitch), closed hat (high-passed noise) and snare
 * (noise plus a body tone). Each part has its own envelope, so a kick and a hat can ring together.
 *
 * Which part a note plays: the bottom two octaves alternate kick (C to F) and hat (F# to B); the top octave is snare.
 * Nothing allocates after construction: it runs on the audio thread.
 */
public final class Drum909 {
    private final double fs;
    public float gain = 1.0f;

    private double kickPhase = 0, kickEnv = 0, kickPitchEnv = 0;
    private final float kickDecay, kickPitchDecay;
    private double hatEnv = 0;
    private final float hatDecay;
    private final Acid303.OnePole hatHp1 = new Acid303.OnePole(), hatHp2 = new Acid303.OnePole();
    private double snareEnv = 0, snareTone = 0, snarePhase = 0;
    private final float snareDecay, snareToneDecay;
    private final Acid303.OnePole snareHp = new Acid303.OnePole(), snareLp = new Acid303.OnePole();
    private int rng = 0x1234567;
    private float kickAccent = 1, hatAccent = 1, snareAccent = 1;

    public Drum909(double sampleRate) {
        fs = sampleRate;
        kickDecay = 1f - Acid303.coefForTime(0.30, fs);
        kickPitchDecay = 1f - Acid303.coefForTime(0.035, fs);
        hatDecay = 1f - Acid303.coefForTime(0.035, fs);
        snareDecay = 1f - Acid303.coefForTime(0.12, fs);
        snareToneDecay = 1f - Acid303.coefForTime(0.06, fs);
        hatHp1.setCutoff(7000, fs);
        hatHp2.setCutoff(7000, fs);
        snareHp.setCutoff(900, fs);
        snareLp.setCutoff(7000, fs);
    }

    public void trigger(int key, boolean accent) {
        float a = accent ? 1.4f : 1.0f;
        if (key >= 24) {
            snareEnv = 1;
            snareTone = 1;
            snareAccent = a;
        } else if (key % 12 < 6) {
            kickEnv = 1;
            kickPitchEnv = 1;
            kickPhase = 0;
            kickAccent = a;
        } else {
            hatEnv = 1;
            hatAccent = a;
        }
    }

    public boolean sounding() {
        return kickEnv > 1e-4 || hatEnv > 1e-4 || snareEnv > 1e-4;
    }

    public float tick() {
        double out = 0;
        if (kickEnv > 1e-5) {
            double hz = 48 + 110 * kickPitchEnv;
            kickPhase += hz / fs;
            if (kickPhase >= 1)
                kickPhase -= 1;
            out += Math.sin(2 * Math.PI * kickPhase) * kickEnv * 0.9 * kickAccent;
            kickEnv *= kickDecay;
            kickPitchEnv *= kickPitchDecay;
        }
        if (hatEnv > 1e-5 || snareEnv > 1e-5) {
            rng = rng * 1664525 + 1013904223;
            float noise = (rng >> 8) / 8388608f;
            if (hatEnv > 1e-5) {
                float h = hatHp2.highpass(hatHp1.highpass(noise));
                out += h * hatEnv * 0.35 * hatAccent;
                hatEnv *= hatDecay;
            }
            if (snareEnv > 1e-5) {
                float n = snareLp.lowpass(snareHp.highpass(noise));
                snarePhase += 185 / fs;
                if (snarePhase >= 1)
                    snarePhase -= 1;
                out += (n * snareEnv * 0.45 + Math.sin(2 * Math.PI * snarePhase) * snareTone * 0.35) * snareAccent;
                snareEnv *= snareDecay;
                snareTone *= snareToneDecay;
            }
        }
        return (float) (out * gain);
    }
}

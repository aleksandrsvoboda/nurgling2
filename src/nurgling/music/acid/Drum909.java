package nurgling.music.acid;

/**
 * A 909-style drum machine with eleven voices: kick, rimshot, snare, clap, low/mid/high tom, closed hat, open hat,
 * crash and ride, all synthesised (no samples). Each voice has its own envelope, so any of them ring together; the
 * closed hat chokes the open one, as on the real machine.
 *
 * Its five knobs (0..15) travel to listeners like the 303's: tune (kick and toms), kick decay, snare snap, hat decay
 * and level. Nothing allocates after construction: it runs on the audio thread.
 */
public final class Drum909 {
    public static final int KICK = 0, RIM = 1, SNARE = 2, CLAP = 3, TOM_LO = 4, TOM_MID = 5, TOM_HI = 6,
            HAT_CLOSED = 7, HAT_OPEN = 8, CRASH = 9, RIDE = 10, VOICES = 11;
    public static final String[] NAMES = {"kick", "rim", "snare", "clap", "low tom", "mid tom", "high tom",
            "closed hat", "open hat", "crash", "ride"};

    private final double fs;
    public float gain = 1.0f;

    /* Knobs, 0..1. */
    private double tune = 0.5, kickDecay = 0.5, snap = 0.5, hatDecay = 0.5, level = 0.75;

    private final double[] env = new double[VOICES];
    private final double[] decay = new double[VOICES];
    private final double[] accent = new double[VOICES];
    private final double[] phase = new double[VOICES];
    private final double[] pitchEnv = new double[VOICES];
    private double snareTone2 = 0, clapAt = 0;
    private final double[] metal = new double[6];
    private static final double[] METAL_HZ = {205.3, 304.4, 369.6, 522.7, 540.0, 800.0};
    private final Svf clapBand = new Svf(), snareHp = new Svf(), hatHp = new Svf(), cymHp = new Svf(), rimBand = new Svf();
    private int rng = 0x1234567;

    public Drum909(double sampleRate) {
        fs = sampleRate;
        clapBand.set(1100, 1.4, fs);
        snareHp.set(1200, 0.7, fs);
        hatHp.set(7500, 0.8, fs);
        cymHp.set(5200, 0.7, fs);
        rimBand.set(1700, 3.0, fs);
        refresh();
    }

    /** Takes the drum knobs: tune, kick decay, snare snap, hat decay, level (each 0..15). */
    public void knobs(AcidKnobs k) {
        tune = k.v[0] / 15.0;
        kickDecay = k.v[1] / 15.0;
        snap = k.v[2] / 15.0;
        hatDecay = k.v[3] / 15.0;
        level = k.v[4] / 15.0;
        refresh();
    }

    private void refresh() {
        decay[KICK] = coef(0.15 + kickDecay * 0.75);
        decay[RIM] = coef(0.018);
        decay[SNARE] = coef(0.16);
        decay[CLAP] = coef(0.14);
        decay[TOM_LO] = decay[TOM_MID] = decay[TOM_HI] = coef(0.28);
        decay[HAT_CLOSED] = coef(0.025 + hatDecay * 0.07);
        decay[HAT_OPEN] = coef(0.18 + hatDecay * 0.55);
        decay[CRASH] = coef(1.3);
        decay[RIDE] = coef(1.6);
    }

    private double coef(double seconds) {
        return Math.exp(-1.0 / (seconds * fs));
    }

    public void trigger(int voice, boolean accented) {
        if (voice < 0 || voice >= VOICES)
            return;
        env[voice] = 1;
        accent[voice] = accented ? 1.35 : 1.0;
        phase[voice] = 0;
        pitchEnv[voice] = 1;
        if (voice == SNARE)
            snareTone2 = 0;
        if (voice == CLAP)
            clapAt = 0;
        if (voice == HAT_CLOSED)
            env[HAT_OPEN] *= 0.05;
    }

    public boolean sounding() {
        for (double e : env)
            if (e > 1e-4)
                return true;
        return false;
    }

    private double noise() {
        rng = rng * 1664525 + 1013904223;
        return (rng >> 8) / 8388608.0;
    }

    public float tick() {
        double out = 0;
        double t = Math.pow(2, (tune - 0.5) * 1.2);
        double n = -2;
        if (env[KICK] > 1e-5) {
            double hz = (46 + 26 * tune) * (1 + 2.8 * pitchEnv[KICK]);
            phase[KICK] += hz / fs;
            out += Math.sin(2 * Math.PI * phase[KICK]) * env[KICK] * 1.0 * accent[KICK];
            env[KICK] *= decay[KICK];
            pitchEnv[KICK] *= 0.9985;
        }
        if (env[RIM] > 1e-5 || env[SNARE] > 1e-5 || env[CLAP] > 1e-5 || env[HAT_CLOSED] > 1e-5 || env[HAT_OPEN] > 1e-5
                || env[CRASH] > 1e-5 || env[RIDE] > 1e-5)
            n = noise();
        if (env[RIM] > 1e-5) {
            phase[RIM] += 1700 / fs;
            double v = Math.sin(2 * Math.PI * phase[RIM]) * 0.6 + rimBand.band(n) * 0.5;
            out += v * env[RIM] * 0.6 * accent[RIM];
            env[RIM] *= decay[RIM];
        }
        if (env[SNARE] > 1e-5) {
            phase[SNARE] += 185 * t / fs;
            snareTone2 += 330 * t / fs;
            double tone = (Math.sin(2 * Math.PI * phase[SNARE]) + 0.6 * Math.sin(2 * Math.PI * snareTone2)) * Math.pow(env[SNARE], 2.2);
            double hiss = snareHp.high(n) * env[SNARE];
            out += (tone * (0.55 - 0.25 * snap) + hiss * (0.25 + 0.55 * snap)) * accent[SNARE];
            env[SNARE] *= decay[SNARE];
        }
        if (env[CLAP] > 1e-5) {
            clapAt += 1 / fs;
            /* Three quick slaps, then the room. */
            double burst = clapAt < 0.03 ? Math.exp(-((clapAt * 1000) % 10) / 2.2) : 1.0;
            out += clapBand.band(n) * env[CLAP] * burst * 0.9 * accent[CLAP];
            env[CLAP] *= clapAt < 0.03 ? 0.99995 : decay[CLAP];
        }
        for (int v = TOM_LO; v <= TOM_HI; v++) {
            if (env[v] > 1e-5) {
                double base = (v == TOM_LO ? 95 : v == TOM_MID ? 135 : 190) * t;
                phase[v] += base * (1 + 0.5 * pitchEnv[v]) / fs;
                out += Math.sin(2 * Math.PI * phase[v]) * env[v] * 0.75 * accent[v];
                env[v] *= decay[v];
                pitchEnv[v] *= 0.9993;
            }
        }
        if (env[HAT_CLOSED] > 1e-5 || env[HAT_OPEN] > 1e-5 || env[CRASH] > 1e-5 || env[RIDE] > 1e-5) {
            double m = 0;
            for (int i = 0; i < metal.length; i++) {
                metal[i] += METAL_HZ[i] / fs;
                if (metal[i] >= 1)
                    metal[i] -= 1;
                m += metal[i] < 0.5 ? 1 : -1;
            }
            m /= metal.length;
            double hats = hatHp.high(m * 0.6 + n * 0.4);
            out += hats * (env[HAT_CLOSED] * 0.45 * accent[HAT_CLOSED] + env[HAT_OPEN] * 0.4 * accent[HAT_OPEN]);
            env[HAT_CLOSED] *= decay[HAT_CLOSED];
            env[HAT_OPEN] *= decay[HAT_OPEN];
            double cym = cymHp.high(n * 0.7 + m * 0.3);
            out += cym * env[CRASH] * 0.4 * accent[CRASH];
            out += hatHp.high(m * 0.8 + n * 0.2) * env[RIDE] * 0.25 * accent[RIDE];
            env[CRASH] *= decay[CRASH];
            env[RIDE] *= decay[RIDE];
        }
        return (float) (out * gain * 0.55 * (0.3 + 0.9 * level));
    }

    /** A Chamberlin state-variable filter: band and high outputs. */
    static final class Svf {
        private double f, q, low, band;

        void set(double hz, double res, double fs) {
            f = 2 * Math.sin(Math.PI * Math.min(hz, fs / 6) / fs);
            q = 1 / res;
        }

        double band(double x) {
            low += f * band;
            double high = x - low - q * band;
            band += f * high;
            return band;
        }

        double high(double x) {
            low += f * band;
            double high = x - low - q * band;
            band += f * high;
            return high;
        }
    }
}

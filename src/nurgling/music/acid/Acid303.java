package nurgling.music.acid;

/**
 * A TB-303 style mono voice: a port of the CLASSIC path of Sacid303's engine (sacid303/Source/dsp).
 *
 * VCO (PolyBLEP saw or square) -> input high-pass -> four-pole diode ladder with a high-passed resonance feedback ->
 * output high-pass -> VCA, run oversampled and brought back by a windowed-sinc decimator. Control path: MEG (filter
 * envelope; 200 ms on accents), VEG (amp envelope), the accent "wow" RC whose charge follows resonance, and an RC
 * slide on legato notes. Knobs are 0..1, mapped as in the plug-in.
 *
 * Nothing here allocates after construction: it runs on the audio thread.
 */
public final class Acid303 {
    private static final double VEG_ATTACK = 0.0015, VEG_DECAY = 2.0, VEG_RELEASE = 0.003, ACCENT_DISCHARGE = 0.22;
    private static final float ACCENT_OCTAVES = 2.5f, ACCENT_VCA = 1.0f, OSC_LEVEL = 0.6f, DIODE_DRIVE = 1.0f;

    /* Knobs, 0..1 (waveform 0 saw, 1 square). */
    public float cutoff = 0.35f, resonance = 0.8f, envMod = 0.6f, decay = 0.35f, accent = 0.7f, tune = 0.5f;
    public int waveform = 0;
    public float slideMs = 60f;
    public float gain = 1.0f;

    private final double fs, fsOs;
    private final int os;
    private double phase = 0;
    private final DiodeLadder diode;
    private final OnePole inputHp = new OnePole(), outputHp = new OnePole();
    private final Decimator decimator;

    private float vegAttack, vegDecay, vegRelease, accentDis, accentGateCoef;
    private float decayCoef, accentMegCoef, glideCoef, accentCharge, tuneSemis;

    private float pitch = 48, targetPitch = 48;
    private boolean gliding = false, gate = false, accented = false, noteAccented = false;
    private float meg = 0, accentRc = 0, accentGate = 0;
    private float vegLevel = 0, vegPeak = 0, vegDecayEnv = 1;
    private final float[] coefs = new float[3], last = new float[3];
    private boolean haveLast = false;
    private float lastAmp = 0;

    public Acid303(double sampleRate, int oversample) {
        fs = sampleRate;
        os = Math.max(1, oversample);
        fsOs = fs * os;
        diode = new DiodeLadder(fsOs);
        inputHp.setCutoff(44.5, fsOs);
        outputHp.setCutoff(24.0, fsOs);
        decimator = new Decimator(os);
        vegAttack = coefForTime(VEG_ATTACK, fs);
        vegDecay = 1f - coefForTime(VEG_DECAY, fs);
        vegRelease = coefForTime(VEG_RELEASE, fs);
        accentDis = coefForTime(ACCENT_DISCHARGE, fs);
        accentGateCoef = coefForTime(0.002, fs);
        refresh();
    }

    /** Re-reads the knobs; call after changing them. */
    public void refresh() {
        tuneSemis = (float) (-12.0 + 24.0 * tune);
        decayCoef = 1f - coefForTime(expMap(0.2, 2.0, decay), fs);
        accentMegCoef = 1f - coefForTime(0.2, fs);
        glideCoef = coefForTime(slideMs * 0.001, fs);
        accentCharge = coefForTime(0.01 + 0.1 * resonance, fs);
    }

    /** Starts a note (MIDI pitch). legato = slide from the sounding note without retriggering. */
    public void trigger(int note, boolean isAccent, boolean legato) {
        targetPitch = note;
        accented = isAccent;
        if (legato && gate) {
            gliding = true;
            return;
        }
        gliding = false;
        pitch = targetPitch;
        gate = true;
        noteAccented = isAccent;
        meg = 1f;
        vegPeak = vegLevel;
        vegDecayEnv = 1f;
    }

    public void release() {
        gate = false;
    }

    /** True while anything can still be heard. */
    public boolean sounding() {
        return gate || vegLevel > 1e-5f;
    }

    /** One host-rate sample. */
    public float tick() {
        if (gliding)
            pitch += (targetPitch - pitch) * glideCoef;
        meg *= noteAccented ? accentMegCoef : decayCoef;
        float accentTarget = accented ? meg : 0f;
        if (accentTarget > accentRc)
            accentRc += (accentTarget - accentRc) * accentCharge;
        else
            accentRc -= accentRc * accentDis;
        accentGate += ((accented ? 1f : 0f) - accentGate) * accentGateCoef;

        if (gate) {
            vegPeak += (1f - vegPeak) * vegAttack;
            vegDecayEnv *= vegDecay;
            vegLevel = vegPeak * vegDecayEnv;
        } else {
            vegLevel -= vegLevel * vegRelease;
            vegPeak = vegLevel;
            vegDecayEnv = 1f;
        }

        float c = cutoff, e = envMod;
        float depthOct = (0.74f + 0.12f * c) + e * (3.77f + 0.42f * c);
        float offset = 0.29f + 0.05f * c;
        float octaves = depthOct * (meg - offset) + accent * ACCENT_OCTAVES * accentRc;
        double hz = expMap(250.0, 3500.0, c) * Math.pow(2.0, octaves);
        diode.coefficients(hz, resonance, coefs);

        float amp = vegLevel * (1f + accent * ACCENT_VCA * accentGate * meg);
        if (!haveLast) {
            System.arraycopy(coefs, 0, last, 0, 3);
            lastAmp = amp;
            haveLast = true;
        }

        float p = pitch + tuneSemis;
        double inc = Math.min(440.0 * Math.pow(2.0, (p - 69.0) / 12.0), fsOs * 0.45) / fsOs;
        float dt = (float) inc;
        float waveMix = waveform;
        for (int j = 0; j < os; j++) {
            float frac = (float) (j + 1) / os;
            float g = last[0] + (coefs[0] - last[0]) * frac;
            float k = last[1] + (coefs[1] - last[1]) * frac;
            float comp = last[2] + (coefs[2] - last[2]) * frac;
            float aj = lastAmp + (amp - lastAmp) * frac;

            phase += inc;
            if (phase >= 1.0)
                phase -= 1.0;
            float ph = (float) phase;
            float saw = 2f * ph - 1f - blep(ph, dt);
            float p2 = ph - 0.5f;
            if (p2 < 0f)
                p2 += 1f;
            float square = (ph < 0.5f ? 1f : -1f) + blep(ph, dt) - blep(p2, dt);
            float x = (saw + (square - saw) * waveMix) * OSC_LEVEL;

            x = inputHp.highpass(x);
            float y = diode.process(x, g, k, comp, DIODE_DRIVE);
            y = outputHp.highpass(y) * aj;
            decimator.push(y);
        }
        System.arraycopy(coefs, 0, last, 0, 3);
        lastAmp = amp;
        return decimator.output() * gain;
    }

    private static float blep(float t, float dt) {
        if (t < dt) {
            t /= dt;
            return t + t - t * t - 1f;
        }
        if (t > 1f - dt) {
            t = (t - 1f) / dt;
            return t * t + t + t + 1f;
        }
        return 0f;
    }

    static double expMap(double lo, double hi, double n) {
        return lo * Math.pow(hi / lo, n);
    }

    static float coefForTime(double seconds, double sampleRate) {
        if (seconds <= 0)
            return 1f;
        return (float) (1.0 - Math.exp(-1.0 / (seconds * sampleRate)));
    }

    static float tanhRatio(float x) {
        float a = Math.abs(x);
        if (a >= 3f)
            return 1f / a;
        float x2 = x * x;
        return (27f + x2) / (27f + 9f * x2);
    }

    /** Topology-preserving one-pole. */
    static final class OnePole {
        float g, G, s;

        void setCutoff(double hz, double fs) {
            g = (float) Math.tan(Math.PI * Math.min(hz, fs * 0.49) / fs);
            G = g / (1f + g);
        }

        float lowpass(float x) {
            float v = (x - s) * G;
            float y = v + s;
            s = y + v;
            return y;
        }

        float highpass(float x) {
            return x - lowpass(x);
        }
    }

    /** The 303's four-pole diode ladder, zero-delay feedback, solved exactly per sample (see Filters.h). */
    static final class DiodeLadder {
        static final double FEEDBACK_HP_HZ = 100.0, MAX_Q = 2.0;
        static final int TABLE = 256;
        private final double sampleRate;
        private final double[] peakOmega = new double[TABLE], threshold = new double[TABLE];
        private final float[] s = new float[4], t = {1f, 1f, 1f, 1f};
        private final OnePole feedbackHp = new OnePole();
        private final float[] cp = new float[3], rp = new float[4], ep = new float[4], u = new float[4], v = new float[4], y = new float[4];

        DiodeLadder(double fs) {
            sampleRate = fs;
            feedbackHp.setCutoff(FEEDBACK_HP_HZ, fs);
            double[] roots = {0.12061476, 1.0, 2.34729636, 3.53208889};
            for (int i = 0; i < TABLE; i++) {
                double q = MAX_Q * i / (TABLE - 1);
                double target = q > 0 ? 1.5 * Math.PI - Math.atan(1.0 / q) : Math.PI;
                double lo = 1e-4, hi = 20.0;
                for (int it = 0; it < 60; it++) {
                    double mid = 0.5 * (lo + hi);
                    double ph = 0;
                    for (double rt : roots)
                        ph += Math.atan(mid / rt);
                    if (ph < target) lo = mid; else hi = mid;
                }
                double gain = Math.sqrt(1.0 + q * q);
                for (double rt : roots)
                    gain *= Math.sqrt(lo * lo + rt * rt);
                peakOmega[i] = lo;
                threshold[i] = gain;
            }
        }

        /** out = {g, k, comp} for a resonant peak at peakHz, resonance 0..1. */
        void coefficients(double peakHz, double resonance, float[] out) {
            double f = Math.max(20.0, Math.min(peakHz, sampleRate * 0.4));
            double q = Math.min(FEEDBACK_HP_HZ / f, MAX_Q);
            double pos = q / MAX_Q * (TABLE - 1);
            int i = Math.min((int) pos, TABLE - 2);
            double fr = pos - i;
            double omega = peakOmega[i] + (peakOmega[i + 1] - peakOmega[i]) * fr;
            double kth = threshold[i] + (threshold[i + 1] - threshold[i]) * fr;
            out[0] = (float) (Math.tan(Math.PI * f / sampleRate) / omega);
            out[1] = (float) (resonance * 0.985 * kth);
            out[2] = (float) (Math.pow(1.0 + out[1], 0.6) - 1.0);
        }

        float process(float in, float g, float k, float comp, float drive) {
            float a0 = g * t[0], a1 = g * t[1], a2 = g * t[2], a3 = g * t[3];
            float A = 1f / (1f + feedbackHp.g);
            float B = -feedbackHp.s * A;
            float d0 = 1f + a0 + a1, d1 = 1f + a1 + a2, d2 = 1f + a2 + a3, d3 = 1f + a3;
            float o0 = -a1, o1 = -a2, o2 = -a3;
            float r0 = s[0] + a0 * (in - k * B), r1 = s[1], r2 = s[2], r3 = s[3];

            float den = d0;
            cp[0] = o0 / den; rp[0] = r0 / den; ep[0] = 1f / den;
            den = d1 - o0 * cp[0];
            cp[1] = o1 / den; rp[1] = (r1 - o0 * rp[0]) / den; ep[1] = (-o0 * ep[0]) / den;
            den = d2 - o1 * cp[1];
            cp[2] = o2 / den; rp[2] = (r2 - o1 * rp[1]) / den; ep[2] = (-o1 * ep[1]) / den;
            den = d3 - o2 * cp[2];
            rp[3] = (r3 - o2 * rp[2]) / den; ep[3] = (-o2 * ep[2]) / den;

            u[3] = rp[3];
            v[3] = ep[3];
            for (int i = 2; i >= 0; i--) {
                u[i] = rp[i] - cp[i] * u[i + 1];
                v[i] = ep[i] - cp[i] * v[i + 1];
            }
            float m = a0 * k * A;
            float y4 = u[3] / (1f + m * v[3]);
            for (int i = 0; i < 4; i++)
                y[i] = u[i] - m * v[i] * y4;
            float hp = A * y4 + B;
            float x = in - k * hp;
            for (int i = 0; i < 4; i++)
                s[i] = 2f * y[i] - s[i];
            feedbackHp.lowpass(y4);
            t[0] = tanhRatio(drive * (x - y[0]));
            t[1] = tanhRatio(drive * (y[0] - y[1]));
            t[2] = tanhRatio(drive * (y[1] - y[2]));
            t[3] = tanhRatio(drive * (y[2] - y[3]));
            return y4 + comp * hp;
        }
    }

    /** Linear-phase Kaiser-windowed sinc FIR that brings the oversampled signal back to the host rate. */
    static final class Decimator {
        private final float[] taps, history;
        private int pos = 0;

        Decimator(int ratio) {
            if (ratio == 1) {
                taps = new float[]{1f};
            } else {
                int n = ratio == 4 ? 255 : 127;
                double cutoff = 0.45 / ratio, beta = 8.0;
                int mid = n / 2;
                taps = new float[n];
                double sum = 0;
                double[] raw = new double[n];
                for (int i = 0; i < n; i++) {
                    double x = i - mid;
                    double sinc = x == 0 ? 2.0 * cutoff : Math.sin(2.0 * Math.PI * cutoff * x) / (Math.PI * x);
                    double w = besselI0(beta * Math.sqrt(1.0 - (x / mid) * (x / mid))) / besselI0(beta);
                    raw[i] = sinc * w;
                    sum += raw[i];
                }
                for (int i = 0; i < n; i++)
                    taps[i] = (float) (raw[i] / sum);
            }
            history = new float[taps.length * 2];
        }

        void push(float x) {
            int n = taps.length;
            history[pos] = x;
            history[pos + n] = x;
            pos = pos + 1 == n ? 0 : pos + 1;
        }

        float output() {
            int n = taps.length;
            float acc = 0f;
            for (int i = 0; i < n; i++)
                acc += taps[i] * history[pos + i];
            return acc;
        }

        private static double besselI0(double x) {
            double sum = 1, term = 1;
            for (int k = 1; k < 50; k++) {
                term *= (x / (2.0 * k)) * (x / (2.0 * k));
                sum += term;
                if (term < sum * 1e-12)
                    break;
            }
            return sum;
        }
    }
}

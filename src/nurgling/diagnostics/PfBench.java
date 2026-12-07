package nurgling.diagnostics;

import haven.Coord2d;
import haven.Gob;
import nurgling.NGameUI;
import nurgling.NUtils;
import nurgling.actions.Action;
import nurgling.actions.PathFinder;
import nurgling.actions.Results;
import nurgling.pf.Graph;
import nurgling.pf.PfStats;
import nurgling.tasks.NTask;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Pathfinder benchmark: plans (never walks) from where the character stands to a list of targets with the classic
 * search and the fast one, and writes every timing to a CSV. Run by a Nurgling Sim scenario ({"bot": {"class":
 * "nurgling.diagnostics.PfBench", "settings": {...}}}) after it has laid out the obstacles.
 *
 * <p>Settings: {@code label}; {@code out} (CSV file, rows appended); {@code reps} (timed runs per search, default 5);
 * {@code warmup} (untimed runs per search first, default 1); {@code minGobs} (wait for at least this many objects);
 * {@code targets}: a list of {@code {"res": part of a resource name, "max": n}} (the n nearest such objects; with
 * {@code "near": [dx, dy]} the one nearest that point) and
 * {@code {"at": [dx, dy], "name": ..}} (a point, world units from the character). Either kind may add
 * {@code "mode": "NEAREST"|"X_MAX"|..}, {@code "hard": true} and {@code "water": true} (a boat's water-only grid).
 *
 * <p>Per target it first plans once with both searches on the same grid (shadow) and records whether they chose the
 * same path, then times the searches alternately (classic, fast, fast, classic, ...), so drift in the world or the
 * JVM falls on both alike.
 */
public class PfBench implements Action {
    private final String label;
    private final String out;
    private final int reps, warmup, minGobs;
    private final JSONArray targets;

    public PfBench(Map<String, Object> settings) {
        label = String.valueOf(settings.getOrDefault("label", "bench"));
        out = String.valueOf(settings.getOrDefault("out", "pfbench.csv"));
        reps = ((Number) settings.getOrDefault("reps", 5)).intValue();
        warmup = ((Number) settings.getOrDefault("warmup", 1)).intValue();
        minGobs = ((Number) settings.getOrDefault("minGobs", 0)).intValue();
        Object t = settings.get("targets");
        targets = (t instanceof JSONArray) ? (JSONArray) t : new JSONArray();
    }

    private static final class Target {
        final String name;
        final Gob gob;
        final Coord2d at;
        final PathFinder.Mode mode;
        final boolean hard, water;

        Target(String name, Gob gob, Coord2d at, PathFinder.Mode mode, boolean hard, boolean water) {
            this.name = name;
            this.gob = gob;
            this.at = at;
            this.mode = mode;
            this.hard = hard;
            this.water = water;
        }

        PathFinder planner() {
            PathFinder pf = (gob != null) ? new PathFinder(gob) : new PathFinder(at);
            pf.setMode(mode);
            pf.isHardMode = hard;
            pf.waterMode = water;
            return pf;
        }
    }

    @Override
    public Results run(NGameUI gui) throws InterruptedException {
        waitForWorld(gui);
        Gob me = NUtils.player();
        if (me == null)
            return Results.ERROR("no character");
        Coord2d base = me.rc;
        List<Target> list = targets(gui, base);
        log("bench \"" + label + "\": " + list.size() + " targets, " + reps + " runs each per search, from " + base);

        File f = new File(out);
        boolean header = !f.exists() || f.length() == 0;
        int same = 0, different = 0;
        double sumClassic = 0, sumFast = 0, logSpeedup = 0;
        int speedups = 0;
        try (PrintWriter w = new PrintWriter(new OutputStreamWriter(new FileOutputStream(f, true), StandardCharsets.UTF_8))) {
            if (header)
                w.println("label,target,dist,kind,search,rep,total_ms,build_ms,alloc_ms,gob_ms,tile_ms,prep_ms,search_ms,smooth_ms,side,ends,muls,searches,explored,found,early,answer");
            for (Target t : list) {
                double dist = (t.gob != null ? t.gob.rc : t.at).dist(base);

                // the same grid, both searches and both builds: do they choose the same path on the same cells?
                PathFinder v = t.planner();
                v.fastSearch = false;
                v.shadowSearch = true;
                v.construct(false);
                boolean ok = v.stats.different == 0 && v.stats.gridsDifferent == 0 && v.stats.smoothDifferent == 0;

                for (int i = 0; i < warmup; i++) {
                    run(t, false, false);
                    run(t, true, false);
                    run(t, false, true);
                    run(t, true, true);
                }
                double[] classic = new double[reps], fast = new double[reps], availC = new double[reps], availF = new double[reps];
                for (int r = 0; r < reps; r++) {
                    boolean fastFirst = (r % 2) == 1;
                    for (int kind = 0; kind < 2; kind++) {
                        boolean avail = kind == 1;
                        Object[] answers = new Object[2];
                        for (int k = 0; k < 2; k++) {
                            boolean useFast = (k == 0) == fastFirst;
                            PathFinder pf = run(t, useFast, avail);
                            answers[useFast ? 1 : 0] = lastAnswer;
                            PfStats s = pf.stats;
                            (avail ? (useFast ? availF : availC) : (useFast ? fast : classic))[r] = PfStats.ms(s.totalNs);
                            w.println(String.join(",", csv(label), csv(t.name), String.format(Locale.ROOT, "%.1f", dist),
                                    avail ? "avail" : "plan", useFast ? "fast" : "classic", String.valueOf(r),
                                    f3(s.totalNs), f3(s.buildNs), f3(s.allocNs), f3(s.gobNs), f3(s.tileNs), f3(s.prepNs),
                                    f3(s.searchNs), f3(s.smoothNs),
                                    String.valueOf(s.side), String.valueOf(s.ends), String.valueOf(s.muls),
                                    String.valueOf(s.searches), String.valueOf(s.explored), String.valueOf(s.found),
                                    String.valueOf(s.earlyStop), answerText()));
                        }
                        // the planned corners (or whether a path exists) must match run for run
                        if (!Objects.equals(answers[0], answers[1])) {
                            ok = false;
                            log(t.name + (avail ? " avail" : " plan") + " run " + r + ": classic " + answers[0] + ", fast " + answers[1]);
                        }
                    }
                }
                w.flush();
                if (ok)
                    same++;
                else
                    different++;
                double mc = median(classic), mf = median(fast);
                sumClassic += mc;
                sumFast += mf;
                if (mf > 0) {
                    logSpeedup += Math.log(mc / mf);
                    speedups++;
                }
                double ac = median(availC), af = median(availF);
                log(String.format(Locale.ROOT, "%-28s %6.0f units  plan classic %9.2f ms fast %8.2f ms x%-6.1f avail classic %9.2f ms fast %7.2f ms x%-6.1f grid %d ends %d mul %d %s",
                        t.name, dist, mc, mf, (mf > 0) ? mc / mf : 0, ac, af, (af > 0) ? ac / af : 0, v.stats.side, v.stats.ends, v.stats.muls, ok ? "same" : "DIFFERENT"));
            }
        } catch (IOException e) {
            return Results.ERROR("cannot write " + out + ": " + e);
        }
        log(String.format(Locale.ROOT, "bench \"%s\" done: %d targets, same path %d, different %d; median sums classic %.1f ms, fast %.1f ms (x%.1f); geometric mean speed-up x%.1f",
                label, list.size(), same, different, sumClassic, sumFast, (sumFast > 0) ? sumClassic / sumFast : 0,
                speedups > 0 ? Math.exp(logSpeedup / speedups) : 0));
        return (different == 0) ? Results.SUCCESS() : Results.ERROR(different + " targets planned differently");
    }

    // The last run's answer: the planned corners (cells), or for an availability check whether a path exists.
    private Object lastAnswer = null;

    /** The answer for the CSV: corner count and a hash for a plan, true/false for an availability check. */
    private String answerText() {
        if (lastAnswer instanceof List)
            return ((List<?>) lastAnswer).size() + ":" + Integer.toHexString(lastAnswer.hashCode());
        return String.valueOf(lastAnswer);
    }

    /** One plan (construct, as a walk plans) or one availability check (construct(true), as isAvailable asks). */
    private PathFinder run(Target t, boolean fast, boolean avail) throws InterruptedException {
        PathFinder pf = t.planner();
        pf.fastSearch = fast;
        pf.shadowSearch = false;
        if (avail) {
            pf.reachOnly = true;
            lastAnswer = pf.construct(true) != null || pf.getDNStatus();
            return pf;
        }
        LinkedList<Graph.Vertex> path = pf.construct(false);
        List<String> corners = new ArrayList<>();
        if (path != null)
            for (Graph.Vertex c : path)
                corners.add(c.pos.toString());
        lastAnswer = (path != null) ? corners : "none";
        return pf;
    }

    private List<Target> targets(NGameUI gui, Coord2d base) {
        List<Target> ret = new ArrayList<>();
        for (int i = 0; i < targets.length(); i++) {
            JSONObject o = targets.getJSONObject(i);
            PathFinder.Mode mode = PathFinder.Mode.valueOf(o.optString("mode", "NEAREST"));
            boolean hard = o.optBoolean("hard", false);
            boolean water = o.optBoolean("water", false);
            if (o.has("res")) {
                String res = o.getString("res");
                List<Gob> found = new ArrayList<>();
                synchronized (gui.ui.sess.glob.oc) {
                    for (Gob g : gui.ui.sess.glob.oc) {
                        if (g.ngob != null && g.ngob.name != null && g.ngob.name.contains(res))
                            found.add(g);
                    }
                }
                // nearest to the character, or with "near": [dx, dy] the one nearest that point
                JSONArray near = o.optJSONArray("near");
                Coord2d from = (near != null) ? base.add(near.getDouble(0), near.getDouble(1)) : base;
                found.sort(Comparator.comparingDouble((Gob g) -> g.rc.dist(from)).thenComparingLong(g -> g.id));
                int max = o.optInt("max", (near != null) ? 1 : found.size());
                String tag = o.optString("name", res.substring(res.lastIndexOf('/') + 1));
                for (int k = 0; k < Math.min(max, found.size()); k++)
                    ret.add(new Target(tag + "#" + k, found.get(k), null, mode, hard, water));
            } else {
                JSONArray at = o.getJSONArray("at");
                Coord2d p = base.add(at.getDouble(0), at.getDouble(1));
                ret.add(new Target(o.optString("name", "point" + i), null, p, mode, hard, water));
            }
        }
        return ret;
    }

    /** Until the objects the scenario put down have all arrived: as many as asked, and no change for two seconds. */
    private void waitForWorld(NGameUI gui) throws InterruptedException {
        NUtils.addTask(new NTask() {
            int last = -1;
            long since = System.currentTimeMillis();

            @Override
            public boolean check() {
                int n = 0;
                synchronized (gui.ui.sess.glob.oc) {
                    for (Gob g : gui.ui.sess.glob.oc)
                        if (g.ngob != null && g.ngob.name != null)
                            n++;
                }
                long now = System.currentTimeMillis();
                if (n != last) {
                    last = n;
                    since = now;
                }
                return n >= minGobs && now - since > 2000;
            }
        });
    }

    private static double median(double[] a) {
        double[] s = a.clone();
        Arrays.sort(s);
        return (s.length == 0) ? 0 : (s.length % 2 == 1) ? s[s.length / 2] : (s[s.length / 2 - 1] + s[s.length / 2]) / 2;
    }

    private static String f3(long ns) {
        return String.format(Locale.ROOT, "%.3f", PfStats.ms(ns));
    }

    private static String csv(String s) {
        return s.contains(",") ? "\"" + s.replace("\"", "\"\"") + "\"" : s;
    }

    private static void log(String s) {
        System.out.println("[PfBench] " + s);
    }
}

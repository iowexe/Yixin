package com.iowexe.yixin.game;

import static com.iowexe.yixin.game.Table.H;
import static com.iowexe.yixin.game.Table.HEAD_X;
import static com.iowexe.yixin.game.Table.R;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Brute-force search for the shot that pots the most of your own balls in one go.
 * Every candidate is played out with the real physics, so the result is exact.
 */
public final class Optimizer {
    private static final class Try {
        final double cx, cy, angle, power, spin;
        double score;
        int called = -1;

        Try(double cx, double cy, double angle, double power, double spin) {
            this.cx = cx; this.cy = cy; this.angle = angle; this.power = power; this.spin = spin;
        }
    }

    private final Random rnd;

    public Optimizer(Random rnd) {
        this.rnd = rnd;
    }

    public AI.Shot best(Game g) {
        int me = g.current;
        int threads = Math.max(1, Math.min(8, Runtime.getRuntime().availableProcessors()));
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Try> coarse = new ArrayList<>();
            if (g.breakShot) {
                for (double dx : new double[]{0, 150}) {
                    for (double dy : new double[]{-300, -150, 0, 150, 300}) {
                        double cx = g.ballInHand ? HEAD_X - dx : g.w.x[0];
                        double cy = g.ballInHand ? H / 2 + dy : g.w.y[0];
                        if (g.ballInHand && !g.validCuePlacement(cx, cy)) continue;
                        double base = Math.atan2(H / 2 - cy, Table.FOOT_X - cx);
                        for (int k = -6; k <= 6; k++) {
                            for (double sp : new double[]{0, -0.4}) {
                                coarse.add(new Try(cx, cy, base + Math.toRadians(k * 0.35), 1.0, sp));
                            }
                        }
                        if (!g.ballInHand) break;
                    }
                    if (!g.ballInHand) break;
                }
            } else {
                List<double[]> positions = new ArrayList<>();
                if (g.ballInHand) {
                    AI helper = new AI(5, rnd);
                    List<double[]> all = helper.placements(g, me);
                    all.sort((a, b) -> Double.compare(
                            helper.bestHeuristic(g, me, b[0], b[1]), helper.bestHeuristic(g, me, a[0], a[1])));
                    for (int i = 0; i < Math.min(8, all.size()); i++) positions.add(all.get(i));
                } else {
                    positions.add(new double[]{g.w.x[0], g.w.y[0]});
                }
                boolean bih = g.ballInHand;
                int offsets = bih ? 9 : 13;
                double[] powers = bih ? new double[]{0.55, 0.9} : new double[]{0.45, 0.7, 1.0};
                for (double[] p : positions) {
                    List<Double> angles = new ArrayList<>();
                    for (int b = 1; b < World.N; b++) {
                        if (!g.w.on[b]) continue;
                        if (bih && !g.isLegalTarget(me, b)) continue;
                        double dx = g.w.x[b] - p[0], dy = g.w.y[b] - p[1];
                        double d = Math.sqrt(dx * dx + dy * dy);
                        double centre = Math.atan2(dy, dx);
                        double span = Math.asin(Math.min(1, 2 * R / d)) * 0.95;
                        for (int k = 0; k < offsets; k++) {
                            angles.add(centre - span + 2 * span * k / (offsets - 1));
                        }
                    }
                    if (!bih) for (int k = 0; k < 48; k++) angles.add(k * Math.PI * 2 / 48);
                    for (double a : angles) for (double pw : powers) coarse.add(new Try(p[0], p[1], a, pw, 0));
                }
            }
            score(g, me, coarse, pool);
            coarse.sort((a, b) -> Double.compare(b.score, a.score));

            List<Try> fine = new ArrayList<>();
            int top = Math.min(12, coarse.size());
            for (int i = 0; i < top; i++) {
                Try t = coarse.get(i);
                fine.add(t);
                for (double da : new double[]{-0.3, 0, 0.3}) {
                    for (double dp : new double[]{-0.12, 0, 0.12}) {
                        for (double sp : new double[]{0, 0.6, -0.6}) {
                            if (da == 0 && dp == 0 && sp == t.spin) continue;
                            double pw = Math.max(0.15, Math.min(1, t.power + dp));
                            fine.add(new Try(t.cx, t.cy, t.angle + Math.toRadians(da), pw, sp));
                        }
                    }
                }
            }
            List<Try> fresh = new ArrayList<>();
            for (Try t : fine) if (t.score == 0) fresh.add(t);
            score(g, me, fresh, pool);
            Try best = null;
            for (Try t : fine) if (best == null || t.score > best.score) best = t;

            AI.Shot s = new AI.Shot();
            if (best == null) return new AI(5, rnd).think(g);
            if (g.ballInHand) { s.cx = best.cx; s.cy = best.cy; }
            s.angle = best.angle;
            s.power = best.power;
            s.spinY = best.spin;
            s.called = best.called;
            return s;
        } finally {
            pool.shutdownNow();
        }
    }

    private void score(Game g, int me, List<Try> tries, ExecutorService pool) {
        List<Future<?>> fs = new ArrayList<>();
        int n = tries.size();
        int chunk = Math.max(1, n / 32);
        for (int start = 0; start < n; start += chunk) {
            final int s0 = start, s1 = Math.min(n, start + chunk);
            fs.add(pool.submit(() -> {
                for (int i = s0; i < s1; i++) evaluate(g, me, tries.get(i));
            }));
        }
        for (Future<?> f : fs) {
            try { f.get(); } catch (Exception e) { throw new RuntimeException(e); }
        }
    }

    private static void evaluate(Game g, int me, Try t) {
        Game c = g.copy();
        if (g.ballInHand) { c.w.x[0] = t.cx; c.w.y[0] = t.cy; }
        c.beginShot(t.angle, t.power, 0, t.spin);
        c.w.simulate();
        int eightPocket = -1;
        for (int k = 0; k < c.w.pocketCount; k++) if (c.w.pocketOrder[k] == 8) eightPocket = c.w.pocketWhere[k];
        t.called = eightPocket >= 0 ? eightPocket : 0;
        boolean breakShot = c.breakShot;
        c.endShot(t.called);
        if (c.winner == me) { t.score = 1e7; return; }
        if (c.winner >= 0) { t.score = -1e7; return; }
        int mine = 0;
        int grp = c.group[me];
        for (int k = 0; k < c.w.pocketCount; k++) {
            int id = c.w.pocketOrder[k];
            if (id == 0 || id == 8) continue;
            if (breakShot || grp == 0 || Table.groupOf(id) == grp) mine++;
        }
        double sc = 1000 * mine;
        if (c.lastShotFoul) sc -= 5000;
        else if (c.current == me) sc += 300 + 3 * new AI(5, new Random(0)).bestHeuristic(c, me, c.w.x[0], c.w.y[0]);
        t.score = sc + 1e-3;   // never exactly 0, which marks "not scored yet"
    }
}

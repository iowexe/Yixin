package com.iowexe.yixin.game;

import static com.iowexe.yixin.game.Table.H;
import static com.iowexe.yixin.game.Table.HEAD_X;
import static com.iowexe.yixin.game.Table.POCKETS;
import static com.iowexe.yixin.game.Table.R;
import static com.iowexe.yixin.game.Table.W;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Computer opponent. Level 1 (beginner) to 5 (master). */
public final class AI {
    public static final String[] LEVEL_NAMES = {"入门", "简单", "普通", "困难", "大师"};

    private static final double[] ANGLE_NOISE_DEG = {2.2, 1.1, 0.5, 0.2, 0.04};
    private static final double[] POWER_NOISE = {0.15, 0.1, 0.06, 0.03, 0.01};
    private static final int[] SIM_CANDIDATES = {0, 3, 8, 16, 28};
    private static final int[] SAFETY_ANGLES = {24, 36, 60, 96, 144};
    private static final double[][] SPINS = {{0}, {0}, {0}, {0, 0.5, -0.6}, {0, 0.6, -0.4, -0.8}};

    public static final class Shot {
        public double angle, power;
        public double cx = -1, cy = -1;   // cue-ball placement when the AI has ball in hand
        public int called = -1;
        public double spinX, spinY;
    }

    private static final class Cand {
        double cx, cy, angle, power, score, spin;
        int target, pocket;
        double eval;
    }

    private final int level;
    private final Random rnd;

    public AI(int level, Random rnd) {
        this.level = Math.max(1, Math.min(5, level));
        this.rnd = rnd;
    }

    public Shot think(Game g) {
        int li = level - 1;
        int me = g.current;
        Shot s = new Shot();

        if (g.breakShot) {
            double cy = H / 2 + (rnd.nextDouble() - 0.5) * 300;
            double cx = HEAD_X - rnd.nextDouble() * 150;
            if (g.ballInHand && g.validCuePlacement(cx, cy)) { s.cx = cx; s.cy = cy; }
            else { cx = g.w.x[0]; cy = g.w.y[0]; }
            s.angle = Math.atan2(H / 2 - cy, Table.FOOT_X - cx) + Math.toRadians(rnd.nextGaussian() * 0.3);
            s.power = Math.min(1, 0.82 + 0.04 * level);
            return s;
        }

        List<double[]> positions = new ArrayList<>();
        if (g.ballInHand) positions.addAll(placements(g, me));
        else positions.add(new double[]{g.w.x[0], g.w.y[0]});

        List<Cand> cands = new ArrayList<>();
        for (double[] p : positions) cands.addAll(directShots(g, me, p[0], p[1]));
        cands.sort((a, b) -> Double.compare(b.score, a.score));

        Cand best = null;
        if (SIM_CANDIDATES[li] == 0) {
            if (!cands.isEmpty()) best = cands.get(rnd.nextInt(Math.min(3, cands.size())));
        } else {
            int n = Math.min(SIM_CANDIDATES[li], cands.size());
            double[] factors = {0.8, 1.0, 1.3};
            for (int i = 0; i < n; i++) {
                Cand c = cands.get(i);
                for (double f : factors) {
                    for (double sp : SPINS[li]) {
                        double pw = Math.min(1, c.power * f * (sp < 0 ? 1.15 : 1));
                        double e = evaluate(g, me, c.cx, c.cy, c.angle, pw, sp, c.target == 8 ? c.pocket : -1);
                        if (best == null || e > best.eval) {
                            Cand b = new Cand();
                            b.cx = c.cx; b.cy = c.cy; b.angle = c.angle; b.power = pw; b.spin = sp;
                            b.target = c.target; b.pocket = c.pocket; b.eval = e;
                            best = b;
                        }
                    }
                }
            }
        }

        boolean needSafety = best == null || (SIM_CANDIDATES[li] > 0 && best.eval < 500);
        if (needSafety) {
            double[] p = best != null ? new double[]{best.cx, best.cy} : positions.get(0);
            Cand safe = safetySearch(g, me, p[0], p[1], SAFETY_ANGLES[li]);
            if (safe != null && (best == null || safe.eval > best.eval)) best = safe;
        }

        if (best == null) {
            // Nothing found: hit roughly towards the nearest legal ball.
            double[] p = positions.get(0);
            best = new Cand();
            best.cx = p[0]; best.cy = p[1]; best.power = 0.5; best.angle = rnd.nextDouble() * Math.PI * 2;
            for (int i = 1; i < World.N; i++) {
                if (g.w.on[i] && g.isLegalTarget(me, i)) {
                    best.angle = Math.atan2(g.w.y[i] - p[1], g.w.x[i] - p[0]);
                    break;
                }
            }
        }

        if (g.ballInHand) { s.cx = best.cx; s.cy = best.cy; }
        s.angle = best.angle + Math.toRadians(rnd.nextGaussian() * ANGLE_NOISE_DEG[li]);
        s.power = Math.max(0.05, Math.min(1, best.power * (1 + rnd.nextGaussian() * POWER_NOISE[li])));
        s.spinY = best.spin;
        if (g.targetIsEight(me)) {
            if (best.target == 8 && best.pocket >= 0) s.called = best.pocket;
            else {
                Game c = g.copy();
                if (s.cx >= 0) { c.w.x[0] = s.cx; c.w.y[0] = s.cy; }
                World.Aim a = c.w.predict(s.angle);
                s.called = a.hit == 8 ? Game.bestPocketFor(c.w.x[8], c.w.y[8], a.ox, a.oy) : 0;
            }
        }
        return s;
    }

    /** Simulates a shot on a copy of the game and scores the result for player me. */
    private double evaluate(Game g, int me, double cx, double cy, double angle, double power, double spin, int called) {
        Game c = g.copy();
        if (g.ballInHand) { c.w.x[0] = cx; c.w.y[0] = cy; }
        if (called < 0 && c.targetIsEight(me)) {
            World.Aim a = c.w.predict(angle);
            called = a.hit == 8 ? Game.bestPocketFor(c.w.x[8], c.w.y[8], a.ox, a.oy) : 0;
        }
        c.beginShot(angle, power, 0, spin);
        c.w.simulate();
        c.endShot(called);
        if (c.winner == me) return 10000;
        if (c.winner >= 0) return -10000;
        if (c.current == me) return 1000 + bestHeuristic(c, me, c.w.x[0], c.w.y[0]);
        if (c.ballInHand) return -600;
        return -200 - 0.6 * bestHeuristic(c, 1 - me, c.w.x[0], c.w.y[0]);
    }

    private double bestHeuristic(Game g, int p, double cx, double cy) {
        double best = 0;
        for (Cand c : directShots(g, p, cx, cy)) best = Math.max(best, c.score);
        return best;
    }

    private Cand safetySearch(Game g, int me, double cx, double cy, int angles) {
        Cand best = null;
        double[] powers = {0.22, 0.4, 0.65};
        double off = rnd.nextDouble() * Math.PI * 2 / angles;
        for (int i = 0; i < angles; i++) {
            double a = off + i * Math.PI * 2 / angles;
            for (double pw : powers) {
                double e = evaluate(g, me, cx, cy, a, pw, 0, -1);
                if (best == null || e > best.eval) {
                    best = new Cand();
                    best.cx = cx; best.cy = cy; best.angle = a; best.power = pw; best.eval = e;
                    best.target = -1; best.pocket = -1;
                }
            }
        }
        return best;
    }

    /** Direct pots from a cue position, scored 0..100 by how easy they look. */
    private List<Cand> directShots(Game g, int p, double cx, double cy) {
        List<Cand> out = new ArrayList<>();
        World w = g.w;
        for (int b = 1; b < World.N; b++) {
            if (!w.on[b] || !g.isLegalTarget(p, b)) continue;
            for (int k = 0; k < POCKETS.length; k++) {
                double px = POCKETS[k][0], py = POCKETS[k][1];
                double dx = px - w.x[b], dy = py - w.y[b];
                double d2 = Math.sqrt(dx * dx + dy * dy);
                if (d2 < 1) continue;
                dx /= d2;
                dy /= d2;
                double gx = w.x[b] - dx * 2 * R, gy = w.y[b] - dy * 2 * R;
                if (gx < R || gx > W - R || gy < R || gy > H - R) continue;
                double ax = gx - cx, ay = gy - cy;
                double d1 = Math.sqrt(ax * ax + ay * ay);
                if (d1 < 1) continue;
                double cut = (ax * dx + ay * dy) / d1;
                if (cut < 0.2) continue;
                if (!clear(w, cx, cy, gx, gy, b, 0)) continue;
                if (!clear(w, w.x[b], w.y[b], px, py, b, 0)) continue;
                Cand c = new Cand();
                c.cx = cx; c.cy = cy;
                c.angle = Math.atan2(ay, ax);
                c.target = b;
                c.pocket = k;
                double u = World.speedForDistance(d2 + 250);
                double vi = u / (cut * 0.975);
                double v0 = World.speedForDistance(d1 + World.rollDistance(vi));
                c.power = Math.max(0.12, Math.min(1, v0 / World.MAX_SPEED));
                c.score = 100 * cut * cut / (1 + (d1 + d2) / 2500);
                out.add(c);
            }
        }
        return out;
    }

    private static boolean clear(World w, double ax, double ay, double bx, double by, int skip1, int skip2) {
        double dx = bx - ax, dy = by - ay;
        double len2 = dx * dx + dy * dy;
        for (int i = 0; i < World.N; i++) {
            if (!w.on[i] || i == skip1 || i == skip2) continue;
            double t = len2 > 0 ? ((w.x[i] - ax) * dx + (w.y[i] - ay) * dy) / len2 : 0;
            t = Math.max(0, Math.min(1, t));
            double qx = ax + dx * t - w.x[i], qy = ay + dy * t - w.y[i];
            if (qx * qx + qy * qy < (2 * R - 0.5) * (2 * R - 0.5)) return false;
        }
        return true;
    }

    /** Cue-ball placements worth trying when the AI has ball in hand. */
    private List<double[]> placements(Game g, int me) {
        List<double[]> out = new ArrayList<>();
        World w = g.w;
        if (g.validCuePlacement(w.x[0], w.y[0])) out.add(new double[]{w.x[0], w.y[0]});
        for (int b = 1; b < World.N; b++) {
            if (!w.on[b] || !g.isLegalTarget(me, b)) continue;
            for (double[] pk : POCKETS) {
                double dx = pk[0] - w.x[b], dy = pk[1] - w.y[b];
                double d = Math.sqrt(dx * dx + dy * dy);
                dx /= d;
                dy /= d;
                double gx = w.x[b] - dx * 2 * R, gy = w.y[b] - dy * 2 * R;
                for (double off : new double[]{0, 0.3, -0.3}) {
                    double ca = Math.cos(off), sa = Math.sin(off);
                    double ux = dx * ca - dy * sa, uy = dx * sa + dy * ca;
                    for (double dist : new double[]{220, 450}) {
                        double px = gx - ux * dist, py = gy - uy * dist;
                        if (g.validCuePlacement(px, py)) out.add(new double[]{px, py});
                    }
                }
            }
        }
        for (int i = 0; i < 12; i++) {
            double px = R + rnd.nextDouble() * (W - 2 * R), py = R + rnd.nextDouble() * (H - 2 * R);
            if (g.validCuePlacement(px, py)) out.add(new double[]{px, py});
        }
        if (out.isEmpty()) {
            Game c = g.copy();
            c.placeCueNear(HEAD_X, H / 2);
            out.add(new double[]{c.w.x[0], c.w.y[0]});
        }
        return out;
    }
}

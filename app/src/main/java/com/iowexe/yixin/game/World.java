package com.iowexe.yixin.game;

import static com.iowexe.yixin.game.Table.H;
import static com.iowexe.yixin.game.Table.POCKETS;
import static com.iowexe.yixin.game.Table.POCKET_R;
import static com.iowexe.yixin.game.Table.R;
import static com.iowexe.yixin.game.Table.W;

/** Ball positions and the physics simulation. Ball 0 is the cue ball, 1-15 the object balls. */
public final class World {
    public static final int N = 16;
    public static final double DT = 1.0 / 120;
    public static final double MAX_SPEED = 5200;

    private static final double FRICTION_A = 180;   // constant rolling deceleration, mm/s^2
    private static final double FRICTION_K = 0.45;  // speed-proportional drag, 1/s
    private static final double STOP_SPEED = 6;
    private static final double BALL_E = 0.95;
    private static final double RAIL_E = 0.78;
    private static final double RAIL_TANGENT = 0.96;

    public final double[] x = new double[N], y = new double[N], vx = new double[N], vy = new double[N];
    public final boolean[] on = new boolean[N];

    // Events of the current shot.
    public int firstHit = -1;
    public boolean railAfterContact;
    public final int[] pocketOrder = new int[N];
    public final int[] pocketWhere = new int[N];
    public int pocketCount;

    public World copy() {
        World c = new World();
        System.arraycopy(x, 0, c.x, 0, N);
        System.arraycopy(y, 0, c.y, 0, N);
        System.arraycopy(vx, 0, c.vx, 0, N);
        System.arraycopy(vy, 0, c.vy, 0, N);
        System.arraycopy(on, 0, c.on, 0, N);
        c.firstHit = firstHit;
        c.railAfterContact = railAfterContact;
        System.arraycopy(pocketOrder, 0, c.pocketOrder, 0, N);
        System.arraycopy(pocketWhere, 0, c.pocketWhere, 0, N);
        c.pocketCount = pocketCount;
        return c;
    }

    public void resetEvents() {
        firstHit = -1;
        railAfterContact = false;
        pocketCount = 0;
    }

    public boolean moving() {
        for (int i = 0; i < N; i++) {
            if (on[i] && (vx[i] != 0 || vy[i] != 0)) return true;
        }
        return false;
    }

    public void shoot(double angle, double power) {
        resetEvents();
        double v = Math.max(0, Math.min(1, power)) * MAX_SPEED;
        vx[0] = Math.cos(angle) * v;
        vy[0] = Math.sin(angle) * v;
    }

    /** Runs the current shot to the end. Returns false if it hit the step limit. */
    public boolean simulate() {
        for (int s = 0; s < 120 * 40; s++) {
            if (!moving()) return true;
            step();
        }
        for (int i = 0; i < N; i++) { vx[i] = 0; vy[i] = 0; }
        return false;
    }

    /** Advances the simulation by one fixed time step DT. */
    public void step() {
        double maxV = 0;
        for (int i = 0; i < N; i++) {
            if (!on[i]) continue;
            double s = Math.abs(vx[i]) + Math.abs(vy[i]);
            if (s > maxV) maxV = s;
        }
        if (maxV == 0) return;
        int sub = Math.max(1, (int) Math.ceil(maxV * DT / (R * 0.4)));
        double h = DT / sub;
        for (int k = 0; k < sub; k++) subStep(h);
    }

    private void subStep(double h) {
        for (int i = 0; i < N; i++) {
            if (!on[i]) continue;
            x[i] += vx[i] * h;
            y[i] += vy[i] * h;
        }
        for (int i = 0; i < N; i++) {
            if (!on[i]) continue;
            for (int p = 0; p < POCKETS.length; p++) {
                double dx = x[i] - POCKETS[p][0], dy = y[i] - POCKETS[p][1];
                if (dx * dx + dy * dy < POCKET_R[p] * POCKET_R[p]) {
                    on[i] = false;
                    vx[i] = 0;
                    vy[i] = 0;
                    pocketOrder[pocketCount] = i;
                    pocketWhere[pocketCount] = p;
                    pocketCount++;
                    break;
                }
            }
        }
        double minD2 = 4 * R * R;
        for (int i = 0; i < N; i++) {
            if (!on[i]) continue;
            for (int j = i + 1; j < N; j++) {
                if (!on[j]) continue;
                double dx = x[j] - x[i], dy = y[j] - y[i];
                double d2 = dx * dx + dy * dy;
                if (d2 >= minD2 || d2 < 1e-9) continue;
                double d = Math.sqrt(d2);
                double nx = dx / d, ny = dy / d;
                double push = (2 * R - d) / 2;
                x[i] -= nx * push;
                y[i] -= ny * push;
                x[j] += nx * push;
                y[j] += ny * push;
                double vrel = (vx[i] - vx[j]) * nx + (vy[i] - vy[j]) * ny;
                if (vrel > 0) {
                    double imp = vrel * (1 + BALL_E) / 2;
                    vx[i] -= imp * nx;
                    vy[i] -= imp * ny;
                    vx[j] += imp * nx;
                    vy[j] += imp * ny;
                    if (firstHit < 0) {
                        if (i == 0) firstHit = j;
                        else if (j == 0) firstHit = i;
                    }
                }
            }
        }
        for (int i = 0; i < N; i++) {
            if (!on[i]) continue;
            if (x[i] < R) {
                x[i] = R;
                if (vx[i] < 0) { vx[i] = -vx[i] * RAIL_E; vy[i] *= RAIL_TANGENT; rail(); }
            } else if (x[i] > W - R) {
                x[i] = W - R;
                if (vx[i] > 0) { vx[i] = -vx[i] * RAIL_E; vy[i] *= RAIL_TANGENT; rail(); }
            }
            if (y[i] < R) {
                y[i] = R;
                if (vy[i] < 0) { vy[i] = -vy[i] * RAIL_E; vx[i] *= RAIL_TANGENT; rail(); }
            } else if (y[i] > H - R) {
                y[i] = H - R;
                if (vy[i] > 0) { vy[i] = -vy[i] * RAIL_E; vx[i] *= RAIL_TANGENT; rail(); }
            }
            double s = Math.sqrt(vx[i] * vx[i] + vy[i] * vy[i]);
            if (s == 0) continue;
            double ns = s - (FRICTION_A + FRICTION_K * s) * h;
            if (ns < STOP_SPEED) {
                vx[i] = 0;
                vy[i] = 0;
            } else {
                vx[i] *= ns / s;
                vy[i] *= ns / s;
            }
        }
    }

    private void rail() {
        if (firstHit >= 0) railAfterContact = true;
    }

    /** Distance a ball rolls before stopping, ignoring rails. */
    public static double rollDistance(double v) {
        double a = FRICTION_A, k = FRICTION_K;
        return (v - (a / k) * Math.log(1 + k * v / a)) / k;
    }

    /** Inverse of rollDistance. */
    public static double speedForDistance(double d) {
        double lo = 0, hi = MAX_SPEED * 2;
        for (int i = 0; i < 50; i++) {
            double mid = (lo + hi) / 2;
            if (rollDistance(mid) < d) lo = mid; else hi = mid;
        }
        return hi;
    }

    /** Where a cue-ball shot along an angle first makes contact. */
    public static final class Aim {
        public int hit = -1;          // ball hit, or -1 for a rail
        public double gx, gy;         // cue-ball centre at contact (the "ghost ball")
        public double ox, oy;         // object-ball direction after contact
        public double cx, cy;         // cue-ball direction after contact
        public double cut;            // cos of the cut angle
    }

    public Aim predict(double angle) {
        Aim a = new Aim();
        double px = x[0], py = y[0];
        double dx = Math.cos(angle), dy = Math.sin(angle);
        double best = Double.MAX_VALUE;
        for (int i = 1; i < N; i++) {
            if (!on[i]) continue;
            double fx = px - x[i], fy = py - y[i];
            double b = fx * dx + fy * dy;
            double c = fx * fx + fy * fy - 4 * R * R;
            if (c < 0) continue;
            double disc = b * b - c;
            if (disc < 0) continue;
            double t = -b - Math.sqrt(disc);
            if (t >= 0 && t < best) { best = t; a.hit = i; }
        }
        double tr = Double.MAX_VALUE;
        if (dx > 1e-9) tr = Math.min(tr, (W - R - px) / dx);
        if (dx < -1e-9) tr = Math.min(tr, (R - px) / dx);
        if (dy > 1e-9) tr = Math.min(tr, (H - R - py) / dy);
        if (dy < -1e-9) tr = Math.min(tr, (R - py) / dy);
        if (tr < best) { best = Math.max(0, tr); a.hit = -1; }
        a.gx = px + dx * best;
        a.gy = py + dy * best;
        if (a.hit >= 0) {
            double nx = x[a.hit] - a.gx, ny = y[a.hit] - a.gy;
            double d = Math.sqrt(nx * nx + ny * ny);
            nx /= d;
            ny /= d;
            a.ox = nx;
            a.oy = ny;
            double dot = dx * nx + dy * ny;
            a.cut = dot;
            a.cx = dx - dot * nx;
            a.cy = dy - dot * ny;
        }
        return a;
    }

    public boolean overlapsAny(double px, double py, int except) {
        for (int i = 0; i < N; i++) {
            if (!on[i] || i == except) continue;
            double dx = x[i] - px, dy = y[i] - py;
            if (dx * dx + dy * dy < 4 * R * R) return true;
        }
        return false;
    }
}

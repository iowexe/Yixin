package com.iowexe.yixin.game;

/**
 * Runs a shot on a copy of the table with the real physics and records where every ball goes.
 * Because the game is deterministic, this is exactly what will happen.
 */
public final class Predictor {
    private static final int MAX_STEPS = 120 * 15;
    private static final int EVERY = 2;
    private static final int CAP = MAX_STEPS / EVERY + 2;

    public final float[][] px = new float[World.N][CAP], py = new float[World.N][CAP];
    public final int[] len = new int[World.N];
    /** Pocket each ball drops into, or -1. */
    public final int[] pocket = new int[World.N];
    public final boolean[] moved = new boolean[World.N];

    private double kAngle = Double.NaN, kPower, kSpinX, kSpinY, kCueX, kCueY;
    private long kVersion = -1;

    /** Recomputes only when something that affects the shot changed. Returns true if it did. */
    public boolean update(World src, long version, double angle, double power, double spinX, double spinY) {
        if (version == kVersion && angle == kAngle && power == kPower && spinX == kSpinX && spinY == kSpinY
                && src.x[0] == kCueX && src.y[0] == kCueY) return false;
        kVersion = version;
        kAngle = angle;
        kPower = power;
        kSpinX = spinX;
        kSpinY = spinY;
        kCueX = src.x[0];
        kCueY = src.y[0];

        World w = src.copy();
        for (int i = 0; i < World.N; i++) {
            len[i] = 0;
            pocket[i] = -1;
            moved[i] = false;
            if (w.on[i]) add(i, w.x[i], w.y[i]);
        }
        w.shoot(angle, power, spinX, spinY);
        int seen = 0;
        for (int s = 1; s <= MAX_STEPS && w.moving(); s++) {
            w.step();
            for (; seen < w.pocketCount; seen++) {
                int id = w.pocketOrder[seen];
                pocket[id] = w.pocketWhere[seen];
                moved[id] = true;
                add(id, w.x[id], w.y[id]);
            }
            if (s % EVERY != 0) continue;
            for (int i = 0; i < World.N; i++) {
                if (!w.on[i]) continue;
                int n = len[i];
                if (n > 0 && px[i][n - 1] == (float) w.x[i] && py[i][n - 1] == (float) w.y[i]) continue;
                moved[i] = true;
                add(i, w.x[i], w.y[i]);
            }
        }
        for (int i = 0; i < World.N; i++) if (w.on[i]) add(i, w.x[i], w.y[i]);
        return true;
    }

    private void add(int i, double x, double y) {
        if (len[i] >= CAP) return;
        px[i][len[i]] = (float) x;
        py[i][len[i]] = (float) y;
        len[i]++;
    }
}

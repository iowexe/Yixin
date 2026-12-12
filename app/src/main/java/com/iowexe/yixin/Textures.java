package com.iowexe.yixin;

/** Procedural surface textures, generated once per screen size. Pure pixel math, no image files. */
final class Textures {
    private Textures() { }

    private static double hash(int x, int y, int seed) {
        int h = x * 374761393 + y * 668265263 + seed * 1442695041;
        h = (h ^ (h >>> 13)) * 1274126177;
        h ^= h >>> 16;
        return (h & 0xFFFFFF) / (double) 0x1000000;
    }

    /** Smooth value noise; wraps every `period` cells when period > 0. */
    private static double noise(double x, double y, int period, int seed) {
        int ix = (int) Math.floor(x), iy = (int) Math.floor(y);
        double fx = x - ix, fy = y - iy;
        fx = fx * fx * (3 - 2 * fx);
        fy = fy * fy * (3 - 2 * fy);
        int x0 = ix, x1 = ix + 1, y0 = iy, y1 = iy + 1;
        if (period > 0) {
            x0 = Math.floorMod(x0, period); x1 = Math.floorMod(x1, period);
            y0 = Math.floorMod(y0, period); y1 = Math.floorMod(y1, period);
        }
        double a = hash(x0, y0, seed), b = hash(x1, y0, seed);
        double c = hash(x0, y1, seed), d = hash(x1, y1, seed);
        return (a + (b - a) * fx) + ((c + (d - c) * fx) - (a + (b - a) * fx)) * fy;
    }

    private static int clamp(double v) {
        return v < 0 ? 0 : v > 255 ? 255 : (int) v;
    }

    /** A seamless 256 px tile of billiard cloth: fine fibre grain and soft mottling. */
    static int[] feltTile(int n) {
        int[] px = new int[n * n];
        double br = 0x1E, bg = 0x7A, bb = 0x46;
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                double v = (hash(x, y, 3) - 0.5) * 0.09
                        + (noise(x / 2.0, y / 2.0, n / 2, 5) - 0.5) * 0.08
                        + (noise(x / 8.0, y / 8.0, n / 8, 7) - 0.5) * 0.06
                        + (noise(x / 32.0, y / 32.0, n / 32, 11) - 0.5) * 0.07;
                // Faint woven direction of the nap.
                v += (noise(x / 1.5, y / 6.0, 0, 13) - 0.5) * 0.03;
                double k = 1 + v;
                px[y * n + x] = 0xFF000000 | (clamp(br * k) << 16) | (clamp(bg * k) << 8) | clamp(bb * k);
            }
        }
        return px;
    }

    /**
     * Mahogany rail for the frame (l, t, r, b) with rounded outer corners. Each side's grain runs
     * along its length and the corners are mitred, like a real table. Pixels outside are clear.
     */
    static int[] rail(int w, int h, float l, float t, float r, float b, float corner, float dp) {
        int[] px = new int[w * h];
        int x0 = Math.max(0, (int) l), x1 = Math.min(w, (int) Math.ceil(r));
        int y0 = Math.max(0, (int) t), y1 = Math.min(h, (int) Math.ceil(b));
        double light = 1.0 / dp;
        for (int y = y0; y < y1; y++) {
            double fy = (y - t) / (b - t);
            for (int x = x0; x < x1; x++) {
                double cx = x + 0.5, cy = y + 0.5;
                // Rounded outer corners, antialiased.
                double qx = Math.max(Math.max(l + corner - cx, cx - (r - corner)), 0);
                double qy = Math.max(Math.max(t + corner - cy, cy - (b - corner)), 0);
                double out = Math.sqrt(qx * qx + qy * qy) - corner;
                double edgeA = Math.min(1, Math.min(Math.min(cx - l, r - cx), Math.min(cy - t, b - cy)) + 0.5);
                if (qx > 0 && qy > 0) edgeA = Math.min(edgeA, 0.5 - out);
                if (edgeA <= 0) continue;

                double dl = cx - l, dr = r - cx, dt = cy - t, db = b - cy;
                int side;
                double along, across;
                double m = Math.min(Math.min(dl, dr), Math.min(dt, db));
                if (m == dt) { side = 0; along = cx; across = dt; }
                else if (m == db) { side = 1; along = cx; across = db; }
                else if (m == dl) { side = 2; along = cy; across = dl; }
                else { side = 3; along = cy; across = dr; }
                double u = along * light, v = across * light;

                double warp = noise(u * 0.012, v * 0.08, 0, 17 + side) * 3.2
                        + noise(u * 0.05, v * 0.3, 0, 23 + side) * 0.6;
                double ring = v * 0.22 + warp;
                double s = 0.5 + 0.5 * Math.sin(ring * Math.PI * 2);
                s = s * s * s;
                double pores = (hash((int) (u / 5), (int) (v * 1.4), 29 + side) - 0.5) * 0.10
                        + (noise(u * 0.4, v * 2.5, 0, 31 + side) - 0.5) * 0.08;
                double fig = (noise(u * 0.03, v * 0.03, 0, 37 + side) - 0.5) * 0.18;

                double rr = 0x7E - 0x30 * s, gg = 0x44 - 0x1C * s, bl = 0x22 - 0x10 * s;
                double k = (1 + pores + fig) * (1.12 - 0.32 * fy);
                int a = (int) (edgeA * 255);
                px[y * w + x] = (a << 24) | (clamp(rr * k) << 16) | (clamp(gg * k) << 8) | clamp(bl * k);
            }
        }
        return px;
    }
}

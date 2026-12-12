package com.iowexe.yixin;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;

import com.iowexe.yixin.game.Table;
import com.iowexe.yixin.game.World;

import java.util.Random;

/**
 * Draws balls as shaded spheres that really roll: each ball keeps a 3D orientation that turns
 * with the distance it travels, and every pixel is looked up on the rotated sphere.
 */
final class BallRenderer {
    private static final int[] COLORS = {
            0xF4F1E6, 0xF2C200, 0x1E56C8, 0xD7261E, 0x5B2A86,
            0xF07B12, 0x127A3C, 0x7A1F1F, 0x151515
    };
    // Light from the upper left, towards the viewer (screen y points down, z into the screen).
    private static final double LX = -0.42, LY = -0.55, LZ = -0.72;
    private static final double HX, HY, HZ;

    static {
        double hx = LX, hy = LY, hz = LZ - 1;
        double d = Math.sqrt(hx * hx + hy * hy + hz * hz);
        HX = hx / d;
        HY = hy / d;
        HZ = hz / d;
    }

    private final double[][] m = new double[World.N][9];
    private final double[] lastRX = new double[World.N], lastRY = new double[World.N];
    private final Bitmap[] bmp = new Bitmap[World.N];
    private final boolean[] dirty = new boolean[World.N];
    private final Paint bmpPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private int[] buf;
    private int size;
    private float radius;

    void reset(World w, Random rnd) {
        for (int i = 0; i < World.N; i++) {
            double[] a = m[i];
            a[0] = 1; a[1] = 0; a[2] = 0;
            a[3] = 0; a[4] = 1; a[5] = 0;
            a[6] = 0; a[7] = 0; a[8] = 1;
            if (i != 0) {
                // Random orientation, but keep the number mostly facing up like a freshly racked ball.
                rotate(a, 0, 0, 1, rnd.nextDouble() * Math.PI * 2);
                double t = rnd.nextDouble() * Math.PI * 2;
                rotate(a, Math.cos(t), Math.sin(t), 0, Math.PI + (rnd.nextDouble() - 0.5) * 0.9);
            } else {
                rotate(a, 1, 0, 0, Math.PI * 0.6);
            }
            lastRX[i] = w.rollX[i];
            lastRY[i] = w.rollY[i];
            dirty[i] = true;
        }
    }

    void setRadius(float r) {
        if (r == radius) return;
        radius = r;
        if (shadow != null) { shadow.recycle(); shadow = null; }
        size = (int) Math.ceil(2 * r) + 2;
        buf = new int[size * size];
        for (int i = 0; i < World.N; i++) {
            if (bmp[i] != null) bmp[i].recycle();
            bmp[i] = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            dirty[i] = true;
        }
    }

    /** Turns each ball by how far it rolled since the last call. */
    void update(World w) {
        for (int i = 0; i < World.N; i++) {
            double dx = w.rollX[i] - lastRX[i], dy = w.rollY[i] - lastRY[i];
            lastRX[i] = w.rollX[i];
            lastRY[i] = w.rollY[i];
            double d = Math.sqrt(dx * dx + dy * dy);
            if (d < 1e-6) continue;
            // Rolling without slipping on the table (z points into the screen, towards the table).
            rotate(m[i], dy / d, -dx / d, 0, d / Table.R);
            dirty[i] = true;
        }
    }

    /** Left-multiplies a by the rotation of angle around the unit axis (ax, ay, az). */
    private static void rotate(double[] a, double ax, double ay, double az, double ang) {
        double c = Math.cos(ang), s = Math.sin(ang), t = 1 - c;
        double r0 = t * ax * ax + c, r1 = t * ax * ay - s * az, r2 = t * ax * az + s * ay;
        double r3 = t * ax * ay + s * az, r4 = t * ay * ay + c, r5 = t * ay * az - s * ax;
        double r6 = t * ax * az - s * ay, r7 = t * ay * az + s * ax, r8 = t * az * az + c;
        double[] o = a.clone();
        for (int col = 0; col < 3; col++) {
            a[col] = r0 * o[col] + r1 * o[3 + col] + r2 * o[6 + col];
            a[3 + col] = r3 * o[col] + r4 * o[3 + col] + r5 * o[6 + col];
            a[6 + col] = r6 * o[col] + r7 * o[3 + col] + r8 * o[6 + col];
        }
        orthonormalize(a);
    }

    private static void orthonormalize(double[] a) {
        double n = Math.sqrt(a[0] * a[0] + a[3] * a[3] + a[6] * a[6]);
        a[0] /= n; a[3] /= n; a[6] /= n;
        double d = a[0] * a[1] + a[3] * a[4] + a[6] * a[7];
        a[1] -= d * a[0]; a[4] -= d * a[3]; a[7] -= d * a[6];
        n = Math.sqrt(a[1] * a[1] + a[4] * a[4] + a[7] * a[7]);
        a[1] /= n; a[4] /= n; a[7] /= n;
        a[2] = a[3] * a[7] - a[6] * a[4];
        a[5] = a[6] * a[1] - a[0] * a[7];
        a[8] = a[0] * a[4] - a[3] * a[1];
    }

    void draw(Canvas c, int id, float cx, float cy, Paint text, int alpha) {
        if (bmp[id] == null) return;
        if (dirty[id]) {
            render(id);
            dirty[id] = false;
        }
        bmpPaint.setAlpha(alpha);
        c.drawBitmap(bmp[id], cx - size / 2f, cy - size / 2f, bmpPaint);
        if (id == 0 || radius < 6) return;

        // Number on whichever of the two printed spots faces the viewer.
        double[] a = m[id];
        double px = a[2], py = a[5], pz = a[8];
        if (pz > 0) { px = -px; py = -py; pz = -pz; }
        if (pz > -0.3) return;
        float k = (float) (0.45 + 0.55 * -pz);
        text.setColor(0xFF111111);
        text.setAlpha(alpha);
        text.setTextSize(radius * 0.62f * k);
        float nx = cx + (float) (px * radius), ny = cy + (float) (py * radius);
        c.drawText(String.valueOf(id), nx, ny + text.getTextSize() * 0.36f, text);
        text.setAlpha(255);
    }

    private static double smooth(double v) {
        if (v <= -0.5) return 0;
        if (v >= 0.5) return 1;
        double t = v + 0.5;
        return t * t * (3 - 2 * t);
    }

    private static double mix(double a, double b, double t) {
        return a + (b - a) * t;
    }

    private Bitmap shadow;
    private int shadowSize;

    /** Soft contact shadow, cast down and to the right of the lamp. */
    void drawShadow(Canvas c, float cx, float cy, int alpha) {
        if (shadow == null) {
            shadowSize = (int) Math.ceil(radius * 3.2f);
            int[] px = new int[shadowSize * shadowSize];
            double c0 = shadowSize / 2.0;
            for (int y = 0; y < shadowSize; y++) {
                for (int x = 0; x < shadowSize; x++) {
                    double dx = (x + 0.5 - c0) / radius, dy = (y + 0.5 - c0) / radius;
                    double d = Math.sqrt(dx * dx / 1.1 + dy * dy);
                    double a = 0.5 * Math.max(0, Math.min(1, (1.35 - d) / 0.6));
                    a = a * a * (3 - 2 * a) * 1.15;
                    px[y * shadowSize + x] = ((int) (Math.min(1, a) * 255) << 24);
                }
            }
            shadow = Bitmap.createBitmap(shadowSize, shadowSize, Bitmap.Config.ARGB_8888);
            shadow.setPixels(px, 0, shadowSize, 0, 0, shadowSize, shadowSize);
        }
        bmpPaint.setAlpha(alpha);
        c.drawBitmap(shadow, cx + radius * 0.28f - shadowSize / 2f, cy + radius * 0.4f - shadowSize / 2f, bmpPaint);
    }

    private void render(int id) {
        double[] a = m[id];
        double r = radius;
        double c0 = size / 2.0;
        int base = COLORS[id <= 8 ? id : id - 8];
        int br = (base >> 16) & 255, bg = (base >> 8) & 255, bb = base & 255;
        boolean stripe = id >= 9, cue = id == 0;
        for (int py = 0; py < size; py++) {
            double Y = (py + 0.5 - c0) / r;
            for (int px = 0; px < size; px++) {
                double X = (px + 0.5 - c0) / r;
                double d2 = X * X + Y * Y;
                double edge = (1 - Math.sqrt(d2)) * r + 0.5;
                int idx = py * size + px;
                if (edge <= 0) { buf[idx] = 0; continue; }
                double Z = -Math.sqrt(Math.max(0, 1 - d2));
                double lx = a[0] * X + a[3] * Y + a[6] * Z;
                double lz = a[2] * X + a[5] * Y + a[8] * Z;
                double cr, cg, cb;
                // Soft boundaries between the colour and the white parts (no jagged pixels).
                double aw = 1.2 / r;
                if (cue) {
                    double dot = smooth((Math.abs(lz) - 0.972) / aw);
                    cr = mix(0xF4, 0xC8, dot); cg = mix(0xF1, 0x1E, dot); cb = mix(0xE6, 0x1E, dot);
                } else {
                    double white = smooth((Math.abs(lz) - 0.88) / aw);
                    if (stripe) white = Math.max(white, smooth((Math.abs(lx) - 0.55) / aw));
                    cr = mix(br, 0xF6, white); cg = mix(bg, 0xF3, white); cb = mix(bb, 0xEA, white);
                }
                double diff = Math.max(0, X * LX + Y * LY + Z * LZ);
                double shade = 0.34 + 0.76 * diff;
                double sp = Math.max(0, X * HX + Y * HY + Z * HZ);
                sp *= sp; sp *= sp; sp *= sp; sp *= sp; sp *= sp; sp *= sp;
                // Mirror image of the rectangular lamp above the table.
                double rxv = -2 * Z * X, ryv = -2 * Z * Y;
                double win = smooth((0.17 - Math.abs(rxv + 0.36)) / 0.05) * smooth((0.11 - Math.abs(ryv + 0.52)) / 0.04);
                double spec = (sp * 0.55 + win * 0.62) * 255;
                // Glancing edges reflect the room above and the green cloth below.
                double fres = 1 + Z;
                fres = fres * fres * fres;
                double up = Math.max(0, -Y), down = Math.max(0, Y);
                double er = fres * (30 * up + 8 * down), eg = fres * (30 * up + 38 * down), eb = fres * (30 * up + 18 * down);
                int rr = (int) Math.min(255, cr * shade + spec + er);
                int gg = (int) Math.min(255, cg * shade + spec + eg);
                int bl = (int) Math.min(255, cb * shade + spec + eb);
                int alpha = (int) (Math.min(1, edge) * 255);
                buf[idx] = (alpha << 24) | (rr << 16) | (gg << 8) | bl;
            }
        }
        bmp[id].setPixels(buf, 0, size, 0, 0, size, size);
    }
}

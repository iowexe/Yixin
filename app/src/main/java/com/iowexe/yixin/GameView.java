package com.iowexe.yixin;

import static com.iowexe.yixin.game.Table.H;
import static com.iowexe.yixin.game.Table.HEAD_X;
import static com.iowexe.yixin.game.Table.POCKETS;
import static com.iowexe.yixin.game.Table.POCKET_R;
import static com.iowexe.yixin.game.Table.R;
import static com.iowexe.yixin.game.Table.W;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;

import com.iowexe.yixin.game.AI;
import com.iowexe.yixin.game.Game;
import com.iowexe.yixin.game.Optimizer;
import com.iowexe.yixin.game.Predictor;
import com.iowexe.yixin.game.Table;
import com.iowexe.yixin.game.World;

import java.util.Random;

public class GameView extends View {
    private static final int MENU = 0, PLAY = 1;
    private static final int IDLE = 0, MOVING = 1, AI_THINK = 2, AI_ANIM = 3, OVER = 4;
    private static final int T_NONE = 0, T_AIM = 1, T_POWER = 2, T_FINE = 3, T_PLACE = 4, T_SPIN = 5, T_SPIN_TAP = 6, T_SPIN_OPENING = 7;
    private static final double RAIL = 105;

    private static final int[] BALL_COLORS = {
            0xFFF4F1E6, 0xFFF2C200, 0xFF1E56C8, 0xFFD7261E, 0xFF5B2A86,
            0xFFF07B12, 0xFF127A3C, 0xFF7A1F1F, 0xFF111111
    };

    private final SharedPreferences prefs;
    private final Random rnd = new Random();
    private final float dp;

    private Game game;
    private int screen = MENU;
    private int phase = IDLE;
    private int level;
    private int breaker = 0;
    private int gen = 0;

    private double aim = 0;
    private double power = 0;
    private int touchMode = T_NONE;
    private float downY, lastY;
    private float fineOffset;
    private double lastValidX, lastValidY;
    private boolean placeValid = true;
    private int calledPocket = 0;
    private boolean calledManual;
    private int shotCalled = -1;

    private AI.Shot aiShot;
    private double aiFrom;
    private long aiStart;
    private double acc;
    private long lastNs;

    private final BallRenderer balls = new BallRenderer();
    private final Predictor pred = new Predictor();
    private long version;
    private Bitmap tableBmp;
    private boolean cheatOpen, cheatTraj, cheatPocket, cheatAi, autoAiming;
    private double suggestPower = -1;
    private boolean cheatAuto;
    private final RectF cheatBtn = new RectF(), cheatClose = new RectF();
    private final RectF[] cheatRows = {new RectF(), new RectF(), new RectF(), new RectF(), new RectF()};
    private final boolean[] prevOn = new boolean[World.N];
    private final long[] dropAt = new long[World.N];
    private final double[] dropX = new double[World.N], dropY = new double[World.N];
    private final int[] dropPocket = new int[World.N];
    private double spinX, spinY;
    private boolean spinOpen;
    private float spinCx, spinCy, spinR;
    private final RectF spinResetBtn = new RectF(), spinOkBtn = new RectF();

    private String shownMessage = "";
    private long messageAt;

    // Layout
    private int vw, vh;
    private float sc, ox, oy, hud;
    private float tableLeft, tableRight, tableTop, tableBottom;
    private final RectF powerBar = new RectF(), fineBar = new RectF(), menuBtn = new RectF();
    private final RectF[] levelBtns = new RectF[5];
    private final RectF startBtn = new RectF(), continueBtn = new RectF();
    private final RectF againBtn = new RectF(), overMenuBtn = new RectF();

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dash = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    public GameView(Context ctx) {
        super(ctx);
        dp = ctx.getResources().getDisplayMetrics().density;
        prefs = ctx.getSharedPreferences("yixin", Context.MODE_PRIVATE);
        level = prefs.getInt("level", 3);
        cheatTraj = prefs.getBoolean("cheatTraj", false);
        cheatPocket = prefs.getBoolean("cheatPocket", false);
        cheatAi = prefs.getBoolean("cheatAi", false);
        cheatAuto = prefs.getBoolean("cheatAuto", false);
        stroke.setStyle(Paint.Style.STROKE);
        dash.setStyle(Paint.Style.STROKE);
        text.setTypeface(Typeface.DEFAULT_BOLD);
        text.setTextAlign(Paint.Align.CENTER);
        for (int i = 0; i < 5; i++) levelBtns[i] = new RectF();
        setKeepScreenOn(true);
    }

    /** Back button: from a game go to the menu. Returns false when the app should close. */
    public boolean onBack() {
        if (screen == PLAY) {
            screen = MENU;
            invalidate();
            return true;
        }
        return false;
    }

    // ---------------------------------------------------------------- game flow

    private void newGame() {
        gen++;
        game = new Game();
        game.newRack(breaker, rnd);
        balls.reset(game.w, rnd);
        version++;
        cheatOpen = false;
        for (int i = 0; i < World.N; i++) { prevOn[i] = game.w.on[i]; dropAt[i] = 0; }
        spinX = spinY = 0;
        spinOpen = false;
        phase = IDLE;
        aim = 0;
        power = 0;
        calledManual = false;
        screen = PLAY;
        lastValidX = game.w.x[0];
        lastValidY = game.w.y[0];
        if (game.current == 1) startAi();
        else if (cheatAuto) startAuto();
        invalidate();
    }

    private boolean gameInProgress() {
        return game != null && phase != OVER;
    }

    private void shoot() {
        shotCalled = game.targetIsEight(0) ? currentCall() : -1;
        game.beginShot(aim, power, spinX, spinY);
        suggestPower = -1;
        spinX = spinY = 0;
        lastNs = 0;
        power = 0;
        acc = 0;
        phase = MOVING;
    }

    private void afterShot() {
        version++;
        if (game.winner >= 0) {
            phase = OVER;
            return;
        }
        calledManual = false;
        if (game.current == 1) {
            startAi();
        } else {
            phase = IDLE;
            if (cheatAuto) startAuto();
            lastValidX = game.w.x[0];
            lastValidY = game.w.y[0];
        }
    }

    /** "Auto play" cheat: the optimizer picks the shot that pots the most balls and plays it for you. */
    private void startAuto() {
        phase = AI_THINK;
        final Game snapshot = game.copy();
        final long seed = rnd.nextLong();
        final int myGen = gen;
        new Thread(() -> {
            long t0 = System.currentTimeMillis();
            AI.Shot s = new Optimizer(new Random(seed)).best(snapshot);
            long left = 500 - (System.currentTimeMillis() - t0);
            if (left > 0) {
                try { Thread.sleep(left); } catch (InterruptedException ignored) { }
            }
            post(() -> {
                if (myGen != gen || phase != AI_THINK || game.current != 0) return;
                if (!cheatAuto) { phase = IDLE; invalidate(); return; }
                aiShot = s;
                if (s.cx >= 0 && game.validCuePlacement(s.cx, s.cy)) {
                    game.w.x[0] = s.cx;
                    game.w.y[0] = s.cy;
                }
                aiFrom = aim;
                aiStart = System.nanoTime();
                phase = AI_ANIM;
                invalidate();
            });
        }).start();
    }

    private void startAi() {
        phase = AI_THINK;
        final Game snapshot = game.copy();
        final int lv = level;
        final long seed = rnd.nextLong();
        final int myGen = gen;
        new Thread(() -> {
            long t0 = System.currentTimeMillis();
            AI.Shot s = new AI(lv, new Random(seed)).think(snapshot);
            long left = 700 - (System.currentTimeMillis() - t0);
            if (left > 0) {
                try { Thread.sleep(left); } catch (InterruptedException ignored) { }
            }
            post(() -> {
                if (myGen != gen || phase != AI_THINK) return;
                aiShot = s;
                if (s.cx >= 0) {
                    game.w.x[0] = s.cx;
                    game.w.y[0] = s.cy;
                }
                aiFrom = aim;
                aiStart = System.nanoTime();
                phase = AI_ANIM;
                invalidate();
            });
        }).start();
    }

    private int currentCall() {
        if (calledManual) return calledPocket;
        World.Aim a = game.w.predict(aim);
        if (a.hit == 8) return Game.bestPocketFor(game.w.x[8], game.w.y[8], a.ox, a.oy);
        // Default: pocket nearest to the 8-ball.
        int best = 0;
        double bd = Double.MAX_VALUE;
        for (int p = 0; p < POCKETS.length; p++) {
            double dx = POCKETS[p][0] - game.w.x[8], dy = POCKETS[p][1] - game.w.y[8];
            double d = dx * dx + dy * dy;
            if (d < bd) { bd = d; best = p; }
        }
        return best;
    }

    private void update() {
        long now = System.nanoTime();
        double dt = lastNs == 0 ? 0 : (now - lastNs) / 1e9;
        lastNs = now;
        if (dt > 0.1) dt = 0.1;
        if (screen != PLAY || game == null) return;

        if (phase == MOVING) {
            acc += dt;
            int guard = 0;
            while (acc >= World.DT && guard < 30 && game.w.moving()) {
                game.w.step();
                acc -= World.DT;
                guard++;
            }
            balls.update(game.w);
            trackDrops();
            if (!game.w.moving()) {
                game.endShot(shotCalled);
                for (int i = 0; i < World.N; i++) prevOn[i] = game.w.on[i];
                afterShot();
            }
        } else if (phase == AI_ANIM && aiShot != null) {
            double t = (now - aiStart) / 1e9;
            double diff = aiShot.angle - aiFrom;
            while (diff > Math.PI) diff -= 2 * Math.PI;
            while (diff < -Math.PI) diff += 2 * Math.PI;
            if (t < 0.8) {
                double e = t / 0.8;
                e = e * e * (3 - 2 * e);
                aim = aiFrom + diff * e;
                power = 0;
            } else if (t < 1.5) {
                aim = aiShot.angle;
                power = aiShot.power * (t - 0.8) / 0.7;
            } else {
                aim = aiShot.angle;
                shotCalled = aiShot.called;
                game.beginShot(aiShot.angle, aiShot.power, aiShot.spinX, aiShot.spinY);
                power = 0;
                acc = 0;
                phase = MOVING;
            }
        }
    }

    // ---------------------------------------------------------------- layout

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        vw = w;
        vh = h;
        hud = h * 0.13f;
        float side = w * 0.11f;
        float tw = (float) (W + 2 * RAIL), th = (float) (H + 2 * RAIL);
        sc = Math.min((w - 2 * side) / tw, (h - hud - h * 0.03f) / th);
        float left = (w - tw * sc) / 2;
        float top = hud + (h - hud - th * sc) / 2;
        tableLeft = left;
        tableRight = left + tw * sc;
        tableTop = top;
        tableBottom = top + th * sc;
        ox = left + (float) (RAIL * sc);
        oy = top + (float) (RAIL * sc);

        float bw = Math.min(left * 0.42f, 46 * dp);
        float bh = (tableBottom - tableTop) * 0.78f;
        float by = (tableTop + tableBottom) / 2 - bh / 2;
        powerBar.set(left / 2 - bw / 2, by, left / 2 + bw / 2, by + bh);
        fineBar.set(w - left / 2 - bw / 2, by, w - left / 2 + bw / 2, by + bh);
        menuBtn.set(10 * dp, hud * 0.18f, 10 * dp + Math.max(left - 20 * dp, 56 * dp), hud * 0.82f);
        spinCx = fineBar.centerX();
        spinCy = hud * 0.5f;
        spinR = Math.min(hud * 0.4f, left * 0.32f);
        balls.setRadius((float) (R * sc));
        for (int k = 0; k < 6; k++) holePaths[k] = null;
        tableBmp = null;
    }

    private float sx(double x) { return ox + (float) (x * sc); }
    private float sy(double y) { return oy + (float) (y * sc); }
    private double tx(float px) { return (px - ox) / sc; }
    private double ty(float py) { return (py - oy) / sc; }

    // ---------------------------------------------------------------- drawing

    @Override
    protected void onDraw(Canvas c) {
        update();
        c.drawColor(0xFF15171C);
        if (screen == MENU) {
            drawMenu(c);
        } else {
            drawTable(c);
            drawDropping(c);
            drawBalls(c);
            drawGuides(c);
            drawCue(c);
            drawHud(c);
            drawControls(c);
            drawBanner(c);
            if (spinOpen) drawSpinPicker(c);
            if (cheatOpen) drawCheatMenu(c);
            if (phase == OVER) drawOver(c);
        }
        if (needsFrame()) postInvalidateOnAnimation();
    }

    /** Only keep redrawing while something is animating; otherwise redraw on touch. */
    private boolean needsFrame() {
        if (screen != PLAY || game == null) return false;
        if (phase == MOVING || phase == AI_ANIM || phase == AI_THINK) return true;
        for (int i = 0; i < World.N; i++) if (dropAt[i] != 0) return true;
        return (System.nanoTime() - messageAt) / 1e9 < 3.6;
    }

    private void drawMenu(Canvas c) {
        float cx = vw / 2f;
        text.setColor(Color.WHITE);
        text.setTextSize(vh * 0.11f);
        c.drawText("Yixin 撞球", cx, vh * 0.22f, text);
        text.setColor(0xFFA0A8B8);
        text.setTextSize(vh * 0.045f);
        c.drawText("8 球 · 人机对战", cx, vh * 0.31f, text);

        text.setColor(Color.WHITE);
        text.setTextSize(vh * 0.05f);
        c.drawText("AI 难度", cx, vh * 0.45f, text);
        float bw = vw * 0.11f, gap = vw * 0.015f, bh = vh * 0.11f;
        float total = 5 * bw + 4 * gap;
        float x0 = cx - total / 2, y0 = vh * 0.5f;
        for (int i = 0; i < 5; i++) {
            RectF r = levelBtns[i];
            r.set(x0 + i * (bw + gap), y0, x0 + i * (bw + gap) + bw, y0 + bh);
            boolean sel = level == i + 1;
            button(c, r, AI.LEVEL_NAMES[i], sel ? 0xFF2E7D4F : 0xFF2A2F3A, sel ? 0xFF6FE39B : 0xFF444B5A);
        }

        float sw = vw * 0.24f, sh = vh * 0.13f, sy = vh * 0.72f;
        if (gameInProgress()) {
            continueBtn.set(cx - sw - gap, sy, cx - gap, sy + sh);
            startBtn.set(cx + gap, sy, cx + gap + sw, sy + sh);
            button(c, continueBtn, "继续游戏", 0xFF2E7D4F, 0xFF6FE39B);
            button(c, startBtn, "新游戏", 0xFF2A2F3A, 0xFF444B5A);
        } else {
            continueBtn.setEmpty();
            startBtn.set(cx - sw / 2, sy, cx + sw / 2, sy + sh);
            button(c, startBtn, "开始游戏", 0xFF2E7D4F, 0xFF6FE39B);
        }
    }

    private void button(Canvas c, RectF r, String label, int bg, int border) {
        fill.setShader(null);
        fill.setColor(bg);
        float rad = r.height() * 0.25f;
        c.drawRoundRect(r, rad, rad, fill);
        stroke.setColor(border);
        stroke.setStrokeWidth(2 * dp);
        c.drawRoundRect(r, rad, rad, stroke);
        text.setColor(Color.WHITE);
        text.setTextSize(r.height() * 0.38f);
        c.drawText(label, r.centerX(), r.centerY() + text.getTextSize() * 0.35f, text);
    }

    // Visual pocket holes (beyond the cushions) and cushion geometry, in table millimetres.
    private static final double[][] HOLE = {
            {-20, -20}, {W / 2, -36}, {W + 20, -20},
            {-20, H + 20}, {W / 2, H + 36}, {W + 20, H + 20}
    };
    private static final double[] HOLE_R = {78, 66, 78, 78, 66, 78};
    private static final double CUSH = 32;      // cushion width
    private static final double JAW_C = 88;     // corner pocket mouth at the cushion nose
    private static final double JAW_S = 78;     // half width of the side pocket mouth

    private final Path[] holePaths = new Path[6];

    private Path poly(double... pts) {
        Path p = new Path();
        p.moveTo(sx(pts[0]), sy(pts[1]));
        for (int i = 2; i < pts.length; i += 2) p.lineTo(sx(pts[i]), sy(pts[i + 1]));
        p.close();
        return p;
    }

    /** Hole plus the throat between the cushion jaws, used to draw and to clip falling balls. */
    private Path holePath(int k) {
        if (holePaths[k] != null) return holePaths[k];
        double hx = HOLE[k][0], hy = HOLE[k][1];
        Path p;
        if (k == 1 || k == 4) {
            double s = k == 1 ? 1 : -1, y0 = k == 1 ? 0 : H;
            p = poly(W / 2 - JAW_S, y0, W / 2 - JAW_S + 6, y0 - s * CUSH,
                    W / 2 + JAW_S - 6, y0 - s * CUSH, W / 2 + JAW_S, y0);
        } else {
            double cx = hx < W / 2 ? 0 : W, cy = hy < H / 2 ? 0 : H;
            double ix = cx == 0 ? 1 : -1, iy = cy == 0 ? 1 : -1;
            p = poly(cx + ix * JAW_C, cy, cx + ix * (JAW_C - CUSH), cy - iy * CUSH,
                    cx - ix * CUSH, cy + iy * (JAW_C - CUSH), cx, cy + iy * JAW_C);
        }
        Path circle = new Path();
        circle.addCircle(sx(hx), sy(hy), (float) (HOLE_R[k] * sc), Path.Direction.CW);
        p.op(circle, Path.Op.UNION);
        holePaths[k] = p;
        return p;
    }

    private void drawTable(Canvas c) {
        if (tableBmp == null && vw > 0 && vh > 0) {
            tableBmp = Bitmap.createBitmap(vw, vh, Bitmap.Config.ARGB_8888);
            drawTableStatic(new Canvas(tableBmp));
        }
        if (tableBmp != null) c.drawBitmap(tableBmp, 0, 0, null);

        boolean showCall = game.winner < 0 && phase != MOVING && game.targetIsEight(game.current)
                && (phase == IDLE || phase == AI_ANIM) && !game.breakShot;
        if (showCall) {
            int p = game.current == 0 ? currentCall() : (aiShot != null ? aiShot.called : -1);
            if (p >= 0) {
                stroke.setColor(0xFFFFD54F);
                stroke.setStrokeWidth(3 * dp);
                c.drawCircle(sx(HOLE[p][0]), sy(HOLE[p][1]), (float) (HOLE_R[p] * sc * 1.12), stroke);
            }
        }
    }

    private void drawTableStatic(Canvas c) {
        // Wooden rail
        float railR = (float) (RAIL * sc * 0.55);
        fill.setShader(new LinearGradient(0, tableTop, 0, tableBottom,
                new int[]{0xFF8A5530, 0xFF6B3E1E, 0xFF4E2B13}, null, Shader.TileMode.CLAMP));
        c.drawRoundRect(tableLeft, tableTop, tableRight, tableBottom, railR, railR, fill);
        fill.setShader(null);
        stroke.setColor(0x40000000);
        stroke.setStrokeWidth(2 * dp);
        c.drawRoundRect(tableLeft + dp, tableTop + dp, tableRight - dp, tableBottom - dp, railR, railR, stroke);

        // Pocket holes, darker towards the bottom to look deep
        for (int k = 0; k < 6; k++) {
            float hx = sx(HOLE[k][0]), hy = sy(HOLE[k][1]), hr = (float) (HOLE_R[k] * sc);
            fill.setShader(new RadialGradient(hx, hy, hr * 1.15f,
                    new int[]{0xFF000000, 0xFF060606, 0xFF2A2A2A},
                    new float[]{0f, 0.62f, 1f}, Shader.TileMode.CLAMP));
            c.drawPath(holePath(k), fill);
            fill.setShader(null);
            stroke.setColor(0xFF1A1208);
            stroke.setStrokeWidth((float) (6 * sc));
            c.drawCircle(hx, hy, hr, stroke);
        }

        // Felt, with the corners cut off at the pocket mouths
        Path felt = poly(JAW_C, 0, W - JAW_C, 0, W, JAW_C, W, H - JAW_C,
                W - JAW_C, H, JAW_C, H, 0, H - JAW_C, 0, JAW_C);
        fill.setShader(new RadialGradient(sx(W / 2), sy(H / 2), (float) (W * sc * 0.6),
                0xFF23874F, 0xFF176538, Shader.TileMode.CLAMP));
        c.drawPath(felt, fill);
        fill.setShader(null);

        // Cushions, angled into each pocket
        double t = CUSH, mc = JAW_C, ms = JAW_S;
        Path[] cushions = {
                poly(mc, 0, W / 2 - ms, 0, W / 2 - ms + 6, -t, mc - t, -t),
                poly(W / 2 + ms, 0, W - mc, 0, W - mc + t, -t, W / 2 + ms - 6, -t),
                poly(mc, H, W / 2 - ms, H, W / 2 - ms + 6, H + t, mc - t, H + t),
                poly(W / 2 + ms, H, W - mc, H, W - mc + t, H + t, W / 2 + ms - 6, H + t),
                poly(0, mc, 0, H - mc, -t, H - mc + t, -t, mc - t),
                poly(W, mc, W, H - mc, W + t, H - mc + t, W + t, mc - t),
        };
        fill.setColor(0xFF125A33);
        for (Path p : cushions) c.drawPath(p, fill);
        stroke.setColor(0xFF2E9E5E);
        stroke.setStrokeWidth(1.2f * dp);
        c.drawLine(sx(mc), sy(0), sx(W / 2 - ms), sy(0), stroke);
        c.drawLine(sx(W / 2 + ms), sy(0), sx(W - mc), sy(0), stroke);
        c.drawLine(sx(mc), sy(H), sx(W / 2 - ms), sy(H), stroke);
        c.drawLine(sx(W / 2 + ms), sy(H), sx(W - mc), sy(H), stroke);
        c.drawLine(sx(0), sy(mc), sx(0), sy(H - mc), stroke);
        c.drawLine(sx(W), sy(mc), sx(W), sy(H - mc), stroke);

        // Diamonds
        fill.setColor(0xFFE8DCC0);
        float dr = 2.2f * dp;
        double dm = (RAIL + CUSH) / 2;
        for (int i = 1; i < 8; i++) {
            if (i == 4) continue;
            c.drawCircle(sx(W * i / 8), sy(-dm), dr, fill);
            c.drawCircle(sx(W * i / 8), sy(H + dm), dr, fill);
        }
        for (int i = 1; i < 4; i++) {
            c.drawCircle(sx(-dm), sy(H * i / 4), dr, fill);
            c.drawCircle(sx(W + dm), sy(H * i / 4), dr, fill);
        }

        // Head string and foot spot
        stroke.setColor(0x33FFFFFF);
        stroke.setStrokeWidth(1 * dp);
        c.drawLine(sx(HEAD_X), sy(0), sx(HEAD_X), sy(H), stroke);
        fill.setColor(0x55FFFFFF);
        c.drawCircle(sx(Table.FOOT_X), sy(H / 2), 2 * dp, fill);
    }

    /** Balls that just dropped slide into the hole and shrink, clipped to the pocket. */
    private void drawDropping(Canvas c) {
        long now = System.nanoTime();
        float r = (float) (R * sc);
        for (int i = 0; i < World.N; i++) {
            if (dropAt[i] == 0) continue;
            double t = (now - dropAt[i]) / 0.35e9;
            if (t >= 1) { dropAt[i] = 0; continue; }
            int k = dropPocket[i];
            double e = t * t;
            float bx = sx(dropX[i] + (HOLE[k][0] - dropX[i]) * e);
            float by = sy(dropY[i] + (HOLE[k][1] - dropY[i]) * e);
            c.save();
            c.clipPath(holePath(k));
            float s = (float) (1 - 0.4 * t);
            c.scale(s, s, bx, by);
            balls.draw(c, i, bx, by, text, (int) (255 * (1 - 0.6 * t)));
            c.restore();
        }
    }

    private void trackDrops() {
        World w = game.w;
        for (int i = 0; i < World.N; i++) {
            if (prevOn[i] && !w.on[i]) {
                int k = 0;
                for (int j = 0; j < w.pocketCount; j++) if (w.pocketOrder[j] == i) k = w.pocketWhere[j];
                dropAt[i] = System.nanoTime();
                dropX[i] = w.x[i];
                dropY[i] = w.y[i];
                dropPocket[i] = k;
            }
            prevOn[i] = w.on[i];
        }
    }

    private void drawBalls(Canvas c) {
        float r = (float) (R * sc);
        fill.setShader(null);
        fill.setColor(0x55000000);
        for (int i = 0; i < World.N; i++) {
            if (!game.w.on[i]) continue;
            c.drawCircle(sx(game.w.x[i]) + r * 0.15f, sy(game.w.y[i]) + r * 0.22f, r, fill);
        }
        for (int i = World.N - 1; i >= 0; i--) {
            if (!game.w.on[i]) continue;
            balls.draw(c, i, sx(game.w.x[i]), sy(game.w.y[i]), text, 255);
        }
        if (game.ballInHand && game.current == 0 && phase == IDLE) {
            float pulse = 0.8f;
            dash.setColor(placeValid ? 0xFFFFFFFF : 0xFFFF5252);
            dash.setAlpha((int) (120 + 120 * pulse));
            dash.setStrokeWidth(2 * dp);
            dash.setPathEffect(new DashPathEffect(new float[]{6 * dp, 4 * dp}, 0));
            c.drawCircle(sx(game.w.x[0]), sy(game.w.y[0]), r * 2.2f, dash);
            dash.setPathEffect(null);
        }
    }

    private void drawBall(Canvas c, int id, float cx, float cy, float r, boolean shadow) {
        fill.setShader(null);
        if (shadow) {
            fill.setColor(0x55000000);
            c.drawCircle(cx + r * 0.15f, cy + r * 0.22f, r, fill);
        }
        int col = BALL_COLORS[id <= 8 ? id : id - 8];
        if (id >= 9) {
            fill.setColor(BALL_COLORS[0]);
            c.drawCircle(cx, cy, r, fill);
            c.save();
            path.reset();
            path.addCircle(cx, cy, r, Path.Direction.CW);
            c.clipPath(path);
            fill.setColor(col);
            c.drawRect(cx - r, cy - r * 0.55f, cx + r, cy + r * 0.55f, fill);
            c.restore();
        } else {
            fill.setColor(col);
            c.drawCircle(cx, cy, r, fill);
        }
        if (id > 0 && r >= 5 * dp) {
            fill.setColor(0xFFF8F6EE);
            c.drawCircle(cx, cy, r * 0.5f, fill);
            text.setColor(0xFF111111);
            text.setTextSize(r * 0.62f);
            c.drawText(String.valueOf(id), cx, cy + r * 0.22f, text);
        }
        fill.setShader(new RadialGradient(cx - r * 0.35f, cy - r * 0.4f, r * 1.3f,
                0x66FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, r, fill);
        fill.setShader(new RadialGradient(cx, cy, r, 0x00000000, 0x44000000, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, r, fill);
        fill.setShader(null);
    }

    private boolean guidesVisible() {
        if (game.winner >= 0 || !game.w.on[0]) return false;
        if (phase == IDLE && game.current == 0 && touchMode != T_PLACE) return true;
        return phase == AI_ANIM;
    }

    private void drawGuides(Canvas c) {
        if (!guidesVisible()) return;
        drawPrediction(c);
        World.Aim a = game.w.predict(aim);
        float r = (float) (R * sc);
        float x0 = sx(game.w.x[0]), y0 = sy(game.w.y[0]);
        float gx = sx(a.gx), gy = sy(a.gy);
        stroke.setColor(0xDDFFFFFF);
        stroke.setStrokeWidth(1.6f * dp);
        c.drawLine(x0, y0, gx, gy, stroke);
        c.drawCircle(gx, gy, r, stroke);
        if (a.hit < 0) return;
        boolean legal = game.isLegalTarget(game.current, a.hit);
        if (!legal) {
            stroke.setColor(0xFFFF5252);
            stroke.setStrokeWidth(2.5f * dp);
            float k = r * 0.6f;
            c.drawLine(gx - k, gy - k, gx + k, gy + k, stroke);
            c.drawLine(gx - k, gy + k, gx + k, gy - k, stroke);
            c.drawCircle(gx, gy, r, stroke);
            return;
        }
        float bx = sx(game.w.x[a.hit]), by = sy(game.w.y[a.hit]);
        double objLen = (120 + 380 * a.cut) * sc;
        stroke.setColor(0xFFFFFFFF);
        stroke.setStrokeWidth(2 * dp);
        c.drawLine(bx, by, bx + (float) (a.ox * objLen), by + (float) (a.oy * objLen), stroke);
        double cueLen = (60 + 220 * (1 - a.cut)) * sc;
        stroke.setColor(0x99FFFFFF);
        stroke.setStrokeWidth(1.4f * dp);
        c.drawLine(gx, gy, gx + (float) (a.cx * cueLen), gy + (float) (a.cy * cueLen), stroke);
    }

    private void drawCue(Canvas c) {
        boolean show = game.winner < 0 && game.w.on[0]
                && ((phase == IDLE && game.current == 0 && touchMode != T_PLACE) || phase == AI_ANIM);
        if (!show) return;
        double dx = Math.cos(aim), dy = Math.sin(aim);
        double start = R + 10 + power * 260;
        double len = 1450;
        double bx = game.w.x[0], by = game.w.y[0];
        double tipX = bx - dx * start, tipY = by - dy * start;
        double endX = bx - dx * (start + len), endY = by - dy * (start + len);
        double nx = -dy, ny = dx;
        double wTip = 6.5, wEnd = 15;

        path.reset();
        path.moveTo(sx(tipX + nx * wTip), sy(tipY + ny * wTip));
        path.lineTo(sx(endX + nx * wEnd), sy(endY + ny * wEnd));
        path.lineTo(sx(endX - nx * wEnd), sy(endY - ny * wEnd));
        path.lineTo(sx(tipX - nx * wTip), sy(tipY - ny * wTip));
        path.close();
        fill.setShader(new LinearGradient(sx(tipX), sy(tipY), sx(endX), sy(endY),
                new int[]{0xFFF3E2C0, 0xFFE0B97A, 0xFF8A4F22, 0xFF2B1A10},
                new float[]{0f, 0.55f, 0.72f, 1f}, Shader.TileMode.CLAMP));
        c.drawPath(path, fill);
        fill.setShader(null);
        // Ferrule and tip
        fill.setColor(0xFFF8F8F8);
        double fx = bx - dx * (start + 22), fy = by - dy * (start + 22);
        stroke.setColor(0xFFF8F8F8);
        stroke.setStrokeWidth((float) (2 * wTip * sc));
        c.drawLine(sx(tipX), sy(tipY), sx(fx), sy(fy), stroke);
        stroke.setColor(0xFF3A6FB0);
        double t2x = bx - dx * (start + 7), t2y = by - dy * (start + 7);
        c.drawLine(sx(tipX), sy(tipY), sx(t2x), sy(t2y), stroke);
    }

    private void drawHud(Canvas c) {
        button(c, menuBtn, "菜单", 0xFF2A2F3A, 0xFF444B5A);
        float pw = vw * 0.32f;
        float lx = vw * 0.5f - pw - vw * 0.06f, rx = vw * 0.5f + vw * 0.06f;
        cheatBtn.set(vw * 0.5f - vw * 0.05f, hud * 0.18f, vw * 0.5f + vw * 0.05f, hud * 0.82f);
        boolean anyCheat = cheatTraj || cheatPocket || cheatAi || cheatAuto;
        button(c, cheatBtn, "作弊", anyCheat ? 0xFF6A3A12 : 0xFF2A2F3A, anyCheat ? 0xFFFFB74D : 0xFF444B5A);
        playerPanel(c, 0, lx, pw, "你");
        playerPanel(c, 1, rx, pw, "AI · " + AI.LEVEL_NAMES[level - 1]);
    }

    private void playerPanel(Canvas c, int p, float x, float w, String name) {
        RectF r = new RectF(x, hud * 0.12f, x + w, hud * 0.88f);
        boolean active = game.current == p && game.winner < 0;
        fill.setColor(active ? 0xFF243A2E : 0xFF20242C);
        float rad = r.height() * 0.3f;
        c.drawRoundRect(r, rad, rad, fill);
        if (active) {
            stroke.setColor(0xFF6FE39B);
            stroke.setStrokeWidth(2 * dp);
            c.drawRoundRect(r, rad, rad, stroke);
        }
        text.setTextAlign(Paint.Align.LEFT);
        text.setColor(Color.WHITE);
        text.setTextSize(r.height() * 0.38f);
        float tx = r.left + r.height() * 0.4f;
        c.drawText(name, tx, r.centerY() + text.getTextSize() * 0.35f, text);
        float nameW = text.measureText(name);
        text.setTextAlign(Paint.Align.CENTER);

        float mr = r.height() * 0.22f;
        float bx = tx + nameW + mr * 2.2f;
        float by = r.centerY();
        int g = game.group[p];
        if (game.targetIsEight(p) && g != 0) {
            drawBall(c, 8, bx, by, mr, false);
        } else if (g == 0) {
            text.setColor(0xFF8A93A6);
            text.setTextSize(r.height() * 0.3f);
            text.setTextAlign(Paint.Align.LEFT);
            c.drawText(game.breakShot ? "等待开球" : "未分组", bx - mr, by + text.getTextSize() * 0.35f, text);
            text.setTextAlign(Paint.Align.CENTER);
        } else {
            for (int id = 1; id < World.N; id++) {
                if (id == 8 || Table.groupOf(id) != g || !game.w.on[id]) continue;
                if (bx + mr > r.right - mr * 0.5f) break;
                drawBall(c, id, bx, by, mr, false);
                bx += mr * 2.3f;
            }
        }
        if (game.current == p && phase == AI_THINK) {
            text.setColor(0xFFFFD54F);
            text.setTextSize(r.height() * 0.3f);
            text.setTextAlign(Paint.Align.RIGHT);
            c.drawText("思考中…", r.right - r.height() * 0.3f, r.centerY() + text.getTextSize() * 0.35f, text);
            text.setTextAlign(Paint.Align.CENTER);
        }
    }

    private void drawControls(Canvas c) {
        boolean myTurn = phase == IDLE && game.current == 0;
        int alpha = myTurn ? 255 : 90;

        // Power bar
        fill.setColor(0xFF20242C);
        float rad = powerBar.width() * 0.3f;
        c.drawRoundRect(powerBar, rad, rad, fill);
        float shown = (float) power;
        if (shown > 0) {
            RectF f = new RectF(powerBar.left, powerBar.top, powerBar.right,
                    powerBar.top + powerBar.height() * shown);
            fill.setShader(new LinearGradient(0, powerBar.top, 0, powerBar.bottom,
                    new int[]{0xFF4CD07D, 0xFFF2C200, 0xFFE53935}, null, Shader.TileMode.CLAMP));
            c.drawRoundRect(f, rad, rad, fill);
            fill.setShader(null);
        }
        stroke.setColor(0xFF444B5A);
        stroke.setAlpha(alpha);
        stroke.setStrokeWidth(2 * dp);
        c.drawRoundRect(powerBar, rad, rad, stroke);
        stroke.setAlpha(255);
        if (cheatTraj && myTurn) {
            double shownPw = suggestPower > 0 ? suggestPower : 1.0;
            float ty = powerBar.top + powerBar.height() * (float) shownPw;
            stroke.setColor(0xFFFFD54F);
            stroke.setStrokeWidth(3 * dp);
            c.drawLine(powerBar.left - 6 * dp, ty, powerBar.right + 6 * dp, ty, stroke);
            text.setColor(0xFFFFD54F);
            text.setTextSize(Math.min(powerBar.width() * 0.38f, 13 * dp));
            c.drawText((suggestPower > 0 ? "建议 " : "预测 ") + Math.round(shownPw * 100) + "%",
                    powerBar.centerX(), ty - 6 * dp, text);
        }
        text.setColor(Color.WHITE);
        text.setAlpha(alpha);
        text.setTextSize(Math.min(powerBar.width() * 0.42f, 15 * dp));
        c.drawText("力度", powerBar.centerX(), powerBar.top - 8 * dp, text);
        c.drawText("↓", powerBar.centerX(), powerBar.bottom + text.getTextSize() + 6 * dp, text);

        // Fine aim wheel
        fill.setColor(0xFF20242C);
        c.drawRoundRect(fineBar, rad, rad, fill);
        c.save();
        c.clipRect(fineBar);
        stroke.setColor(0xFF5A6273);
        stroke.setAlpha(alpha);
        stroke.setStrokeWidth(1.5f * dp);
        float spacing = 9 * dp;
        float off = ((fineOffset % spacing) + spacing) % spacing;
        for (float y = fineBar.top - spacing + off; y < fineBar.bottom + spacing; y += spacing) {
            c.drawLine(fineBar.left + fineBar.width() * 0.2f, y, fineBar.right - fineBar.width() * 0.2f, y, stroke);
        }
        c.restore();
        stroke.setColor(0xFF444B5A);
        stroke.setStrokeWidth(2 * dp);
        c.drawRoundRect(fineBar, rad, rad, stroke);
        stroke.setAlpha(255);
        c.drawText("微调", fineBar.centerX(), fineBar.top - 8 * dp, text);
        text.setAlpha(255);

        // Cue-ball hit point
        double sxv = spinX, syv = spinY;
        if (phase == AI_ANIM && aiShot != null) { sxv = aiShot.spinX; syv = aiShot.spinY; }
        drawSpinBall(c, spinCx, spinCy, spinR, sxv, syv);
        if (myTurn && (spinX != 0 || spinY != 0)) {
            stroke.setColor(0xFFFFD54F);
            stroke.setStrokeWidth(2 * dp);
            c.drawCircle(spinCx, spinCy, spinR + 3 * dp, stroke);
        }
    }

    private void drawSpinBall(Canvas c, float cx, float cy, float r, double sxv, double syv) {
        fill.setShader(new RadialGradient(cx - r * 0.3f, cy - r * 0.35f, r * 1.4f,
                0xFFFFFFFF, 0xFFB8B4AA, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, r, fill);
        fill.setShader(null);
        stroke.setColor(0x33000000);
        stroke.setStrokeWidth(Math.max(1, r * 0.02f));
        c.drawLine(cx - r, cy, cx + r, cy, stroke);
        c.drawLine(cx, cy - r, cx, cy + r, stroke);
        fill.setColor(0xFFD32020);
        c.drawCircle(cx + (float) (sxv * r * 0.8), cy - (float) (syv * r * 0.8), r * 0.16f, fill);
    }

    private void drawSpinPicker(Canvas c) {
        fill.setColor(0xB0000000);
        c.drawRect(0, 0, vw, vh, fill);
        float r = vh * 0.27f, cx = vw / 2f, cy = vh * 0.46f;
        text.setColor(Color.WHITE);
        text.setTextSize(vh * 0.045f);
        c.drawText("拖动红点选择击球点", cx, cy - r - vh * 0.05f, text);
        drawSpinBall(c, cx, cy, r, spinX, spinY);
        text.setTextSize(vh * 0.032f);
        text.setColor(0xFFCCCCCC);
        c.drawText("高杆（跟进）", cx, cy - r * 0.55f, text);
        c.drawText("低杆（拉回）", cx, cy + r * 0.62f, text);
        c.drawText("左塞", cx - r * 0.62f, cy - r * 0.08f, text);
        c.drawText("右塞", cx + r * 0.62f, cy - r * 0.08f, text);
        float bw = vw * 0.13f, bh = vh * 0.1f, gap = vw * 0.015f, by = cy + r + vh * 0.04f;
        spinResetBtn.set(cx - bw - gap, by, cx - gap, by + bh);
        spinOkBtn.set(cx + gap, by, cx + gap + bw, by + bh);
        button(c, spinResetBtn, "复位", 0xFF2A2F3A, 0xFF444B5A);
        button(c, spinOkBtn, "确定", 0xFF2E7D4F, 0xFF6FE39B);
    }

    private boolean spinTouch(MotionEvent e) {
        float x = e.getX(), y = e.getY();
        int act = e.getActionMasked();
        float r = vh * 0.27f, cx = vw / 2f, cy = vh * 0.46f;
        float dx = x - cx, dy = y - cy;
        boolean inBall = dx * dx + dy * dy < (r * 1.15f) * (r * 1.15f);
        if (touchMode == T_SPIN_OPENING) {
            // The finger that opened the picker: ignore it until it lifts.
            if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) touchMode = T_NONE;
            return true;
        }
        switch (act) {
            case MotionEvent.ACTION_DOWN:
                touchMode = inBall ? T_SPIN : T_SPIN_TAP;
                if (inBall) setSpinFrom(dx, dy, r);
                break;
            case MotionEvent.ACTION_MOVE:
                if (touchMode == T_SPIN) setSpinFrom(dx, dy, r);
                break;
            case MotionEvent.ACTION_UP:
                if (touchMode == T_SPIN_TAP) {
                    if (spinResetBtn.contains(x, y)) { spinX = spinY = 0; }
                    else if (spinOkBtn.contains(x, y) || !inBall) spinOpen = false;
                }
                touchMode = T_NONE;
                break;
            case MotionEvent.ACTION_CANCEL:
                touchMode = T_NONE;
                break;
        }
        return true;
    }

    private void setSpinFrom(float dx, float dy, float r) {
        double nx = dx / (r * 0.8), ny = dy / (r * 0.8);
        double d = Math.sqrt(nx * nx + ny * ny);
        if (d > 1) { nx /= d; ny /= d; }
        spinX = nx;
        spinY = -ny;
    }

    private void drawBanner(Canvas c) {
        String msg = game.message;
        if (!msg.equals(shownMessage)) {
            shownMessage = msg;
            messageAt = System.nanoTime();
        }
        String hint = null;
        if (phase == IDLE && game.current == 0 && game.winner < 0) {
            if (game.ballInHand) hint = game.kitchen ? "自由球：在开球线左侧拖动母球摆放" : "自由球：拖动母球摆放到任意位置";
            else if (game.targetIsEight(0)) hint = "打 8 号球：点袋口可以指定袋口（黄圈）";
        }
        double age = (System.nanoTime() - messageAt) / 1e9;
        String show = null;
        int alpha = 0;
        if (!msg.isEmpty() && age < 3.5 && phase != OVER) {
            show = msg;
            alpha = age > 3 ? (int) (255 * (3.5 - age) / 0.5) : 255;
        } else if (hint != null) {
            show = hint;
            alpha = 220;
        }
        if (show == null) return;
        text.setTextSize(vh * 0.042f);
        float tw = text.measureText(show);
        float cx = (sx(0) + sx(W)) / 2, cy = sy(0) + vh * 0.07f;
        RectF r = new RectF(cx - tw / 2 - 16 * dp, cy - vh * 0.04f, cx + tw / 2 + 16 * dp, cy + vh * 0.035f);
        fill.setColor(0xCC000000);
        fill.setAlpha(alpha * 0xCC / 255);
        c.drawRoundRect(r, r.height() / 2, r.height() / 2, fill);
        text.setColor(Color.WHITE);
        text.setAlpha(alpha);
        c.drawText(show, cx, cy + text.getTextSize() * 0.3f, text);
        text.setAlpha(255);
    }

    private void drawOver(Canvas c) {
        fill.setColor(0xAA000000);
        c.drawRect(0, 0, vw, vh, fill);
        text.setColor(game.winner == 0 ? 0xFF6FE39B : 0xFFFF8A80);
        text.setTextSize(vh * 0.12f);
        c.drawText(game.winner == 0 ? "你赢了！" : "AI 获胜", vw / 2f, vh * 0.38f, text);
        text.setColor(Color.WHITE);
        text.setTextSize(vh * 0.045f);
        c.drawText(game.message, vw / 2f, vh * 0.5f, text);
        float bw = vw * 0.2f, bh = vh * 0.12f, gap = vw * 0.02f, y = vh * 0.62f;
        againBtn.set(vw / 2f - bw - gap, y, vw / 2f - gap, y + bh);
        overMenuBtn.set(vw / 2f + gap, y, vw / 2f + gap + bw, y + bh);
        button(c, againBtn, "再来一局", 0xFF2E7D4F, 0xFF6FE39B);
        button(c, overMenuBtn, "返回菜单", 0xFF2A2F3A, 0xFF444B5A);
    }

    // ---------------------------------------------------------------- cheats

    private void drawPrediction(Canvas c) {
        boolean ai = phase == AI_ANIM;
        if (!cheatTraj && !cheatPocket) return;
        if (ai && game.current == 1 && !cheatAi) return;
        double pw, sxv, syv;
        if (ai) {
            if (aiShot == null) return;
            pw = aiShot.power; sxv = aiShot.spinX; syv = aiShot.spinY;
        } else {
            pw = touchMode == T_POWER && power > 0.03 ? power : (suggestPower > 0 ? suggestPower : 1.0);
            sxv = spinX; syv = spinY;
        }
        pred.update(game.w, version, aim, pw, sxv, syv);

        if (cheatTraj) {
            for (int i = World.N - 1; i >= 0; i--) {
                int n = pred.len[i];
                if (!pred.moved[i] || n < 2) continue;
                int col = i == 0 ? 0xFFFFFFFF : (0xFF000000 | BALL_COLORS[i <= 8 ? i : i - 8]);
                if (i == 8) col = 0xFF9E9E9E;
                path.reset();
                path.moveTo(sx(pred.px[i][0]), sy(pred.py[i][0]));
                for (int k = 1; k < n; k++) path.lineTo(sx(pred.px[i][k]), sy(pred.py[i][k]));
                dash.setColor(0xFF000000);
                dash.setAlpha(110);
                dash.setStrokeWidth(4.5f * dp);
                dash.setPathEffect(null);
                c.drawPath(path, dash);
                dash.setColor(col);
                dash.setAlpha(235);
                dash.setStrokeWidth(2.2f * dp);
                dash.setPathEffect(i >= 9 ? new DashPathEffect(new float[]{9 * dp, 5 * dp}, 0) : null);
                c.drawPath(path, dash);
                dash.setPathEffect(null);
                if (pred.pocket[i] < 0) {
                    float ex = sx(pred.px[i][n - 1]), ey = sy(pred.py[i][n - 1]);
                    stroke.setColor(col);
                    stroke.setStrokeWidth(1.5f * dp);
                    c.drawCircle(ex, ey, (float) (R * sc), stroke);
                }
            }
        }

        if (cheatPocket) {
            StringBuilder sb = new StringBuilder();
            for (int i = 1; i < World.N; i++) {
                if (pred.pocket[i] < 0) continue;
                stroke.setColor(0xFF69F0AE);
                stroke.setStrokeWidth(3 * dp);
                c.drawCircle(sx(game.w.x[i]), sy(game.w.y[i]), (float) (R * sc * 1.35), stroke);
                int k = pred.pocket[i];
                c.drawCircle(sx(HOLE[k][0]), sy(HOLE[k][1]), (float) (HOLE_R[k] * sc * 0.7), stroke);
                sb.append(sb.length() == 0 ? "" : "、").append(i).append(" 号");
            }
            boolean scratch = pred.pocket[0] >= 0;
            if (scratch) {
                stroke.setColor(0xFFFF5252);
                stroke.setStrokeWidth(3 * dp);
                c.drawCircle(sx(game.w.x[0]), sy(game.w.y[0]), (float) (R * sc * 1.35), stroke);
            }
            String msg = scratch ? "⚠ 母球会落袋" + (sb.length() > 0 ? "（进 " + sb + "）" : "")
                    : sb.length() > 0 ? "预测进袋：" + sb : "预测：没有球进袋";
            text.setTextSize(vh * 0.036f);
            float tw = text.measureText(msg);
            float cx = (sx(0) + sx(W)) / 2, cy = sy(H) - vh * 0.05f;
            RectF r = new RectF(cx - tw / 2 - 12 * dp, cy - vh * 0.035f, cx + tw / 2 + 12 * dp, cy + vh * 0.03f);
            fill.setShader(null);
            fill.setColor(0xB0000000);
            c.drawRoundRect(r, r.height() / 2, r.height() / 2, fill);
            text.setColor(scratch ? 0xFFFF8A80 : sb.length() > 0 ? 0xFF69F0AE : 0xFFDDDDDD);
            c.drawText(msg, cx, cy + text.getTextSize() * 0.3f, text);
        }
    }

    private void drawCheatMenu(Canvas c) {
        fill.setShader(null);
        fill.setColor(0xB0000000);
        c.drawRect(0, 0, vw, vh, fill);
        float pw = vw * 0.46f, rh = vh * 0.1f, gap = vh * 0.018f;
        float top = vh * 0.06f, left = vw / 2f - pw / 2;
        RectF panel = new RectF(left - 20 * dp, top - 10 * dp, left + pw + 20 * dp, top + vh * 0.9f);
        fill.setColor(0xFF1E222A);
        c.drawRoundRect(panel, 16 * dp, 16 * dp, fill);
        text.setColor(0xFFFFB74D);
        text.setTextSize(vh * 0.055f);
        c.drawText("作弊菜单", vw / 2f, top + vh * 0.06f, text);

        String[] labels = {"全体球预测线", "进袋提示", "显示 AI 的预测线", "自动打（每杆最多进球）"};
        boolean[] on = {cheatTraj, cheatPocket, cheatAi, cheatAuto};
        float y = top + vh * 0.09f;
        for (int i = 0; i < 4; i++) {
            RectF r = cheatRows[i];
            r.set(left, y, left + pw, y + rh);
            fill.setColor(0xFF2A2F3A);
            c.drawRoundRect(r, rh * 0.25f, rh * 0.25f, fill);
            text.setTextAlign(Paint.Align.LEFT);
            text.setColor(Color.WHITE);
            text.setTextSize(rh * 0.36f);
            c.drawText(labels[i], r.left + rh * 0.35f, r.centerY() + text.getTextSize() * 0.35f, text);
            text.setTextAlign(Paint.Align.CENTER);
            float sw = rh * 1.1f, sh = rh * 0.5f;
            RectF t = new RectF(r.right - rh * 0.3f - sw, r.centerY() - sh / 2, r.right - rh * 0.3f, r.centerY() + sh / 2);
            fill.setColor(on[i] ? 0xFF2E9E5E : 0xFF4A505E);
            c.drawRoundRect(t, sh / 2, sh / 2, fill);
            fill.setColor(Color.WHITE);
            c.drawCircle(on[i] ? t.right - sh / 2 : t.left + sh / 2, t.centerY(), sh * 0.4f, fill);
            y += rh + gap;
        }
        boolean myTurn = phase == IDLE && game.current == 0 && game.winner < 0;
        RectF ab = cheatRows[4];
        ab.set(left, y, left + pw, y + rh);
        button(c, ab, autoAiming ? "计算中…" : "自动瞄准（最多进球，自己出杆）",
                myTurn ? 0xFF6A3A12 : 0xFF2A2F3A, myTurn ? 0xFFFFB74D : 0xFF3A3F4A);
        y += rh + gap;
        cheatClose.set(vw / 2f - vw * 0.08f, y, vw / 2f + vw * 0.08f, y + rh * 0.9f);
        button(c, cheatClose, "关闭", 0xFF2E7D4F, 0xFF6FE39B);
    }

    private boolean cheatTouch(MotionEvent e) {
        if (e.getActionMasked() != MotionEvent.ACTION_UP) return true;
        float x = e.getX(), y = e.getY();
        if (cheatRows[0].contains(x, y)) cheatTraj = !cheatTraj;
        else if (cheatRows[1].contains(x, y)) cheatPocket = !cheatPocket;
        else if (cheatRows[2].contains(x, y)) cheatAi = !cheatAi;
        else if (cheatRows[3].contains(x, y)) {
            cheatAuto = !cheatAuto;
            if (cheatAuto && phase == IDLE && game.current == 0 && game.winner < 0) {
                cheatOpen = false;
                startAuto();
            }
        }
        else if (cheatRows[4].contains(x, y)) { autoAim(); return true; }
        else if (cheatClose.contains(x, y)) cheatOpen = false;
        prefs.edit().putBoolean("cheatTraj", cheatTraj).putBoolean("cheatPocket", cheatPocket)
                .putBoolean("cheatAi", cheatAi).putBoolean("cheatAuto", cheatAuto).apply();
        return true;
    }

    /** Lets the master-level AI pick the best shot for you and sets it up. */
    private void autoAim() {
        if (autoAiming || phase != IDLE || game.current != 0 || game.winner >= 0) return;
        autoAiming = true;
        final Game snapshot = game.copy();
        final long seed = rnd.nextLong();
        final int myGen = gen;
        new Thread(() -> {
            AI.Shot s = new Optimizer(new Random(seed)).best(snapshot);
            post(() -> {
                autoAiming = false;
                if (myGen != gen || phase != IDLE || game.current != 0) { invalidate(); return; }
                if (s.cx >= 0 && game.ballInHand && game.validCuePlacement(s.cx, s.cy)) {
                    game.w.x[0] = s.cx;
                    game.w.y[0] = s.cy;
                }
                aim = s.angle;
                suggestPower = s.power;
                spinX = s.spinX;
                spinY = s.spinY;
                if (s.called >= 0) {
                    calledPocket = s.called;
                    calledManual = true;
                }
                cheatTraj = true;
                prefs.edit().putBoolean("cheatTraj", true).apply();
                cheatOpen = false;
                game.message = "已自动瞄准：把力度拉到黄线 " + Math.round(s.power * 100) + "% 出杆";
                invalidate();
            });
        }).start();
        invalidate();
    }

    // ---------------------------------------------------------------- input

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        boolean r = handleTouch(e);
        invalidate();
        return r;
    }

    private boolean handleTouch(MotionEvent e) {
        float x = e.getX(), y = e.getY();
        int act = e.getActionMasked();

        if (screen == MENU) {
            if (act == MotionEvent.ACTION_UP) {
                for (int i = 0; i < 5; i++) {
                    if (levelBtns[i].contains(x, y)) {
                        level = i + 1;
                        prefs.edit().putInt("level", level).apply();
                    }
                }
                if (continueBtn.contains(x, y) && gameInProgress()) {
                    screen = PLAY;
                    lastNs = 0;
                } else if (startBtn.contains(x, y)) {
                    breaker = 0;
                    newGame();
                }
                invalidate();
            }
            return true;
        }

        if (phase == OVER) {
            if (act == MotionEvent.ACTION_UP) {
                if (againBtn.contains(x, y)) {
                    breaker = 1 - breaker;
                    newGame();
                } else if (overMenuBtn.contains(x, y)) {
                    screen = MENU;
                }
            }
            return true;
        }

        if (cheatOpen) return cheatTouch(e);
        if (act == MotionEvent.ACTION_DOWN && menuBtn.contains(x, y)) {
            touchMode = T_NONE;
            screen = MENU;
            return true;
        }
        if (act == MotionEvent.ACTION_DOWN && cheatBtn.contains(x, y)) {
            touchMode = T_NONE;
            spinOpen = false;
            cheatOpen = true;
            return true;
        }

        boolean myTurn = phase == IDLE && game.current == 0 && game.winner < 0;
        if (!myTurn) {
            touchMode = T_NONE;
            spinOpen = false;
            return true;
        }
        if (spinOpen) return spinTouch(e);
        if (act == MotionEvent.ACTION_DOWN) {
            float ddx = x - spinCx, ddy = y - spinCy;
            if (ddx * ddx + ddy * ddy < (spinR * 1.3f) * (spinR * 1.3f)) {
                spinOpen = true;
                touchMode = T_SPIN_OPENING;
                return true;
            }
        }

        switch (act) {
            case MotionEvent.ACTION_DOWN: {
                if (x < tableLeft) {
                    touchMode = T_POWER;
                    downY = y;
                    power = 0;
                } else if (x > tableRight) {
                    touchMode = T_FINE;
                    lastY = y;
                } else {
                    double mx = tx(x), my = ty(y);
                    double dx = mx - game.w.x[0], dy = my - game.w.y[0];
                    double grab = Math.max(R * 3, 36 * dp / sc);
                    if (game.ballInHand && dx * dx + dy * dy < grab * grab) {
                        touchMode = T_PLACE;
                        lastValidX = game.w.x[0];
                        lastValidY = game.w.y[0];
                    } else if (game.targetIsEight(0) && !game.breakShot && pocketAt(mx, my) >= 0) {
                        calledPocket = pocketAt(mx, my);
                        calledManual = true;
                        touchMode = T_NONE;
                    } else {
                        touchMode = T_AIM;
                        aimAt(mx, my);
                    }
                }
                break;
            }
            case MotionEvent.ACTION_MOVE:
                if (touchMode == T_POWER) {
                    power = Math.max(0, Math.min(1, (y - downY) / powerBar.height()));
                } else if (touchMode == T_FINE) {
                    float d = y - lastY;
                    aim += d * 0.0006 / dp;
                    suggestPower = -1;
                    fineOffset += d;
                    lastY = y;
                } else if (touchMode == T_AIM) {
                    aimAt(tx(x), ty(y));
                } else if (touchMode == T_PLACE) {
                    double mx = Math.max(R, Math.min(W - R, tx(x)));
                    double my = Math.max(R, Math.min(H - R, ty(y)));
                    if (game.kitchen) mx = Math.min(mx, HEAD_X);
                    game.w.x[0] = mx;
                    game.w.y[0] = my;
                    placeValid = game.validCuePlacement(mx, my);
                    if (placeValid) {
                        lastValidX = mx;
                        lastValidY = my;
                    }
                }
                break;
            case MotionEvent.ACTION_UP:
                if (touchMode == T_POWER) {
                    if (power > 0.03) shoot();
                    else power = 0;
                } else if (touchMode == T_PLACE) {
                    if (!placeValid) {
                        game.w.x[0] = lastValidX;
                        game.w.y[0] = lastValidY;
                        placeValid = true;
                    }
                }
                touchMode = T_NONE;
                break;
            case MotionEvent.ACTION_CANCEL:
                if (touchMode == T_PLACE && !placeValid) {
                    game.w.x[0] = lastValidX;
                    game.w.y[0] = lastValidY;
                    placeValid = true;
                }
                if (touchMode == T_POWER) power = 0;
                touchMode = T_NONE;
                break;
        }
        return true;
    }

    private void aimAt(double mx, double my) {
        suggestPower = -1;
        double dx = mx - game.w.x[0], dy = my - game.w.y[0];
        if (dx * dx + dy * dy > 1) aim = Math.atan2(dy, dx);
    }

    private int pocketAt(double mx, double my) {
        for (int p = 0; p < POCKETS.length; p++) {
            double dx = mx - POCKETS[p][0], dy = my - POCKETS[p][1];
            if (dx * dx + dy * dy < 130 * 130) return p;
        }
        return -1;
    }
}

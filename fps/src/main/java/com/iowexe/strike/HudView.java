package com.iowexe.strike;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.opengl.GLSurfaceView;
import android.view.MotionEvent;
import android.view.View;

import com.iowexe.strike.game.GameMap;
import com.iowexe.strike.game.Match;
import com.iowexe.strike.game.Player;
import com.iowexe.strike.game.Weapon;
import com.iowexe.strike.gl.GameRenderer;

/** Everything drawn on top of the 3D view, and all touch input. */
public final class HudView extends View {
    private static final int MENU = 0, PLAY = 1;
    private static final String[] DIFF = {"简单", "普通", "困难"};

    private final GLSurfaceView glView;
    private final GameRenderer renderer;
    private final Input input;
    private final SharedPreferences prefs;
    private final float dp;

    private int screen = MENU;
    private int team = Player.CT, difficulty = 1;
    private boolean buyOpen, pauseOpen;

    private void setPause(boolean p) {
        pauseOpen = p;
        renderer.paused = p;
        if (p) {
            moveId = lookId = fireId = useId = -1;
            input.reset();
        }
    }

    // Touch tracking
    private int moveId = -1, lookId = -1, fireId = -1, useId = -1;
    private float moveCx, moveCy, moveX, moveY, lookLastX, lookLastY;

    private int vw, vh;
    private final RectF[] teamBtn = {new RectF(), new RectF()};
    private final RectF[] diffBtn = {new RectF(), new RectF(), new RectF()};
    private final RectF startBtn = new RectF(), resumeBtn = new RectF(), quitBtn = new RectF();
    private final RectF buyBtn = new RectF(), pauseBtn = new RectF(), weaponBtn = new RectF(), nadeBtn = new RectF();
    private final RectF useBtn = new RectF(), specBtn = new RectF(), againBtn = new RectF(), menuBtn = new RectF();
    private final RectF[] buyRows = new RectF[Match.Buy.values().length];
    private final RectF buyClose = new RectF();
    private float fireX, fireY, fireR, jumpX, jumpY, smallR, crouchX, crouchY, reloadX, reloadY, scopeX, scopeY;
    private Bitmap radar;
    private float radarSize;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);

    public HudView(Context ctx, GLSurfaceView glView, GameRenderer renderer, Input input) {
        super(ctx);
        this.glView = glView;
        this.renderer = renderer;
        this.input = input;
        dp = ctx.getResources().getDisplayMetrics().density;
        prefs = ctx.getSharedPreferences("strike", Context.MODE_PRIVATE);
        team = prefs.getInt("team", Player.CT);
        difficulty = prefs.getInt("diff", 1);
        stroke.setStyle(Paint.Style.STROKE);
        text.setTypeface(Typeface.DEFAULT_BOLD);
        text.setTextAlign(Paint.Align.CENTER);
        for (int i = 0; i < buyRows.length; i++) buyRows[i] = new RectF();
    }

    public boolean onBack() {
        if (screen == PLAY) {
            setPause(!pauseOpen);
            buyOpen = false;
            return true;
        }
        return false;
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        vw = w;
        vh = h;
        fireR = h * 0.115f;
        fireX = w * 0.865f;
        fireY = h * 0.66f;
        smallR = h * 0.068f;
        jumpX = w * 0.955f;
        jumpY = h * 0.44f;
        crouchX = w * 0.955f;
        crouchY = h * 0.86f;
        reloadX = w * 0.74f;
        reloadY = h * 0.86f;
        scopeX = w * 0.74f;
        scopeY = h * 0.5f;
        radarSize = h * 0.32f;
        buildRadar();
    }

    private void buildRadar() {
        GameMap map = new GameMap();
        int s = (int) radarSize;
        radar = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(radar);
        float cell = s / (float) Math.max(map.w, map.h);
        float ox = (s - map.w * cell) / 2, oy = (s - map.h * cell) / 2;
        Paint p = new Paint();
        p.setColor(0x99101418);
        c.drawRect(0, 0, s, s, p);
        for (int z = 0; z < map.h; z++) {
            for (int x = 0; x < map.w; x++) {
                float hgt = map.heightAt(x, z);
                if (hgt >= GameMap.WALL) continue;
                int site = map.site[z * map.w + x];
                int obs = map.obstacle[z * map.w + x];
                p.setColor(obs != 0 ? 0xCC6B5A40 : hgt > 0 ? 0xCCD8C8A0 : site == 1 ? 0xCC8A5A4A : site == 2 ? 0xCC5A6A8A : 0xCCB8A88A);
                c.drawRect(ox + x * cell, oy + z * cell, ox + (x + 1) * cell + 0.5f, oy + (z + 1) * cell + 0.5f, p);
            }
        }
        Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
        t.setColor(Color.WHITE);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextSize(cell * 5);
        t.setTextAlign(Paint.Align.CENTER);
        c.drawText("A", ox + map.siteCenter[0][0] * cell, oy + (map.siteCenter[0][1] + 2) * cell, t);
        c.drawText("B", ox + map.siteCenter[1][0] * cell, oy + (map.siteCenter[1][1] + 2) * cell, t);
    }

    // ------------------------------------------------------------------ game flow

    private void startMatch() {
        prefs.edit().putInt("team", team).putInt("diff", difficulty).apply();
        final Match m = new Match(team, difficulty, System.nanoTime());
        input.reset();
        buyOpen = false;
        setPause(false);
        screen = PLAY;
        glView.queueEvent(() -> renderer.setMatch(m));
    }

    private void quitMatch() {
        input.reset();
        screen = MENU;
        setPause(false);
        buyOpen = false;
        glView.queueEvent(() -> renderer.setMatch(null));
    }

    /** Runs an action on the game thread with the match locked. */
    private void act(java.util.function.Consumer<Match> f) {
        final Match m = renderer.getMatch();
        if (m == null) return;
        glView.queueEvent(() -> {
            synchronized (m) {
                f.accept(m);
            }
        });
    }

    // ------------------------------------------------------------------ drawing

    @Override
    protected void onDraw(Canvas c) {
        if (screen == MENU) {
            drawMenu(c);
        } else {
            Match m = renderer.getMatch();
            if (m != null) {
                synchronized (m) {
                    drawHud(c, m);
                }
            }
        }
        postInvalidateDelayed(33);
    }

    private void drawMenu(Canvas c) {
        c.drawColor(0xFF14171C);
        float cx = vw / 2f;
        text.setColor(Color.WHITE);
        text.setTextSize(vh * 0.12f);
        c.drawText("突击行动", cx, vh * 0.2f, text);
        text.setColor(0xFF9AA3B5);
        text.setTextSize(vh * 0.04f);
        c.drawText("爆破模式 · 5v5 人机对战 · 先赢 " + Match.WIN_ROUNDS + " 回合获胜", cx, vh * 0.28f, text);

        text.setColor(Color.WHITE);
        text.setTextSize(vh * 0.045f);
        c.drawText("选择阵营", cx, vh * 0.39f, text);
        float bw = vw * 0.2f, bh = vh * 0.11f, gap = vw * 0.02f;
        teamBtn[0].set(cx - bw - gap / 2, vh * 0.42f, cx - gap / 2, vh * 0.42f + bh);
        teamBtn[1].set(cx + gap / 2, vh * 0.42f, cx + gap / 2 + bw, vh * 0.42f + bh);
        button(c, teamBtn[0], "匪徒（下包）", team == Player.T ? 0xFF7A5A2A : 0xFF2A2F3A, team == Player.T ? 0xFFE0B060 : 0xFF444B5A);
        button(c, teamBtn[1], "警察（拆包）", team == Player.CT ? 0xFF2A4A7A : 0xFF2A2F3A, team == Player.CT ? 0xFF70A0E0 : 0xFF444B5A);

        c.drawText("电脑难度", cx, vh * 0.62f, text);
        float dw = vw * 0.13f;
        for (int i = 0; i < 3; i++) {
            float x0 = cx - (3 * dw + 2 * gap) / 2 + i * (dw + gap);
            diffBtn[i].set(x0, vh * 0.65f, x0 + dw, vh * 0.65f + bh * 0.9f);
            boolean sel = difficulty == i;
            button(c, diffBtn[i], DIFF[i], sel ? 0xFF2E7D4F : 0xFF2A2F3A, sel ? 0xFF6FE39B : 0xFF444B5A);
        }
        startBtn.set(cx - vw * 0.13f, vh * 0.82f, cx + vw * 0.13f, vh * 0.82f + bh);
        button(c, startBtn, "开始游戏", 0xFF2E7D4F, 0xFF6FE39B);
    }

    private void button(Canvas c, RectF r, String label, int bg, int border) {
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

    private void circleButton(Canvas c, float x, float y, float r, String label, boolean pressed) {
        fill.setColor(pressed ? 0x88FFFFFF : 0x44000000);
        c.drawCircle(x, y, r, fill);
        stroke.setColor(0xAAFFFFFF);
        stroke.setStrokeWidth(2 * dp);
        c.drawCircle(x, y, r, stroke);
        text.setColor(Color.WHITE);
        text.setTextSize(r * 0.5f);
        c.drawText(label, x, y + text.getTextSize() * 0.35f, text);
    }

    private void drawHud(Canvas c, Match m) {
        Player h = m.human;
        Player cam = renderer.cameraPlayer;
        if (cam == null) cam = h;

        // Hurt flash
        if (h.hurtFlash > 0) {
            fill.setColor(Color.argb((int) (h.hurtFlash / 0.35f * 90), 200, 0, 0));
            c.drawRect(0, 0, vw, vh, fill);
        }

        boolean scoped = cam.alive && cam.scoped && cam.current == Weapon.SNIPER;
        if (scoped) drawScope(c);
        else if (cam.alive) drawCrosshair(c, m, cam);

        drawRadar(c, m, cam);
        drawTop(c, m);
        drawFeed(c, m);

        if (m.state == Match.OVER) {
            drawOver(c, m);
            return;
        }

        if (h.alive) {
            drawStatus(c, m, h);
            drawControls(c, m, h);
        } else {
            text.setColor(Color.WHITE);
            text.setTextSize(vh * 0.045f);
            String who = cam != h && cam.alive ? "观战：" + cam.name : "";
            c.drawText("你阵亡了  " + who, vw / 2f, vh * 0.8f, text);
            specBtn.set(vw / 2f - vw * 0.1f, vh * 0.84f, vw / 2f + vw * 0.1f, vh * 0.94f);
            button(c, specBtn, "切换视角", 0x66000000, 0xAAFFFFFF);
        }

        if (m.state == Match.END) {
            String win = m.lastWinner == Player.T ? "匪徒获胜" : "警察获胜";
            banner(c, win + "：" + m.lastReason, m.lastWinner == Player.T ? 0xFFE0B060 : 0xFF70A0E0);
        } else if (m.state == Match.FREEZE) {
            banner(c, "第 " + m.round + " 回合 · " + (int) Math.ceil(Match.FREEZE_TIME - m.stateTime) + " 秒后开始", Color.WHITE);
        }

        pauseBtn.set(vw - vh * 0.14f, vh * 0.02f, vw - vh * 0.02f, vh * 0.12f);
        button(c, pauseBtn, "II", 0x66000000, 0x88FFFFFF);

        if (buyOpen) drawBuy(c, m, h);
        if (pauseOpen) drawPause(c);
    }

    private void banner(Canvas c, String s, int color) {
        text.setTextSize(vh * 0.05f);
        float tw = text.measureText(s);
        RectF r = new RectF(vw / 2f - tw / 2 - 20 * dp, vh * 0.2f, vw / 2f + tw / 2 + 20 * dp, vh * 0.29f);
        fill.setColor(0xAA000000);
        c.drawRoundRect(r, r.height() / 2, r.height() / 2, fill);
        text.setColor(color);
        c.drawText(s, vw / 2f, r.centerY() + text.getTextSize() * 0.35f, text);
    }

    private void drawCrosshair(Canvas c, Match m, Player p) {
        float focal = (vh / 2f) / (float) Math.tan(Math.toRadians(renderer.fov / 2));
        float gap = Math.max(4 * dp, m.spreadOf(p) * focal);
        float len = 8 * dp;
        float cx = vw / 2f, cy = vh / 2f;
        stroke.setStrokeWidth(2 * dp);
        stroke.setColor(0xCC000000);
        for (int pass = 0; pass < 2; pass++) {
            if (pass == 1) {
                stroke.setColor(0xFF7CFC9A);
                stroke.setStrokeWidth(1.4f * dp);
            }
            c.drawLine(cx - gap - len, cy, cx - gap, cy, stroke);
            c.drawLine(cx + gap, cy, cx + gap + len, cy, stroke);
            c.drawLine(cx, cy - gap - len, cx, cy - gap, stroke);
            c.drawLine(cx, cy + gap, cx, cy + gap + len, stroke);
        }
    }

    private void drawScope(Canvas c) {
        float r = vh * 0.47f, cx = vw / 2f, cy = vh / 2f;
        Path p = new Path();
        p.addRect(0, 0, vw, vh, Path.Direction.CW);
        Path hole = new Path();
        hole.addCircle(cx, cy, r, Path.Direction.CW);
        p.op(hole, Path.Op.DIFFERENCE);
        fill.setColor(0xFF000000);
        c.drawPath(p, fill);
        stroke.setColor(0xFF000000);
        stroke.setStrokeWidth(1.5f * dp);
        c.drawLine(cx - r, cy, cx + r, cy, stroke);
        c.drawLine(cx, cy - r, cx, cy + r, stroke);
    }

    private void drawRadar(Canvas c, Match m, Player cam) {
        float x0 = 10 * dp, y0 = 10 * dp;
        c.drawBitmap(radar, x0, y0, null);
        GameMap map = m.map;
        float cell = radarSize / Math.max(map.w, map.h);
        float ox = x0 + (radarSize - map.w * cell) / 2, oy = y0 + (radarSize - map.h * cell) / 2;
        Player h = m.human;
        for (Player p : m.players) {
            if (!p.alive || p.team != h.team) continue;
            fill.setColor(p == h ? Color.WHITE : (p.team == Player.T ? 0xFFF0B040 : 0xFF5090FF));
            c.drawCircle(ox + p.x * cell, oy + p.z * cell, p == h ? 3.5f * dp : 3 * dp, fill);
            if (p == h) {
                stroke.setColor(Color.WHITE);
                stroke.setStrokeWidth(1.5f * dp);
                c.drawLine(ox + p.x * cell, oy + p.z * cell,
                        ox + (p.x + (float) Math.sin(p.yaw) * 3) * cell, oy + (p.z - (float) Math.cos(p.yaw) * 3) * cell, stroke);
            }
        }
        boolean showBomb = m.bombPlanted || (h.team == Player.T && m.bombDropped);
        if (showBomb) {
            boolean blink = (m.time % 0.6f) < 0.35f;
            fill.setColor(blink ? 0xFFFF3030 : 0xFF801010);
            c.drawCircle(ox + m.bombX * cell, oy + m.bombZ * cell, 4 * dp, fill);
        }
        text.setColor(0xFF7CFC9A);
        text.setTextSize(vh * 0.045f);
        text.setTextAlign(Paint.Align.LEFT);
        c.drawText("$ " + h.money, x0, y0 + radarSize + vh * 0.055f, text);
        text.setTextAlign(Paint.Align.CENTER);
    }

    private void drawTop(Canvas c, Match m) {
        float cx = vw / 2f, top = 6 * dp;
        RectF r = new RectF(cx - vw * 0.14f, top, cx + vw * 0.14f, top + vh * 0.11f);
        fill.setColor(0xAA000000);
        c.drawRoundRect(r, 10 * dp, 10 * dp, fill);
        text.setTextSize(vh * 0.055f);
        text.setColor(0xFFE0B060);
        c.drawText(String.valueOf(m.score[Player.T]), r.left + r.width() * 0.15f, r.centerY() + vh * 0.02f, text);
        text.setColor(0xFF70A0E0);
        c.drawText(String.valueOf(m.score[Player.CT]), r.right - r.width() * 0.15f, r.centerY() + vh * 0.02f, text);
        String timer;
        int col = Color.WHITE;
        if (m.bombPlanted && !m.bombExploded && !m.bombDefused) {
            timer = "炸弹 " + (int) Math.ceil(Math.max(0, m.bombTimer));
            col = 0xFFFF5050;
        } else {
            int t = (int) Math.ceil(m.roundTimeLeft());
            timer = (t / 60) + ":" + String.format("%02d", t % 60);
        }
        text.setColor(col);
        c.drawText(timer, cx, r.centerY() + vh * 0.02f, text);
        text.setTextSize(vh * 0.03f);
        text.setColor(0xFFCCCCCC);
        c.drawText("匪 " + m.alive(Player.T) + "  vs  " + m.alive(Player.CT) + " 警", cx, r.bottom + vh * 0.04f, text);
    }

    private void drawFeed(Canvas c, Match m) {
        text.setTextAlign(Paint.Align.RIGHT);
        text.setTextSize(vh * 0.033f);
        float y = vh * 0.2f;
        int start = Math.max(0, m.feed.size() - 5);
        for (int i = start; i < m.feed.size(); i++) {
            Match.Kill k = m.feed.get(i);
            String line = k.killer + "  [" + k.weapon + (k.headshot ? " 爆头" : "") + "]  " + k.victim;
            float tw = text.measureText(line);
            fill.setColor(0x88000000);
            c.drawRect(vw - 14 * dp - tw - 8 * dp, y - vh * 0.035f, vw - 6 * dp, y + vh * 0.012f, fill);
            text.setColor(k.killerTeam == Player.T ? 0xFFE0B060 : 0xFF70A0E0);
            c.drawText(line, vw - 12 * dp, y, text);
            y += vh * 0.052f;
        }
        text.setTextAlign(Paint.Align.CENTER);
    }

    private void drawStatus(Canvas c, Match m, Player h) {
        text.setTextAlign(Paint.Align.LEFT);
        text.setTextSize(vh * 0.05f);
        float y = vh * 0.97f;
        text.setColor(h.hp > 30 ? Color.WHITE : 0xFFFF5050);
        c.drawText("生命 " + h.hp, vw * 0.28f, y, text);
        text.setColor(0xFFB0C4DE);
        c.drawText("护甲 " + h.armor + (h.helmet ? "+盔" : ""), vw * 0.4f, y, text);
        text.setTextAlign(Paint.Align.CENTER);

        Weapon w = h.current;
        String ammo = w.isGun() ? h.clip[w.ordinal()] + " / " + h.ammo[w.ordinal()] : w == Weapon.HE ? "手雷" : "刀";
        if (h.reloading > 0) ammo = "换弹中…";
        text.setTextSize(vh * 0.05f);
        text.setColor(Color.WHITE);
        c.drawText(ammo, vw * 0.6f, vh * 0.97f, text);

        if (h.actionTime > 0) {
            float total = h.hasBomb ? Match.PLANT_TIME : m.defuseTime(h);
            float f = Math.min(1, h.actionTime / total);
            RectF bar = new RectF(vw * 0.35f, vh * 0.6f, vw * 0.65f, vh * 0.63f);
            fill.setColor(0xAA000000);
            c.drawRect(bar, fill);
            fill.setColor(h.hasBomb ? 0xFFE0B060 : 0xFF70A0E0);
            c.drawRect(bar.left, bar.top, bar.left + bar.width() * f, bar.bottom, fill);
            text.setTextSize(vh * 0.035f);
            text.setColor(Color.WHITE);
            c.drawText(h.hasBomb ? "正在安放炸弹…" : "正在拆除炸弹…", vw / 2f, bar.top - 8 * dp, text);
        }
        if (h.hasBomb && m.state == Match.LIVE && !m.canPlant(h)) {
            text.setTextSize(vh * 0.032f);
            text.setColor(0xFFE0B060);
            c.drawText("你带着炸弹：去 A 点或 B 点安放", vw / 2f, vh * 0.42f, text);
        }
    }

    private void drawControls(Canvas c, Match m, Player h) {
        // Move stick
        if (moveId >= 0) {
            fill.setColor(0x33FFFFFF);
            c.drawCircle(moveCx, moveCy, vh * 0.15f, fill);
            fill.setColor(0x88FFFFFF);
            c.drawCircle(moveCx + input.moveX * vh * 0.15f, moveCy - input.moveY * vh * 0.15f, vh * 0.06f, fill);
        } else {
            stroke.setColor(0x55FFFFFF);
            stroke.setStrokeWidth(2 * dp);
            c.drawCircle(vw * 0.13f, vh * 0.72f, vh * 0.15f, stroke);
            text.setTextSize(vh * 0.03f);
            text.setColor(0x88FFFFFF);
            c.drawText("移动", vw * 0.13f, vh * 0.73f, text);
        }
        circleButton(c, fireX, fireY, fireR, "开火", fireId >= 0);
        circleButton(c, jumpX, jumpY, smallR, "跳", false);
        circleButton(c, crouchX, crouchY, smallR, "蹲", input.crouch);
        circleButton(c, reloadX, reloadY, smallR, "换弹", false);
        if (h.current == Weapon.SNIPER) circleButton(c, scopeX, scopeY, smallR, h.scoped ? "关镜" : "开镜", h.scoped);

        weaponBtn.set(vw * 0.66f, vh * 0.13f, vw * 0.84f, vh * 0.23f);
        button(c, weaponBtn, h.current.label + "  (切换)", 0x66000000, 0x88FFFFFF);
        if (h.grenades > 0 && h.current != Weapon.HE) {
            nadeBtn.set(vw * 0.55f, vh * 0.13f, vw * 0.645f, vh * 0.23f);
            button(c, nadeBtn, "手雷", 0x6622441A, 0x8888CC77);
        } else nadeBtn.setEmpty();

        if (m.buyAllowed(h)) {
            buyBtn.set(10 * dp, radarSize + vh * 0.09f, 10 * dp + vw * 0.1f, radarSize + vh * 0.18f);
            button(c, buyBtn, "购买", 0x882E7D4F, 0xFF6FE39B);
        } else {
            buyBtn.setEmpty();
            buyOpen = false;
        }

        boolean plant = m.canPlant(h), defuse = m.canDefuse(h);
        if (plant || defuse) {
            useBtn.set(vw * 0.42f, vh * 0.66f, vw * 0.58f, vh * 0.78f);
            button(c, useBtn, plant ? "按住下包" : "按住拆包", useId >= 0 ? 0xCC7A5A2A : 0x88000000, 0xFFE0B060);
        } else {
            useBtn.setEmpty();
        }
    }

    private void drawBuy(Canvas c, Match m, Player h) {
        fill.setColor(0xCC000000);
        RectF panel = new RectF(vw * 0.25f, vh * 0.08f, vw * 0.75f, vh * 0.95f);
        c.drawRoundRect(panel, 14 * dp, 14 * dp, fill);
        text.setColor(Color.WHITE);
        text.setTextSize(vh * 0.05f);
        c.drawText("购买  ($" + h.money + ")", vw / 2f, panel.top + vh * 0.07f, text);
        Match.Buy[] items = Match.Buy.values();
        float rh = vh * 0.075f, gap = vh * 0.012f, y = panel.top + vh * 0.1f;
        for (int i = 0; i < items.length; i++) {
            Match.Buy b = items[i];
            RectF r = buyRows[i];
            if (b.team >= 0 && b.team != h.team) { r.setEmpty(); continue; }
            r.set(panel.left + vw * 0.03f, y, panel.right - vw * 0.03f, y + rh);
            boolean afford = h.money >= b.price;
            fill.setColor(afford ? 0xFF2A2F3A : 0xFF1C1F25);
            c.drawRoundRect(r, 8 * dp, 8 * dp, fill);
            text.setTextAlign(Paint.Align.LEFT);
            text.setTextSize(rh * 0.45f);
            text.setColor(afford ? Color.WHITE : 0xFF666666);
            c.drawText(b.label, r.left + 12 * dp, r.centerY() + text.getTextSize() * 0.35f, text);
            text.setTextAlign(Paint.Align.RIGHT);
            text.setColor(afford ? 0xFF7CFC9A : 0xFF666666);
            c.drawText("$" + b.price, r.right - 12 * dp, r.centerY() + text.getTextSize() * 0.35f, text);
            text.setTextAlign(Paint.Align.CENTER);
            y += rh + gap;
        }
        buyClose.set(vw / 2f - vw * 0.08f, y + gap, vw / 2f + vw * 0.08f, y + gap + rh);
        button(c, buyClose, "关闭", 0xFF2E7D4F, 0xFF6FE39B);
    }

    private void drawPause(Canvas c) {
        fill.setColor(0xCC000000);
        c.drawRect(0, 0, vw, vh, fill);
        text.setColor(Color.WHITE);
        text.setTextSize(vh * 0.08f);
        c.drawText("暂停", vw / 2f, vh * 0.32f, text);
        resumeBtn.set(vw / 2f - vw * 0.12f, vh * 0.42f, vw / 2f + vw * 0.12f, vh * 0.54f);
        quitBtn.set(vw / 2f - vw * 0.12f, vh * 0.6f, vw / 2f + vw * 0.12f, vh * 0.72f);
        button(c, resumeBtn, "继续", 0xFF2E7D4F, 0xFF6FE39B);
        button(c, quitBtn, "退出到菜单", 0xFF5A2A2A, 0xFFE07070);
    }

    private void drawOver(Canvas c, Match m) {
        fill.setColor(0xAA000000);
        c.drawRect(0, 0, vw, vh, fill);
        boolean won = m.score[m.human.team] >= Match.WIN_ROUNDS;
        text.setColor(won ? 0xFF7CFC9A : 0xFFFF8A80);
        text.setTextSize(vh * 0.11f);
        c.drawText(won ? "胜利！" : "失败", vw / 2f, vh * 0.3f, text);
        text.setColor(Color.WHITE);
        text.setTextSize(vh * 0.05f);
        c.drawText("匪徒 " + m.score[0] + " : " + m.score[1] + " 警察", vw / 2f, vh * 0.42f, text);
        Player h = m.human;
        text.setTextSize(vh * 0.04f);
        c.drawText("你的战绩：击杀 " + h.kills + "  死亡 " + h.deaths, vw / 2f, vh * 0.52f, text);
        againBtn.set(vw / 2f - vw * 0.22f, vh * 0.64f, vw / 2f - vw * 0.02f, vh * 0.76f);
        menuBtn.set(vw / 2f + vw * 0.02f, vh * 0.64f, vw / 2f + vw * 0.22f, vh * 0.76f);
        button(c, againBtn, "再来一局", 0xFF2E7D4F, 0xFF6FE39B);
        button(c, menuBtn, "返回菜单", 0xFF2A2F3A, 0xFF444B5A);
    }

    // ------------------------------------------------------------------ touch

    // A button counts only if the finger went down on it and lifted on it.
    private float tapDownX = -1, tapDownY = -1;

    private boolean tap(RectF r, float x, float y) {
        return r.contains(x, y) && r.contains(tapDownX, tapDownY);
    }

    private static boolean inCircle(float x, float y, float cx, float cy, float r) {
        float dx = x - cx, dy = y - cy;
        return dx * dx + dy * dy < r * r;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int act = e.getActionMasked();
        int idx = e.getActionIndex();
        if (act == MotionEvent.ACTION_DOWN) { tapDownX = e.getX(); tapDownY = e.getY(); }
        if (screen == MENU) {
            if (act == MotionEvent.ACTION_UP) {
                float x = e.getX(), y = e.getY();
                for (int i = 0; i < 2; i++) if (tap(teamBtn[i], x, y)) team = i;
                for (int i = 0; i < 3; i++) if (tap(diffBtn[i], x, y)) difficulty = i;
                if (tap(startBtn, x, y)) startMatch();
                invalidate();
            }
            return true;
        }
        Match m = renderer.getMatch();
        if (m == null) return true;

        if (pauseOpen) {
            if (act == MotionEvent.ACTION_UP) {
                float x = e.getX(), y = e.getY();
                if (tap(resumeBtn, x, y)) setPause(false);
                else if (tap(quitBtn, x, y)) quitMatch();
            }
            return true;
        }
        if (m.state == Match.OVER) {
            if (act == MotionEvent.ACTION_UP) {
                float x = e.getX(), y = e.getY();
                if (tap(againBtn, x, y)) startMatch();
                else if (tap(menuBtn, x, y)) quitMatch();
            }
            return true;
        }
        if (buyOpen) {
            if (act == MotionEvent.ACTION_UP) {
                float x = e.getX(), y = e.getY();
                Match.Buy[] items = Match.Buy.values();
                for (int i = 0; i < items.length; i++) {
                    if (tap(buyRows[i], x, y)) {
                        final Match.Buy b = items[i];
                        act(mm -> mm.buy(mm.human, b));
                    }
                }
                if (tap(buyClose, x, y)) buyOpen = false;
            }
            return true;
        }

        switch (act) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN:
                down(e.getPointerId(idx), e.getX(idx), e.getY(idx), m);
                break;
            case MotionEvent.ACTION_MOVE:
                for (int i = 0; i < e.getPointerCount(); i++) move(e.getPointerId(i), e.getX(i), e.getY(i), m);
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
                up(e.getPointerId(idx));
                break;
            case MotionEvent.ACTION_CANCEL:
                moveId = lookId = fireId = useId = -1;
                input.moveX = input.moveY = 0;
                input.fire = input.use = false;
                break;
        }
        return true;
    }

    private void down(int id, float x, float y, Match m) {
        Player h = m.human;
        if (pauseBtn.contains(x, y)) { setPause(true); return; }
        if (!h.alive) {
            if (specBtn.contains(x, y)) input.spectate++;
            return;
        }
        if (buyBtn.contains(x, y)) { buyOpen = true; return; }
        if (useBtn.contains(x, y)) { useId = id; input.use = true; return; }
        if (weaponBtn.contains(x, y)) { act(mm -> mm.human.cycleWeapon()); return; }
        if (nadeBtn.contains(x, y)) { act(mm -> mm.human.select(Weapon.HE)); return; }
        if (inCircle(x, y, fireX, fireY, fireR * 1.1f)) {
            fireId = id;
            input.fire = true;
            lookId = id;
            lookLastX = x;
            lookLastY = y;
            return;
        }
        if (inCircle(x, y, jumpX, jumpY, smallR * 1.2f)) { input.jump(); return; }
        if (inCircle(x, y, crouchX, crouchY, smallR * 1.2f)) { input.crouch = !input.crouch; return; }
        if (inCircle(x, y, reloadX, reloadY, smallR * 1.2f)) { act(mm -> mm.human.startReload()); return; }
        if (h.current == Weapon.SNIPER && inCircle(x, y, scopeX, scopeY, smallR * 1.2f)) {
            act(mm -> { if (mm.human.reloading <= 0) mm.human.scoped = !mm.human.scoped; });
            return;
        }
        if (x < vw * 0.42f && y > vh * 0.3f && moveId < 0) {
            moveId = id;
            moveCx = x;
            moveCy = y;
            input.moveX = input.moveY = 0;
            return;
        }
        if (lookId < 0) {
            lookId = id;
            lookLastX = x;
            lookLastY = y;
        }
    }

    private void move(int id, float x, float y, Match m) {
        if (id == moveId) {
            float r = vh * 0.15f;
            float dx = (x - moveCx) / r, dy = (moveCy - y) / r;
            float d = (float) Math.sqrt(dx * dx + dy * dy);
            if (d > 1) { dx /= d; dy /= d; }
            input.moveX = dx;
            input.moveY = dy;
        } else if (id == lookId) {
            float sens = 0.0042f / dp * (renderer.fov < 30 ? 0.3f : 1f);
            input.look((x - lookLastX) * sens * 1.6f, (y - lookLastY) * sens * 1.6f);
            lookLastX = x;
            lookLastY = y;
        }
    }

    private void up(int id) {
        if (id == moveId) {
            moveId = -1;
            input.moveX = input.moveY = 0;
        }
        if (id == lookId) lookId = -1;
        if (id == fireId) {
            fireId = -1;
            input.fire = false;
        }
        if (id == useId) {
            useId = -1;
            input.use = false;
        }
    }
}

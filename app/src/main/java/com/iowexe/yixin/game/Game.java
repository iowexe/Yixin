package com.iowexe.yixin.game;

import static com.iowexe.yixin.game.Table.FOOT_X;
import static com.iowexe.yixin.game.Table.H;
import static com.iowexe.yixin.game.Table.HEAD_X;
import static com.iowexe.yixin.game.Table.R;
import static com.iowexe.yixin.game.Table.W;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** 8-ball rules. Player 0 is the human, player 1 the AI. */
public final class Game {
    public World w = new World();
    public int current;
    public final int[] group = new int[2];   // 0 open, 1 solids, 2 stripes
    public boolean breakShot = true;
    public boolean ballInHand = true;
    public boolean kitchen = true;           // ball in hand restricted behind the head string
    public int winner = -1;
    public String message = "";
    public boolean lastShotFoul;
    /** How each player is called in messages: [0] is you. */
    public String[] names = {"你", "AI"};
    /** Last shot by the shooter: own balls potted, bank pots, combo (2+), foul. */
    public final int[] lastShot = new int[4];

    private void recordShot(int shooter) {
        int grp = group[shooter];
        int pots = 0, bank = 0;
        for (int k = 0; k < w.pocketCount; k++) {
            int id = w.pocketOrder[k];
            if (id == 0 || id == 8) continue;
            if (grp != 0 && Table.groupOf(id) != grp) continue;
            pots++;
            if (w.banked[id]) bank++;
        }
        lastShot[0] = pots;
        lastShot[1] = bank;
        lastShot[2] = pots >= 2 ? 1 : 0;
        lastShot[3] = lastShotFoul ? 1 : 0;
    }

    private boolean shotTargetEight;
    private int shotGroup;

    public Game copy() {
        Game g = new Game();
        g.w = w.copy();
        g.current = current;
        g.group[0] = group[0];
        g.group[1] = group[1];
        g.breakShot = breakShot;
        g.ballInHand = ballInHand;
        g.kitchen = kitchen;
        g.winner = winner;
        g.message = message;
        g.lastShotFoul = lastShotFoul;
        g.names = names;
        g.shotTargetEight = shotTargetEight;
        g.shotGroup = shotGroup;
        return g;
    }

    public void newRack(int breaker, Random rnd) {
        w = new World();
        current = breaker;
        group[0] = group[1] = 0;
        breakShot = true;
        ballInHand = true;
        kitchen = true;
        winner = -1;
        lastShotFoul = false;
        message = names[breaker] + "开球";

        // Rack: 8 in the middle, one solid and one stripe in the back corners.
        List<Integer> solids = new ArrayList<>(), stripes = new ArrayList<>();
        for (int i = 1; i <= 7; i++) solids.add(i);
        for (int i = 9; i <= 15; i++) stripes.add(i);
        Collections.shuffle(solids, rnd);
        Collections.shuffle(stripes, rnd);
        int[] order = new int[15];
        boolean solidLeft = rnd.nextBoolean();
        order[10] = solidLeft ? solids.remove(0) : stripes.remove(0);
        order[14] = solidLeft ? stripes.remove(0) : solids.remove(0);
        order[4] = 8;
        List<Integer> rest = new ArrayList<>(solids);
        rest.addAll(stripes);
        Collections.shuffle(rest, rnd);
        int k = 0;
        for (int i = 0; i < 15; i++) {
            if (i == 4 || i == 10 || i == 14) continue;
            order[i] = rest.get(k++);
        }
        double gap = 0.05;
        double dxRow = (2 * R + gap) * Math.sqrt(3) / 2;
        int idx = 0;
        for (int row = 0; row < 5; row++) {
            for (int c = 0; c <= row; c++) {
                int id = order[idx++];
                w.x[id] = FOOT_X + row * dxRow;
                w.y[id] = H / 2 + (c - row / 2.0) * (2 * R + gap);
                w.on[id] = true;
            }
        }
        w.on[0] = true;
        w.x[0] = HEAD_X;
        w.y[0] = H / 2;
    }

    public int remaining(int g) {
        int n = 0;
        for (int i = 1; i < World.N; i++) if (i != 8 && w.on[i] && Table.groupOf(i) == g) n++;
        return n;
    }

    private boolean anyNonEightLeft() {
        for (int i = 1; i < World.N; i++) if (i != 8 && w.on[i]) return true;
        return false;
    }

    /** True when the player's next legal target is the 8-ball. */
    public boolean targetIsEight(int p) {
        if (group[p] == 0) return !anyNonEightLeft();
        return remaining(group[p]) == 0;
    }

    public boolean isLegalTarget(int p, int id) {
        if (id <= 0) return false;
        if (breakShot) return true;
        if (targetIsEight(p)) return id == 8;
        if (group[p] == 0) return id != 8;
        return Table.groupOf(id) == group[p];
    }

    public boolean validCuePlacement(double px, double py) {
        if (px < R || px > W - R || py < R || py > H - R) return false;
        if (kitchen && px > HEAD_X) return false;
        return !w.overlapsAny(px, py, 0);
    }

    public void beginShot(double angle, double power) {
        beginShot(angle, power, 0, 0);
    }

    public void beginShot(double angle, double power, double spinX, double spinY) {
        shotTargetEight = targetIsEight(current);
        shotGroup = group[current];
        ballInHand = false;
        kitchen = false;
        w.shoot(angle, power, spinX, spinY);
    }

    private boolean legalFirstHit(int id) {
        if (shotTargetEight) return id == 8;
        if (shotGroup == 0) return id != 8;
        return Table.groupOf(id) == shotGroup;
    }

    /** Applies the rules once all balls have stopped. calledPocket is the pocket called for the 8. */
    public void endShot(int calledPocket) {
        int cur = current, opp = 1 - cur;
        String who = names[cur];
        boolean scratch = !w.on[0];
        boolean eightIn = false;
        int eightPocket = -1;
        int firstObj = -1;
        int objCount = 0;
        for (int k = 0; k < w.pocketCount; k++) {
            int id = w.pocketOrder[k];
            if (id == 8) { eightIn = true; eightPocket = w.pocketWhere[k]; }
            else if (id != 0) { objCount++; if (firstObj < 0) firstObj = id; }
        }

        String foul = null;
        if (scratch) foul = "母球落袋";
        else if (w.firstHit < 0) foul = "没有碰到球";
        else if (!breakShot) {
            if (!legalFirstHit(w.firstHit)) foul = "先碰到了不该打的球";
            else if (objCount == 0 && !eightIn && !w.railAfterContact) foul = "碰球后没有球碰库";
        }
        lastShotFoul = foul != null;

        if (eightIn) {
            if (breakShot) {
                respotEight();
            } else {
                boolean win = shotTargetEight && foul == null && eightPocket == calledPocket;
                winner = win ? cur : opp;
                recordShot(cur);
                if (win) message = who + "打进 8 号球，获胜！";
                else if (!shotTargetEight) message = who + "提前打进了 8 号球";
                else if (foul != null) message = who + "打进 8 号球时犯规（" + foul + "）";
                else message = who + "把 8 号球打进了没指定的袋口";
                return;
            }
        }

        String assigned = null;
        if (!breakShot && group[cur] == 0 && foul == null && firstObj >= 0) {
            int g = Table.groupOf(firstObj);
            group[cur] = g;
            group[opp] = 3 - g;
            assigned = who + (g == 1 ? "打全色球（1-7）" : "打花色球（9-15）");
        }

        boolean cont = false;
        if (foul == null) {
            if (breakShot) cont = objCount > 0;
            else {
                for (int k = 0; k < w.pocketCount; k++) {
                    int id = w.pocketOrder[k];
                    if (id != 0 && id != 8 && Table.groupOf(id) == group[cur]) cont = true;
                }
            }
        }

        if (scratch) placeCueNear(HEAD_X, H / 2);

        if (foul != null) {
            current = opp;
            ballInHand = true;
            kitchen = false;
            message = who + "犯规：" + foul + "，" + names[opp] + "获得自由球";
        } else if (cont) {
            message = assigned != null ? assigned + "，继续击球" : who + "继续击球";
        } else {
            current = opp;
            message = (assigned != null ? assigned + "。" : "") + "轮到" + names[opp];
        }
        breakShot = false;
        recordShot(cur);
        w.resetEvents();
    }

    private void respotEight() {
        w.on[8] = true;
        w.vx[8] = w.vy[8] = 0;
        double px = FOOT_X;
        while (w.overlapsAny(px, H / 2, 8) && px < W - R) px += 2;
        if (w.overlapsAny(px, H / 2, 8)) {
            px = FOOT_X;
            while (w.overlapsAny(px, H / 2, 8) && px > R) px -= 2;
        }
        w.x[8] = px;
        w.y[8] = H / 2;
    }

    /** Solo mode: hand the table to the other player so the shooter is always player 0. */
    public void swapSides() {
        int g = group[0];
        group[0] = group[1];
        group[1] = g;
        String n = names[0];
        names = new String[]{names[1], n};
        current = 1 - current;
        if (winner >= 0) winner = 1 - winner;
    }

    /** The shooter ran out of time: a foul, and the opponent gets ball in hand. */
    public void timeoutFoul() {
        int opp = 1 - current;
        String who = names[current];
        current = opp;
        ballInHand = true;
        kitchen = breakShot;
        lastShotFoul = true;
        lastShot[0] = lastShot[1] = lastShot[2] = 0;
        lastShot[3] = 1;
        if (!w.on[0]) placeCueNear(HEAD_X, H / 2);
        message = who + "超时，" + names[opp] + "获得自由球";
        w.resetEvents();
    }

    public void placeCueNear(double px, double py) {
        w.on[0] = true;
        w.vx[0] = w.vy[0] = 0;
        for (int r = 0; r < 4000; r += 10) {
            for (int a = 0; a < 16; a++) {
                double tx = px + StrictMath.cos(a * Math.PI / 8) * r;
                double ty = py + StrictMath.sin(a * Math.PI / 8) * r;
                if (tx >= R && tx <= W - R && ty >= R && ty <= H - R && !w.overlapsAny(tx, ty, 0)) {
                    w.x[0] = tx;
                    w.y[0] = ty;
                    return;
                }
            }
        }
    }

    /** Pocket whose direction best matches the object-ball direction from a given point. */
    public static int bestPocketFor(double bx, double by, double dx, double dy) {
        int best = 0;
        double bestDot = -2;
        for (int p = 0; p < Table.POCKETS.length; p++) {
            double px = Table.POCKETS[p][0] - bx, py = Table.POCKETS[p][1] - by;
            double d = Math.sqrt(px * px + py * py);
            double dot = (px * dx + py * dy) / d;
            if (dot > bestDot) { bestDot = dot; best = p; }
        }
        return best;
    }
}

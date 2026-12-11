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
import com.iowexe.yixin.net.Account;
import com.iowexe.yixin.net.FirebaseBackend;
import com.iowexe.yixin.net.GameSync;
import com.iowexe.yixin.net.Json;
import com.iowexe.yixin.net.NetConfig;
import com.iowexe.yixin.net.OnlineSession;

import java.util.HashMap;
import java.util.Map;

import java.util.Random;

public class GameView extends View {
    private static final int MENU = 0, PLAY = 1;
    private static final int IDLE = 0, MOVING = 1, AI_THINK = 2, AI_ANIM = 3, OVER = 4, REMOTE = 5, SYNC = 6;
    private static final double SHOT_CLOCK = 30, REMOTE_GRACE = 25;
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

    // Online play
    private OnlineSession online;
    private boolean onlineGame, searching, leaveConfirm, remoteShot;
    private String searchStatus = "", oppName = "对手";
    private int moveCount;
    private long turnStart;
    private final Map<Integer, Map<String, Object>> pendingMoves = new HashMap<>();
    private final Map<Integer, Map<String, Object>> pendingStates = new HashMap<>();
    private final RectF onlineBtn = new RectF(), cancelSearchBtn = new RectF();
    private final RectF leaveYes = new RectF(), leaveNo = new RectF();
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
        startAccount();
    }

    /** Back button: from a game go to the menu. Returns false when the app should close. */
    public boolean onBack() {
        if (searching) {
            cancelSearch();
            return true;
        }
        if (screen == PLAY && onlineGame && phase != OVER) {
            leaveConfirm = !leaveConfirm;
            invalidate();
            return true;
        }
        if (screen == PLAY) {
            screen = MENU;
            invalidate();
            return true;
        }
        return false;
    }

    // ---------------------------------------------------------------- game flow

    private void newGame() {
        endOnline(false);
        mode = "ai";
        startGame(breaker, rnd, new String[]{"你", "AI"});
        if (game.current == 1) startAi();
        else if (cheatAuto) startAuto();
        invalidate();
    }

    private void startGame(int breakerLocal, Random rackRnd, String[] names) {
        gen++;
        game = new Game();
        game.names = names;
        game.newRack(breakerLocal, rackRnd);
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
        leaveConfirm = false;
        turnStart = System.nanoTime();
    }

    private boolean gameInProgress() {
        return game != null && phase != OVER;
    }

    // ---------------------------------------------------------------- account

    private Account account;
    private final java.util.concurrent.ExecutorService bg = java.util.concurrent.Executors.newSingleThreadExecutor();
    private int myWorldRank = -1;

    private Account account() {
        if (account == null && NetConfig.configured()) {
            account = new Account(new FirebaseBackend(NetConfig.API_KEY, NetConfig.DATABASE_URL,
                    new FirebaseBackend.Store() {
                        @Override public String load() { return prefs.getString("fbRefresh", null); }
                        @Override public void save(String t) { prefs.edit().putString("fbRefresh", t).apply(); }
                    }));
        }
        return account;
    }

    private Account.Profile me() {
        Account a = account();
        return a == null ? null : a.me;
    }

    /** On start: ask for a name the first time, then load the profile and keep presence fresh. */
    private void startAccount() {
        if (prefs.getString("name", "").isEmpty()) {
            post(() -> askName(false));
        } else {
            refreshMe();
        }
        bg.execute(() -> {
            while (true) {
                try {
                    Account a = account();
                    if (a != null && a.me != null) a.heartbeat();
                } catch (Exception ignored) { }
                try { Thread.sleep(60_000); } catch (InterruptedException e) { return; }
            }
        });
    }

    private void refreshMe() {
        final Account a = account();
        if (a == null) return;
        new Thread(() -> {
            try {
                Account.Profile p = a.loadMe();
                String want = prefs.getString("name", "");
                if (p == null && !want.isEmpty()) p = a.register(want);
                if (p != null) {
                    int wr = a.worldRank(p.r);
                    post(() -> { myWorldRank = wr; invalidate(); });
                }
            } catch (Exception e) {
                post(() -> { accountError = e.getMessage(); invalidate(); });
            }
        }).start();
    }

    private String accountError;

    private void askName(boolean rename) {
        final android.widget.EditText input = new android.widget.EditText(getContext());
        input.setSingleLine(true);
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(12)});
        input.setText(prefs.getString("name", ""));
        input.setHint("2 到 12 个字");
        android.app.AlertDialog.Builder d = new android.app.AlertDialog.Builder(getContext())
                .setTitle(rename ? "修改名字" : "欢迎！请输入你的名字")
                .setView(input)
                .setPositiveButton("确定", (dlg, w) -> {
                    String name = input.getText().toString().trim();
                    if (name.codePointCount(0, name.length()) < 2) {
                        post(() -> askName(rename));
                        return;
                    }
                    prefs.edit().putString("name", name).apply();
                    final Account a = account();
                    if (a == null) return;
                    new Thread(() -> {
                        try {
                            a.register(name);
                            post(() -> { accountError = null; invalidate(); });
                        } catch (Exception e) {
                            post(() -> { accountError = e.getMessage(); invalidate(); });
                        }
                    }).start();
                    invalidate();
                });
        if (rename) d.setNegativeButton("取消", null);
        else d.setCancelable(false);
        d.show();
    }

    private String displayName() {
        Account.Profile p = me();
        if (p != null) return p.name;
        String n = prefs.getString("name", "");
        return n.isEmpty() ? "玩家" : n;
    }

    // ---------------------------------------------------------------- online

    private String mode = "ai";              // ai, ranked, casual, solo
    private String oppUid;
    private int oppScore;
    private final int[][] seatStats = new int[2][4];   // pots, bank, combo, fouls per shared seat
    private int mismatches;
    private String resultText;
    private final String[] chatText = new String[2];
    private final long[] chatAt = new long[2];
    private boolean reported;

    private void startSearch(String wantMode) {
        Account a = account();
        if (a == null) {
            searchStatus = "在线服务器还没设置好";
            searching = true;
            online = null;
            invalidate();
            return;
        }
        endOnline(false);
        searching = true;
        searchStatus = "正在连接服务器…";
        final OnlineSession[] holder = new OnlineSession[1];
        holder[0] = new OnlineSession(a, new OnlineSession.Listener() {
            @Override public void onStatus(String t) { post(() -> { if (online == holder[0]) { searchStatus = t; invalidate(); } }); }
            @Override public void onMatched(int me, long seed, int br, String opp, String uid, String md, int score) {
                post(() -> { if (online == holder[0]) onMatched(me, seed, br, opp, uid, md, score); });
            }
            @Override public void onMove(int n, Map<String, Object> m) {
                post(() -> { if (online == holder[0]) { pendingMoves.put(n, m); pumpRemote(); } });
            }
            @Override public void onState(int n, Map<String, Object> st) {
                post(() -> { if (online == holder[0]) { pendingStates.put(n, st); pumpRemote(); } });
            }
            @Override public void onAim(double ang, double x, double y) {
                post(() -> { if (online == holder[0]) remoteAim(ang, x, y); });
            }
            @Override public void onChat(int seat, String text) {
                post(() -> { if (online == holder[0]) showChat(seat == myShared() ? 0 : 1, text); });
            }
            @Override public void onOpponentLeft() {
                post(() -> { if (online == holder[0]) winByDefault("对手离开了对局，你获胜", "left"); });
            }
            @Override public void onResult(Map<String, Object> r) {
                post(() -> showResult(r));
            }
            @Override public void onError(String t) {
                post(() -> {
                    if (online != holder[0]) return;
                    if (searching) searchStatus = t;
                    else if (game != null) game.message = t;
                    invalidate();
                });
            }
        });
        online = holder[0];
        final String name = prefs.getString("name", "");
        final OnlineSession session = online;
        new Thread(() -> {
            try {
                if (a.me == null && !name.isEmpty()) a.register(name);
                if (a.me == null) a.loadMe();
                if (a.me == null) throw new Exception("请先设定名字");
                post(() -> { if (online == session) session.search(wantMode); });
            } catch (Exception e) {
                post(() -> { if (online == session) { searchStatus = "连接失败：" + e.getMessage(); invalidate(); } });
            }
        }).start();
        invalidate();
    }

    private void cancelSearch() {
        searching = false;
        if (online != null && !online.matched()) {
            online.cancelSearch();
            online.close(false);
            online = null;
        }
        invalidate();
    }

    /** Stops any online session. forfeit tells the opponent we left. */
    private void endOnline(boolean forfeit) {
        if (online != null) online.close(forfeit);
        online = null;
        onlineGame = false;
        pendingMoves.clear();
        pendingStates.clear();
    }

    private void onMatched(int me, long seed, int breakerShared, String opp, String uid, String md, int score) {
        searching = false;
        oppName = opp;
        oppUid = uid;
        oppScore = score;
        mode = md;
        myLastSeat = me;
        lastRoom = online != null ? online.room() : null;
        int breakerLocal = breakerShared == me ? 0 : 1;
        startGame(breakerLocal, new Random(seed), new String[]{"你", oppName});
        onlineGame = true;
        cheatOpen = false;
        moveCount = 0;
        mismatches = 0;
        reported = false;
        resultText = null;
        for (int[] s : seatStats) java.util.Arrays.fill(s, 0);
        chatText[0] = chatText[1] = null;
        pendingMoves.clear();
        pendingStates.clear();
        game.message = ("ranked".equals(mode) ? "排名战" : "休闲池") + "配对成功！对手：" + oppName + "，" + game.message;
        phase = game.current == 0 ? IDLE : REMOTE;
        turnStart = System.nanoTime();
        invalidate();
    }

    private int myShared() {
        return online != null ? online.me() : 0;
    }

    /** Handles the opponent's next move, or adopts their table state, whichever is due. */
    private void pumpRemote() {
        if (!onlineGame || game == null || game.winner >= 0) return;
        if (phase == REMOTE && pendingMoves.containsKey(moveCount)) {
            Map<String, Object> m = pendingMoves.remove(moveCount);
            if (Json.bool(m.get("timeout"))) {
                game.timeoutFoul();
                phase = SYNC;
                pumpRemote();
            } else {
                AI.Shot s = new AI.Shot();
                s.angle = Json.num(m.get("a"), 0);
                s.power = Json.num(m.get("p"), 0.5);
                s.spinX = Json.num(m.get("sx"), 0);
                s.spinY = Json.num(m.get("sy"), 0);
                s.called = (int) Json.num(m.get("call"), -1);
                double cx = Json.num(m.get("cx"), -1), cy = Json.num(m.get("cy"), -1);
                if (cx >= 0) { game.w.x[0] = cx; game.w.y[0] = cy; game.w.on[0] = true; }
                aiShot = s;
                aiFrom = aim;
                aiStart = System.nanoTime();
                remoteShot = true;
                phase = AI_ANIM;
            }
        } else if (phase == SYNC && pendingStates.containsKey(moveCount)) {
            Map<String, Object> st = pendingStates.remove(moveCount);
            // Anti-cheat: our own simulation of their shot must give the same table.
            if (!GameSync.sameTable(GameSync.state(game, myShared()), st)) mismatches++;
            GameSync.apply(game, st, myShared());
            int[] shot = GameSync.readStats(st);
            int opp = 1 - myShared();
            for (int k = 0; k < 4; k++) seatStats[opp][k] += shot[k];
            for (int i = 0; i < World.N; i++) prevOn[i] = game.w.on[i];
            moveCount++;
            nextOnlineTurn();
        }
        invalidate();
    }

    private void nextOnlineTurn() {
        version++;
        calledManual = false;
        remoteShot = false;
        if (game.winner >= 0) {
            phase = OVER;
            sendReport("normal");
            endOnline(false);
            return;
        }
        phase = game.current == 0 ? IDLE : REMOTE;
        turnStart = System.nanoTime();
        lastValidX = game.w.x[0];
        lastValidY = game.w.y[0];
        pumpRemote();
    }

    /** Our account of the finished game for the server. Both phones must send the same one. */
    private void sendReport(String reason) {
        if (online == null || reported) return;
        reported = true;
        int me = myShared();
        int winnerSeat = game.winner == 0 ? me : 1 - me;
        java.util.List<Object> stats = new java.util.ArrayList<>();
        for (int seat = 0; seat < 2; seat++) {
            stats.add(Json.map("pots", (double) seatStats[seat][0], "bank", (double) seatStats[seat][1],
                    "combo", (double) seatStats[seat][2], "fouls", (double) seatStats[seat][3],
                    "left", (double) GameSync.left(game, seat, me)));
        }
        resultText = "正在向服务器确认结果…";
        online.reportResult(Json.map("winner", (double) winnerSeat, "stats", stats, "reason", reason,
                "mismatch", (double) mismatches));
    }

    private void showResult(Map<String, Object> r) {
        if ("void".equals(Json.str(r.get("status")))) {
            resultText = "本局结果无效：" + ("disputed".equals(Json.str(r.get("note"))) ? "双方记录不一致" : "检测到异常");
        } else {
            Map<String, Object> res = Json.obj(r.get("result"));
            if (res != null) {
                java.util.List<?> delta = res.get("delta") instanceof java.util.List ? (java.util.List<?>) res.get("delta") : null;
                java.util.List<?> xp = res.get("xp") instanceof java.util.List ? (java.util.List<?>) res.get("xp") : null;
                int me = myLastSeat;
                int d = delta != null ? (int) Json.num(delta.get(me), 0) : 0;
                int x = xp != null ? (int) Json.num(xp.get(me), 0) : 0;
                resultText = ("ranked".equals(Json.str(res.get("mode"))) ? "排名分 " + (d >= 0 ? "+" : "") + d + "   " : "")
                        + "经验 +" + x;
            }
        }
        refreshMe();
        invalidate();
    }

    private int myLastSeat;

    private void remoteAim(double a, double x, double y) {
        if (phase != REMOTE || game == null) return;
        aim = a;
        if (game.ballInHand && x >= 0 && game.validCuePlacement(x, y)) {
            game.w.x[0] = x;
            game.w.y[0] = y;
        }
        invalidate();
    }

    private void sendAim() {
        if (onlineGame && online != null && phase == IDLE && game.current == 0) {
            online.sendAim(aim, game.w.x[0], game.w.y[0]);
        }
    }

    private void winByDefault(String why, String reason) {
        if (game == null || game.winner >= 0 || !onlineGame) return;
        game.winner = 0;
        game.message = why;
        phase = OVER;
        sendReport(reason);
        endOnline(false);
        invalidate();
    }

    private void forfeit() {
        if (game != null && game.winner < 0) {
            game.winner = 1;
            game.message = "你离开了对局";
            phase = OVER;
            resultText = "ranked".equals(mode) ? "中途离开会被扣排名分" : null;
        }
        endOnline(true);
        leaveConfirm = false;
        screen = MENU;
        refreshMe();
        invalidate();
    }

    /** The 30-second shot clock for online games. */
    private void checkShotClock() {
        if (!onlineGame || game == null || game.winner >= 0) return;
        double t = (System.nanoTime() - turnStart) / 1e9;
        if (phase == IDLE && game.current == 0 && t > SHOT_CLOCK) {
            touchMode = T_NONE;
            spinOpen = false;
            power = 0;
            online.sendMove(moveCount, GameSync.timeoutMove());
            game.timeoutFoul();
            sendMyState();
            moveCount++;
            nextOnlineTurn();
        } else if (phase == REMOTE && t > SHOT_CLOCK + REMOTE_GRACE) {
            winByDefault("对手长时间没有反应，判定你获胜", "dc");
        }
    }

    /** After our shot: count its stats for our seat and send the table plus the stats. */
    private void sendMyState() {
        int[] shot = GameSync.shotStats(game, 0);
        int me = myShared();
        for (int k = 0; k < 4; k++) seatStats[me][k] += shot[k];
        Map<String, Object> st = GameSync.state(game, me);
        GameSync.putStats(st, shot);
        if (online != null) online.sendState(moveCount, st);
    }

    private double shotClockLeft() {
        return Math.max(0, SHOT_CLOCK - (System.nanoTime() - turnStart) / 1e9);
    }

    private void showChat(int side, String text) {
        chatText[side] = text;
        chatAt[side] = System.nanoTime();
        invalidate();
    }

    private void askChat() {
        if (online == null) return;
        final android.widget.EditText input = new android.widget.EditText(getContext());
        input.setSingleLine(true);
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(40)});
        new android.app.AlertDialog.Builder(getContext())
                .setTitle("聊天")
                .setView(input)
                .setPositiveButton("发送", (d, w) -> {
                    String t = input.getText().toString().trim();
                    if (t.isEmpty() || online == null) return;
                    online.sendChat(t);
                    showChat(0, t);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void shoot() {
        shotCalled = game.targetIsEight(0) ? currentCall() : -1;
        if (onlineGame && online != null) {
            online.sendMove(moveCount, GameSync.move(aim, power, spinX, spinY,
                    game.w.x[0], game.w.y[0], shotCalled));
        }
        game.beginShot(aim, power, spinX, spinY);
        suggestPower = -1;
        spinX = spinY = 0;
        lastNs = 0;
        power = 0;
        acc = 0;
        phase = MOVING;
    }

    private void afterShot() {
        if (onlineGame) {
            if (remoteShot) {
                // Their shot finished here: wait for their table state, then carry on.
                phase = SYNC;
                pumpRemote();
            } else {
                sendMyState();
                moveCount++;
                nextOnlineTurn();
            }
            return;
        }
        version++;
        if (game.winner >= 0) {
            phase = OVER;
            return;
        }
        calledManual = false;
        if ("solo".equals(mode)) {
            // Playing yourself: whoever shoots next is always shown as player 0.
            if (game.current == 1) game.swapSides();
            phase = IDLE;
            lastValidX = game.w.x[0];
            lastValidY = game.w.y[0];
            return;
        }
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
        startAuto(false);
    }

    private void startAuto(final boolean oneShot) {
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
                if (!oneShot && !cheatAuto) { phase = IDLE; invalidate(); return; }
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
        checkShotClock();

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
            if (remoteShot) t *= 2.5;   // they already aimed live: just play the stroke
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
            if (overlay != OV_NONE) drawOverlay(c);
            if (leaveConfirm) drawLeaveConfirm(c);
            if (phase == OVER) drawOver(c);
        }
        if (searching) drawSearching(c);
        if (needsFrame()) postInvalidateOnAnimation();
        else if (searching) postInvalidateDelayed(300);
    }

    /** Only keep redrawing while something is animating; otherwise redraw on touch. */
    private boolean needsFrame() {
        if (screen != PLAY || game == null) return false;
        if (phase == MOVING || phase == AI_ANIM || phase == AI_THINK) return true;
        if (onlineGame && (phase == IDLE || phase == REMOTE || phase == SYNC)) return true;
        for (int i = 0; i < World.N; i++) if (dropAt[i] != 0) return true;
        return (System.nanoTime() - messageAt) / 1e9 < 3.6;
    }

    // ---------------------------------------------------------------- main menu

    private final RectF meBtn = new RectF(), rankBtn = new RectF(), friendsBtn = new RectF();
    private final RectF[] modeBtns = {new RectF(), new RectF(), new RectF(), new RectF()};
    private static final String[] MODE_LABELS = {"AI 对战", "排名战", "休闲池", "独战"};
    private static final String[] MODE_SUBS = {"跟电脑打", "真人 · 计排名分", "真人 · 不计分", "自己跟自己打"};
    private static final int[] TIER_COLORS = {0xFFC07A4A, 0xFFB8C0CC, 0xFFE8C04A, 0xFF7FD8E0, 0xFF8AB4FF, 0xFFFF7A7A};

    private void drawMenu(Canvas c) {
        float cx = vw / 2f;
        Account.Profile p = me();

        // Level and name, top left
        float br = vh * 0.055f, bx = 14 * dp + br, by = 12 * dp + br;
        fill.setShader(null);
        fill.setColor(0xFF2E7D4F);
        c.drawCircle(bx, by, br, fill);
        text.setColor(Color.WHITE);
        text.setTextSize(br * 0.62f);
        c.drawText("Lv" + (p != null ? p.level : 1), bx, by + text.getTextSize() * 0.35f, text);
        text.setTextAlign(Paint.Align.LEFT);
        text.setTextSize(vh * 0.045f);
        String nm = displayName();
        c.drawText(nm, bx + br + 10 * dp, by + text.getTextSize() * 0.35f, text);
        meBtn.set(0, 0, bx + br + 14 * dp + text.measureText(nm), by + br + 6 * dp);
        text.setTextAlign(Paint.Align.CENTER);

        // Rank, top centre
        int r = p != null ? p.r : 0;
        int ti = Account.tierIndex(r, myWorldRank);
        String rankLine = Account.tierLabel(r, myWorldRank) + (myWorldRank > 0 ? "   世界 #" + myWorldRank : "");
        text.setTextSize(vh * 0.042f);
        float rw = text.measureText(rankLine) + 40 * dp;
        rankBtn.set(cx - rw / 2, 10 * dp, cx + rw / 2, 10 * dp + vh * 0.1f);
        button(c, rankBtn, "", 0xFF20242C, TIER_COLORS[ti]);
        text.setColor(TIER_COLORS[ti]);
        text.setTextSize(vh * 0.042f);
        c.drawText(rankLine, cx, rankBtn.centerY() + text.getTextSize() * 0.35f, text);

        text.setColor(Color.WHITE);
        text.setTextSize(vh * 0.09f);
        c.drawText("Yixin 撞球", cx, vh * 0.3f, text);

        // AI difficulty
        text.setColor(0xFFA0A8B8);
        text.setTextSize(vh * 0.035f);
        c.drawText("AI 难度", cx, vh * 0.39f, text);
        float bw = vw * 0.09f, gap = vw * 0.012f, bh = vh * 0.08f;
        float total = 5 * bw + 4 * gap;
        float x0 = cx - total / 2, y0 = vh * 0.41f;
        for (int i = 0; i < 5; i++) {
            RectF rr = levelBtns[i];
            rr.set(x0 + i * (bw + gap), y0, x0 + i * (bw + gap) + bw, y0 + bh);
            boolean sel = level == i + 1;
            button(c, rr, AI.LEVEL_NAMES[i], sel ? 0xFF2E7D4F : 0xFF2A2F3A, sel ? 0xFF6FE39B : 0xFF444B5A);
        }

        // Four modes
        float mw = vw * 0.22f, mh = vh * 0.16f, mg = vw * 0.02f;
        int[] bg = {0xFF2E7D4F, 0xFF6A3A12, 0xFF2A4A7A, 0xFF3A2F5A};
        int[] bd = {0xFF6FE39B, 0xFFFFB74D, 0xFF70A0E0, 0xFFB39DDB};
        for (int i = 0; i < 4; i++) {
            float mx = cx + (i % 2 == 0 ? -mw - mg / 2 : mg / 2);
            float my = vh * (i < 2 ? 0.53f : 0.72f);
            modeBtns[i].set(mx, my, mx + mw, my + mh);
            button(c, modeBtns[i], "", bg[i], bd[i]);
            text.setColor(Color.WHITE);
            text.setTextSize(mh * 0.32f);
            c.drawText(MODE_LABELS[i], modeBtns[i].centerX(), my + mh * 0.48f, text);
            text.setColor(0xCCFFFFFF);
            text.setTextSize(mh * 0.19f);
            c.drawText(MODE_SUBS[i], modeBtns[i].centerX(), my + mh * 0.8f, text);
        }

        if (gameInProgress()) {
            continueBtn.set(14 * dp, vh * 0.86f, 14 * dp + vw * 0.17f, vh * 0.96f);
            button(c, continueBtn, onlineGame ? "回到对局" : "继续上一局", 0xFF2E7D4F, 0xFF6FE39B);
        } else continueBtn.setEmpty();
        startBtn.setEmpty();
        onlineBtn.setEmpty();

        friendsBtn.set(vw - 14 * dp - vw * 0.12f, vh * 0.86f, vw - 14 * dp, vh * 0.96f);
        button(c, friendsBtn, "好友", 0xFF2A2F3A, 0xFF70A0E0);

        if (accountError != null) {
            text.setColor(0xFFFF8A80);
            text.setTextSize(vh * 0.03f);
            c.drawText(accountError, cx, vh * 0.94f, text);
        }
        if (overlay != OV_NONE) drawOverlay(c);
    }

    private void startMode(int i) {
        switch (i) {
            case 0:
                mode = "ai";
                breaker = 0;
                newGame();
                break;
            case 1:
                startSearch("ranked");
                break;
            case 2:
                startSearch("casual");
                break;
            default:
                startSolo();
        }
    }

    private void startSolo() {
        endOnline(false);
        mode = "solo";
        startGame(rnd.nextInt(2), rnd, new String[]{"玩家 A", "玩家 B"});
        if (game.current == 1) game.swapSides();
        invalidate();
    }

    // ---------------------------------------------------------------- overlays

    private static final int OV_NONE = 0, OV_PROFILE = 1, OV_BOARD = 2, OV_FRIENDS = 3;
    private int overlay = OV_NONE;
    private Account.Profile shown;
    private boolean shownIsMe, shownIsFriend;
    private int shownRank = -1;
    private java.util.List<Account.Entry> board = new java.util.ArrayList<>();
    private int boardPage;
    private java.util.List<Account.Profile> friendList = new java.util.ArrayList<>(), reqList = new java.util.ArrayList<>();
    private String overlayStatus;
    private boolean overlayLoading;
    private final RectF ovPanel = new RectF(), ovClose = new RectF(), ovA = new RectF(), ovB = new RectF(), ovC = new RectF();
    private final RectF ovPrev = new RectF(), ovNext = new RectF();
    private final java.util.List<RectF> ovRows = new java.util.ArrayList<>();
    private final java.util.List<RectF> ovAccept = new java.util.ArrayList<>(), ovDecline = new java.util.ArrayList<>();

    /** Runs a blocking account call off the UI thread, then refreshes the overlay. */
    private void load(Runnable work) {
        overlayLoading = true;
        overlayStatus = null;
        invalidate();
        new Thread(() -> {
            try {
                work.run();
            } catch (RuntimeException e) {
                Throwable t = e.getCause() != null ? e.getCause() : e;
                post(() -> overlayStatus = t.getMessage());
            }
            post(() -> { overlayLoading = false; invalidate(); });
        }).start();
    }

    private interface Io { void run() throws Exception; }

    private Runnable io(Io f) {
        return () -> {
            try { f.run(); } catch (Exception e) { throw new RuntimeException(e); }
        };
    }

    private void openProfile(String uid) {
        final Account a = account();
        if (a == null) return;
        overlay = OV_PROFILE;
        shown = null;
        shownRank = -1;
        load(io(() -> {
            a.ensureSignedIn();
            boolean self = uid == null || uid.equals(a.uid());
            Account.Profile p = self ? a.loadMe() : a.load(uid);
            if (p == null) throw new Exception(self ? "还没有资料，请先设定名字" : "找不到这个玩家");
            int wr = a.worldRank(p.r);
            boolean fr = !self && a.isFriend(p.uid);
            post(() -> { shown = p; shownIsMe = self; shownIsFriend = fr; shownRank = wr; if (self) myWorldRank = wr; });
        }));
    }

    private void openBoard() {
        final Account a = account();
        if (a == null) return;
        overlay = OV_BOARD;
        boardPage = 0;
        load(io(() -> {
            java.util.List<Account.Entry> l = a.leaderboard();
            Account.Profile p = a.me != null ? a.me : a.loadMe();
            int wr = p != null ? a.worldRank(p.r) : -1;
            post(() -> { board = l; myWorldRank = wr; });
        }));
    }

    private void openFriends() {
        final Account a = account();
        if (a == null) return;
        overlay = OV_FRIENDS;
        load(io(() -> {
            if (a.me == null) a.loadMe();
            java.util.List<Account.Profile> f = a.friends(), q = a.requests();
            post(() -> { friendList = f; reqList = q; });
        }));
    }

    private void drawOverlay(Canvas c) {
        fill.setShader(null);
        fill.setColor(0xC0000000);
        c.drawRect(0, 0, vw, vh, fill);
        ovPanel.set(vw * 0.2f, vh * 0.06f, vw * 0.8f, vh * 0.94f);
        fill.setColor(0xFF1E222A);
        c.drawRoundRect(ovPanel, 16 * dp, 16 * dp, fill);
        ovClose.set(ovPanel.right - vh * 0.11f, ovPanel.top + vh * 0.02f, ovPanel.right - vh * 0.02f, ovPanel.top + vh * 0.11f);
        button(c, ovClose, "✕", 0xFF2A2F3A, 0xFF444B5A);
        ovA.setEmpty(); ovB.setEmpty(); ovC.setEmpty(); ovPrev.setEmpty(); ovNext.setEmpty();
        ovRows.clear(); ovAccept.clear(); ovDecline.clear();
        float left = ovPanel.left + vw * 0.03f, right = ovPanel.right - vw * 0.03f;
        float y = ovPanel.top + vh * 0.1f;
        text.setTextAlign(Paint.Align.LEFT);
        if (overlay == OV_PROFILE) {
            if (shown != null) {
                Account.Profile p = shown;
                text.setColor(Color.WHITE);
                text.setTextSize(vh * 0.06f);
                c.drawText(p.name, left, y, text);
                text.setTextSize(vh * 0.035f);
                text.setColor(0xFF9AA3B5);
                c.drawText("Lv " + p.level + "    ID " + p.code + (shownIsMe ? "" : (account().online(p) ? "    在线" : "")), left, y + vh * 0.06f, text);
                int ti = Account.tierIndex(p.r, shownRank);
                text.setColor(TIER_COLORS[ti]);
                text.setTextSize(vh * 0.05f);
                c.drawText(Account.tierLabel(p.r, shownRank) + (shownRank > 0 ? "    世界 #" + shownRank : ""), left, y + vh * 0.15f, text);
                text.setColor(Color.WHITE);
                text.setTextSize(vh * 0.04f);
                float ly = y + vh * 0.26f;
                c.drawText("排名战  " + p.rg + " 场    胜率 " + p.winRate(p.rw, p.rg), left, ly, text);
                c.drawText("休闲池  " + p.cg + " 场    胜率 " + p.winRate(p.cw, p.cg), left, ly + vh * 0.07f, text);
                c.drawText("总计    " + p.games + " 场    胜率 " + p.winRate(p.wins, p.games), left, ly + vh * 0.14f, text);
                text.setTextAlign(Paint.Align.CENTER);
                float bwid = (right - left - 2 * vw * 0.02f) / 3, byy = ovPanel.bottom - vh * 0.16f;
                if (shownIsMe) {
                    ovA.set(left, byy, left + bwid, byy + vh * 0.11f);
                    button(c, ovA, "改名", 0xFF2A2F3A, 0xFF70A0E0);
                } else {
                    ovA.set(left, byy, left + bwid, byy + vh * 0.11f);
                    button(c, ovA, shownIsFriend ? "删除好友" : "加好友", 0xFF2A4A7A, 0xFF70A0E0);
                    ovB.set(left + bwid + vw * 0.02f, byy, left + 2 * bwid + vw * 0.02f, byy + vh * 0.11f);
                    button(c, ovB, "检举", 0xFF5A2A2A, 0xFFE07070);
                }
            }
        } else if (overlay == OV_BOARD) {
            text.setColor(Color.WHITE);
            text.setTextSize(vh * 0.055f);
            c.drawText("世界排行", left, y, text);
            text.setTextSize(vh * 0.036f);
            float rowH = vh * 0.058f, ry = y + vh * 0.07f;
            int from = boardPage * 10;
            for (int i = from; i < Math.min(board.size(), from + 10); i++) {
                Account.Entry e = board.get(i);
                boolean mine = account() != null && e.uid.equals(account().uid());
                int ti = Account.tierIndex(e.r, e.rank);
                text.setColor(mine ? 0xFFFFD54F : Color.WHITE);
                c.drawText("#" + e.rank, left, ry, text);
                c.drawText(e.name, left + vw * 0.07f, ry, text);
                text.setColor(TIER_COLORS[ti]);
                text.setTextAlign(Paint.Align.RIGHT);
                c.drawText(Account.tierLabel(e.r, e.rank), right, ry, text);
                text.setTextAlign(Paint.Align.LEFT);
                RectF row = new RectF(left, ry - rowH * 0.7f, right, ry + rowH * 0.3f);
                ovRows.add(row);
                ry += rowH;
            }
            if (board.isEmpty() && !overlayLoading) {
                text.setColor(0xFF9AA3B5);
                c.drawText("还没有人打过排名战", left, ry, text);
            }
            text.setTextAlign(Paint.Align.CENTER);
            float byy = ovPanel.bottom - vh * 0.12f;
            if (boardPage > 0) {
                ovPrev.set(left, byy, left + vw * 0.1f, byy + vh * 0.09f);
                button(c, ovPrev, "上一页", 0xFF2A2F3A, 0xFF444B5A);
            }
            if ((boardPage + 1) * 10 < board.size()) {
                ovNext.set(right - vw * 0.1f, byy, right, byy + vh * 0.09f);
                button(c, ovNext, "下一页", 0xFF2A2F3A, 0xFF444B5A);
            }
            Account.Profile p = me();
            text.setColor(0xFFFFD54F);
            text.setTextSize(vh * 0.036f);
            c.drawText("你的排名：" + (myWorldRank > 0 ? (myWorldRank > 1000 ? "1000+" : "#" + myWorldRank) : "—")
                    + "   " + (p != null ? Account.tierLabel(p.r, myWorldRank) : ""), (left + right) / 2, byy + vh * 0.06f, text);
        } else if (overlay == OV_FRIENDS) {
            Account.Profile p = me();
            text.setColor(Color.WHITE);
            text.setTextSize(vh * 0.055f);
            c.drawText("好友", left, y, text);
            text.setTextSize(vh * 0.035f);
            text.setColor(0xFF9AA3B5);
            c.drawText("我的 ID：" + (p != null ? p.code : "—") + "（把它告诉朋友）", left + vw * 0.08f, y, text);
            text.setTextAlign(Paint.Align.CENTER);
            ovA.set(right - vw * 0.13f, y - vh * 0.06f, right - vh * 0.13f, y + vh * 0.02f);
            button(c, ovA, "添加好友", 0xFF2E7D4F, 0xFF6FE39B);
            text.setTextAlign(Paint.Align.LEFT);
            float ry = y + vh * 0.09f, rowH = vh * 0.075f;
            for (Account.Profile q : reqList) {
                if (ry > ovPanel.bottom - rowH) break;
                text.setColor(0xFFFFD54F);
                text.setTextSize(vh * 0.036f);
                c.drawText(q.name + " 想加你为好友", left, ry, text);
                text.setTextAlign(Paint.Align.CENTER);
                RectF ac = new RectF(right - vw * 0.2f, ry - rowH * 0.6f, right - vw * 0.11f, ry + rowH * 0.25f);
                RectF de = new RectF(right - vw * 0.1f, ry - rowH * 0.6f, right, ry + rowH * 0.25f);
                button(c, ac, "接受", 0xFF2E7D4F, 0xFF6FE39B);
                button(c, de, "拒绝", 0xFF2A2F3A, 0xFF444B5A);
                ovAccept.add(ac);
                ovDecline.add(de);
                text.setTextAlign(Paint.Align.LEFT);
                ry += rowH;
            }
            for (Account.Profile f : friendList) {
                if (ry > ovPanel.bottom - rowH * 0.5f) break;
                boolean on = account().online(f);
                fill.setColor(on ? 0xFF6FE39B : 0xFF555B66);
                c.drawCircle(left + 6 * dp, ry - vh * 0.012f, 5 * dp, fill);
                text.setColor(Color.WHITE);
                text.setTextSize(vh * 0.038f);
                c.drawText(f.name + "   Lv " + f.level, left + 18 * dp, ry, text);
                int ti = Account.tierIndex(f.r, -1);
                text.setColor(TIER_COLORS[ti]);
                text.setTextAlign(Paint.Align.RIGHT);
                c.drawText((on ? "在线  " : "离线  ") + Account.tierLabel(f.r, -1), right, ry, text);
                text.setTextAlign(Paint.Align.LEFT);
                ovRows.add(new RectF(left, ry - rowH * 0.7f, right, ry + rowH * 0.3f));
                ry += rowH;
            }
            if (friendList.isEmpty() && reqList.isEmpty() && !overlayLoading) {
                text.setColor(0xFF9AA3B5);
                text.setTextSize(vh * 0.036f);
                c.drawText("还没有好友。按「添加好友」输入朋友的 ID。", left, ry, text);
            }
        }
        text.setTextAlign(Paint.Align.CENTER);
        if (overlayLoading || overlayStatus != null) {
            text.setColor(overlayStatus != null ? 0xFFFF8A80 : 0xFF9AA3B5);
            text.setTextSize(vh * 0.034f);
            c.drawText(overlayStatus != null ? overlayStatus : "载入中…", vw / 2f, ovPanel.bottom - vh * 0.025f, text);
        }
    }

    private boolean overlayTouch(MotionEvent e) {
        if (e.getActionMasked() != MotionEvent.ACTION_UP) return true;
        float x = e.getX(), y = e.getY();
        final Account a = account();
        if (ovClose.contains(x, y) || !ovPanel.contains(x, y)) {
            overlay = OV_NONE;
            return true;
        }
        if (a == null) return true;
        if (overlay == OV_PROFILE && shown != null) {
            final Account.Profile p = shown;
            if (shownIsMe && ovA.contains(x, y)) {
                overlay = OV_NONE;
                askName(true);
            } else if (!shownIsMe && ovA.contains(x, y)) {
                final boolean was = shownIsFriend;
                load(io(() -> {
                    if (was) a.unfriend(p.uid);
                    else a.request(p.uid);
                    post(() -> { shownIsFriend = false; overlayStatus = was ? "已删除好友" : "已送出好友邀请"; });
                }));
            } else if (!shownIsMe && ovB.contains(x, y)) {
                askReport(p);
            }
        } else if (overlay == OV_BOARD) {
            if (ovPrev.contains(x, y)) boardPage--;
            else if (ovNext.contains(x, y)) boardPage++;
            else {
                for (int i = 0; i < ovRows.size(); i++) {
                    if (ovRows.get(i).contains(x, y)) { openProfile(board.get(boardPage * 10 + i).uid); break; }
                }
            }
        } else if (overlay == OV_FRIENDS) {
            if (ovA.contains(x, y)) { askFriendCode(); return true; }
            for (int i = 0; i < ovAccept.size(); i++) {
                final Account.Profile q = reqList.get(i);
                if (ovAccept.get(i).contains(x, y)) { load(io(() -> { a.accept(q.uid); post(this::openFriends); })); return true; }
                if (ovDecline.get(i).contains(x, y)) { load(io(() -> { a.decline(q.uid); post(this::openFriends); })); return true; }
            }
            for (int i = 0; i < ovRows.size() && i < friendList.size(); i++) {
                if (ovRows.get(i).contains(x, y)) { openProfile(friendList.get(i).uid); return true; }
            }
        }
        return true;
    }

    private void askFriendCode() {
        final android.widget.EditText input = new android.widget.EditText(getContext());
        input.setSingleLine(true);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        input.setHint("朋友的 ID（6 位数字）");
        new android.app.AlertDialog.Builder(getContext())
                .setTitle("添加好友")
                .setView(input)
                .setPositiveButton("送出", (d, w) -> {
                    final String code = input.getText().toString().trim();
                    final Account a = account();
                    if (code.isEmpty() || a == null) return;
                    load(io(() -> {
                        String n = a.requestByCode(code);
                        post(() -> overlayStatus = "已向 " + n + " 送出好友邀请");
                    }));
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void askReport(final Account.Profile p) {
        new android.app.AlertDialog.Builder(getContext())
                .setTitle("检举 " + p.name)
                .setItems(Account.REPORT_LABELS, (d, which) -> {
                    final Account a = account();
                    if (a == null) return;
                    final String room = online != null ? online.room() : lastRoom;
                    final String said = chatText[1];
                    load(io(() -> {
                        a.report(p.uid, Account.REPORT_KEYS[which], room, which == 2 ? said : null);
                        post(() -> overlayStatus = "已送出检举，谢谢你的回报");
                    }));
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private String lastRoom;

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
        return phase == AI_ANIM || phase == REMOTE;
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
                && ((phase == IDLE && game.current == 0 && touchMode != T_PLACE) || phase == AI_ANIM || phase == REMOTE);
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
        if (onlineGame) {
            cheatBtn.setEmpty();
            chatBtn.set(vw * 0.5f - vw * 0.05f, hud * 0.18f, vw * 0.5f + vw * 0.05f, hud * 0.82f);
            button(c, chatBtn, "聊天", 0xFF2A4A7A, 0xFF70A0E0);
        } else if ("solo".equals(mode)) {
            cheatBtn.setEmpty();
            chatBtn.setEmpty();
            text.setColor(0xFFB39DDB);
            text.setTextSize(hud * 0.26f);
            c.drawText("独战", vw / 2f, hud * 0.6f, text);
        } else {
            chatBtn.setEmpty();
            cheatBtn.set(vw * 0.5f - vw * 0.05f, hud * 0.18f, vw * 0.5f + vw * 0.05f, hud * 0.82f);
            boolean anyCheat = cheatTraj || cheatPocket || cheatAi || cheatAuto;
            button(c, cheatBtn, "作弊", anyCheat ? 0xFF6A3A12 : 0xFF2A2F3A, anyCheat ? 0xFFFFB74D : 0xFF444B5A);
        }
        String n0 = "solo".equals(mode) ? game.names[0] : displayName();
        String n1 = "ai".equals(mode) ? "AI · " + AI.LEVEL_NAMES[level - 1] : game.names[1];
        playerPanel(c, 0, lx, pw, n0);
        playerPanel(c, 1, rx, pw, n1);
        oppPanel.set(rx, hud * 0.12f, rx + pw, hud * 0.88f);
        // Chat lines under each player's name, fading out.
        for (int side = 0; side < 2; side++) {
            if (chatText[side] == null) continue;
            double age = (System.nanoTime() - chatAt[side]) / 1e9;
            if (age > 7) { chatText[side] = null; continue; }
            int alpha = age < 5 ? 255 : (int) (255 * (7 - age) / 2);
            float cx = (side == 0 ? lx : rx) + pw / 2;
            text.setTextSize(hud * 0.24f);
            float tw = text.measureText(chatText[side]);
            RectF bub = new RectF(cx - tw / 2 - 10 * dp, hud * 0.94f, cx + tw / 2 + 10 * dp, hud * 0.94f + hud * 0.36f);
            fill.setShader(null);
            fill.setColor(0xE0FFFFFF);
            fill.setAlpha(alpha * 0xE0 / 255);
            c.drawRoundRect(bub, bub.height() / 2, bub.height() / 2, fill);
            text.setColor(0xFF111111);
            text.setAlpha(alpha);
            c.drawText(chatText[side], cx, bub.centerY() + text.getTextSize() * 0.35f, text);
            text.setAlpha(255);
        }
    }

    private final RectF chatBtn = new RectF(), oppPanel = new RectF();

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
        if (onlineGame && game.current == p && game.winner < 0 && (phase == IDLE || phase == REMOTE)) {
            double left = shotClockLeft();
            text.setColor(left < 8 ? 0xFFFF5252 : 0xFFFFD54F);
            text.setTextSize(r.height() * 0.4f);
            text.setTextAlign(Paint.Align.RIGHT);
            c.drawText(String.valueOf((int) Math.ceil(left)), r.right - r.height() * 0.3f, r.centerY() + text.getTextSize() * 0.35f, text);
            text.setTextAlign(Paint.Align.CENTER);
            fill.setColor(left < 8 ? 0xFFFF5252 : 0xFF6FE39B);
            c.drawRect(r.left + rad, r.bottom - 3 * dp, r.left + rad + (r.width() - 2 * rad) * (float) (left / SHOT_CLOCK), r.bottom, fill);
        }
        if (game.current == p && phase == SYNC) {
            text.setColor(0xFF9AA3B5);
            text.setTextSize(r.height() * 0.3f);
            text.setTextAlign(Paint.Align.RIGHT);
            c.drawText("同步中…", r.right - r.height() * 0.3f, r.centerY() + text.getTextSize() * 0.35f, text);
            text.setTextAlign(Paint.Align.CENTER);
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
        String title = "solo".equals(mode) ? game.names[game.winner] + " 获胜"
                : game.winner == 0 ? "你赢了！" : (onlineOver() ? oppName + " 获胜" : "AI 获胜");
        if ("solo".equals(mode)) text.setColor(0xFFB39DDB);
        c.drawText(title, vw / 2f, vh * 0.34f, text);
        text.setColor(Color.WHITE);
        text.setTextSize(vh * 0.045f);
        c.drawText(game.message, vw / 2f, vh * 0.45f, text);
        if (resultText != null && onlineOver()) {
            text.setColor(0xFFFFD54F);
            c.drawText(resultText, vw / 2f, vh * 0.54f, text);
        }
        float bw = vw * 0.2f, bh = vh * 0.12f, gap = vw * 0.02f, y = vh * 0.62f;
        againBtn.set(vw / 2f - bw - gap, y, vw / 2f - gap, y + bh);
        overMenuBtn.set(vw / 2f + gap, y, vw / 2f + gap + bw, y + bh);
        button(c, againBtn, onlineOver() ? "再次配对" : "再来一局", 0xFF2E7D4F, 0xFF6FE39B);
        button(c, overMenuBtn, "返回菜单", 0xFF2A2F3A, 0xFF444B5A);
    }

    private boolean onlineOver() {
        return "ranked".equals(mode) || "casual".equals(mode);
    }

    private void drawSearching(Canvas c) {
        fill.setShader(null);
        fill.setColor(0xE0101318);
        c.drawRect(0, 0, vw, vh, fill);
        text.setColor(Color.WHITE);
        text.setTextSize(vh * 0.07f);
        c.drawText("在线配对", vw / 2f, vh * 0.32f, text);
        text.setTextSize(vh * 0.045f);
        text.setColor(0xFFB0B8C8);
        int dots = (int) (System.nanoTime() / 400_000_000L % 4);
        String st = searchStatus;
        if (st.endsWith("…")) st = st.substring(0, st.length() - 1) + "...".substring(0, dots);
        c.drawText(st, vw / 2f, vh * 0.47f, text);
        cancelSearchBtn.set(vw / 2f - vw * 0.1f, vh * 0.62f, vw / 2f + vw * 0.1f, vh * 0.74f);
        button(c, cancelSearchBtn, "取消", 0xFF2A2F3A, 0xFF444B5A);
    }

    private void drawLeaveConfirm(Canvas c) {
        fill.setShader(null);
        fill.setColor(0xC0000000);
        c.drawRect(0, 0, vw, vh, fill);
        text.setColor(Color.WHITE);
        text.setTextSize(vh * 0.06f);
        c.drawText("离开对局会直接判负，确定吗？", vw / 2f, vh * 0.4f, text);
        leaveYes.set(vw / 2f - vw * 0.2f, vh * 0.52f, vw / 2f - vw * 0.02f, vh * 0.64f);
        leaveNo.set(vw / 2f + vw * 0.02f, vh * 0.52f, vw / 2f + vw * 0.2f, vh * 0.64f);
        button(c, leaveYes, "认输离开", 0xFF5A2A2A, 0xFFE07070);
        button(c, leaveNo, "继续对局", 0xFF2E7D4F, 0xFF6FE39B);
    }

    // ---------------------------------------------------------------- cheats

    private void drawPrediction(Canvas c) {
        if (onlineGame) return;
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
        button(c, ab, "自动打这一杆（最多进球）",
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

    /** One automatic shot: picks the shot that pots the most balls and plays it with exact power. */
    private void autoAim() {
        if (phase != IDLE || game.current != 0 || game.winner >= 0) return;
        cheatOpen = false;
        startAuto(true);
    }

    // ---------------------------------------------------------------- input

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        boolean r = handleTouch(e);
        if (e.getActionMasked() == MotionEvent.ACTION_MOVE || e.getActionMasked() == MotionEvent.ACTION_DOWN) sendAim();
        invalidate();
        return r;
    }

    private boolean handleTouch(MotionEvent e) {
        float x = e.getX(), y = e.getY();
        int act = e.getActionMasked();

        if (searching) {
            if (act == MotionEvent.ACTION_UP && cancelSearchBtn.contains(x, y)) cancelSearch();
            return true;
        }
        if (leaveConfirm) {
            if (act == MotionEvent.ACTION_UP) {
                if (leaveYes.contains(x, y)) forfeit();
                else if (leaveNo.contains(x, y)) leaveConfirm = false;
            }
            return true;
        }

        if (overlay != OV_NONE) return overlayTouch(e);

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
                } else if (meBtn.contains(x, y)) {
                    openProfile(null);
                } else if (rankBtn.contains(x, y)) {
                    openBoard();
                } else if (friendsBtn.contains(x, y)) {
                    openFriends();
                } else {
                    for (int i = 0; i < 4; i++) {
                        if (!modeBtns[i].contains(x, y)) continue;
                        if (onlineGame && gameInProgress()) {
                            leaveConfirm = true;
                            screen = PLAY;
                        } else startMode(i);
                    }
                }
                invalidate();
            }
            return true;
        }

        if (phase == OVER) {
            if (act == MotionEvent.ACTION_UP) {
                if (againBtn.contains(x, y)) {
                    if (onlineOver()) startSearch(mode);
                    else if ("solo".equals(mode)) startSolo();
                    else {
                        breaker = 1 - breaker;
                        newGame();
                    }
                } else if (overMenuBtn.contains(x, y)) {
                    screen = MENU;
                }
            }
            return true;
        }

        if (cheatOpen) return cheatTouch(e);
        if (act == MotionEvent.ACTION_DOWN && menuBtn.contains(x, y)) {
            touchMode = T_NONE;
            if (onlineGame) leaveConfirm = true;
            else screen = MENU;
            return true;
        }
        if (act == MotionEvent.ACTION_UP && onlineGame && chatBtn.contains(x, y)) {
            askChat();
            return true;
        }
        if (act == MotionEvent.ACTION_UP && onlineGame && oppUid != null && oppPanel.contains(x, y)) {
            openProfile(oppUid);
            return true;
        }
        if (act == MotionEvent.ACTION_DOWN && !onlineGame && cheatBtn.contains(x, y)) {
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

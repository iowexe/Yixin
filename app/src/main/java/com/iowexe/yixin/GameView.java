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
import android.graphics.BitmapShader;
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
import com.iowexe.yixin.game.Cues;
import com.iowexe.yixin.game.Game;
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

    private final Sfx sfx;
    private Cues.Cue myCue = Cues.ALL[0], remoteCue = Cues.ALL[0];
    private int oppLevel;
    // Settings
    private boolean soundOn = true, powerRight, showRail = true;
    private int volume = 80, fineSens = 50;
    private int settingDrag;   // 0 none, 1 volume, 2 sensitivity
    private final RectF gearBtn = new RectF(), setSoundOn = new RectF(), setSoundOff = new RectF(),
            setVol = new RectF(), setLeft = new RectF(), setRight = new RectF(), setSens = new RectF(),
            setReset = new RectF(), setRailOn = new RectF(), setRailOff = new RectF();

    /** Fine-aim speed multiplier, 0.25x .. 4x with 1x in the middle. */
    private double fineMult() {
        return Math.pow(16, fineSens / 100.0 - 0.5);
    }

    public GameView(Context ctx) {
        super(ctx);
        sfx = new Sfx(ctx);
        dp = ctx.getResources().getDisplayMetrics().density;
        prefs = ctx.getSharedPreferences("yixin", Context.MODE_PRIVATE);
        level = prefs.getInt("level", 3);
        soundOn = prefs.getBoolean("soundOn", true);
        volume = prefs.getInt("volume", 80);
        powerRight = prefs.getBoolean("powerRight", false);
        fineSens = prefs.getInt("fineSens", 50);
        myCue = Cues.byId(prefs.getString("cue", "starter"));
        showRail = prefs.getBoolean("showRail", true);
        sfx.muted = !soundOn;
        sfx.volume = volume / 100f;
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
        if (game.current == 1) startAi(level, false);
        invalidate();
    }

    private void startGame(int breakerLocal, Random rackRnd, String[] names) {
        gen++;
        game = new Game();
        game.names = names;
        game.newRack(breakerLocal, rackRnd);
        balls.reset(game.w, rnd);
        version++;
        for (int i = 0; i < World.N; i++) { prevOn[i] = game.w.on[i]; dropAt[i] = 0; }
        railBalls.clear();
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
            account.backend().appVersion = appVersion();
        }
        return account;
    }

    // ---------------------------------------------------------------- forced update

    private boolean updateRequired;
    private String updateUrl = "https://github.com/iowexe/Yixin/releases/latest";
    private int updateTo;
    private final RectF updateBtn = new RectF();

    @SuppressWarnings("deprecation")
    private int appVersion() {
        try {
            return getContext().getPackageManager().getPackageInfo(getContext().getPackageName(), 0).versionCode;
        } catch (Exception e) {
            return 0;
        }
    }

    /** Locks the game if the server says a newer version is required. */
    private void checkVersion() {
        final Account a = account();
        if (a == null) return;
        new Thread(() -> {
            try {
                a.ensureSignedIn();
                Map<String, Object> v = Json.obj(a.backend().get("meta/version"));
                if (v == null) return;
                int min = (int) Json.num(v.get("min"), 0);
                String url = Json.str(v.get("url"));
                if (min > appVersion()) {
                    post(() -> {
                        updateRequired = true;
                        updateTo = min;
                        if (url != null) updateUrl = url;
                        searching = false;
                        invalidate();
                    });
                }
            } catch (Exception ignored) {
                // Offline: let them play.
            }
        }).start();
    }

    private void drawUpdate(Canvas c) {
        fill.setShader(null);
        fill.setColor(0xF0101318);
        c.drawRect(0, 0, vw, vh, fill);
        text.setTextAlign(Paint.Align.CENTER);
        text.setColor(Color.WHITE);
        text.setTextSize(vh * 0.075f);
        c.drawText("发现新版本", vw / 2f, vh * 0.3f, text);
        text.setColor(0xFFB0B8C8);
        text.setTextSize(vh * 0.042f);
        c.drawText("你的版本：" + appVersion() + "    最新版本：" + updateTo, vw / 2f, vh * 0.42f, text);
        c.drawText("必须更新到最新版本才能继续游戏", vw / 2f, vh * 0.5f, text);
        updateBtn.set(vw / 2f - vw * 0.14f, vh * 0.62f, vw / 2f + vw * 0.14f, vh * 0.76f);
        button(c, updateBtn, "下载更新", 0xFF2E7D4F, 0xFF6FE39B);
        text.setColor(0xFF7A8292);
        text.setTextSize(vh * 0.032f);
        c.drawText("下载完成后直接安装，会覆盖旧版本，资料不会消失", vw / 2f, vh * 0.86f, text);
    }

    private void openUpdate() {
        try {
            android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_VIEW,
                    android.net.Uri.parse(updateUrl));
            i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(i);
        } catch (Exception ignored) { }
    }

    private Account.Profile me() {
        Account a = account();
        return a == null ? null : a.me;
    }

    /** On start: ask for a name the first time, then load the profile and keep presence fresh. */
    private void startAccount() {
        checkVersion();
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
                    checkMail();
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
            @Override public void onMatched(int me, long seed, int br, String opp, String uid, String md, int score, int botLv) {
                post(() -> { if (online == holder[0]) GameView.this.onMatched(me, seed, br, opp, uid, md, score, botLv); });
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
                    if (t != null && t.contains("版本")) checkVersion();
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

    private void onMatched(int me, long seed, int breakerShared, String opp, String uid, String md, int score, int botLv) {
        searching = false;
        botGame = botLv > 0;
        botLevel = Math.max(1, Math.min(5, botLv));
        remoteCue = Cues.ALL[0];
        oppLevel = 0;
        final Account acc = account();
        if (acc != null && uid != null) {
            new Thread(() -> {
                try { final Account.Profile op = acc.load(uid); if (op != null) post(() -> oppLevel = op.level); }
                catch (Exception ignored) { }
            }).start();
        }
        oppName = opp;
        oppUid = uid;
        oppScore = score;
        mode = md;
        myLastSeat = me;
        lastRoom = online != null ? online.room() : null;
        int breakerLocal = breakerShared == me ? 0 : 1;
        startGame(breakerLocal, new Random(seed), new String[]{"你", oppName});
        onlineGame = true;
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
        // The opening table, so the admin replay can show the break. Seat 0 writes it (or we do,
        // against a test bot); both phones rack the same balls from the shared seed.
        if (online != null && (me == 0 || botGame)) online.sendInit(GameSync.state(game, me));
        if (botGame && game.current == 1) startAi(botLevel, true);
        invalidate();
    }

    // TEST ONLY (remove before launch with the server's bots): a bot opponent from the matchmaking
    // pool. This phone plays its shots with the AI; only our report goes to the server.
    private boolean botGame;
    private int botLevel = 3;
    private int shooter;

    private void botAfterShot() {
        int seat = shooter == 0 ? myShared() : 1 - myShared();
        for (int k = 0; k < 4; k++) seatStats[seat][k] += game.lastShot[k];
        if (online != null) online.sendState(moveCount, GameSync.state(game, myShared()));
        moveCount++;
        version++;
        calledManual = false;
        remoteShot = false;
        if (game.winner >= 0) {
            phase = OVER;
            sendReport("normal");
            endOnline(false);
            return;
        }
        turnStart = System.nanoTime();
        lastValidX = game.w.x[0];
        lastValidY = game.w.y[0];
        if (game.current == 1) startAi(botLevel, true);
        else phase = IDLE;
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
                // Their cue must exist, be unlocked at their level, and the shot must fit its stats.
                // Anything else is a modified game: it counts as a mismatch, which the server flags.
                String cueId = Json.str(m.get("cue"));
                remoteCue = Cues.byId(cueId);
                if ((cueId != null && !Cues.known(cueId))
                        || (oppLevel > 0 && remoteCue.level > oppLevel)
                        || s.power > remoteCue.maxPower() + 1e-6
                        || Math.hypot(s.spinX, s.spinY) > remoteCue.maxSpin() * Math.sqrt(2) + 1e-6) {
                    mismatches++;
                }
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
        if (onlineGame && online != null && !botGame && phase == IDLE && game.current == 0) {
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
            if (botGame && onlineGame) sendReport("left");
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
            if (botGame) {
                shooter = 0;
                game.timeoutFoul();
                botAfterShot();
                return;
            }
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
        shooter = game.current;
        // The cue sets the real power and spin range: the bar and the spin picker are fractions of it.
        double effP = power * myCue.maxPower(), effX = spinX * myCue.maxSpin(), effY = spinY * myCue.maxSpin();
        if (onlineGame && online != null) {
            Map<String, Object> mv = GameSync.move(aim, effP, effX, effY, game.w.x[0], game.w.y[0], shotCalled);
            mv.put("cue", myCue.id);
            if (botGame) mv.put("who", (double) myShared());   // recorded for the admin replay only
            online.sendMove(moveCount, mv);
        }
        sfx.cue(power);
        game.beginShot(aim, effP, effX, effY);
        spinX = spinY = 0;
        lastNs = 0;
        power = 0;
        acc = 0;
        phase = MOVING;
    }

    private void afterShot() {
        if (onlineGame && botGame) {
            botAfterShot();
            return;
        }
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
            startAi(level, false);
        } else {
            phase = IDLE;
            lastValidX = game.w.x[0];
            lastValidY = game.w.y[0];
        }
    }

    /** humanLike: take a player's usual time to aim (test bots in online games). */
    private void startAi(int lv, boolean humanLike) {
        phase = AI_THINK;
        final Game snapshot = game.copy();
        final long minMs = humanLike ? 1500 + rnd.nextInt(3500) : 700;
        final long seed = rnd.nextLong();
        final int myGen = gen;
        new Thread(() -> {
            long t0 = System.currentTimeMillis();
            AI.Shot s = new AI(lv, new Random(seed)).think(snapshot);
            long left = minMs - (System.currentTimeMillis() - t0);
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
            game.w.sounds = sfx;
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
                shooter = game.current;
                sfx.cue(aiShot.power);
                if (onlineGame && botGame && online != null) {
                    // The test bot's shot, recorded so the admin replay shows the whole game.
                    Map<String, Object> mv = GameSync.move(aiShot.angle, aiShot.power, aiShot.spinX, aiShot.spinY,
                            game.w.x[0], game.w.y[0], shotCalled);
                    mv.put("who", (double) (1 - myShared()));
                    online.sendMove(moveCount, mv);
                }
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
        RectF leftBar = powerRight ? fineBar : powerBar, rightBar = powerRight ? powerBar : fineBar;
        leftBar.set(left / 2 - bw / 2, by, left / 2 + bw / 2, by + bh);
        rightBar.set(w - left / 2 - bw / 2, by, w - left / 2 + bw / 2, by + bh);
        menuBtn.set(10 * dp, hud * 0.18f, 10 * dp + Math.max(left - 20 * dp, 56 * dp), hud * 0.82f);
        // Pocketed-ball rail between the table and the right-hand bar.
        float gapL = tableRight, gapR = rightBar.left;
        float railW = Math.min((float) (R * sc) * 2.5f, (gapR - gapL) * 0.78f);
        float railCx = (gapL + gapR) / 2;
        float rTop = tableTop + (float) (RAIL * sc) * 0.35f, rBot = tableBottom - (float) (RAIL * sc) * 0.35f;
        if (railW < (float) (R * sc) * 1.3f) rail.setEmpty();
        else rail.set(railCx - railW / 2, rTop, railCx + railW / 2, rBot);
        spinCx = w - left / 2;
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
            if (showRail) drawRail(c);
            drawBalls(c);
            drawGuides(c);
            drawCue(c);
            drawHud(c);
            drawControls(c);
            drawBanner(c);
            if (spinOpen) drawSpinPicker(c);
            if (overlay != OV_NONE) drawOverlay(c);
            if (leaveConfirm) drawLeaveConfirm(c);
            if (phase == OVER) drawOver(c);
        }
        if (searching) drawSearching(c);
        if (updateRequired) drawUpdate(c);
        if (needsFrame()) postInvalidateOnAnimation();
        else if (searching) postInvalidateDelayed(300);
    }

    /** Only keep redrawing while something is animating; otherwise redraw on touch. */
    private boolean needsFrame() {
        if (screen != PLAY || game == null) return false;
        if (phase == MOVING || phase == AI_ANIM || phase == AI_THINK) return true;
        if (onlineGame && (phase == IDLE || phase == REMOTE || phase == SYNC)) return true;
        for (int i = 0; i < World.N; i++) if (dropAt[i] != 0) return true;
        if (showRail) for (int id : railBalls) if ((System.nanoTime() - railAt[id]) / 1e9 < RAIL_ANIM) return true;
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

        float gs = vh * 0.1f;
        gearBtn.set(vw - 14 * dp - gs, 10 * dp, vw - 14 * dp, 10 * dp + gs);
        button(c, gearBtn, "", 0xFF2A2F3A, 0xFF444B5A);
        drawGear(c, gearBtn.centerX(), gearBtn.centerY(), gs * 0.3f);
        invBtn.set(gearBtn.left - 10 * dp - vw * 0.085f, gearBtn.top, gearBtn.left - 10 * dp, gearBtn.bottom);
        button(c, invBtn, "库存", 0xFF2A2F3A, 0xFF70A0E0);
        passBtn.set(invBtn.left - 10 * dp - vw * 0.1f, gearBtn.top, invBtn.left - 10 * dp, gearBtn.bottom);
        button(c, passBtn, "通行证", 0xFF3A2F12, 0xFFFFC94D);
        if (newUnlocks() > 0) badge(c, invBtn.right - 4 * dp, invBtn.top + 4 * dp, newUnlocks());

        friendsBtn.set(vw - 14 * dp - vw * 0.12f, vh * 0.86f, vw - 14 * dp, vh * 0.96f);
        button(c, friendsBtn, "好友", 0xFF2A2F3A, 0xFF70A0E0);
        if (unreadMail > 0) badge(c, friendsBtn.right - 6 * dp, friendsBtn.top + 6 * dp, unreadMail);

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

    private static final int OV_NONE = 0, OV_PROFILE = 1, OV_BOARD = 2, OV_FRIENDS = 3, OV_SETTINGS = 4, OV_MAIL = 5, OV_CUES = 6, OV_PASS = 7;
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

    // ---------------------------------------------------------------- cues and level pass
    private static final int CUES_PER_PAGE = 6, PASS_PER_PAGE = 6;
    private int cuePage, passPage;
    private final RectF invBtn = new RectF(), passBtn = new RectF(), cueBtn = new RectF();

    private int myLevel() {
        Account.Profile p = me();
        return p != null ? Math.max(1, p.level) : 1;
    }

    /** Cues unlocked since the inventory was last opened. */
    private int newUnlocks() {
        int seen = prefs.getInt("cuesSeenLevel", 1), lv = myLevel(), n = 0;
        for (Cues.Cue cv : Cues.ALL) if (cv.level > seen && cv.level <= lv) n++;
        return n;
    }

    private void openCues() {
        overlay = OV_CUES;
        overlayStatus = null;
        int idx = 0;
        for (int i = 0; i < Cues.ALL.length; i++) if (Cues.ALL[i] == myCue) idx = i;
        cuePage = idx / CUES_PER_PAGE;
        prefs.edit().putInt("cuesSeenLevel", myLevel()).apply();
    }

    /** The first pass reward not yet unlocked (or the last one). */
    private int passIndexForLevel() {
        int lv = myLevel();
        for (int i = 0; i < Cues.ALL.length; i++) if (Cues.ALL[i].level > lv) return i;
        return Cues.ALL.length - 1;
    }

    private static int xpFor(int lv) { return 100 + 25 * (lv - 1); }

    /** A cue lying horizontally from (x, y), tip on the left, length w on screen. */
    private void drawCuePreview(Canvas c, Cues.Cue cv, float x, float y, float w) {
        float keepOx = ox, keepOy = oy, keepSc = sc;
        sc = w / 1450f;
        ox = x;
        oy = y;
        cueDir[0] = -1; cueDir[1] = 0; cueDir[2] = 0; cueDir[3] = -1;
        cueDir[4] = 0; cueDir[5] = 0; cueDir[6] = 1450;
        cueWidthK = 2.4;
        drawCueBody(c, cv);
        cueWidthK = 1;
        ox = keepOx; oy = keepOy; sc = keepSc;
    }

    private void statBar(Canvas c, String label, int v, float x, float y, float w, int color) {
        text.setTextAlign(Paint.Align.LEFT);
        text.setColor(0xFF9AA3B5);
        text.setTextSize(vh * 0.026f);
        c.drawText(label, x, y, text);
        float bx = x + vh * 0.075f, bh = vh * 0.014f, bw = w - (bx - x);
        fill.setShader(null);
        fill.setColor(0xFF2A2F3A);
        c.drawRoundRect(bx, y - bh, bx + bw, y, bh / 2, bh / 2, fill);
        fill.setColor(color);
        c.drawRoundRect(bx, y - bh, bx + bw * v / 10f, y, bh / 2, bh / 2, fill);
    }

    private void drawCues(Canvas c, float left, float right, float y) {
        int lv = myLevel();
        text.setTextAlign(Paint.Align.LEFT);
        text.setColor(Color.WHITE);
        text.setTextSize(vh * 0.055f);
        c.drawText("球杆库存", left, y, text);
        text.setColor(0xFF9AA3B5);
        text.setTextSize(vh * 0.034f);
        c.drawText("Lv " + lv + " · 已解锁 " + unlockedCount() + "/" + Cues.ALL.length + (screen == PLAY ? " · 下一杆生效" : ""),
                left + vw * 0.14f, y, text);
        text.setTextAlign(Paint.Align.CENTER);
        ovA.set(right - vw * 0.2f, y - vh * 0.06f, right - vh * 0.13f, y + vh * 0.02f);
        button(c, ovA, "等级通行证", 0xFF3A2F12, 0xFFFFC94D);

        float gap = vw * 0.012f, cw = (right - left - 2 * gap) / 3, ch = vh * 0.285f;
        float top = y + vh * 0.04f;
        for (int k = 0; k < CUES_PER_PAGE; k++) {
            int i = cuePage * CUES_PER_PAGE + k;
            if (i >= Cues.ALL.length) break;
            Cues.Cue cv = Cues.ALL[i];
            boolean owned = lv >= cv.level, using = cv == myCue;
            float cx0 = left + (k % 3) * (cw + gap), cy0 = top + (k / 3) * (ch + gap);
            RectF card = new RectF(cx0, cy0, cx0 + cw, cy0 + ch);
            fill.setShader(null);
            fill.setColor(using ? 0xFF1F3A2A : 0xFF262A33);
            c.drawRoundRect(card, 10 * dp, 10 * dp, fill);
            stroke.setColor(using ? 0xFF6FE39B : owned ? 0xFF444B5A : 0xFF33373F);
            stroke.setStrokeWidth(2 * dp);
            c.drawRoundRect(card, 10 * dp, 10 * dp, stroke);
            float pad = cw * 0.06f;
            text.setTextAlign(Paint.Align.LEFT);
            text.setColor(owned ? Color.WHITE : 0xFF7A808C);
            text.setTextSize(vh * 0.036f);
            c.drawText(cv.name, cx0 + pad, cy0 + ch * 0.17f, text);
            text.setTextAlign(Paint.Align.RIGHT);
            text.setTextSize(vh * 0.027f);
            text.setColor(using ? 0xFF6FE39B : owned ? 0xFF9AA3B5 : 0xFFFFC94D);
            c.drawText(using ? "使用中" : owned ? "点击装备" : "Lv " + cv.level + " 解锁", cx0 + cw - pad, cy0 + ch * 0.17f, text);
            drawCuePreview(c, cv, cx0 + pad, cy0 + ch * 0.32f, cw - 2 * pad);
            if (!owned) {
                fill.setShader(null);
                fill.setColor(0x99262A33);
                c.drawRect(cx0 + pad * 0.5f, cy0 + ch * 0.25f, cx0 + cw - pad * 0.5f, cy0 + ch * 0.4f, fill);
            }
            float sw = cw - 2 * pad;
            statBar(c, "力量", cv.force, cx0 + pad, cy0 + ch * 0.58f, sw, owned ? 0xFFFF8A65 : 0xFF555B66);
            statBar(c, "瞄准", cv.aim, cx0 + pad, cy0 + ch * 0.74f, sw, owned ? 0xFF70A0E0 : 0xFF555B66);
            statBar(c, "旋转", cv.spin, cx0 + pad, cy0 + ch * 0.9f, sw, owned ? 0xFFB39DDB : 0xFF555B66);
            ovRows.add(card);
        }
        pager(c, cuePage, (Cues.ALL.length + CUES_PER_PAGE - 1) / CUES_PER_PAGE);
        text.setTextAlign(Paint.Align.CENTER);
    }

    private int unlockedCount() {
        int n = 0, lv = myLevel();
        for (Cues.Cue cv : Cues.ALL) if (lv >= cv.level) n++;
        return n;
    }

    private void pager(Canvas c, int page, int pages) {
        if (pages <= 1) return;
        float by = ovPanel.bottom - vh * 0.1f, bw = vw * 0.07f;
        ovPrev.set(ovPanel.centerX() - bw * 1.8f, by, ovPanel.centerX() - bw * 0.8f, by + vh * 0.075f);
        ovNext.set(ovPanel.centerX() + bw * 0.8f, by, ovPanel.centerX() + bw * 1.8f, by + vh * 0.075f);
        text.setTextAlign(Paint.Align.CENTER);
        if (page > 0) button(c, ovPrev, "◀", 0xFF2A2F3A, 0xFF444B5A); else ovPrev.setEmpty();
        if (page < pages - 1) button(c, ovNext, "▶", 0xFF2A2F3A, 0xFF444B5A); else ovNext.setEmpty();
        text.setColor(0xFF9AA3B5);
        text.setTextSize(vh * 0.032f);
        c.drawText((page + 1) + " / " + pages, ovPanel.centerX(), by + vh * 0.05f, text);
    }

    private void drawPass(Canvas c, float left, float right, float y) {
        Account.Profile p = me();
        int lv = myLevel();
        text.setTextAlign(Paint.Align.LEFT);
        text.setColor(0xFFFFC94D);
        text.setTextSize(vh * 0.055f);
        c.drawText("等级通行证", left, y, text);
        // Progress to the next level.
        int xp = p != null ? p.xp : 0, into = xp;
        for (int l = 1; l < lv; l++) into -= xpFor(l);
        int need = xpFor(lv);
        into = Math.max(0, Math.min(need, into));
        float bx = left + vw * 0.15f, bw = right - vw * 0.2f - bx - 10 * dp, by = y - vh * 0.022f, bh = vh * 0.022f;
        fill.setShader(null);
        fill.setColor(0xFF2A2F3A);
        c.drawRoundRect(bx, by - bh / 2, bx + bw, by + bh / 2, bh / 2, bh / 2, fill);
        fill.setColor(0xFFFFC94D);
        c.drawRoundRect(bx, by - bh / 2, bx + bw * into / (float) need, by + bh / 2, bh / 2, bh / 2, fill);
        text.setColor(Color.WHITE);
        text.setTextSize(vh * 0.03f);
        c.drawText("Lv " + lv + "   " + into + " / " + need + " 经验", bx, by - bh, text);
        text.setTextAlign(Paint.Align.CENTER);
        ovA.set(right - vw * 0.13f, y - vh * 0.06f, right - vh * 0.13f, y + vh * 0.02f);
        button(c, ovA, "库存", 0xFF2A2F3A, 0xFF70A0E0);

        text.setTextAlign(Paint.Align.LEFT);
        text.setColor(0xFF7A808C);
        text.setTextSize(vh * 0.026f);
        c.drawText("经验来自排名战和休闲池：赢一局 40，输一局 15，每进一球再加 2。", left, y + vh * 0.05f, text);
        text.setTextAlign(Paint.Align.CENTER);
        float rowH = vh * 0.093f, ry = y + vh * 0.075f;
        for (int k = 0; k < PASS_PER_PAGE; k++) {
            int i = passPage * PASS_PER_PAGE + k;
            if (i >= Cues.ALL.length) break;
            Cues.Cue cv = Cues.ALL[i];
            boolean owned = lv >= cv.level;
            RectF row = new RectF(left - 6 * dp, ry, right + 6 * dp, ry + rowH - 8 * dp);
            fill.setShader(null);
            fill.setColor(owned ? 0xFF1F3A2A : 0xFF262A33);
            c.drawRoundRect(row, 8 * dp, 8 * dp, fill);
            // Level badge.
            float bcx = left + rowH * 0.42f, bcy = row.centerY(), br = rowH * 0.34f;
            fill.setColor(owned ? 0xFF2E7D4F : 0xFF3A2F12);
            c.drawCircle(bcx, bcy, br, fill);
            text.setColor(owned ? Color.WHITE : 0xFFFFC94D);
            text.setTextSize(br * 0.62f);
            c.drawText("Lv" + cv.level, bcx, bcy + text.getTextSize() * 0.35f, text);
            text.setTextAlign(Paint.Align.LEFT);
            text.setColor(owned ? Color.WHITE : 0xFFB0B8C8);
            text.setTextSize(vh * 0.036f);
            float nx = bcx + br + 14 * dp;
            c.drawText(cv.name, nx, bcy - vh * 0.004f, text);
            text.setColor(0xFF9AA3B5);
            text.setTextSize(vh * 0.026f);
            c.drawText("力量 " + cv.force + " · 瞄准 " + cv.aim + " · 旋转 " + cv.spin, nx, bcy + vh * 0.032f, text);
            drawCuePreview(c, cv, nx + vw * 0.16f, bcy, (right - nx) - vw * 0.16f - vw * 0.1f);
            text.setTextAlign(Paint.Align.RIGHT);
            text.setTextSize(vh * 0.03f);
            text.setColor(owned ? 0xFF6FE39B : 0xFFFFC94D);
            c.drawText(owned ? "已解锁 ✓" : "还差 " + (cv.level - lv) + " 级", right, bcy + text.getTextSize() * 0.35f, text);
            text.setTextAlign(Paint.Align.CENTER);
            ry += rowH;
        }
        pager(c, passPage, (Cues.ALL.length + PASS_PER_PAGE - 1) / PASS_PER_PAGE);
        text.setTextAlign(Paint.Align.CENTER);
    }

    // ---------------------------------------------------------------- mail
    private java.util.List<Account.Mail> mailList = new java.util.ArrayList<>();
    private Account.Mail mailOpen;
    private volatile int unreadMail;

    private void openMail() {
        final Account a = account();
        if (a == null) return;
        overlay = OV_MAIL;
        mailOpen = null;
        load(io(() -> {
            final java.util.List<Account.Mail> l = a.mail();
            post(() -> { mailList = l; refreshUnread(l); });
        }));
    }

    private void refreshUnread(java.util.List<Account.Mail> l) {
        int n = 0;
        for (Account.Mail m : l) if (!m.read) n++;
        unreadMail = n;
    }

    private void checkMail() {
        final Account a = account();
        if (a == null) return;
        try {
            final int n = a.unreadMail();
            post(() -> { unreadMail = n; invalidate(); });
        } catch (Exception ignored) { }
    }

    private void badge(Canvas c, float cx, float cy, int n) {
        float r = 10 * dp;
        fill.setShader(null);
        fill.setColor(0xFFE53935);
        c.drawCircle(cx, cy, r, fill);
        text.setColor(Color.WHITE);
        text.setTextSize(r * 1.2f);
        text.setTextAlign(Paint.Align.CENTER);
        c.drawText(n > 99 ? "99+" : String.valueOf(n), cx, cy + r * 0.42f, text);
    }

    private void drawMail(Canvas c, float left, float right, float y) {
        text.setTextAlign(Paint.Align.LEFT);
        text.setColor(Color.WHITE);
        text.setTextSize(vh * 0.055f);
        if (mailOpen == null) {
            c.drawText("邮件", left, y, text);
            text.setTextAlign(Paint.Align.CENTER);
            ovA.set(right - vw * 0.13f, y - vh * 0.06f, right - vh * 0.13f, y + vh * 0.02f);
            button(c, ovA, "返回好友", 0xFF2A2F3A, 0xFF444B5A);
            text.setTextAlign(Paint.Align.LEFT);
            float ry = y + vh * 0.11f, rowH = vh * 0.09f;
            java.text.SimpleDateFormat df = new java.text.SimpleDateFormat("MM/dd HH:mm", java.util.Locale.US);
            for (Account.Mail m : mailList) {
                if (ry > ovPanel.bottom - rowH * 0.4f) break;
                RectF row = new RectF(left - 6 * dp, ry - rowH * 0.68f, right + 6 * dp, ry + rowH * 0.28f);
                fill.setShader(null);
                fill.setColor(m.read ? 0xFF242830 : 0xFF2A3342);
                c.drawRoundRect(row, 8 * dp, 8 * dp, fill);
                if (!m.read) {
                    fill.setColor(0xFFE53935);
                    c.drawCircle(left + 6 * dp, ry - vh * 0.013f, 5 * dp, fill);
                }
                text.setColor(m.read ? 0xFFB0B8C8 : Color.WHITE);
                text.setTextSize(vh * 0.04f);
                c.drawText(ellipsize((m.all ? "【公告】" : "") + m.title, right - left - vw * 0.16f), left + 18 * dp, ry, text);
                text.setTextAlign(Paint.Align.RIGHT);
                text.setColor(0xFF9AA3B5);
                text.setTextSize(vh * 0.032f);
                c.drawText(df.format(new java.util.Date(m.t)), right, ry, text);
                text.setTextAlign(Paint.Align.LEFT);
                ovRows.add(row);
                ry += rowH;
            }
            if (mailList.isEmpty() && !overlayLoading) {
                text.setColor(0xFF9AA3B5);
                text.setTextSize(vh * 0.036f);
                c.drawText("没有邮件。", left, ry, text);
            }
        } else {
            Account.Mail m = mailOpen;
            text.setTextSize(vh * 0.05f);
            c.drawText(ellipsize((m.all ? "【公告】" : "") + m.title, right - left - vw * 0.12f), left, y, text);
            text.setColor(0xFF9AA3B5);
            text.setTextSize(vh * 0.032f);
            c.drawText(new java.text.SimpleDateFormat("yyyy/MM/dd HH:mm", java.util.Locale.US).format(new java.util.Date(m.t))
                    + (m.all ? "  · 发给所有玩家" : ""), left, y + vh * 0.055f, text);
            text.setColor(Color.WHITE);
            text.setTextSize(vh * 0.04f);
            float ly = y + vh * 0.14f, lh = vh * 0.058f;
            for (String line : wrap(m.body == null ? "" : m.body, right - left)) {
                if (ly > ovPanel.bottom - vh * 0.16f) { c.drawText("…", left, ly, text); break; }
                c.drawText(line, left, ly, text);
                ly += lh;
            }
            text.setTextAlign(Paint.Align.CENTER);
            float bw = vw * 0.12f, by = ovPanel.bottom - vh * 0.13f;
            ovA.set(ovPanel.centerX() - bw - 6 * dp, by, ovPanel.centerX() - 6 * dp, by + vh * 0.09f);
            ovB.set(ovPanel.centerX() + 6 * dp, by, ovPanel.centerX() + bw + 6 * dp, by + vh * 0.09f);
            button(c, ovA, "返回", 0xFF2A2F3A, 0xFF444B5A);
            button(c, ovB, "删除", 0xFF3A2424, 0xFFE07070);
        }
        text.setTextAlign(Paint.Align.CENTER);
    }

    /** Breaks text into lines that fit the width; works for Chinese (no spaces) and keeps line breaks. */
    private java.util.List<String> wrap(String s, float width) {
        java.util.List<String> out = new java.util.ArrayList<>();
        for (String para : s.split("\n", -1)) {
            StringBuilder line = new StringBuilder();
            for (int i = 0; i < para.length(); i++) {
                char ch = para.charAt(i);
                if (line.length() > 0 && text.measureText(line.toString() + ch) > width) {
                    out.add(line.toString());
                    line.setLength(0);
                }
                line.append(ch);
            }
            out.add(line.toString());
        }
        return out;
    }

    private String ellipsize(String s, float width) {
        if (s == null) return "";
        if (text.measureText(s) <= width) return s;
        String t = s;
        while (t.length() > 1 && text.measureText(t + "…") > width) t = t.substring(0, t.length() - 1);
        return t + "…";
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
        if (overlay == OV_SETTINGS) {
            drawSettings(c, left, right, y);
            text.setTextAlign(Paint.Align.CENTER);
            return;
        }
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
            c.drawText("我的 ID：" + (p != null ? p.code : "—"), left + vw * 0.08f, y, text);
            text.setTextAlign(Paint.Align.CENTER);
            ovA.set(right - vw * 0.13f, y - vh * 0.06f, right - vh * 0.13f, y + vh * 0.02f);
            button(c, ovA, "添加好友", 0xFF2E7D4F, 0xFF6FE39B);
            ovB.set(ovA.left - vw * 0.11f, ovA.top, ovA.left - vw * 0.01f, ovA.bottom);
            button(c, ovB, "邮件", 0xFF2A2F3A, 0xFF70A0E0);
            if (unreadMail > 0) badge(c, ovB.right - 4 * dp, ovB.top + 4 * dp, unreadMail);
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
        } else if (overlay == OV_MAIL) {
            drawMail(c, left, right, y);
        } else if (overlay == OV_CUES) {
            drawCues(c, left, right, y);
        } else if (overlay == OV_PASS) {
            drawPass(c, left, right, y);
        }
        text.setTextAlign(Paint.Align.CENTER);
        if (overlayLoading || overlayStatus != null) {
            text.setColor(overlayStatus != null ? 0xFFFF8A80 : 0xFF9AA3B5);
            text.setTextSize(vh * 0.034f);
            c.drawText(overlayStatus != null ? overlayStatus : "载入中…", vw / 2f, ovPanel.bottom - vh * 0.025f, text);
        }
    }

    private void drawSettings(Canvas c, float left, float right, float y) {
        text.setColor(Color.WHITE);
        text.setTextSize(vh * 0.06f);
        c.drawText("设定", left, y, text);

        float rowH = vh * 0.118f, ctlL = left + (right - left) * 0.36f, bh = vh * 0.085f;
        float gap = 10 * dp, half = (right - ctlL - gap) / 2;
        String[] labels = {"音效", "音量", "力度条位置", "微调灵敏度", "进球轨道"};
        float[] cy = new float[5];
        for (int i = 0; i < 5; i++) {
            cy[i] = y + vh * 0.02f + rowH * i + rowH / 2;
            text.setTextAlign(Paint.Align.LEFT);
            text.setColor(0xFFC8CFDC);
            text.setTextSize(vh * 0.042f);
            c.drawText(labels[i], left, cy[i] + text.getTextSize() * 0.35f, text);
        }
        text.setTextAlign(Paint.Align.CENTER);

        setSoundOn.set(ctlL, cy[0] - bh / 2, ctlL + half, cy[0] + bh / 2);
        setSoundOff.set(ctlL + half + gap, cy[0] - bh / 2, right, cy[0] + bh / 2);
        toggle(c, setSoundOn, "开", soundOn);
        toggle(c, setSoundOff, "关", !soundOn);

        setVol.set(ctlL, cy[1] - bh / 2, right - vw * 0.06f, cy[1] + bh / 2);
        slider(c, setVol, volume / 100f, soundOn ? 0xFF6FE39B : 0xFF5A6070);
        text.setTextAlign(Paint.Align.RIGHT);
        text.setColor(Color.WHITE);
        text.setTextSize(vh * 0.038f);
        c.drawText(String.valueOf(volume), right, cy[1] + text.getTextSize() * 0.35f, text);

        setLeft.set(ctlL, cy[2] - bh / 2, ctlL + half, cy[2] + bh / 2);
        setRight.set(ctlL + half + gap, cy[2] - bh / 2, right, cy[2] + bh / 2);
        text.setTextAlign(Paint.Align.CENTER);
        toggle(c, setLeft, "左侧", !powerRight);
        toggle(c, setRight, "右侧", powerRight);

        setSens.set(ctlL, cy[3] - bh / 2, right - vw * 0.06f, cy[3] + bh / 2);
        slider(c, setSens, fineSens / 100f, 0xFF70A0E0);
        text.setTextAlign(Paint.Align.RIGHT);
        text.setColor(Color.WHITE);
        text.setTextSize(vh * 0.038f);
        c.drawText(String.format(java.util.Locale.US, "x%.1f", fineMult()), right, cy[3] + text.getTextSize() * 0.35f, text);
        text.setTextAlign(Paint.Align.CENTER);

        setRailOn.set(ctlL, cy[4] - bh / 2, ctlL + half, cy[4] + bh / 2);
        setRailOff.set(ctlL + half + gap, cy[4] - bh / 2, right, cy[4] + bh / 2);
        toggle(c, setRailOn, "显示", showRail);
        toggle(c, setRailOff, "隐藏", !showRail);

        float rw = vw * 0.16f;
        setReset.set(ovPanel.centerX() - rw / 2, ovPanel.bottom - vh * 0.13f, ovPanel.centerX() + rw / 2, ovPanel.bottom - vh * 0.04f);
        button(c, setReset, "恢复默认", 0xFF2A2F3A, 0xFF444B5A);
    }

    private void toggle(Canvas c, RectF r, String label, boolean on) {
        button(c, r, label, on ? 0xFF2E7D4F : 0xFF2A2F3A, on ? 0xFF6FE39B : 0xFF444B5A);
    }

    private void slider(Canvas c, RectF r, float v, int color) {
        float cyy = r.centerY(), th = 6 * dp, kr = r.height() * 0.32f;
        float x0 = r.left + kr, x1 = r.right - kr, kx = x0 + (x1 - x0) * v;
        fill.setShader(null);
        fill.setColor(0xFF2A2F3A);
        c.drawRoundRect(x0, cyy - th / 2, x1, cyy + th / 2, th / 2, th / 2, fill);
        fill.setColor(color);
        c.drawRoundRect(x0, cyy - th / 2, kx, cyy + th / 2, th / 2, th / 2, fill);
        fill.setColor(Color.WHITE);
        c.drawCircle(kx, cyy, kr, fill);
        stroke.setColor(color);
        stroke.setStrokeWidth(2 * dp);
        c.drawCircle(kx, cyy, kr, stroke);
    }

    private int sliderValue(RectF r, float x) {
        float kr = r.height() * 0.32f;
        float v = (x - r.left - kr) / (r.width() - 2 * kr);
        return Math.round(Math.max(0, Math.min(1, v)) * 100);
    }

    private void drawGear(Canvas c, float cx, float cy, float r) {
        path.reset();
        int teeth = 8;
        for (int i = 0; i < teeth * 4; i++) {
            double a = Math.PI * 2 * i / (teeth * 4) - Math.PI / 2;
            float rr = (i % 4 == 0 || i % 4 == 1) ? r : r * 0.74f;
            float px = cx + (float) Math.cos(a) * rr, py = cy + (float) Math.sin(a) * rr;
            if (i == 0) path.moveTo(px, py); else path.lineTo(px, py);
        }
        path.close();
        fill.setShader(null);
        fill.setColor(0xFFC8CFDC);
        c.drawPath(path, fill);
        fill.setColor(0xFF2A2F3A);
        c.drawCircle(cx, cy, r * 0.34f, fill);
    }

    private void settingsTouch(MotionEvent e) {
        float x = e.getX(), y = e.getY();
        int act = e.getActionMasked();
        if (act == MotionEvent.ACTION_DOWN) {
            if (setVol.contains(x, y)) settingDrag = 1;
            else if (setSens.contains(x, y)) settingDrag = 2;
        }
        if (settingDrag != 0 && (act == MotionEvent.ACTION_DOWN || act == MotionEvent.ACTION_MOVE || act == MotionEvent.ACTION_UP)) {
            if (settingDrag == 1) { volume = sliderValue(setVol, x); sfx.volume = volume / 100f; }
            else fineSens = sliderValue(setSens, x);
        }
        if (act == MotionEvent.ACTION_CANCEL) settingDrag = 0;
        if (act != MotionEvent.ACTION_UP) return;
        if (settingDrag != 0) {
            if (settingDrag == 1) sfx.hit(World.Sounds.BALL, 1600);
            settingDrag = 0;
            saveSettings();
            return;
        }
        if (tap(ovClose, x, y) || !tap(ovPanel, x, y)) {
            overlay = OV_NONE;
            return;
        }
        boolean relayout = false;
        if (tap(setSoundOn, x, y)) { soundOn = true; sfx.muted = false; sfx.hit(World.Sounds.BALL, 1600); }
        else if (tap(setSoundOff, x, y)) { soundOn = false; sfx.muted = true; }
        else if (tap(setLeft, x, y)) { relayout = powerRight; powerRight = false; }
        else if (tap(setRight, x, y)) { relayout = !powerRight; powerRight = true; }
        else if (tap(setRailOn, x, y)) showRail = true;
        else if (tap(setRailOff, x, y)) showRail = false;
        else if (tap(setReset, x, y)) {
            relayout = powerRight;
            soundOn = true; volume = 80; powerRight = false; fineSens = 50; showRail = true;
            sfx.muted = false; sfx.volume = 0.8f;
        }
        saveSettings();
        if (relayout && vw > 0) onSizeChanged(vw, vh, vw, vh);
    }

    private void saveSettings() {
        prefs.edit().putBoolean("soundOn", soundOn).putInt("volume", volume)
                .putBoolean("powerRight", powerRight).putInt("fineSens", fineSens)
                .putBoolean("showRail", showRail).apply();
    }

    private boolean overlayTouch(MotionEvent e) {
        if (overlay == OV_SETTINGS) { settingsTouch(e); return true; }
        if (e.getActionMasked() != MotionEvent.ACTION_UP) return true;
        float x = e.getX(), y = e.getY();
        final Account a = account();
        if (tap(ovClose, x, y) || !tap(ovPanel, x, y)) {
            overlay = OV_NONE;
            return true;
        }
        if (a == null) return true;
        if (overlay == OV_PROFILE && shown != null) {
            final Account.Profile p = shown;
            if (shownIsMe && tap(ovA, x, y)) {
                overlay = OV_NONE;
                askName(true);
            } else if (!shownIsMe && tap(ovA, x, y)) {
                final boolean was = shownIsFriend;
                load(io(() -> {
                    if (was) a.unfriend(p.uid);
                    else a.request(p.uid);
                    post(() -> { shownIsFriend = false; overlayStatus = was ? "已删除好友" : "已送出好友邀请"; });
                }));
            } else if (!shownIsMe && tap(ovB, x, y)) {
                askReport(p);
            }
        } else if (overlay == OV_BOARD) {
            if (tap(ovPrev, x, y)) boardPage--;
            else if (tap(ovNext, x, y)) boardPage++;
            else {
                for (int i = 0; i < ovRows.size(); i++) {
                    if (tap(ovRows.get(i), x, y)) { openProfile(board.get(boardPage * 10 + i).uid); break; }
                }
            }
        } else if (overlay == OV_CUES || overlay == OV_PASS) {
            int pages = (Cues.ALL.length + PASS_PER_PAGE - 1) / PASS_PER_PAGE;
            if (overlay == OV_CUES) pages = (Cues.ALL.length + CUES_PER_PAGE - 1) / CUES_PER_PAGE;
            if (tap(ovPrev, x, y)) { if (overlay == OV_CUES) cuePage = Math.max(0, cuePage - 1); else passPage = Math.max(0, passPage - 1); return true; }
            if (tap(ovNext, x, y)) { if (overlay == OV_CUES) cuePage = Math.min(pages - 1, cuePage + 1); else passPage = Math.min(pages - 1, passPage + 1); return true; }
            if (tap(ovA, x, y)) { if (overlay == OV_CUES) { overlay = OV_PASS; passPage = Math.max(0, passIndexForLevel() / PASS_PER_PAGE); } else openCues(); return true; }
            if (overlay == OV_CUES) {
                for (int i = 0; i < ovRows.size(); i++) {
                    if (!tap(ovRows.get(i), x, y)) continue;
                    Cues.Cue cv = Cues.ALL[cuePage * CUES_PER_PAGE + i];
                    if (myLevel() >= cv.level) {
                        myCue = cv;
                        prefs.edit().putString("cue", cv.id).apply();
                        overlayStatus = "已装备 " + cv.name;
                    } else {
                        overlayStatus = cv.name + " 在 Lv " + cv.level + " 解锁（你现在 Lv " + myLevel() + "）";
                    }
                    return true;
                }
            }
            return true;
        } else if (overlay == OV_MAIL) {
            if (mailOpen == null) {
                if (tap(ovA, x, y)) { openFriends(); return true; }
                for (int i = 0; i < ovRows.size() && i < mailList.size(); i++) {
                    if (tap(ovRows.get(i), x, y)) {
                        final Account.Mail m = mailList.get(i);
                        mailOpen = m;
                        if (!m.read) load(io(() -> { a.markRead(m); final int n = a.unreadMail(); post(() -> unreadMail = n); }));
                        return true;
                    }
                }
            } else {
                if (tap(ovA, x, y)) { mailOpen = null; return true; }
                if (tap(ovB, x, y)) {
                    final Account.Mail m = mailOpen;
                    mailOpen = null;
                    load(io(() -> {
                        a.deleteMail(m);
                        final java.util.List<Account.Mail> l = a.mail();
                        post(() -> { mailList = l; refreshUnread(l); overlayStatus = "已删除"; });
                    }));
                    return true;
                }
            }
        } else if (overlay == OV_FRIENDS) {
            if (tap(ovA, x, y)) { askFriendCode(); return true; }
            if (tap(ovB, x, y)) { openMail(); return true; }
            for (int i = 0; i < ovAccept.size(); i++) {
                final Account.Profile q = reqList.get(i);
                if (tap(ovAccept.get(i), x, y)) { load(io(() -> { a.accept(q.uid); post(this::openFriends); })); return true; }
                if (tap(ovDecline.get(i), x, y)) { load(io(() -> { a.decline(q.uid); post(this::openFriends); })); return true; }
            }
            for (int i = 0; i < ovRows.size() && i < friendList.size(); i++) {
                if (tap(ovRows.get(i), x, y)) { openProfile(friendList.get(i).uid); return true; }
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
        float railR = (float) (RAIL * sc * 0.55);

        // Mahogany rail with mitred grain, then varnish sheen and bevels. The grain is computed in
        // the background (it takes a while on a phone); until it's ready the rail is plain wood.
        boolean texReady = railPx != null && texForW == vw && texForH == vh;
        if (texReady) {
            Bitmap wood = Bitmap.createBitmap(railW, railH, Bitmap.Config.ARGB_8888);
            wood.setPixels(railPx, 0, railW, 0, 0, railW, railH);
            c.save();
            c.scale(TEX_SCALE, TEX_SCALE, 0, 0);
            c.drawBitmap(wood, 0, 0, texPaint);
            c.restore();
            wood.recycle();
        } else {
            startTextures(railR);
            fill.setColor(0xFFFFFFFF);
            fill.setShader(new LinearGradient(0, tableTop, 0, tableBottom,
                    new int[]{0xFF8A5530, 0xFF6B3E1E, 0xFF4E2B13}, null, Shader.TileMode.CLAMP));
            c.drawRoundRect(tableLeft, tableTop, tableRight, tableBottom, railR, railR, fill);
            fill.setShader(null);
        }
        fill.setColor(0xFFFFFFFF);
        fill.setShader(new LinearGradient(0, tableTop, 0, tableBottom,
                new int[]{0x38FFFFFF, 0x00FFFFFF, 0x00000000, 0x30000000},
                new float[]{0f, 0.06f, 0.9f, 1f}, Shader.TileMode.CLAMP));
        c.drawRoundRect(tableLeft, tableTop, tableRight, tableBottom, railR, railR, fill);
        fill.setShader(null);
        stroke.setColor(0x55FFE0B0);
        stroke.setStrokeWidth(1 * dp);
        c.drawRoundRect(tableLeft + 1.5f * dp, tableTop + 1.5f * dp, tableRight - 1.5f * dp, tableBottom - 1.5f * dp,
                railR, railR, stroke);
        stroke.setColor(0x80000000);
        stroke.setStrokeWidth(1.5f * dp);
        c.drawRoundRect(tableLeft, tableTop, tableRight, tableBottom, railR, railR, stroke);
        // Inner edge where the rail meets the cushion.
        double ie = CUSH + 4;
        stroke.setColor(0x66000000);
        stroke.setStrokeWidth(2.5f * dp);
        c.drawRect(sx(-ie), sy(-ie), sx(W + ie), sy(H + ie), stroke);
        stroke.setColor(0x30FFD9A0);
        stroke.setStrokeWidth(1 * dp);
        c.drawRect(sx(-ie) - 2 * dp, sy(-ie) - 2 * dp, sx(W + ie) + 2 * dp, sy(H + ie) + 2 * dp, stroke);

        // Leather pocket shells over the rail, then the deep holes.
        for (int k = 0; k < 6; k++) {
            float hx = sx(HOLE[k][0]), hy = sy(HOLE[k][1]), hr = (float) (HOLE_R[k] * sc);
            c.save();
            path.reset();
            path.addCircle(hx, hy, hr * 1.42f, Path.Direction.CW);
            c.clipRect(new RectF(tableLeft, tableTop, tableRight, tableBottom));
            fill.setColor(0xFFFFFFFF);
            fill.setShader(new RadialGradient(hx - hr * 0.35f, hy - hr * 0.45f, hr * 1.9f,
                    new int[]{0xFF4A3A2C, 0xFF261C14, 0xFF120D09},
                    new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
            c.drawPath(path, fill);
            fill.setShader(null);
            stroke.setColor(0x50000000);
            stroke.setStrokeWidth(1.2f * dp);
            c.drawCircle(hx, hy, hr * 1.42f, stroke);
            c.restore();

            fill.setColor(0xFFFFFFFF);

            fill.setShader(new RadialGradient(hx, hy, hr * 1.15f,
                    new int[]{0xFF000000, 0xFF050505, 0xFF262626},
                    new float[]{0f, 0.6f, 1f}, Shader.TileMode.CLAMP));
            c.drawPath(holePath(k), fill);
            fill.setShader(null);
            stroke.setColor(0xFF0A0806);
            stroke.setStrokeWidth((float) (5 * sc));
            c.drawCircle(hx, hy, hr, stroke);
            stroke.setColor(0x26FFFFFF);
            stroke.setStrokeWidth(1 * dp);
            c.drawCircle(hx, hy, hr + 2.5f * (float) sc, stroke);
        }

        // Cloth: woven texture under a soft overhead light.
        if (feltShader == null && feltPx != null) {
            int n = FELT_TILE;
            Bitmap tile = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888);
            tile.setPixels(feltPx, 0, n, 0, 0, n, n);
            feltShader = new BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        }
        Path felt = poly(JAW_C, 0, W - JAW_C, 0, W, JAW_C, W, H - JAW_C,
                W - JAW_C, H, JAW_C, H, 0, H - JAW_C, 0, JAW_C);
        if (feltShader != null) { fill.setColor(0xFFFFFFFF); fill.setShader(feltShader); }
        else fill.setColor(0xFF1E7A46);
        c.drawPath(felt, fill);
        fill.setColor(0xFFFFFFFF);
        fill.setShader(new RadialGradient(sx(W / 2), sy(H / 2), (float) (W * sc * 0.62),
                new int[]{0x2A6CF0A0, 0x0A40C080, 0x00000000, 0x48000000},
                new float[]{0f, 0.35f, 0.6f, 1f}, Shader.TileMode.CLAMP));
        c.drawPath(felt, fill);
        fill.setShader(null);

        // The cushions cast a soft shadow onto the cloth.
        float sh = (float) (22 * sc);
        shadeStrip(c, sx(0), sy(0), sx(W), sy(0) + sh, 0, 1);
        shadeStrip(c, sx(0), sy(H) - sh, sx(W), sy(H), 0, -1);
        shadeStrip(c, sx(0), sy(0), sx(0) + sh, sy(H), 1, 0);
        shadeStrip(c, sx(W) - sh, sy(0), sx(W), sy(H), -1, 0);

        // Cushions, angled into each pocket: cloth-covered rubber, darker as it turns away.
        double t = CUSH, mc = JAW_C, ms = JAW_S;
        Path[] cushions = {
                poly(mc, 0, W / 2 - ms, 0, W / 2 - ms + 6, -t, mc - t, -t),
                poly(W / 2 + ms, 0, W - mc, 0, W - mc + t, -t, W / 2 + ms - 6, -t),
                poly(mc, H, W / 2 - ms, H, W / 2 - ms + 6, H + t, mc - t, H + t),
                poly(W / 2 + ms, H, W - mc, H, W - mc + t, H + t, W / 2 + ms - 6, H + t),
                poly(0, mc, 0, H - mc, -t, H - mc + t, -t, mc - t),
                poly(W, mc, W, H - mc, W + t, H - mc + t, W + t, mc - t),
        };
        float[][] cushDir = {{0, -1}, {0, -1}, {0, 1}, {0, 1}, {-1, 0}, {1, 0}};
        for (int i = 0; i < cushions.length; i++) {
            if (feltShader != null) { fill.setColor(0xFFFFFFFF); fill.setShader(feltShader); }
            else { fill.setShader(null); fill.setColor(0xFF1E7A46); }
            c.drawPath(cushions[i], fill);
            // Nose (next to the cloth) catches light, the back is in shade.
            float nx0, ny0, nx1, ny1;
            if (cushDir[i][1] != 0) {
                float y0 = sy(cushDir[i][1] < 0 ? 0 : H);
                nx0 = 0; nx1 = 0; ny0 = y0; ny1 = y0 + cushDir[i][1] * (float) (t * sc);
            } else {
                float x0 = sx(cushDir[i][0] < 0 ? 0 : W);
                ny0 = 0; ny1 = 0; nx0 = x0; nx1 = x0 + cushDir[i][0] * (float) (t * sc);
            }
            fill.setColor(0xFFFFFFFF);
            fill.setShader(new LinearGradient(nx0, ny0, nx1, ny1,
                    new int[]{0x1AFFFFFF, 0x30000000, 0x70000000},
                    new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
            c.drawPath(cushions[i], fill);
        }
        fill.setShader(null);
        stroke.setColor(0x7048C080);
        stroke.setStrokeWidth(1.2f * dp);
        c.drawLine(sx(mc), sy(0), sx(W / 2 - ms), sy(0), stroke);
        c.drawLine(sx(W / 2 + ms), sy(0), sx(W - mc), sy(0), stroke);
        c.drawLine(sx(mc), sy(H), sx(W / 2 - ms), sy(H), stroke);
        c.drawLine(sx(W / 2 + ms), sy(H), sx(W - mc), sy(H), stroke);
        c.drawLine(sx(0), sy(mc), sx(0), sy(H - mc), stroke);
        c.drawLine(sx(W), sy(mc), sx(W), sy(H - mc), stroke);

        // Mother-of-pearl diamond sights.
        double dm = (RAIL + CUSH) / 2;
        for (int i = 1; i < 8; i++) {
            if (i == 4) continue;
            drawSight(c, sx(W * i / 8), sy(-dm));
            drawSight(c, sx(W * i / 8), sy(H + dm));
        }
        for (int i = 1; i < 4; i++) {
            drawSight(c, sx(-dm), sy(H * i / 4));
            drawSight(c, sx(W + dm), sy(H * i / 4));
        }

        // Head string and foot spot
        stroke.setColor(0x26FFFFFF);
        stroke.setStrokeWidth(1 * dp);
        c.drawLine(sx(HEAD_X), sy(0), sx(HEAD_X), sy(H), stroke);
        fill.setColor(0x55FFFFFF);
        c.drawCircle(sx(Table.FOOT_X), sy(H / 2), 2 * dp, fill);
    }

    private BitmapShader feltShader;

    // Textures are generated off the UI thread, at half resolution for the rail (wood grain is soft).
    private static final float TEX_SCALE = 2f;
    private static final int FELT_TILE = 256;
    private final Paint texPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private int[] railPx, feltPx;
    private int railW, railH, texForW, texForH;
    private boolean texBuilding;

    private void startTextures(float railR) {
        if (texBuilding || vw <= 0 || vh <= 0) return;
        texBuilding = true;
        final int w = vw, h = vh;
        final float k = 1f / TEX_SCALE;
        final int tw = (int) Math.ceil(w * k), th = (int) Math.ceil(h * k);
        final float l = tableLeft * k, t = tableTop * k, r = tableRight * k, b = tableBottom * k, cr = railR * k, d = dp * k;
        final boolean needFelt = feltPx == null;
        Thread th0 = new Thread(() -> {
            int[] felt = needFelt ? Textures.feltTile(FELT_TILE) : null;
            int[] rail = Textures.rail(tw, th, l, t, r, b, cr, d);
            post(() -> {
                if (felt != null) feltPx = felt;
                railPx = rail;
                railW = tw;
                railH = th;
                texForW = w;
                texForH = h;
                texBuilding = false;
                tableBmp = null;   // redraw the table with the textures
                invalidate();
            });
        }, "table-textures");
        th0.setPriority(Thread.MIN_PRIORITY);
        th0.start();
    }

    /** A shadow that fades away from the edge on the side (dx, dy) points from. */
    private void shadeStrip(Canvas c, float l, float t, float r, float b, int dx, int dy) {
        float x0 = dx > 0 ? l : r, x1 = dx > 0 ? r : l, y0 = dy > 0 ? t : b, y1 = dy > 0 ? b : t;
        if (dx == 0) { x0 = x1 = l; }
        if (dy == 0) { y0 = y1 = t; }
        fill.setColor(0xFFFFFFFF);
        fill.setShader(new LinearGradient(x0, y0, x1, y1, 0x58000000, 0x00000000, Shader.TileMode.CLAMP));
        c.drawRect(l, t, r, b, fill);
        fill.setShader(null);
    }

    private void drawSight(Canvas c, float x, float y) {
        float k = 3.2f * dp;
        path.reset();
        path.moveTo(x, y - k);
        path.lineTo(x + k * 0.62f, y);
        path.lineTo(x, y + k);
        path.lineTo(x - k * 0.62f, y);
        path.close();
        fill.setColor(0xFFFFFFFF);
        fill.setShader(new RadialGradient(x - k * 0.25f, y - k * 0.35f, k * 1.3f,
                new int[]{0xFFFFFFFF, 0xFFE6DFD0, 0xFFA8B4C0}, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        c.drawPath(path, fill);
        fill.setShader(null);
        stroke.setColor(0x80000000);
        stroke.setStrokeWidth(0.8f * dp);
        c.drawPath(path, stroke);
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

    // ---------------------------------------------------------------- pocketed-ball rail

    private static final double RAIL_ANIM = 0.75;
    private final java.util.ArrayList<Integer> railBalls = new java.util.ArrayList<>();
    private final long[] railAt = new long[World.N];
    private final RectF rail = new RectF();

    /** Keeps the rail in step with the table (e.g. after an online state is adopted). */
    private void syncRail() {
        for (int k = railBalls.size() - 1; k >= 0; k--) if (game.w.on[railBalls.get(k)]) railBalls.remove(k);
        for (int i = 1; i < World.N; i++) {
            if (!game.w.on[i] && !railBalls.contains(i) && dropAt[i] == 0) {
                railBalls.add(i);
                railAt[i] = System.nanoTime();
            }
        }
    }

    private void drawRail(Canvas c) {
        if (rail.isEmpty()) return;
        syncRail();
        float w = rail.width(), rad = w / 2;
        // Frame and the dark tube inside it.
        fill.setShader(new LinearGradient(rail.left, 0, rail.right, 0,
                new int[]{0xFF3A2416, 0xFF6B4428, 0xFF3A2416}, null, Shader.TileMode.CLAMP));
        c.drawRoundRect(rail, rad, rad, fill);
        float in = w * 0.1f;
        RectF tube = new RectF(rail.left + in, rail.top + in, rail.right - in, rail.bottom - in);
        float tr = tube.width() / 2;
        fill.setShader(new LinearGradient(tube.left, 0, tube.right, 0,
                new int[]{0xFF050608, 0xFF1C2028, 0xFF050608}, null, Shader.TileMode.CLAMP));
        c.drawRoundRect(tube, tr, tr, fill);
        fill.setShader(null);

        float br = Math.min(tr * 0.9f, tube.height() / (World.N - 1) / 2.06f);
        float step = br * 2.06f;
        long now = System.nanoTime();
        c.save();
        c.clipRect(tube);
        for (int k = 0; k < railBalls.size(); k++) {
            int id = railBalls.get(k);
            double t = (now - railAt[id]) / 1e9 / RAIL_ANIM;
            if (t < 0) continue;
            float slotY = tube.bottom - br * 1.03f - k * step;
            float startY = tube.top - br;
            float y;
            if (t >= 1) y = slotY;
            else if (t < 0.8) { double e = t / 0.8; y = startY + (slotY - startY) * (float) (e * e); }
            else { double b = (t - 0.8) / 0.2; y = slotY - (float) (Math.sin(b * Math.PI) * br * 0.25); }   // small bounce
            drawBall(c, id, tube.centerX(), y, br, false);
        }
        c.restore();
        // Glass highlight over the tube.
        fill.setShader(new LinearGradient(tube.left, 0, tube.right, 0,
                new int[]{0x00FFFFFF, 0x30FFFFFF, 0x00FFFFFF, 0x00FFFFFF}, new float[]{0f, 0.25f, 0.45f, 1f}, Shader.TileMode.CLAMP));
        c.drawRoundRect(tube, tr, tr, fill);
        fill.setShader(null);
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
                if (i != 0 && !railBalls.contains(i)) {
                    railBalls.add(i);
                    railAt[i] = System.nanoTime() + 300_000_000L;   // after it has dropped into the pocket
                }
            }
            prevOn[i] = w.on[i];
        }
    }

    private void drawBalls(Canvas c) {
        float r = (float) (R * sc);
        for (int i = 0; i < World.N; i++) {
            if (!game.w.on[i]) continue;
            balls.drawShadow(c, sx(game.w.x[i]), sy(game.w.y[i]), 255);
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
        double aimK = shownCue().aimScale();
        double objLen = (120 + 380 * a.cut) * aimK * sc;
        stroke.setColor(0xFFFFFFFF);
        stroke.setStrokeWidth(2 * dp);
        c.drawLine(bx, by, bx + (float) (a.ox * objLen), by + (float) (a.oy * objLen), stroke);
        double cueLen = (60 + 220 * (1 - a.cut)) * aimK * sc;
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
        cueDir[0] = dx; cueDir[1] = dy; cueDir[2] = nx; cueDir[3] = ny;
        cueDir[4] = tipX; cueDir[5] = tipY; cueDir[6] = len;

        // Shadow on the cloth, offset away from the lamp.
        float ox = (float) (16 * sc), oy = (float) (24 * sc);
        c.save();
        c.translate(ox, oy);
        fill.setColor(0x38000000);
        c.drawPath(cueQuad(0, len), fill);
        c.restore();
        drawCueBody(c, shownCue());
    }

    /** The cue of whoever is at the table: ours, the online opponent's, or the starter for the AI. */
    private Cues.Cue shownCue() {
        if (phase == IDLE && game.current == 0) return myCue;
        if (remoteShot || (onlineGame && !botGame && phase == REMOTE)) return remoteCue;
        return Cues.ALL[0];
    }

    /** Draws a cue along cueDir (set by the caller), coloured like the given cue. */
    private void drawCueBody(Canvas c, Cues.Cue cv) {
        double len = cueDir[6];
        cueSeg(c, 0, 7, cv.tip);                     // chalked tip
        cueSeg(c, 7, 24, cv.ferrule);                // ferrule
        // Maple shaft, warming in tone towards the joint.
        fill.setColor(0xFFFFFFFF);
        fill.setShader(new LinearGradient(sx(cueAt(24, 0)[0]), sy(cueAt(24, 0)[1]), sx(cueAt(700, 0)[0]), sy(cueAt(700, 0)[1]),
                cv.shaftA, cv.shaftB, Shader.TileMode.CLAMP));
        c.drawPath(cueQuad(24, 700), fill);
        fill.setShader(null);
        cueSeg(c, 700, 712, cv.collar);              // joint collar
        cueSeg(c, 712, 717, 0xFF101010);
        cueSeg(c, 717, 728, cv.collar);
        cueSeg(c, 728, 1050, cv.forearm);            // forearm
        // Maple point inlaid into the forearm, with black veneer.
        double[] p0 = cueAt(830, 0), p1 = cueAt(1050, 0.62), p2 = cueAt(1050, -0.62);
        path.reset();
        path.moveTo(sx(p0[0]), sy(p0[1]));
        path.lineTo(sx(p1[0]), sy(p1[1]));
        path.lineTo(sx(p2[0]), sy(p2[1]));
        path.close();
        fill.setColor(cv.point);
        c.drawPath(path, fill);
        stroke.setColor(0xFF0A0A0A);
        stroke.setStrokeWidth((float) (1.6 * sc));
        c.drawPath(path, stroke);
        cueSeg(c, 1050, 1054, 0xFF0A0A0A);
        cueSeg(c, 1054, 1064, cv.ring);              // ring
        cueSeg(c, 1064, 1068, 0xFF0A0A0A);
        cueSeg(c, 1068, 1300, cv.wrap);              // linen wrap
        c.save();
        c.clipPath(cueQuad(1068, 1300));
        stroke.setColor(0x2EFFFFFF);
        stroke.setStrokeWidth(Math.max(1f, (float) (1.2 * sc)));
        for (double d = 1068; d < 1300; d += 9) {
            double[] a1 = cueAt(d, 1.2), b1 = cueAt(d + 14, -1.2), b2 = cueAt(d + 14, 1.2), a2 = cueAt(d, -1.2);
            c.drawLine(sx(a1[0]), sy(a1[1]), sx(b1[0]), sy(b1[1]), stroke);
            c.drawLine(sx(a2[0]), sy(a2[1]), sx(b2[0]), sy(b2[1]), stroke);
        }
        c.restore();
        cueSeg(c, 1300, 1304, 0xFF0A0A0A);
        cueSeg(c, 1304, 1314, cv.ring);
        cueSeg(c, 1314, 1438, cv.butt);              // butt sleeve
        cueSeg(c, 1438, len, 0xFF0B0B0B);            // rubber bumper

        // Round it: light along one side, shade along the other, in short sections
        // so the gradient follows the taper.
        for (int k = 0; k < 10; k++) {
            double d0 = len * k / 10, d1 = len * (k + 1) / 10, dm = (d0 + d1) / 2;
            double[] e0 = cueAt(dm, 1), e1 = cueAt(dm, -1);
            fill.setColor(0xFFFFFFFF);
            fill.setShader(new LinearGradient(sx(e0[0]), sy(e0[1]), sx(e1[0]), sy(e1[1]),
                    new int[]{0x80000000, 0x18000000, 0x60FFFFFF, 0x00FFFFFF, 0x20000000, 0x90000000},
                    new float[]{0f, 0.14f, 0.3f, 0.45f, 0.7f, 1f}, Shader.TileMode.CLAMP));
            c.drawPath(cueQuad(d0, d1 + 0.5), fill);
        }
        fill.setShader(null);
    }

    /** Cue geometry: direction (dx, dy), side normal (nx, ny), tip point and length. */
    private final double[] cueDir = new double[7];

    private double cueHalfWidth(double d) {
        return (6.5 + (15 - 6.5) * d / cueDir[6]) * cueWidthK;
    }

    /** Thicker cues in the small menu previews, so their design shows. */
    private double cueWidthK = 1;

    /** Table point at distance d back from the tip, side s (-1..1) across the width. */
    private double[] cueAt(double d, double side) {
        double w = cueHalfWidth(d) * side;
        return new double[]{cueDir[4] - cueDir[0] * d + cueDir[2] * w, cueDir[5] - cueDir[1] * d + cueDir[3] * w};
    }

    private Path cueQuad(double d0, double d1) {
        double[] a = cueAt(d0, 1), b = cueAt(d1, 1), c2 = cueAt(d1, -1), e = cueAt(d0, -1);
        Path p = new Path();
        p.moveTo(sx(a[0]), sy(a[1]));
        p.lineTo(sx(b[0]), sy(b[1]));
        p.lineTo(sx(c2[0]), sy(c2[1]));
        p.lineTo(sx(e[0]), sy(e[1]));
        p.close();
        return p;
    }

    private void cueSeg(Canvas c, double d0, double d1, int color) {
        fill.setShader(null);
        fill.setColor(color);
        c.drawPath(cueQuad(d0, d1 + 0.4), fill);
    }

    private void drawHud(Canvas c) {
        button(c, menuBtn, "菜单", 0xFF2A2F3A, 0xFF444B5A);
        float pw = vw * 0.32f;
        float lx = vw * 0.5f - pw - vw * 0.06f, rx = vw * 0.5f + vw * 0.06f;
        if (onlineGame) {
            chatBtn.set(vw * 0.5f - vw * 0.05f, hud * 0.18f, vw * 0.5f + vw * 0.05f, hud * 0.82f);
            button(c, chatBtn, "聊天", 0xFF2A4A7A, 0xFF70A0E0);
        } else {
            chatBtn.setEmpty();
            boolean solo = "solo".equals(mode);
            text.setColor(solo ? 0xFFB39DDB : 0xFF6FE39B);
            text.setTextSize(hud * 0.26f);
            c.drawText(solo ? "独战" : "AI 对战", vw / 2f, hud * 0.6f, text);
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
        if (onlineGame && game.current == p && game.winner < 0 && (phase == IDLE || phase == REMOTE || (botGame && phase == AI_THINK))) {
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
        if (game.current == p && phase == AI_THINK && !onlineGame) {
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

        // Cue picker under the fine-aim wheel.
        float cbh = Math.min(vh * 0.07f, vh - fineBar.bottom - 14 * dp);
        cueBtn.set(fineBar.left - 10 * dp, fineBar.bottom + 8 * dp, fineBar.right + 10 * dp, fineBar.bottom + 8 * dp + cbh);
        text.setTextAlign(Paint.Align.CENTER);
        button(c, cueBtn, "球杆", 0xFF2A2F3A, 0xFF70A0E0);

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
        c.drawText("拖动红点选择击球点 · " + myCue.name + " 旋转上限 " + Math.round(myCue.maxSpin() * 100) + "%", cx, cy - r - vh * 0.05f, text);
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
                    if (tap(spinResetBtn, x, y)) { spinX = spinY = 0; }
                    else if (tap(spinOkBtn, x, y) || !inBall) spinOpen = false;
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

    // ---------------------------------------------------------------- input

    // A button counts only if the finger went down on it and lifted on it.
    private float tapDownX = -1, tapDownY = -1;

    private int uiState() {
        return screen * 1000 + overlay * 100 + (leaveConfirm ? 1 : 0) + (searching ? 2 : 0)
                + (spinOpen ? 4 : 0) + (updateRequired ? 8 : 0) + (phase == OVER ? 16 : 0);
    }

    private boolean tap(RectF r, float x, float y) {
        return r.contains(x, y) && r.contains(tapDownX, tapDownY);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        sfx.muted = true;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        sfx.muted = !soundOn;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int act0 = e.getActionMasked();
        if (act0 == MotionEvent.ACTION_DOWN) { tapDownX = e.getX(); tapDownY = e.getY(); }
        int before = uiState();
        boolean r = handleTouch(e);
        // If this finger just switched screens (like 菜单 opening the main menu), lifting it
        // must not press whatever button now sits under it.
        if (act0 != MotionEvent.ACTION_UP && uiState() != before) tapDownX = tapDownY = Float.NaN;
        if (e.getActionMasked() == MotionEvent.ACTION_MOVE || e.getActionMasked() == MotionEvent.ACTION_DOWN) sendAim();
        invalidate();
        return r;
    }

    private boolean handleTouch(MotionEvent e) {
        float x = e.getX(), y = e.getY();
        int act = e.getActionMasked();
        if (updateRequired) {
            if (act == MotionEvent.ACTION_UP && tap(updateBtn, x, y)) openUpdate();
            return true;
        }

        if (searching) {
            if (act == MotionEvent.ACTION_UP && tap(cancelSearchBtn, x, y)) cancelSearch();
            return true;
        }
        if (leaveConfirm) {
            if (act == MotionEvent.ACTION_UP) {
                if (tap(leaveYes, x, y)) forfeit();
                else if (tap(leaveNo, x, y)) leaveConfirm = false;
            }
            return true;
        }

        if (overlay != OV_NONE) return overlayTouch(e);

        if (screen == MENU) {
            if (act == MotionEvent.ACTION_UP) {
                for (int i = 0; i < 5; i++) {
                    if (tap(levelBtns[i], x, y)) {
                        level = i + 1;
                        prefs.edit().putInt("level", level).apply();
                    }
                }
                if (tap(continueBtn, x, y) && gameInProgress()) {
                    screen = PLAY;
                    lastNs = 0;
                } else if (tap(meBtn, x, y)) {
                    openProfile(null);
                } else if (tap(rankBtn, x, y)) {
                    openBoard();
                } else if (tap(friendsBtn, x, y)) {
                    openFriends();
                } else if (tap(invBtn, x, y)) {
                    openCues();
                } else if (tap(passBtn, x, y)) {
                    overlay = OV_PASS;
                    passPage = Math.max(0, passIndexForLevel() / PASS_PER_PAGE);
                    overlayStatus = null;
                } else if (tap(gearBtn, x, y)) {
                    overlay = OV_SETTINGS;
                    overlayStatus = null;
                } else {
                    for (int i = 0; i < 4; i++) {
                        if (!tap(modeBtns[i], x, y)) continue;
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
                if (tap(againBtn, x, y)) {
                    if (onlineOver()) startSearch(mode);
                    else if ("solo".equals(mode)) startSolo();
                    else {
                        breaker = 1 - breaker;
                        newGame();
                    }
                } else if (tap(overMenuBtn, x, y)) {
                    screen = MENU;
                }
            }
            return true;
        }

        if (act == MotionEvent.ACTION_DOWN && tap(menuBtn, x, y)) {
            touchMode = T_NONE;
            if (onlineGame) leaveConfirm = true;
            else screen = MENU;
            return true;
        }
        if (act == MotionEvent.ACTION_UP && tap(cueBtn, x, y)) {
            openCues();
            return true;
        }
        if (act == MotionEvent.ACTION_UP && onlineGame && tap(chatBtn, x, y)) {
            askChat();
            return true;
        }
        if (act == MotionEvent.ACTION_UP && onlineGame && oppUid != null && tap(oppPanel, x, y)) {
            openProfile(oppUid);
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
                boolean leftSide = x < tableLeft, rightSide = x > tableRight;
                if (powerRight ? rightSide : leftSide) {
                    touchMode = T_POWER;
                    downY = y;
                    power = 0;
                } else if (powerRight ? leftSide : rightSide) {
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
                    aim += d * 0.0006 * fineMult() / dp;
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

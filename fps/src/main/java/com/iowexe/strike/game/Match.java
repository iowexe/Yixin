package com.iowexe.strike.game;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** The whole game: players, rounds, economy, bomb, shooting. Not thread-safe: lock on it. */
public final class Match {
    public static final int FREEZE = 0, LIVE = 1, END = 2, OVER = 3;
    public static final float FREEZE_TIME = 4, ROUND_TIME = 115, BUY_TIME = 25, END_TIME = 5;
    public static final float BOMB_TIME = 40, PLANT_TIME = 3, DEFUSE_TIME = 8, DEFUSE_KIT = 4;
    public static final int WIN_ROUNDS = 8;
    public static final int GRAVITY = 20;

    /** Per-frame controls for one player. forward/right are -1..1 relative to where they look. */
    public static final class Controls {
        public float forward, right;
        public boolean fire, use, jump, crouch;
        public void clear() { forward = right = 0; fire = use = jump = false; }
    }

    public enum Buy {
        DEAGLE("沙漠之鹰", 700, -1, Weapon.DEAGLE),
        AK("步枪 AK", 2700, Player.T, Weapon.AK),
        M4("步枪 M4", 3100, Player.CT, Weapon.M4),
        SNIPER("狙击枪", 4750, -1, Weapon.SNIPER),
        HE("手雷", 300, -1, Weapon.HE),
        VEST("防弹衣", 650, -1, null),
        VEST_HELMET("防弹衣+头盔", 1000, -1, null),
        KIT("拆弹器", 400, Player.CT, null);

        public final String label;
        public final int price, team;
        public final Weapon weapon;

        Buy(String label, int price, int team, Weapon weapon) {
            this.label = label; this.price = price; this.team = team; this.weapon = weapon;
        }
    }

    public static final class Tracer {
        public float x0, y0, z0, x1, y1, z1, born;
    }

    public static final class Blast {
        public float x, y, z, born;
    }

    public static final class Grenade {
        public float x, y, z, vx, vy, vz, fuse;
        public Player owner;
    }

    public static final class Kill {
        public String killer, victim, weapon;
        public int killerTeam, victimTeam;
        public boolean headshot;
        public float time;
    }

    public final GameMap map = new GameMap();
    public final List<Player> players = new ArrayList<>();
    public final List<Tracer> tracers = new ArrayList<>();
    public final List<Blast> blasts = new ArrayList<>();
    public final List<Grenade> grenades = new ArrayList<>();
    public final List<Kill> feed = new ArrayList<>();
    public final Random rnd;
    public final Player human;
    public final int difficulty;

    public int state = FREEZE;
    public float time;           // total seconds
    public float stateTime;      // seconds in the current state
    public final int[] score = new int[2];
    public final int[] lossStreak = new int[2];
    public int round = 1;
    public int lastWinner = -1;
    public String lastReason = "";

    public boolean bombPlanted, bombDropped, bombDefused, bombExploded;
    /** Site (0 A, 1 B) where CTs last spotted Ts, and when. */
    public int ctAlertSite = -1;
    public float ctAlertTime = -100;
    public float bombX, bombY, bombZ, bombTimer;
    public Player planter;

    private final Controls[] controls;

    public Match(int humanTeam, int difficulty, long seed) {
        this.rnd = new Random(seed);
        this.difficulty = difficulty;
        String[] tNames = {"你", "阿虎", "老鹰", "毒蛇", "铁拳", "黑狼"};
        String[] ctNames = {"你", "猎豹", "雷霆", "钢盾", "夜枭", "白鲨"};
        Player h = null;
        int id = 0;
        for (int team = 0; team < 2; team++) {
            String[] names = team == Player.T ? tNames : ctNames;
            int ni = 1;
            for (int i = 0; i < 5; i++) {
                boolean isHuman = humanTeam == team && i == 0;
                Player p = new Player(id++, team, isHuman ? "你" : names[ni++], !isHuman);
                if (!isHuman) p.brain = new Bot(p, difficulty, rnd.nextLong());
                else h = p;
                players.add(p);
            }
        }
        human = h;
        controls = new Controls[players.size()];
        for (int i = 0; i < controls.length; i++) controls[i] = new Controls();
        startRound();
    }

    public Controls controlsOf(Player p) {
        return controls[p.id];
    }

    // ------------------------------------------------------------------ rounds

    private void startRound() {
        state = FREEZE;
        stateTime = 0;
        bombPlanted = bombDropped = bombDefused = bombExploded = false;
        planter = null;
        ctAlertSite = -1;
        grenades.clear();
        int ti = 0, ci = 0;
        for (Player p : players) {
            float[] s = p.team == Player.T ? map.tSpawns[ti++] : map.ctSpawns[ci++];
            p.x = s[0];
            p.z = s[1];
            p.y = 0;
            p.vy = 0;
            p.moveX = p.moveZ = 0;
            p.yaw = p.team == Player.T ? 0 : (float) Math.PI;
            p.pitch = 0;
            p.alive = true;
            p.hp = 100;
            p.hasBomb = false;
            p.crouch = false;
            p.actionTime = 0;
            p.reloading = 0;
            p.cooldown = 0;
            p.spray = 0;
            p.punch = 0;
            p.scoped = false;
            if (p.pistol == null) p.give(p.team == Player.T ? Weapon.PISTOL_T : Weapon.PISTOL_CT);
            for (Weapon w : Weapon.values()) {
                if (w == p.primary || w == p.pistol) {
                    p.clip[w.ordinal()] = w.mag;
                    p.ammo[w.ordinal()] = w.reserve;
                }
            }
            p.current = p.bestWeapon();
            if (p.brain != null) p.brain.newRound(this);
        }
        List<Player> ts = new ArrayList<>();
        for (Player p : players) if (p.team == Player.T) ts.add(p);
        ts.get(rnd.nextInt(ts.size())).hasBomb = true;
    }

    private void endRound(int winner, String reason) {
        if (state != LIVE) return;
        state = END;
        stateTime = 0;
        lastWinner = winner;
        lastReason = reason;
        score[winner]++;
        int loser = 1 - winner;
        lossStreak[winner] = 0;
        int lossBonus = Math.min(3400, 1400 + 500 * lossStreak[loser]);
        lossStreak[loser] = Math.min(4, lossStreak[loser] + 1);
        for (Player p : players) {
            int add;
            if (p.team == winner) add = (bombExploded || bombDefused) ? 3500 : 3250;
            else add = lossBonus + (p.team == Player.T && bombPlanted ? 800 : 0);
            p.money = Math.min(16000, p.money + add);
        }
        if (score[winner] >= WIN_ROUNDS) state = OVER;
    }

    public boolean buyAllowed(Player p) {
        if (!p.alive) return false;
        if (state != FREEZE && !(state == LIVE && stateTime < BUY_TIME - FREEZE_TIME)) return false;
        return map.spawnZoneAt(p.x, p.z) == (p.team == Player.T ? 1 : 2);
    }

    public boolean buy(Player p, Buy b) {
        if (!buyAllowed(p)) return false;
        if (b.team >= 0 && b.team != p.team) return false;
        if (p.money < b.price) return false;
        switch (b) {
            case VEST:
                if (p.armor >= 100) return false;
                p.armor = 100;
                break;
            case VEST_HELMET:
                if (p.armor >= 100 && p.helmet) return false;
                p.armor = 100;
                p.helmet = true;
                break;
            case KIT:
                if (p.defuseKit) return false;
                p.defuseKit = true;
                break;
            case HE:
                if (p.grenades > 0) return false;
                p.grenades = 1;
                break;
            default:
                if (p.primary == b.weapon || p.pistol == b.weapon) return false;
                p.give(b.weapon);
                p.select(b.weapon);
                break;
        }
        p.money -= b.price;
        return true;
    }

    // ------------------------------------------------------------------ update

    public void update(float dt) {
        if (dt > 0.05f) dt = 0.05f;
        time += dt;
        stateTime += dt;
        if (state == FREEZE && stateTime >= FREEZE_TIME) {
            state = LIVE;
            stateTime = 0;
        } else if (state == END && stateTime >= END_TIME) {
            round++;
            startRound();
        }
        if (state == OVER) return;

        for (Player p : players) {
            if (!p.alive) continue;
            Controls c = controls[p.id];
            if (p.bot) {
                c.clear();
                p.brain.think(this, c, dt);
            }
            updatePlayer(p, c, dt);
        }
        updateGrenades(dt);
        if (state == LIVE) updateObjectives(dt);
        tracers.removeIf(t -> time - t.born > 0.12f);
        blasts.removeIf(b -> time - b.born > 0.5f);
        feed.removeIf(k -> time - k.time > 7);
    }

    private void updatePlayer(Player p, Controls c, float dt) {
        p.hurtFlash = Math.max(0, p.hurtFlash - dt);
        p.cooldown = Math.max(0, p.cooldown - dt);
        p.punch = Math.max(0, p.punch - dt * 0.35f - p.punch * dt * 4);
        if (p.lastFired < time - 0.35f) p.spray = Math.max(0, p.spray - dt * 12);
        if (p.reloading > 0) {
            p.reloading -= dt;
            if (p.reloading <= 0) {
                int i = p.current.ordinal();
                int need = p.current.mag - p.clip[i];
                int got = Math.min(need, p.ammo[i]);
                p.clip[i] += got;
                p.ammo[i] -= got;
                p.reloading = 0;
            }
        }

        boolean frozen = state == FREEZE || state == OVER;
        boolean acting = c.use && (canPlant(p) || canDefuse(p));
        float fwd = frozen || acting ? 0 : c.forward, rt = frozen || acting ? 0 : c.right;
        float len = (float) Math.sqrt(fwd * fwd + rt * rt);
        if (len > 1) { fwd /= len; rt /= len; }
        p.crouch = c.crouch;
        float speed = Player.SPEED * p.current.speed * (p.crouch ? 0.45f : 1f) * (p.scoped ? 0.55f : 1f);
        float sy = (float) Math.sin(p.yaw), cy = (float) Math.cos(p.yaw);
        float wx = (sy * fwd + cy * rt) * speed, wz = (-cy * fwd + sy * rt) * speed;
        float accel = (p.onGround ? 40 : 6) * dt;
        p.moveX += clamp(wx - p.moveX, accel * speed);
        p.moveZ += clamp(wz - p.moveZ, accel * speed);

        float nx = p.x + p.moveX * dt;
        if (!map.blocked(nx, p.z, Player.RADIUS, p.y, 0.45f)) p.x = nx; else p.moveX = 0;
        float nz = p.z + p.moveZ * dt;
        if (!map.blocked(p.x, nz, Player.RADIUS, p.y, 0.45f)) p.z = nz; else p.moveZ = 0;

        if (c.jump && p.onGround && !frozen) {
            p.vy = 7.2f;
            p.onGround = false;
        }
        p.vy -= GRAVITY * dt;
        p.y += p.vy * dt;
        float ground = map.groundAt(p.x, p.z, Player.RADIUS * 0.9f);
        if (p.y <= ground) {
            p.y = ground;
            p.vy = 0;
            p.onGround = true;
        } else {
            p.onGround = p.y - ground < 0.02f && p.vy <= 0;
        }
        float hs = (float) Math.sqrt(p.moveX * p.moveX + p.moveZ * p.moveZ);
        p.walkPhase += hs * dt * 1.6f;

        // Keep players apart.
        for (Player o : players) {
            if (o == p || !o.alive) continue;
            float dx = p.x - o.x, dz = p.z - o.z;
            float d2 = dx * dx + dz * dz, min = Player.RADIUS * 2;
            if (d2 < min * min && d2 > 1e-6f && Math.abs(p.y - o.y) < 1.5f) {
                float d = (float) Math.sqrt(d2), push = (min - d) * 0.5f;
                float px = p.x + dx / d * push, pz = p.z + dz / d * push;
                if (!map.blocked(px, pz, Player.RADIUS, p.y, 0.45f)) { p.x = px; p.z = pz; }
            }
        }

        if (state == LIVE || state == END) {
            if (acting && state == LIVE) {
                p.actionTime += dt;
            } else {
                p.actionTime = 0;
                if (c.fire && !frozen) fire(p);
            }
        }
        if (p.current.isGun() && p.clip[p.current.ordinal()] == 0 && p.reloading <= 0 && p.cooldown <= 0) p.startReload();
    }

    private static float clamp(float v, float m) {
        return Math.max(-m, Math.min(m, v));
    }

    // ------------------------------------------------------------------ bomb

    public boolean canPlant(Player p) {
        return state == LIVE && p.alive && p.hasBomb && p.onGround && !bombPlanted && map.siteAt(p.x, p.z) != 0;
    }

    public boolean canDefuse(Player p) {
        if (state != LIVE || !p.alive || p.team != Player.CT || !bombPlanted || bombDefused) return false;
        float dx = p.x - bombX, dz = p.z - bombZ;
        return dx * dx + dz * dz < 1.7f * 1.7f && Math.abs(p.y - bombY) < 1.2f;
    }

    public float defuseTime(Player p) {
        return p.defuseKit ? DEFUSE_KIT : DEFUSE_TIME;
    }

    private void updateObjectives(float dt) {
        for (Player p : players) {
            if (!p.alive) continue;
            if (p.hasBomb && canPlant(p) && controls[p.id].use && p.actionTime >= PLANT_TIME) {
                bombPlanted = true;
                p.hasBomb = false;
                planter = p;
                bombX = p.x;
                bombY = p.y;
                bombZ = p.z;
                bombTimer = BOMB_TIME;
                p.actionTime = 0;
                p.money = Math.min(16000, p.money + 300);
            }
            if (canDefuse(p) && controls[p.id].use && p.actionTime >= defuseTime(p)) {
                bombDefused = true;
                p.actionTime = 0;
                endRound(Player.CT, "炸弹已拆除");
                return;
            }
            if (bombDropped && p.team == Player.T) {
                float dx = p.x - bombX, dz = p.z - bombZ;
                if (dx * dx + dz * dz < 1.0f && Math.abs(p.y - bombY) < 1.5f) {
                    bombDropped = false;
                    p.hasBomb = true;
                }
            }
        }
        if (bombPlanted) {
            bombTimer -= dt;
            if (bombTimer <= 0) {
                bombExploded = true;
                Blast b = new Blast();
                b.x = bombX; b.y = bombY + 0.5f; b.z = bombZ; b.born = time;
                blasts.add(b);
                for (Player p : players) {
                    if (!p.alive) continue;
                    float dx = p.x - bombX, dz = p.z - bombZ;
                    float d = (float) Math.sqrt(dx * dx + dz * dz);
                    if (d < 14) damage(p, null, Weapon.HE, (int) (500 * (1 - d / 14)), false, true);
                }
                endRound(Player.T, "炸弹已爆炸");
                return;
            }
        }
        int aliveT = 0, aliveCT = 0;
        for (Player p : players) if (p.alive) { if (p.team == Player.T) aliveT++; else aliveCT++; }
        if (aliveCT == 0) endRound(Player.T, "警察全部阵亡");
        else if (aliveT == 0 && !bombPlanted) endRound(Player.CT, "匪徒全部阵亡");
        else if (!bombPlanted && stateTime >= ROUND_TIME) endRound(Player.CT, "时间到，目标保住了");
    }

    // ------------------------------------------------------------------ combat

    public static float dirX(float yaw, float pitch) { return (float) (Math.sin(yaw) * Math.cos(pitch)); }
    public static float dirY(float pitch) { return (float) Math.sin(pitch); }
    public static float dirZ(float yaw, float pitch) { return (float) (-Math.cos(yaw) * Math.cos(pitch)); }

    /** Current inaccuracy of the player's weapon, in radians. */
    public float spreadOf(Player p) {
        Weapon w = p.current;
        float hs = (float) Math.sqrt(p.moveX * p.moveX + p.moveZ * p.moveZ);
        float s = w.spread + w.moveSpread * Math.min(1, hs / Player.SPEED) + (p.onGround ? 0 : w.jumpSpread)
                + w.recoil * p.spray;
        if (w == Weapon.SNIPER && !p.scoped) s += 0.08f;
        if (p.crouch) s *= 0.8f;
        return s;
    }

    private void fire(Player p) {
        Weapon w = p.current;
        if (p.cooldown > 0 || p.reloading > 0) return;
        if (w == Weapon.HE) {
            if (p.grenades <= 0) return;
            throwGrenade(p);
            p.grenades = 0;
            p.cooldown = w.interval;
            p.select(p.bestWeapon());
            return;
        }
        if (w == Weapon.KNIFE) {
            p.cooldown = w.interval;
            p.lastFired = time;
            float dx = dirX(p.yaw, p.pitch), dy = dirY(p.pitch), dz = dirZ(p.yaw, p.pitch);
            Hit h = traceHit(p, p.x, p.eyeY(), p.z, dx, dy, dz, 1.9f);
            if (h.target != null) damage(h.target, p, w, w.damage, false, false);
            return;
        }
        int i = w.ordinal();
        if (p.clip[i] <= 0) { p.startReload(); return; }
        p.clip[i]--;
        p.cooldown = w.interval;
        p.lastFired = time;
        float spread = spreadOf(p);
        p.spray = Math.min(14, p.spray + 1);
        p.punch += w == Weapon.SNIPER ? 0.05f : w.recoil * 1.4f + 0.004f;
        if (w == Weapon.SNIPER) p.scoped = false;

        double a = rnd.nextDouble() * Math.PI * 2, r = spread * Math.sqrt(rnd.nextDouble());
        float yaw = p.yaw + (float) (Math.cos(a) * r), pitch = p.pitch + p.punch * 0.6f + (float) (Math.sin(a) * r);
        float dx = dirX(yaw, pitch), dy = dirY(pitch), dz = dirZ(yaw, pitch);
        float ex = p.x, ey = p.eyeY(), ez = p.z;
        Hit h = traceHit(p, ex, ey, ez, dx, dy, dz, 150);
        Tracer t = new Tracer();
        t.x0 = ex + dx * 0.6f + (float) Math.cos(p.yaw) * 0.12f;
        t.y0 = ey - 0.12f;
        t.z0 = ez + dz * 0.6f + (float) Math.sin(p.yaw) * 0.12f;
        t.x1 = ex + dx * h.t;
        t.y1 = ey + dy * h.t;
        t.z1 = ez + dz * h.t;
        t.born = time;
        tracers.add(t);
        if (h.target != null) {
            float mult = h.part == 0 ? 4f : h.part == 1 ? 1f : 0.75f;
            float dmg = w.damage * mult * (float) Math.pow(w.rangeModifier(), h.t / 10f);
            damage(h.target, p, w, Math.round(dmg), h.part == 0, false);
        }
        if (p.brain == null) {
            // Let bots notice where shots come from.
            for (Player o : players) if (o.brain != null && o.team != p.team && o.alive) o.brain.heard(p, this);
        }
    }

    public static final class Hit {
        public float t;
        public Player target;
        public int part;       // 0 head, 1 body, 2 legs
    }

    /** Ray against the map and every enemy's hitboxes. */
    public Hit traceHit(Player shooter, float ox, float oy, float oz, float dx, float dy, float dz, float max) {
        Hit h = new Hit();
        h.t = map.raycast(ox, oy, oz, dx, dy, dz, max);
        for (Player o : players) {
            if (o == shooter || !o.alive || o.team == shooter.team) continue;
            float k = o.crouch ? 0.72f : 1f;
            float headY = o.y + 1.62f * k + 0.04f;
            float t = raySphere(ox, oy, oz, dx, dy, dz, o.x, headY, o.z, 0.17f);
            if (t >= 0 && t < h.t) { h.t = t; h.target = o; h.part = 0; }
            t = rayBox(ox, oy, oz, dx, dy, dz, o.x - 0.27f, o.y + 0.75f * k, o.z - 0.27f, o.x + 0.27f, o.y + 1.45f * k, o.z + 0.27f);
            if (t >= 0 && t < h.t) { h.t = t; h.target = o; h.part = 1; }
            t = rayBox(ox, oy, oz, dx, dy, dz, o.x - 0.22f, o.y, o.z - 0.22f, o.x + 0.22f, o.y + 0.75f * k, o.z + 0.22f);
            if (t >= 0 && t < h.t) { h.t = t; h.target = o; h.part = 2; }
        }
        return h;
    }

    static float raySphere(float ox, float oy, float oz, float dx, float dy, float dz,
                           float cx, float cy, float cz, float r) {
        float fx = ox - cx, fy = oy - cy, fz = oz - cz;
        float b = fx * dx + fy * dy + fz * dz;
        float c = fx * fx + fy * fy + fz * fz - r * r;
        float disc = b * b - c;
        if (disc < 0) return -1;
        float t = -b - (float) Math.sqrt(disc);
        return t >= 0 ? t : -1;
    }

    static float rayBox(float ox, float oy, float oz, float dx, float dy, float dz,
                        float x0, float y0, float z0, float x1, float y1, float z1) {
        float tmin = 0, tmax = Float.MAX_VALUE;
        float[] o = {ox, oy, oz}, d = {dx, dy, dz}, lo = {x0, y0, z0}, hi = {x1, y1, z1};
        for (int a = 0; a < 3; a++) {
            if (Math.abs(d[a]) < 1e-8f) {
                if (o[a] < lo[a] || o[a] > hi[a]) return -1;
            } else {
                float t1 = (lo[a] - o[a]) / d[a], t2 = (hi[a] - o[a]) / d[a];
                if (t1 > t2) { float s = t1; t1 = t2; t2 = s; }
                tmin = Math.max(tmin, t1);
                tmax = Math.min(tmax, t2);
                if (tmin > tmax) return -1;
            }
        }
        return tmin;
    }

    private void damage(Player v, Player by, Weapon w, int dmg, boolean head, boolean blast) {
        if (!v.alive || dmg <= 0) return;
        boolean armored = v.armor > 0 && (!head || v.helmet) && w != Weapon.KNIFE;
        int toHp = dmg;
        if (armored) {
            toHp = Math.round(dmg * w.armorPen);
            v.armor = Math.max(0, v.armor - (dmg - toHp) / 2);
        }
        v.hp -= toHp;
        v.hurtFlash = 0.35f;
        if (v.brain != null && by != null) v.brain.hurtBy(by, this);
        if (v.hp > 0) return;
        v.hp = 0;
        v.alive = false;
        v.deathTime = time;
        v.deaths++;
        v.scoped = false;
        v.actionTime = 0;
        if (v.hasBomb) {
            v.hasBomb = false;
            bombDropped = true;
            bombX = v.x;
            bombY = v.y;
            bombZ = v.z;
        }
        v.dropOnDeath();
        Kill k = new Kill();
        k.killer = by != null ? by.name : "炸弹";
        k.killerTeam = by != null ? by.team : Player.T;
        k.victim = v.name;
        k.victimTeam = v.team;
        k.weapon = blast && by == null ? "爆炸" : w.label;
        k.headshot = head;
        k.time = time;
        feed.add(k);
        if (by != null && by != v && by.team != v.team) {
            by.kills++;
            by.money = Math.min(16000, by.money + w.killReward);
        }
    }

    // ------------------------------------------------------------------ grenades

    private void throwGrenade(Player p) {
        Grenade g = new Grenade();
        float dx = dirX(p.yaw, p.pitch + 0.12f), dy = dirY(p.pitch + 0.12f), dz = dirZ(p.yaw, p.pitch + 0.12f);
        g.x = p.x + dx * 0.4f;
        g.y = p.eyeY() - 0.1f;
        g.z = p.z + dz * 0.4f;
        float sp = 15;
        g.vx = dx * sp + p.moveX;
        g.vy = dy * sp + 1;
        g.vz = dz * sp + p.moveZ;
        g.fuse = 1.6f;
        g.owner = p;
        grenades.add(g);
        p.lastFired = time;
    }

    private void updateGrenades(float dt) {
        for (int i = grenades.size() - 1; i >= 0; i--) {
            Grenade g = grenades.get(i);
            g.fuse -= dt;
            int sub = 4;
            float h = dt / sub;
            for (int s = 0; s < sub; s++) {
                g.vy -= GRAVITY * 0.75f * h;
                float nx = g.x + g.vx * h;
                if (solidAt(nx, g.y, g.z)) { g.vx = -g.vx * 0.45f; nx = g.x; }
                float nz = g.z + g.vz * h;
                if (solidAt(nx, g.y, nz)) { g.vz = -g.vz * 0.45f; nz = g.z; }
                float ny = g.y + g.vy * h;
                float ground = map.heightAt((int) Math.floor(nx), (int) Math.floor(nz));
                if (ground >= GameMap.WALL) ground = 0;
                if (ny < ground + 0.06f) {
                    ny = ground + 0.06f;
                    g.vy = -g.vy * 0.35f;
                    g.vx *= 0.7f;
                    g.vz *= 0.7f;
                }
                g.x = nx;
                g.y = ny;
                g.z = nz;
            }
            if (g.fuse <= 0) {
                grenades.remove(i);
                Blast b = new Blast();
                b.x = g.x; b.y = g.y; b.z = g.z; b.born = time;
                blasts.add(b);
                for (Player p : players) {
                    if (!p.alive || (p.team == g.owner.team && p != g.owner)) continue;
                    float cy = p.y + 1.0f;
                    float dx = p.x - g.x, dy = cy - g.y, dz = p.z - g.z;
                    float d = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
                    if (d > 6) continue;
                    if (!map.lineOfSight(g.x, g.y + 0.2f, g.z, p.x, cy, p.z)) continue;
                    damage(p, g.owner, Weapon.HE, Math.round(Weapon.HE.damage * (1 - d / 6)), false, true);
                }
            }
        }
    }

    private boolean solidAt(float x, float y, float z) {
        return map.heightAt((int) Math.floor(x), (int) Math.floor(z)) > y;
    }

    public int alive(int team) {
        int n = 0;
        for (Player p : players) if (p.alive && p.team == team) n++;
        return n;
    }

    public float roundTimeLeft() {
        if (state == FREEZE) return ROUND_TIME;
        if (state == LIVE) return Math.max(0, ROUND_TIME - stateTime);
        return 0;
    }
}

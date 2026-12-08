package com.iowexe.strike.game;

import java.util.List;
import java.util.Random;

/** Computer player. difficulty 0 easy, 1 normal, 2 hard. */
public final class Bot {
    private static final float[] REACTION = {0.75f, 0.42f, 0.22f};
    private static final float[] AIM_ERROR = {0.10f, 0.055f, 0.025f};
    private static final float[] TURN_SPEED = {2.8f, 4.5f, 7.5f};
    private static final float[] HEAD_CHANCE = {0.1f, 0.25f, 0.45f};

    private final Player me;
    private final int diff;
    private final Random rnd;

    private List<float[]> path;
    private int pathIdx;
    private float goalX = Float.NaN, goalZ;
    private float repath;
    private float stuckTimer, lastX, lastZ;
    private int targetSite;
    private int holdIdx;
    private float holdLookX, holdLookZ;
    private boolean arrived;

    private Player target;
    private float reactLeft;
    private float errYaw, errPitch, errTimer, trackTime;
    private boolean aimHead;
    private float strafeDir = 1, strafeTimer;
    private float burstTimer;
    private float alertX = Float.NaN, alertZ, alertTime;
    private float waitTimer;

    public Bot(Player me, int difficulty, long seed) {
        this.me = me;
        this.diff = Math.max(0, Math.min(2, difficulty));
        this.rnd = new Random(seed);
    }

    public void newRound(Match m) {
        path = null;
        goalX = Float.NaN;
        target = null;
        arrived = false;
        alertX = Float.NaN;
        waitTimer = rnd.nextFloat() * 2;
        targetSite = m.rnd.nextInt(2);
        if (me.team == Player.T) {
            // All Ts go to the same site this round.
            targetSite = (m.round * 7 + m.score[0] * 3) % 2 == 0 ? 0 : 1;
            if (m.rnd.nextFloat() < 0.35f) targetSite = 1 - targetSite;
        }
        holdIdx = me.id % 5;
        buy(m);
    }

    private void buy(Match m) {
        int rifle = me.team == Player.T ? 2700 : 3100;
        Match.Buy rifleBuy = me.team == Player.T ? Match.Buy.AK : Match.Buy.M4;
        if (me.primary == null) {
            if (me.money >= 4750 + 1000 && me.id % 5 == 2) m.buy(me, Match.Buy.SNIPER);
            else if (me.money >= rifle + 650) m.buy(me, rifleBuy);
            else if (me.money >= 700 + 650 && m.rnd.nextFloat() < 0.5f) m.buy(me, Match.Buy.DEAGLE);
        }
        if (me.money >= 1000 && me.primary != null) m.buy(me, Match.Buy.VEST_HELMET);
        else if (me.money >= 650) m.buy(me, Match.Buy.VEST);
        if (me.team == Player.CT && me.money >= 400) m.buy(me, Match.Buy.KIT);
        if (me.money >= 300 && m.rnd.nextFloat() < 0.5f) m.buy(me, Match.Buy.HE);
        me.select(me.bestWeapon());
    }

    public void heard(Player shooter, Match m) {
        float dx = shooter.x - me.x, dz = shooter.z - me.z;
        if (dx * dx + dz * dz < 25 * 25) {
            alertX = shooter.x;
            alertZ = shooter.z;
            alertTime = m.time;
        }
    }

    public void hurtBy(Player p, Match m) {
        alertX = p.x;
        alertZ = p.z;
        alertTime = m.time;
    }

    // ------------------------------------------------------------------ think

    public void think(Match m, Match.Controls c, float dt) {
        if (m.state == Match.FREEZE) return;
        GameMap map = m.map;

        // Weapon upkeep
        Weapon best = me.bestWeapon();
        if (me.current != best && me.current != Weapon.HE) me.select(best);

        Player seen = findTarget(m);
        if (seen != target) {
            target = seen;
            if (seen != null) {
                reactLeft = REACTION[diff] * (0.7f + rnd.nextFloat() * 0.6f);
                trackTime = 0;
                aimHead = rnd.nextFloat() < HEAD_CHANCE[diff];
                newAimError();
            }
        }

        if (target != null) {
            engage(m, c, dt);
            return;
        }

        if (me.current.isGun() && me.clip[me.current.ordinal()] < me.current.mag / 2 && me.reloading <= 0) me.startReload();

        // Objective
        float gx, gz;
        boolean useWhenArrived = false;
        if (me.team == Player.T) {
            if (me.hasBomb) {
                float[] s = map.siteCenter[targetSite];
                gx = s[0]; gz = s[1];
                useWhenArrived = true;
            } else if (m.bombDropped && closestTToBomb(m)) {
                gx = m.bombX; gz = m.bombZ;
            } else if (m.bombPlanted) {
                float a = me.id * 1.3f;
                gx = m.bombX + (float) Math.cos(a) * 4; gz = m.bombZ + (float) Math.sin(a) * 4;
            } else {
                float[] s = map.siteCenter[targetSite];
                float a = me.id * 1.7f;
                gx = s[0] + (float) Math.cos(a) * 3; gz = s[1] + (float) Math.sin(a) * 3;
            }
        } else {
            if (m.bombPlanted) {
                gx = m.bombX; gz = m.bombZ;
                useWhenArrived = closestCTToBomb(m);
                if (!useWhenArrived) {
                    float a = me.id * 1.3f;
                    gx += (float) Math.cos(a) * 3; gz += (float) Math.sin(a) * 3;
                }
            } else if (m.ctAlertSite >= 0 && m.time - m.ctAlertTime < 20 && holdSite() != m.ctAlertSite) {
                // Rotate to help the site where Ts were spotted.
                float[] s = map.siteCenter[m.ctAlertSite];
                float a = me.id * 1.9f;
                gx = s[0] + (float) Math.cos(a) * 2.5f; gz = s[1] + (float) Math.sin(a) * 2.5f;
            } else {
                float[] h = map.ctHolds[holdIdx];
                gx = h[0]; gz = h[1];
            }
        }

        if (waitTimer > 0) {
            waitTimer -= dt;
            lookAround(m, dt);
            return;
        }

        float dx = gx - me.x, dz = gz - me.z;
        float dist = (float) Math.sqrt(dx * dx + dz * dz);
        boolean atGoal = dist < (useWhenArrived ? 0.9f : 1.2f);
        if (useWhenArrived && me.hasBomb && map.siteAt(me.x, me.z) != 0 && dist < 3) atGoal = true;
        if (me.team == Player.CT && m.bombPlanted && m.canDefuse(me) && useWhenArrived) atGoal = true;

        if (atGoal) {
            arrived = true;
            if (useWhenArrived) {
                c.use = true;
                c.crouch = me.team == Player.CT;
                return;
            }
            lookAround(m, dt);
            return;
        }
        arrived = false;
        moveTo(m, c, dt, gx, gz, true);
    }

    /** Site this CT holds: 0 A, 1 B, -1 mid. */
    private int holdSite() {
        return holdIdx < 2 ? 0 : holdIdx < 4 ? 1 : -1;
    }

    private boolean closestTToBomb(Match m) {
        float best = Float.MAX_VALUE;
        Player who = null;
        for (Player p : m.players) {
            if (!p.alive || p.team != Player.T || !p.bot) continue;
            float d = (p.x - m.bombX) * (p.x - m.bombX) + (p.z - m.bombZ) * (p.z - m.bombZ);
            if (d < best) { best = d; who = p; }
        }
        return who == me;
    }

    private boolean closestCTToBomb(Match m) {
        float best = Float.MAX_VALUE;
        Player who = null;
        for (Player p : m.players) {
            if (!p.alive || p.team != Player.CT || !p.bot) continue;
            float d = (p.x - m.bombX) * (p.x - m.bombX) + (p.z - m.bombZ) * (p.z - m.bombZ);
            if (d < best) { best = d; who = p; }
        }
        return who == me;
    }

    private void lookAround(Match m, float dt) {
        float lx, lz;
        if (!Float.isNaN(alertX) && m.time - alertTime < 6) { lx = alertX; lz = alertZ; }
        else if (me.team == Player.CT && !m.bombPlanted) {
            float[] l = m.map.ctHoldLook[holdIdx];
            lx = l[0]; lz = l[1];
        } else if (me.team == Player.T && m.bombPlanted) {
            lx = m.map.ctSide[0]; lz = m.map.ctSide[1];
        } else return;
        turnTo((float) Math.atan2(lx - me.x, -(lz - me.z)), 0, dt * 0.6f);
    }

    private void moveTo(Match m, Match.Controls c, float dt, float gx, float gz, boolean faceMove) {
        repath -= dt;
        if (path == null || repath <= 0 || Float.isNaN(goalX) || Math.abs(gx - goalX) + Math.abs(gz - goalZ) > 1.5f) {
            path = m.map.path(me.x, me.z, gx, gz);
            pathIdx = 0;
            goalX = gx;
            goalZ = gz;
            repath = 3 + rnd.nextFloat() * 2;
        }
        if (path.isEmpty()) return;
        // Skip waypoints we can already see past.
        while (pathIdx < path.size() - 1) {
            float[] nxt = path.get(pathIdx + 1);
            if (clearWalk(m, me.x, me.z, nxt[0], nxt[1])) pathIdx++;
            else break;
        }
        float[] wp = path.get(Math.min(pathIdx, path.size() - 1));
        float dx = wp[0] - me.x, dz = wp[1] - me.z;
        float d = (float) Math.sqrt(dx * dx + dz * dz);
        if (d < 0.35f && pathIdx < path.size() - 1) pathIdx++;
        if (d > 1e-3f) {
            float wishX = dx / d, wishZ = dz / d;
            if (faceMove) turnTo((float) Math.atan2(wishX, -wishZ), 0, dt);
            setWish(c, wishX, wishZ, 1);
        }
        // Stuck?
        stuckTimer += dt;
        if (stuckTimer > 1.2f) {
            float moved = Math.abs(me.x - lastX) + Math.abs(me.z - lastZ);
            if (moved < 0.4f) {
                repath = 0;
                c.jump = true;
                path = null;
            }
            stuckTimer = 0;
            lastX = me.x;
            lastZ = me.z;
        }
    }

    /** True if a straight walk between two points stays on floor cells. */
    private boolean clearWalk(Match m, float ax, float az, float bx, float bz) {
        float dx = bx - ax, dz = bz - az;
        float d = (float) Math.sqrt(dx * dx + dz * dz);
        int n = (int) (d / 0.25f) + 1;
        float prev = m.map.heightAt((int) Math.floor(ax), (int) Math.floor(az));
        for (int i = 0; i <= n; i++) {
            float t = i / (float) n;
            float x = ax + dx * t, z = az + dz * t;
            int cx = (int) Math.floor(x), cz = (int) Math.floor(z);
            if (!m.map.walkable(cx, cz)) return false;
            float g = m.map.heightAt(cx, cz);
            if (Math.abs(g - prev) > 0.45f) return false;
            if (m.map.blocked(x, z, Player.RADIUS + 0.12f, g, 0.45f)) return false;
            prev = g;
        }
        return true;
    }

    private void setWish(Match.Controls c, float wx, float wz, float amount) {
        float sy = (float) Math.sin(me.yaw), cy = (float) Math.cos(me.yaw);
        c.forward = (wx * sy - wz * cy) * amount;
        c.right = (wx * cy + wz * sy) * amount;
    }

    private void turnTo(float yaw, float pitch, float dt) {
        float dy = wrap(yaw - me.yaw);
        float max = TURN_SPEED[diff] * dt;
        me.yaw = wrap(me.yaw + Math.max(-max, Math.min(max, dy)));
        float dp = pitch - me.pitch;
        me.pitch += Math.max(-max, Math.min(max, dp));
    }

    static float wrap(float a) {
        while (a > Math.PI) a -= (float) (2 * Math.PI);
        while (a < -Math.PI) a += (float) (2 * Math.PI);
        return a;
    }

    private Player findTarget(Match m) {
        Player best = null;
        float bestD = Float.MAX_VALUE;
        float ex = me.x, ey = me.eyeY(), ez = me.z;
        for (Player o : m.players) {
            if (!o.alive || o.team == me.team) continue;
            float dx = o.x - ex, dz = o.z - ez;
            float d = (float) Math.sqrt(dx * dx + dz * dz);
            if (d > 70) continue;
            boolean known = o == target || (!Float.isNaN(alertX) && m.time - alertTime < 2
                    && Math.abs(alertX - o.x) + Math.abs(alertZ - o.z) < 6);
            if (!known) {
                float ang = Math.abs(wrap((float) Math.atan2(dx, -dz) - me.yaw));
                if (ang > Math.toRadians(80)) continue;
            }
            float k = o.crouch ? 0.72f : 1f;
            boolean vis = m.map.lineOfSight(ex, ey, ez, o.x, o.y + 1.6f * k, o.z)
                    || m.map.lineOfSight(ex, ey, ez, o.x, o.y + 1.1f * k, o.z);
            if (!vis) continue;
            if (d < bestD) { bestD = d; best = o; }
        }
        if (best != null && me.team == Player.CT && !m.bombPlanted) {
            int site = -1;
            float bestSite = 28 * 28;
            for (int k = 0; k < 2; k++) {
                float sx = best.x - m.map.siteCenter[k][0], sz = best.z - m.map.siteCenter[k][1];
                if (sx * sx + sz * sz < bestSite) { bestSite = sx * sx + sz * sz; site = k; }
            }
            if (site >= 0) { m.ctAlertSite = site; m.ctAlertTime = m.time; }
        }
        return best;
    }

    private void newAimError() {
        float e = AIM_ERROR[diff];
        errYaw = (float) rnd.nextGaussian() * e;
        errPitch = (float) rnd.nextGaussian() * e * 0.6f;
        errTimer = 0.35f + rnd.nextFloat() * 0.3f;
    }

    private void engage(Match m, Match.Controls c, float dt) {
        Player t = target;
        trackTime += dt;
        errTimer -= dt;
        if (errTimer <= 0) {
            newAimError();
            float settle = Math.max(0.25f, 1 - trackTime * 0.5f);
            errYaw *= settle;
            errPitch *= settle;
        }
        float k = t.crouch ? 0.72f : 1f;
        float ay = t.y + (aimHead ? 1.64f * k : 1.2f * k);
        float dx = t.x - me.x, dz = t.z - me.z, dy = ay - me.eyeY();
        float dh = (float) Math.sqrt(dx * dx + dz * dz);
        float wantYaw = (float) Math.atan2(dx, -dz) + errYaw;
        float wantPitch = (float) Math.atan2(dy, dh) + errPitch - me.punch * 0.6f;
        turnTo(wantYaw, wantPitch, dt);
        if (me.current == Weapon.SNIPER && !me.scoped && dh > 8) me.scoped = true;

        reactLeft -= dt;
        float offYaw = Math.abs(wrap(wantYaw - me.yaw)), offPitch = Math.abs(wantPitch - me.pitch);
        float tol = (float) Math.atan2(0.35f, Math.max(1, dh)) + 0.01f;
        boolean onTarget = offYaw < tol && offPitch < tol * 1.5f;

        // Movement while fighting
        strafeTimer -= dt;
        if (strafeTimer <= 0) {
            strafeDir = rnd.nextBoolean() ? 1 : -1;
            strafeTimer = 0.5f + rnd.nextFloat() * 0.8f;
        }
        boolean knifeOnly = me.current == Weapon.KNIFE;
        if (knifeOnly) {
            setWish(c, dx / Math.max(dh, 1e-3f), dz / Math.max(dh, 1e-3f), 1);
        } else if (me.team == Player.CT && arrived && !m.bombPlanted) {
            c.crouch = dh > 8;      // holding an angle: stay still and steady
        } else if (diff >= 1) {
            boolean stopToShoot = diff == 2 && onTarget && reactLeft <= 0 && dh > 6;
            if (!stopToShoot) c.right = strafeDir * (diff == 2 ? 0.8f : 0.6f);
            if (diff == 2 && dh > 25 && me.current != Weapon.SNIPER) c.crouch = onTarget;
        }

        if (reactLeft > 0 || !onTarget) return;
        if (me.current == Weapon.KNIFE && dh > 1.8f) return;
        // Burst control for automatic rifles at range
        burstTimer += dt;
        float burst = dh > 20 ? 0.25f : dh > 10 ? 0.45f : 1.5f;
        if (burstTimer > burst) {
            if (burstTimer > burst + 0.3f) burstTimer = 0;
            return;
        }
        c.fire = true;
    }
}

package com.iowexe.strike.game;

public final class Player {
    public static final int T = 0, CT = 1;
    public static final float RADIUS = 0.3f;
    public static final float EYE = 1.6f, EYE_CROUCH = 1.15f;
    public static final float SPEED = 5.0f;

    public final int id;
    public final int team;
    public final String name;
    public final boolean bot;
    public Bot brain;

    public float x, y, z, vy;
    public float yaw, pitch;          // yaw 0 looks north (-z), grows clockwise
    public float moveX, moveZ;        // current horizontal velocity
    public boolean crouch, onGround = true;
    public boolean alive;
    public int hp = 100, armor;
    public boolean helmet;
    public int money = 800;
    public int kills, deaths;

    public Weapon primary, pistol;
    public int grenades;
    public Weapon current = Weapon.KNIFE;
    public final int[] clip = new int[Weapon.values().length];
    public final int[] ammo = new int[Weapon.values().length];
    public float cooldown;            // until the next shot
    public float reloading;           // seconds of reload left
    public float spray;               // grows while spraying
    public boolean scoped;
    public float punch;               // view kick, radians up
    public boolean hasBomb, defuseKit;
    public float actionTime;          // planting / defusing progress
    public float lastFired = -10;
    public float walkPhase;
    public float deathTime;
    public float hurtFlash;

    public Player(int id, int team, String name, boolean bot) {
        this.id = id;
        this.team = team;
        this.name = name;
        this.bot = bot;
    }

    public float eyeY() {
        return y + (crouch ? EYE_CROUCH : EYE);
    }

    public void give(Weapon w) {
        if (w.slot == 1) primary = w;
        else if (w.slot == 2) pistol = w;
        if (w == Weapon.HE) { grenades = 1; return; }
        clip[w.ordinal()] = w.mag;
        ammo[w.ordinal()] = w.reserve;
    }

    public void select(Weapon w) {
        if (w == null || w == current) return;
        if (w == Weapon.HE && grenades == 0) return;
        current = w;
        reloading = 0;
        scoped = false;
        cooldown = Math.max(cooldown, 0.4f);
        spray = 0;
    }

    /** Best weapon to hold: primary, else pistol, else knife. */
    public Weapon bestWeapon() {
        if (primary != null && (clip[primary.ordinal()] > 0 || ammo[primary.ordinal()] > 0)) return primary;
        if (pistol != null && (clip[pistol.ordinal()] > 0 || ammo[pistol.ordinal()] > 0)) return pistol;
        return Weapon.KNIFE;
    }

    /** Cycles primary, pistol, knife, grenade. */
    public void cycleWeapon() {
        Weapon[] order = {primary, pistol, Weapon.KNIFE, grenades > 0 ? Weapon.HE : null};
        int start = 0;
        for (int i = 0; i < order.length; i++) if (order[i] == current) start = i;
        for (int k = 1; k <= order.length; k++) {
            Weapon w = order[(start + k) % order.length];
            if (w != null) { select(w); return; }
        }
    }

    public boolean canReload() {
        Weapon w = current;
        return w.isGun() && reloading <= 0 && clip[w.ordinal()] < w.mag && ammo[w.ordinal()] > 0;
    }

    public void startReload() {
        if (!canReload()) return;
        reloading = current.reload;
        scoped = false;
    }

    public void dropOnDeath() {
        primary = null;
        pistol = null;
        defuseKit = false;
        grenades = 0;
        armor = 0;
        helmet = false;
    }
}

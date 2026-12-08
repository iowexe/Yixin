package com.iowexe.strike.game;

/** Weapon stats. Angles are in radians, distances in metres. */
public enum Weapon {
    //        name       slot price dmg  armorPen interval mag reserve reload spread move  jump  recoil  kill$ speed
    KNIFE    ("刀",       3,   0,    55,  0.85f,   0.45f,  0,   0,     0f,    0f,     0f,   0f,   0f,     1500, 1.00f),
    PISTOL_T ("手枪 G18", 2,   200,  28,  0.47f,   0.15f,  20,  120,   2.2f,  0.012f, 0.03f, 0.08f, 0.012f, 300, 1.00f),
    PISTOL_CT("手枪 USP", 2,   200,  34,  0.50f,   0.17f,  12,  100,   2.2f,  0.010f, 0.03f, 0.08f, 0.014f, 300, 1.00f),
    DEAGLE   ("沙漠之鹰", 2,   700,  54,  0.93f,   0.27f,  7,   35,    2.2f,  0.012f, 0.05f, 0.12f, 0.035f, 300, 0.96f),
    AK       ("步枪 AK",  1,   2700, 36,  0.78f,   0.1f,   30,  90,    2.5f,  0.006f, 0.07f, 0.15f, 0.010f, 300, 0.86f),
    M4       ("步枪 M4",  1,   3100, 33,  0.70f,   0.09f,  30,  90,    3.1f,  0.005f, 0.06f, 0.15f, 0.008f, 300, 0.90f),
    SNIPER   ("狙击枪",   1,   4750, 115, 0.98f,   1.45f,  10,  30,    3.6f,  0.0015f,0.12f, 0.25f, 0f,     100, 0.80f),
    HE       ("手雷",     4,   300,  98,  0.5f,    0.8f,   1,   0,     0f,    0f,     0f,   0f,   0f,     300, 1.00f);

    public final String label;
    public final int slot;          // 1 primary, 2 pistol, 3 knife, 4 grenade
    public final int price;
    public final int damage;
    public final float armorPen;    // fraction of damage that goes through armour
    public final float interval;    // seconds between shots
    public final int mag, reserve;
    public final float reload;
    public final float spread;      // base inaccuracy while standing still
    public final float moveSpread;  // extra at full running speed
    public final float jumpSpread;  // extra in the air
    public final float recoil;      // extra inaccuracy per shot in a spray
    public final int killReward;
    public final float speed;       // movement speed factor

    Weapon(String label, int slot, int price, int damage, float armorPen, float interval, int mag, int reserve,
           float reload, float spread, float moveSpread, float jumpSpread, float recoil, int killReward, float speed) {
        this.label = label;
        this.slot = slot;
        this.price = price;
        this.damage = damage;
        this.armorPen = armorPen;
        this.interval = interval;
        this.mag = mag;
        this.reserve = reserve;
        this.reload = reload;
        this.spread = spread;
        this.moveSpread = moveSpread;
        this.jumpSpread = jumpSpread;
        this.recoil = recoil;
        this.killReward = killReward;
        this.speed = speed;
    }

    public boolean isGun() {
        return slot == 1 || slot == 2;
    }

    /** Damage keeps this fraction per 10 m of distance. */
    public float rangeModifier() {
        switch (this) {
            case SNIPER: return 0.99f;
            case AK: return 0.98f;
            case M4: return 0.97f;
            case DEAGLE: return 0.92f;
            default: return 0.85f;
        }
    }
}

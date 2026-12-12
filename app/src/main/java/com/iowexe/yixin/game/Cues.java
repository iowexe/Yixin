package com.iowexe.yixin.game;

/**
 * Every cue in the game. Three stats from 1 to 10: force (top power), aim (guide line length) and
 * spin (how far off-centre you can hit). Rarity: 0 普通, 1 稀有, 2 史诗, 3 传奇, 4 神话 (animated).
 * Where a cue comes from (level pass, shop, chest) and its price are decided by the server
 * (worker/src/cues.js lists the same ids; a test checks they match).
 */
public final class Cues {
    private Cues() { }

    public static final String[] RARITY = {"普通", "稀有", "史诗", "传奇", "神话"};
    public static final int[] RARITY_COLOR = {0xFFB0B8C8, 0xFF4FA3FF, 0xFFB36BFF, 0xFFFFA726, 0xFFFF4D6D};

    // Looks. CLASSIC is a real wooden cue; the others are stylised, like an arcade pool game.
    public static final int CLASSIC = 0, STRIPES = 1, FLAMES = 2, NEON = 3, GEMS = 4,
            GALAXY = 5, THUNDER = 6, GOLD_SHINE = 7, FIRE = 8, DRAGON = 9;

    public static final int PASS = 0, SHOP = 1, CHEST = 2;

    public static final class Cue {
        public final String id, name;
        public final int rarity, source, level, price, force, aim, spin, style;
        // Colours: tip, ferrule, shaft (front, back), collar, forearm, accent, rings, wrap, butt.
        public final int tip, ferrule, shaftA, shaftB, collar, forearm, point, ring, wrap, butt;

        Cue(String id, String name, int rarity, int source, int levelOrPrice, int force, int aim, int spin, int style, int[] c) {
            this.id = id; this.name = name; this.rarity = rarity; this.source = source;
            this.level = source == PASS ? levelOrPrice : 0;
            this.price = source == SHOP ? levelOrPrice : 0;
            this.force = force; this.aim = aim; this.spin = spin; this.style = style;
            tip = c[0]; ferrule = c[1]; shaftA = c[2]; shaftB = c[3]; collar = c[4];
            forearm = c[5]; point = c[6]; ring = c[7]; wrap = c[8]; butt = c[9];
        }

        /** Top shot power as a fraction of World.MAX_SPEED. Force 3 is exactly the old top power. */
        public double maxPower() { return 0.95 + 0.025 * (force - 1); }
        /** Guide line length relative to the longest. */
        public double aimScale() { return 0.32 + 0.075 * (aim - 1); }
        /** Largest spin offset (1 = the edge of the cue ball). */
        public double maxSpin() { return 0.45 + 0.06 * (spin - 1); }
        public boolean animated() { return rarity == 4; }
    }

    private static Cue cue(String id, String name, int rarity, int source, int levelOrPrice,
                           int force, int aim, int spin, int style, int... colors) {
        return new Cue(id, name, rarity, source, levelOrPrice, force, aim, spin, style, colors);
    }

    public static final Cue[] ALL = {
            // Level pass
            cue("starter", "新手杆", 0, PASS, 1, 3, 2, 2, CLASSIC,
                    0xFF3D72B8, 0xFFF3EFE3, 0xFFF0DDB4, 0xFFD8B27A, 0xFFC9A44C, 0xFF2A170E, 0xFFDCB67E, 0xFFEDE5D0, 0xFF1D1D20, 0xFF4A2414),
            cue("maple", "枫木杆", 0, PASS, 3, 4, 3, 2, CLASSIC,
                    0xFF3D72B8, 0xFFF3EFE3, 0xFFF5E6C4, 0xFFE2C08A, 0xFFB0B4BA, 0xFFC27A3A, 0xFF5A2E12, 0xFF2B1A10, 0xFF6B3A1E, 0xFF8A4A22),
            cue("bamboo", "竹节杆", 1, PASS, 5, 4, 4, 4, STRIPES,
                    0xFF2E7D4F, 0xFFF3EFE3, 0xFFE3E0A2, 0xFFB9C27A, 0xFF5E7A3A, 0xFF7E9A4A, 0xFF5E7A3A, 0xFFE8E2B0, 0xFF4E6A2E, 0xFF3A4A22),
            cue("ironwood", "铁木杆", 1, PASS, 8, 6, 3, 3, GEMS,
                    0xFF333333, 0xFFE0E0E0, 0xFF9AA0A8, 0xFF5A5E66, 0xFF8A8F96, 0xFF3A3A3E, 0xFFD0D4DA, 0xFF8A8F96, 0xFF222226, 0xFF2E2E32),
            cue("cedar", "雪松杆", 2, PASS, 11, 5, 6, 5, STRIPES,
                    0xFF5BA4E0, 0xFFFFFFFF, 0xFFF4F1EA, 0xFFB8D4EE, 0xFFC8D4DE, 0xFF7A9AB8, 0xFF5B9BD5, 0xFFFFFFFF, 0xFF3A5A7A, 0xFF4A6E92),
            cue("blaze", "赤焰杆", 2, PASS, 14, 7, 4, 5, FLAMES,
                    0xFFFF7A1A, 0xFFFFE8C0, 0xFF3A1410, 0xFF1A0806, 0xFFE8B030, 0xFF8A1A10, 0xFFFF8A20, 0xFFFFD060, 0xFF2A0E0A, 0xFFB02414),
            cue("azure", "碧海杆", 3, PASS, 18, 6, 7, 6, NEON,
                    0xFF00B8C8, 0xFFE8FBFF, 0xFF0E3A52, 0xFF071E2C, 0xFF40C8C0, 0xFF0E4A6A, 0xFF5FF4EA, 0xFFB8F4F0, 0xFF0A2E44, 0xFF145E80),
            cue("obsidian", "夜曜杆", 3, PASS, 22, 8, 6, 6, GEMS,
                    0xFF8A4AE0, 0xFFD8C8F0, 0xFF2A2430, 0xFF120E18, 0xFFB088F0, 0xFF120E18, 0xFF9A5AF0, 0xFFC8A8FF, 0xFF0A080E, 0xFF1C1626),
            cue("stellar", "星辰杆", 3, PASS, 27, 7, 8, 7, NEON,
                    0xFFFFE070, 0xFFFFFFFF, 0xFF14204A, 0xFF0A1030, 0xFFFFD040, 0xFF14204A, 0xFFFFE070, 0xFFFFF0B0, 0xFF0A1030, 0xFF1C2C66),
            cue("dragon", "龙纹杆", 4, PASS, 33, 9, 8, 8, DRAGON,
                    0xFFE02020, 0xFFFFF4D0, 0xFF5A0808, 0xFF200404, 0xFFF0C030, 0xFF6A0A0A, 0xFFF0C030, 0xFFFFE080, 0xFF200404, 0xFF8A1010),
            cue("crown", "王者杆", 4, PASS, 40, 9, 9, 9, GOLD_SHINE,
                    0xFFFFFFFF, 0xFFFFF8E0, 0xFFFFE9A8, 0xFFC99A2E, 0xFFFFD700, 0xFF101010, 0xFFFFF4C0, 0xFFFFE680, 0xFF000000, 0xFF2A2A2A),
            // Shop
            cue("sakura", "樱粉杆", 0, SHOP, 400, 4, 2, 3, STRIPES,
                    0xFFFF8AB0, 0xFFFFFFFF, 0xFFFFE4EE, 0xFFFFC0D6, 0xFFFFFFFF, 0xFFFF9EC0, 0xFFFF7AA8, 0xFFFFFFFF, 0xFFE0608A, 0xFFFF9EC0),
            cue("lemon", "柠檬杆", 0, SHOP, 400, 3, 3, 3, STRIPES,
                    0xFF58B848, 0xFFFFFFFF, 0xFFFFF7C0, 0xFFFFE45A, 0xFF58B848, 0xFFFFE45A, 0xFF58B848, 0xFFFFFFFF, 0xFF3A8A30, 0xFFFFD020),
            cue("mint", "薄荷杆", 0, SHOP, 500, 3, 4, 2, CLASSIC,
                    0xFF3D72B8, 0xFFFFFFFF, 0xFFE6FBF2, 0xFFAEE8D0, 0xFFFFFFFF, 0xFF5CCFA8, 0xFFFFFFFF, 0xFFE6FBF2, 0xFF2E8A6E, 0xFF3FB08C),
            cue("cola", "可乐杆", 0, SHOP, 600, 5, 2, 2, STRIPES,
                    0xFF222222, 0xFFFFFFFF, 0xFFFFFFFF, 0xFFE8E8E8, 0xFFD01818, 0xFFD01818, 0xFFD01818, 0xFFFFFFFF, 0xFF8A0A0A, 0xFFD01818),
            // Chests
            cue("spark", "电光杆", 1, CHEST, 0, 5, 4, 4, NEON,
                    0xFF4FC3FF, 0xFFE8F6FF, 0xFF16263A, 0xFF0A121E, 0xFF4FC3FF, 0xFF0A121E, 0xFF4FC3FF, 0xFFB8E8FF, 0xFF06101A, 0xFF16263A),
            cue("camo", "迷彩杆", 1, CHEST, 0, 4, 5, 4, GEMS,
                    0xFF4A5A2A, 0xFFE8E4C8, 0xFF7A8A4A, 0xFF4A5A2A, 0xFFB8A878, 0xFF4A5A2A, 0xFF2E3A1A, 0xFFB8A878, 0xFF2E3A1A, 0xFF5A4A2A),
            cue("candy", "糖果杆", 1, CHEST, 0, 4, 4, 5, STRIPES,
                    0xFFFF4D8A, 0xFFFFFFFF, 0xFFFFFFFF, 0xFFFFF0F6, 0xFF8A5AE0, 0xFFFFFFFF, 0xFFFF4D8A, 0xFF8A5AE0, 0xFFFF4D8A, 0xFF8A5AE0),
            cue("lava", "熔岩杆", 2, CHEST, 0, 7, 5, 5, FLAMES,
                    0xFFFFB020, 0xFFFFE8B0, 0xFF2A1410, 0xFF120806, 0xFFFF6A00, 0xFF2A0A06, 0xFFFF4A10, 0xFFFFB020, 0xFF140604, 0xFF3A0E06),
            cue("aurora", "极光杆", 2, CHEST, 0, 5, 6, 6, NEON,
                    0xFF7AF0C0, 0xFFFFFFFF, 0xFF10203A, 0xFF1A0E3A, 0xFF7AF0C0, 0xFF0E1A2E, 0xFF9A7AFF, 0xFF7AF0C0, 0xFF0A0E1E, 0xFF1A0E3A),
            cue("frost", "寒霜杆", 2, CHEST, 0, 5, 7, 5, GEMS,
                    0xFF9AE0FF, 0xFFFFFFFF, 0xFFEAF8FF, 0xFFB8DDF2, 0xFFDDF4FF, 0xFF7AB8D8, 0xFFFFFFFF, 0xFF9AE0FF, 0xFF4A86A8, 0xFF7AB8D8),
            cue("gold", "黄金杆", 3, CHEST, 0, 7, 7, 6, GEMS,
                    0xFFFFFFFF, 0xFFFFF8E0, 0xFFFFE08A, 0xFFC8901E, 0xFFFFFFFF, 0xFFB07A10, 0xFFFFF6C8, 0xFFFFFFFF, 0xFF6A4A08, 0xFFC8901E),
            cue("shadow", "暗影杆", 3, CHEST, 0, 8, 6, 7, NEON,
                    0xFFB04AFF, 0xFFE0C8FF, 0xFF18101E, 0xFF08060A, 0xFFB04AFF, 0xFF08060A, 0xFFD07AFF, 0xFF6A2AA8, 0xFF040306, 0xFF18101E),
            cue("tide", "怒涛杆", 3, CHEST, 0, 6, 8, 7, STRIPES,
                    0xFF1E88E5, 0xFFFFFFFF, 0xFFE3F2FD, 0xFF90CAF9, 0xFFFFFFFF, 0xFF1565C0, 0xFF1E88E5, 0xFFFFFFFF, 0xFF0D47A1, 0xFF1565C0),
            cue("galaxy", "银河杆", 4, CHEST, 0, 9, 9, 8, GALAXY,
                    0xFFE0C8FF, 0xFFFFFFFF, 0xFF1A0E3A, 0xFF05030E, 0xFFB088FF, 0xFF05030E, 0xFFFF7AE0, 0xFF7AC8FF, 0xFF05030E, 0xFF1A0E3A),
            cue("thunder", "雷神杆", 4, CHEST, 0, 10, 8, 8, THUNDER,
                    0xFFFFF27A, 0xFFFFFFFF, 0xFF1E2A44, 0xFF0A101E, 0xFF7AD8FF, 0xFF0A101E, 0xFFFFF27A, 0xFF7AD8FF, 0xFF050810, 0xFF1E2A44),
            cue("phoenix", "凤凰杆", 4, CHEST, 0, 9, 8, 10, FIRE,
                    0xFFFFD040, 0xFFFFF4D0, 0xFF3A0A06, 0xFF140402, 0xFFFF8A00, 0xFF2A0604, 0xFFFF5A1A, 0xFFFFD040, 0xFF140402, 0xFF5A1206),
    };

    public static Cue byId(String id) {
        if (id != null) for (Cue c : ALL) if (c.id.equals(id)) return c;
        return ALL[0];
    }

    public static boolean known(String id) {
        if (id == null) return false;
        for (Cue c : ALL) if (c.id.equals(id)) return true;
        return false;
    }

    /** Chests sold in the shop. Odds must match worker/src/cues.js (shown to players). */
    public static final String[] CHEST_IDS = {"basic", "gold"};
    public static final String[] CHEST_NAMES = {"普通宝箱", "黄金宝箱"};
    public static final int[] CHEST_PRICES = {300, 1200};
    public static final int[][] CHEST_ODDS = {{55, 33, 10, 2, 0}, {0, 50, 33, 13, 4}};
}

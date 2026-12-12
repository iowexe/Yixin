package com.iowexe.yixin.game;

/**
 * Cues unlocked on the level pass. Each has three stats from 1 to 10:
 * force (top power), aim (length of the guide lines) and spin (how far off-centre you can hit).
 * Stats that change the physics (force, spin) are also checked by the opponent's phone.
 */
public final class Cues {
    private Cues() { }

    public static final class Cue {
        public final String id, name;
        public final int level, force, aim, spin;
        // Colours: tip, ferrule, shaft (front, back), joint collar, forearm, inlaid point, rings, wrap, butt.
        public final int tip, ferrule, shaftA, shaftB, collar, forearm, point, ring, wrap, butt;

        Cue(String id, String name, int level, int force, int aim, int spin,
            int tip, int ferrule, int shaftA, int shaftB, int collar, int forearm, int point, int ring, int wrap, int butt) {
            this.id = id; this.name = name; this.level = level; this.force = force; this.aim = aim; this.spin = spin;
            this.tip = tip; this.ferrule = ferrule; this.shaftA = shaftA; this.shaftB = shaftB; this.collar = collar;
            this.forearm = forearm; this.point = point; this.ring = ring; this.wrap = wrap; this.butt = butt;
        }

        /** Top shot power as a fraction of World.MAX_SPEED. The starter cue is about 1.0. */
        public double maxPower() { return 0.95 + 0.025 * (force - 1); }
        /** Guide line length relative to the longest. */
        public double aimScale() { return 0.32 + 0.075 * (aim - 1); }
        /** Largest spin offset (1 = the edge of the cue ball). */
        public double maxSpin() { return 0.45 + 0.06 * (spin - 1); }
    }

    public static final Cue[] ALL = {
            new Cue("starter", "新手杆", 1, 3, 2, 2,
                    0xFF3D72B8, 0xFFF3EFE3, 0xFFF0DDB4, 0xFFD8B27A, 0xFFC9A44C, 0xFF2A170E, 0xFFDCB67E, 0xFFEDE5D0, 0xFF1D1D20, 0xFF4A2414),
            new Cue("maple", "枫木杆", 3, 4, 3, 2,
                    0xFF3D72B8, 0xFFF3EFE3, 0xFFF5E6C4, 0xFFE2C08A, 0xFFB0B4BA, 0xFFC27A3A, 0xFF5A2E12, 0xFF2B1A10, 0xFF6B3A1E, 0xFF8A4A22),
            new Cue("bamboo", "竹节杆", 5, 3, 4, 4,
                    0xFF2E7D4F, 0xFFF3EFE3, 0xFFE3E0A2, 0xFFB9C27A, 0xFF5E7A3A, 0xFF7E9A4A, 0xFFE8E2B0, 0xFF3A4A22, 0xFF4E6A2E, 0xFF5E7A3A),
            new Cue("ironwood", "铁木杆", 8, 6, 3, 3,
                    0xFF333333, 0xFFE0E0E0, 0xFFD9C9A8, 0xFFA8957A, 0xFF8A8F96, 0xFF3A3A3E, 0xFF9AA0A8, 0xFF8A8F96, 0xFF222226, 0xFF2E2E32),
            new Cue("cedar", "雪松杆", 11, 4, 6, 4,
                    0xFF5BA4E0, 0xFFFFFFFF, 0xFFF4F1EA, 0xFFD6E4EE, 0xFFC8D4DE, 0xFF7A9AB8, 0xFFFFFFFF, 0xFFE8F0F6, 0xFF3A5A7A, 0xFF4A6E92),
            new Cue("blaze", "赤焰杆", 14, 7, 4, 5,
                    0xFFFF7A1A, 0xFFFFE8C0, 0xFFF0D2A0, 0xFFE09A50, 0xFFE8B030, 0xFF8A1A10, 0xFFFFB020, 0xFFFFD060, 0xFF2A0E0A, 0xFFB02414),
            new Cue("azure", "碧海杆", 18, 5, 7, 6,
                    0xFF00B8C8, 0xFFE8FBFF, 0xFFE6F2EE, 0xFFA8D8D0, 0xFF40C8C0, 0xFF0E4A6A, 0xFF7FE8E0, 0xFFB8F4F0, 0xFF0A2E44, 0xFF145E80),
            new Cue("obsidian", "夜曜杆", 22, 8, 6, 6,
                    0xFF8A4AE0, 0xFFD8C8F0, 0xFF3A3440, 0xFF221E28, 0xFFB088F0, 0xFF120E18, 0xFF8A4AE0, 0xFFC8A8FF, 0xFF0A080E, 0xFF1C1626),
            new Cue("stellar", "星辰杆", 27, 7, 8, 8,
                    0xFFFFE070, 0xFFFFFFFF, 0xFFF8F0DC, 0xFFE8D8A8, 0xFFFFD040, 0xFF14204A, 0xFFFFE070, 0xFFFFF0B0, 0xFF0A1030, 0xFF1C2C66),
            new Cue("dragon", "龙纹杆", 33, 9, 8, 7,
                    0xFFE02020, 0xFFFFF4D0, 0xFFF0DCA8, 0xFFD8A860, 0xFFF0C030, 0xFF6A0A0A, 0xFFF0C030, 0xFFFFE080, 0xFF200404, 0xFF8A1010),
            new Cue("crown", "王者杆", 40, 9, 9, 9,
                    0xFFFFFFFF, 0xFFFFF8E0, 0xFFFFF4DC, 0xFFF0D890, 0xFFFFD700, 0xFF101010, 0xFFFFD700, 0xFFFFE680, 0xFF000000, 0xFF2A2A2A),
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
}

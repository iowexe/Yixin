package com.iowexe.yixin.game;

/** Table geometry in millimetres (9-foot table). Origin is the top-left corner of the playing surface. */
public final class Table {
    private Table() {}

    public static final double W = 2540;
    public static final double H = 1270;
    /** Ball radius: ~3% of the table width in diameter, like 8 Ball Pool. */
    public static final double R = 38;

    /** Pocket centres: top-left, top-middle, top-right, bottom-left, bottom-middle, bottom-right. */
    public static final double[][] POCKETS = {
            {0, 0}, {W / 2, -16}, {W, 0},
            {0, H}, {W / 2, H + 16}, {W, H}
    };
    /** Capture radius of each pocket: a ball whose centre comes this close drops. */
    public static final double[] POCKET_R = {90, 77, 90, 90, 77, 90};

    /** Head string (break area is left of this line) and spots. */
    public static final double HEAD_X = W / 4;
    public static final double FOOT_X = W * 0.75;

    public static boolean isSolid(int id) { return id >= 1 && id <= 7; }
    public static boolean isStripe(int id) { return id >= 9 && id <= 15; }

    /** 1 = solids, 2 = stripes, 0 = neither. */
    public static int groupOf(int id) {
        if (isSolid(id)) return 1;
        if (isStripe(id)) return 2;
        return 0;
    }
}

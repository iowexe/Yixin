package com.iowexe.strike.game;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.PriorityQueue;

/**
 * Grid map. Each cell is 1 m square and has a height: 0 floor, 1 or 2 crate, WALL wall.
 * x grows east, z grows south, y is up. The CT side is north (small z), the T side south.
 */
public final class GameMap {
    public static final float WALL = 4f;
    public final int w = 100, h = 84;
    public final float[] height = new float[w * h];
    /** 0 floor/platform/stairs, 1 wooden crate, 2 low stone wall. Crates and low walls must be jumped. */
    public final byte[] obstacle = new byte[w * h];
    /** 0 none, 1 bomb site A, 2 bomb site B. */
    public final byte[] site = new byte[w * h];
    /** 1 T spawn area, 2 CT spawn area (buy zones). */
    public final byte[] spawnZone = new byte[w * h];

    public final float[][] tSpawns, ctSpawns;
    /** Plant spots on A (temple) and B (market). */
    public final float[][] siteCenter = {{16.5f, 19.5f}, {73.5f, 66.5f}};
    /** Places CTs hold: A, A, B, B, mid; and where each one watches. */
    public final float[][] ctHolds = {
            {12.5f, 23.5f}, {30.5f, 19.5f}, {68.5f, 62.5f}, {84.5f, 64.5f}, {50.5f, 24.5f}
    };
    public final float[][] ctHoldLook = {
            {11f, 32f}, {35f, 30f}, {63f, 54f}, {62f, 74f}, {50f, 36f}
    };
    /** Where Ts watch from after planting. */
    public final float[] ctSide = {85f, 10f};

    /**
     * Original desert-ruins layout. Ts start in the caravan camp (south-west), CTs in the fort
     * (north-east). Bomb site A is the temple (north-west), B the market (south-east).
     */
    public GameMap() {
        Arrays.fill(height, WALL);
        carve(6, 62, 22, 78);          // T caravan camp
        carve(76, 4, 94, 18);          // CT fort
        carve(6, 4, 32, 26);           // A: temple
        carve(64, 58, 92, 78);         // B: market
        carve(38, 32, 62, 50);         // central ruins plaza
        // Canyon: T camp north to the temple, with two bends
        carve(12, 44, 18, 62);
        carve(8, 36, 18, 44);
        carve(8, 26, 14, 36);
        // Lower road: T camp to the plaza
        carve(18, 52, 40, 58);
        carve(38, 50, 44, 58);
        // Canal: along the south edge to the market
        carve(22, 72, 64, 77);
        // Temple stairs: plaza to the temple
        carve(32, 22, 38, 36);
        // Bazaar alley: plaza to the market
        carve(60, 50, 66, 60);
        // Rampart: fort west to the temple
        carve(32, 7, 76, 12);
        // Fort road: fort south to the market
        carve(84, 18, 90, 58);
        // Fort to plaza
        carve(62, 28, 84, 33);
        // Well room: rampart down to the plaza
        carve(46, 12, 52, 32);

        // Raised floors with steps (0.4 m per step, walkable)
        level(12, 8, 20, 13, 1.2f);  level(12, 14, 20, 14, 0.8f);  level(12, 15, 20, 15, 0.4f);   // altar
        level(44, 38, 56, 42, 1.2f);  level(44, 43, 56, 43, 0.8f);  level(44, 44, 56, 44, 0.4f);  // colonnade
        level(44, 37, 56, 37, 0.8f);  level(44, 36, 56, 36, 0.4f);
        level(80, 70, 90, 76, 1.2f);  level(80, 69, 90, 69, 0.8f);  level(80, 68, 90, 68, 0.4f);  // market stage

        // Pillars
        int[][] pillars = {{40, 34}, {40, 48}, {60, 34}, {60, 48}, {70, 62}, {70, 70}, {76, 62}, {76, 70},
                {24, 8}, {24, 18}, {28, 8}, {28, 18}};
        for (int[] p : pillars) height[p[1] * w + p[0]] = 5.5f;

        // Low stone walls
        low(8, 22, 10, 22); low(26, 22, 28, 22); low(42, 46, 43, 46); low(57, 35, 58, 35);
        low(40, 73, 41, 73); low(52, 76, 53, 76); low(66, 64, 67, 64); low(86, 62, 87, 62);
        low(85, 40, 86, 40); low(14, 64, 15, 64); low(48, 52, 48, 54);

        // Crates
        crate(9, 6, 2); crate(10, 6, 1); crate(30, 14, 1); crate(22, 24, 2);
        crate(72, 74, 2); crate(73, 74, 1); crate(90, 60, 1); crate(66, 76, 1);
        crate(50, 47, 1); crate(39, 41, 2); crate(13, 30, 1); crate(15, 50, 1);
        crate(30, 55, 2); crate(78, 6, 1); crate(92, 16, 1); crate(30, 75, 1);
        crate(58, 74, 2); crate(49, 20, 1); crate(72, 31, 1); crate(35, 28, 1);

        // Ruined walls are uneven
        for (int i = 0; i < w * h; i++) {
            if (height[i] >= WALL && height[i] < 5.5f) {
                int x = i % w, z = i / w;
                int hsh = (x * 73856093) ^ (z / 3 * 19349663);
                height[i] = 4f + ((hsh >>> 4) & 3) * 0.5f;
            }
        }

        mark(site, 6, 4, 32, 26, (byte) 1);
        mark(site, 64, 58, 92, 78, (byte) 2);
        mark(spawnZone, 6, 62, 22, 78, (byte) 1);
        mark(spawnZone, 76, 4, 94, 18, (byte) 2);

        tSpawns = new float[][]{{10.5f, 70.5f}, {13.5f, 72.5f}, {16.5f, 70.5f}, {19.5f, 72.5f}, {14.5f, 75.5f}};
        ctSpawns = new float[][]{{80.5f, 8.5f}, {83.5f, 10.5f}, {86.5f, 8.5f}, {89.5f, 10.5f}, {84.5f, 14.5f}};
    }

    private void level(int x0, int z0, int x1, int z1, float hgt) {
        for (int z = z0; z <= z1; z++) for (int x = x0; x <= x1; x++) if (height[z * w + x] < WALL) height[z * w + x] = hgt;
    }

    private void low(int x0, int z0, int x1, int z1) {
        for (int z = z0; z <= z1; z++) for (int x = x0; x <= x1; x++) {
            if (height[z * w + x] < WALL) { height[z * w + x] = 1f; obstacle[z * w + x] = 2; }
        }
    }

    private void carve(int x0, int z0, int x1, int z1) {
        for (int z = z0; z <= z1; z++) for (int x = x0; x <= x1; x++) height[z * w + x] = 0;
    }

    private void wall(int x0, int z0, int x1, int z1) {
        for (int z = z0; z <= z1; z++) for (int x = x0; x <= x1; x++) height[z * w + x] = WALL;
    }

    private void mark(byte[] a, int x0, int z0, int x1, int z1, byte v) {
        for (int z = z0; z <= z1; z++) for (int x = x0; x <= x1; x++) if (height[z * w + x] < WALL) a[z * w + x] = v;
    }

    private void crate(int x, int z, int hgt) {
        if (height[z * w + x] < WALL) { height[z * w + x] = hgt; obstacle[z * w + x] = 1; }
    }

    public float heightAt(int x, int z) {
        if (x < 0 || z < 0 || x >= w || z >= h) return WALL;
        return height[z * w + x];
    }

    public int siteAt(float x, float z) {
        int cx = (int) Math.floor(x), cz = (int) Math.floor(z);
        if (cx < 0 || cz < 0 || cx >= w || cz >= h) return 0;
        return site[cz * w + cx];
    }

    public int spawnZoneAt(float x, float z) {
        int cx = (int) Math.floor(x), cz = (int) Math.floor(z);
        if (cx < 0 || cz < 0 || cx >= w || cz >= h) return 0;
        return spawnZone[cz * w + cx];
    }

    /** Highest floor under a circle of radius r at (x, z). */
    public float groundAt(float x, float z, float r) {
        float g = 0;
        int x0 = (int) Math.floor(x - r), x1 = (int) Math.floor(x + r);
        int z0 = (int) Math.floor(z - r), z1 = (int) Math.floor(z + r);
        for (int cz = z0; cz <= z1; cz++) for (int cx = x0; cx <= x1; cx++) g = Math.max(g, heightAt(cx, cz));
        return g;
    }

    /** True if a circle of radius r at (x, z) whose feet are at y would hit anything taller than y + step. */
    public boolean blocked(float x, float z, float r, float y, float step) {
        int x0 = (int) Math.floor(x - r), x1 = (int) Math.floor(x + r);
        int z0 = (int) Math.floor(z - r), z1 = (int) Math.floor(z + r);
        for (int cz = z0; cz <= z1; cz++) {
            for (int cx = x0; cx <= x1; cx++) {
                if (heightAt(cx, cz) <= y + step) continue;
                // circle vs cell square
                float nx = Math.max(cx, Math.min(x, cx + 1)), nz = Math.max(cz, Math.min(z, cz + 1));
                float dx = x - nx, dz = z - nz;
                if (dx * dx + dz * dz < r * r) return true;
            }
        }
        return false;
    }

    /**
     * Distance along a ray until it hits the map (walls, crates or the floor), up to maxT.
     * The direction must be normalised.
     */
    public float raycast(float ox, float oy, float oz, float dx, float dy, float dz, float maxT) {
        float tFloor = dy < 0 ? -oy / dy : Float.MAX_VALUE;
        if (tFloor < maxT) maxT = tFloor;
        int cx = (int) Math.floor(ox), cz = (int) Math.floor(oz);
        int stepX = dx > 0 ? 1 : -1, stepZ = dz > 0 ? 1 : -1;
        float tDeltaX = dx != 0 ? Math.abs(1 / dx) : Float.MAX_VALUE;
        float tDeltaZ = dz != 0 ? Math.abs(1 / dz) : Float.MAX_VALUE;
        float tMaxX = dx != 0 ? ((dx > 0 ? cx + 1 - ox : ox - cx) * tDeltaX) : Float.MAX_VALUE;
        float tMaxZ = dz != 0 ? ((dz > 0 ? cz + 1 - oz : oz - cz) * tDeltaZ) : Float.MAX_VALUE;
        float t = 0;
        for (int i = 0; i < 400 && t < maxT; i++) {
            float hgt = heightAt(cx, cz);
            float tNext = Math.min(Math.min(tMaxX, tMaxZ), maxT);
            if (hgt > 0) {
                float yIn = oy + dy * t, yOut = oy + dy * tNext;
                if (yIn < hgt) return t;
                if (yOut < hgt) {
                    // Comes down onto the top of a crate inside this cell.
                    return dy < 0 ? (hgt - oy) / dy : t;
                }
            }
            if (tNext >= maxT) break;
            if (tMaxX < tMaxZ) { t = tMaxX; tMaxX += tDeltaX; cx += stepX; }
            else { t = tMaxZ; tMaxZ += tDeltaZ; cz += stepZ; }
        }
        return maxT;
    }

    public boolean lineOfSight(float ax, float ay, float az, float bx, float by, float bz) {
        float dx = bx - ax, dy = by - ay, dz = bz - az;
        float d = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (d < 1e-4f) return true;
        return raycast(ax, ay, az, dx / d, dy / d, dz / d, d) >= d - 0.05f;
    }

    /** Floor, platform or stairs: somewhere a bot can stand without jumping onto it. */
    public boolean walkable(int x, int z) {
        if (x < 0 || z < 0 || x >= w || z >= h) return false;
        int i = z * w + x;
        return height[i] < WALL && obstacle[i] == 0;
    }

    /** Can a bot step from cell a to the neighbouring cell b? */
    private boolean step(int ax, int az, int bx, int bz) {
        return walkable(bx, bz) && Math.abs(heightAt(ax, az) - heightAt(bx, bz)) <= 0.45f;
    }

    /** A* over floor cells, 8-connected without corner cutting. Returns cell-centre waypoints. */
    public List<float[]> path(float sx, float sz, float tx, float tz) {
        int s = nearestWalkable((int) Math.floor(sx), (int) Math.floor(sz));
        int t = nearestWalkable((int) Math.floor(tx), (int) Math.floor(tz));
        List<float[]> out = new ArrayList<>();
        if (s < 0 || t < 0) return out;
        int n = w * h;
        float[] g = new float[n];
        Arrays.fill(g, Float.MAX_VALUE);
        int[] from = new int[n];
        Arrays.fill(from, -1);
        boolean[] closed = new boolean[n];
        PriorityQueue<float[]> open = new PriorityQueue<>((a, b) -> Float.compare(a[0], b[0]));
        g[s] = 0;
        open.add(new float[]{heur(s, t), s});
        int[] ddx = {1, -1, 0, 0, 1, 1, -1, -1}, ddz = {0, 0, 1, -1, 1, -1, 1, -1};
        while (!open.isEmpty()) {
            int c = (int) open.poll()[1];
            if (closed[c]) continue;
            closed[c] = true;
            if (c == t) break;
            int cx = c % w, cz = c / w;
            for (int k = 0; k < 8; k++) {
                int nx = cx + ddx[k], nz = cz + ddz[k];
                if (!step(cx, cz, nx, nz)) continue;
                if (k >= 4 && (!step(cx, cz, cx + ddx[k], cz) || !step(cx, cz, cx, cz + ddz[k]))) continue;
                int ni = nz * w + nx;
                float cost = k >= 4 ? 1.4142f : 1f;
                // Prefer cells away from walls.
                if (!walkable(nx + 1, nz) || !walkable(nx - 1, nz) || !walkable(nx, nz + 1) || !walkable(nx, nz - 1)) cost += 0.6f;
                float ng = g[c] + cost;
                if (ng < g[ni]) {
                    g[ni] = ng;
                    from[ni] = c;
                    open.add(new float[]{ng + heur(ni, t), ni});
                }
            }
        }
        if (from[t] < 0 && s != t) return out;
        List<Integer> cells = new ArrayList<>();
        for (int c = t; c != -1 && c != s; c = from[c]) cells.add(c);
        for (int i = cells.size() - 1; i >= 0; i--) {
            int c = cells.get(i);
            out.add(new float[]{c % w + 0.5f, c / w + 0.5f});
        }
        if (!out.isEmpty()) {
            float[] last = out.get(out.size() - 1);
            if (walkable((int) Math.floor(tx), (int) Math.floor(tz))) { last[0] = tx; last[1] = tz; }
        }
        return out;
    }

    private float heur(int a, int b) {
        int ax = a % w, az = a / w, bx = b % w, bz = b / w;
        int dx = Math.abs(ax - bx), dz = Math.abs(az - bz);
        return Math.max(dx, dz) + 0.4142f * Math.min(dx, dz);
    }

    public int nearestWalkable(int x, int z) {
        for (int r = 0; r < 10; r++) {
            for (int dz = -r; dz <= r; dz++) {
                for (int dx = -r; dx <= r; dx++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                    if (walkable(x + dx, z + dz)) return (z + dz) * w + (x + dx);
                }
            }
        }
        return -1;
    }
}

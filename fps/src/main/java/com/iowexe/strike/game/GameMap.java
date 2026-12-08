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
    public final int w = 60, h = 50;
    public final float[] height = new float[w * h];
    /** 0 none, 1 bomb site A, 2 bomb site B. */
    public final byte[] site = new byte[w * h];
    /** 1 T spawn area, 2 CT spawn area (buy zones). */
    public final byte[] spawnZone = new byte[w * h];

    public final float[][] tSpawns, ctSpawns;
    /** Plant spots on A and B, and the spots each side moves to. */
    public final float[][] siteCenter = {{10.5f, 8.5f}, {50.5f, 8.5f}};
    /** Places CTs hold: A, A, B, B, mid. */
    public final float[][] ctHolds = {
            {9.5f, 12.5f}, {14.5f, 5.5f}, {49.5f, 12.5f}, {53.5f, 10.5f}, {30.5f, 11.5f}
    };

    public GameMap() {
        Arrays.fill(height, WALL);
        // Spawns
        carve(26, 2, 34, 8);           // CT spawn
        carve(24, 41, 36, 47);         // T spawn
        // Bomb sites
        carve(4, 3, 16, 14);           // A
        carve(44, 3, 56, 14);          // B
        // CT routes to the sites
        carve(16, 4, 26, 7);
        carve(34, 4, 44, 7);
        // Mid
        carve(28, 8, 32, 41);
        // Long A: T spawn west, then north up to A
        carve(6, 42, 24, 45);
        carve(4, 14, 8, 45);
        // Short A (catwalk) from mid
        carve(18, 20, 28, 23);
        carve(14, 14, 18, 23);
        // B tunnels from T spawn
        carve(36, 38, 48, 41);
        carve(46, 24, 50, 41);
        carve(42, 18, 54, 24);
        carve(48, 14, 52, 18);
        // Lower mid connector to the tunnels
        carve(32, 28, 46, 31);

        // Mid doors: two staggered walls so you can't see from spawn to spawn.
        wall(28, 26, 30, 26);
        wall(31, 33, 32, 33);

        // Site markings (plantable areas)
        mark(site, 5, 4, 15, 13, (byte) 1);
        mark(site, 45, 4, 55, 13, (byte) 2);
        mark(spawnZone, 24, 41, 36, 47, (byte) 1);
        mark(spawnZone, 26, 2, 34, 8, (byte) 2);

        // Cover
        crate(8, 7, 2); crate(9, 7, 2); crate(8, 8, 1); crate(12, 10, 1); crate(13, 10, 1);
        crate(12, 5, 2); crate(6, 11, 1); crate(15, 12, 2);
        crate(48, 7, 2); crate(49, 7, 2); crate(48, 8, 1); crate(52, 10, 1); crate(53, 10, 1);
        crate(52, 5, 2); crate(46, 11, 1); crate(55, 12, 2);
        crate(28, 20, 2); crate(32, 24, 2); crate(30, 15, 1); crate(29, 33, 1);
        crate(5, 30, 1); crate(7, 24, 2); crate(47, 33, 1); crate(49, 28, 2);
        crate(20, 43, 1); crate(40, 39, 1); crate(44, 20, 1); crate(52, 21, 2);
        crate(27, 5, 1); crate(33, 5, 1);

        tSpawns = new float[][]{{27.5f, 44.5f}, {29.5f, 45.5f}, {31.5f, 44.5f}, {33.5f, 45.5f}, {30.5f, 43.0f}};
        ctSpawns = new float[][]{{28.5f, 4.5f}, {30.5f, 3.5f}, {32.5f, 4.5f}, {29.5f, 6.5f}, {31.5f, 6.5f}};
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
        if (height[z * w + x] < WALL) height[z * w + x] = hgt;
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

    public boolean walkable(int x, int z) {
        return heightAt(x, z) == 0;
    }

    /** Cell clearance: true if the cell and its 4 neighbours are floor (keeps bots off corners). */
    private boolean roomy(int x, int z) {
        return walkable(x, z);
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
                if (!roomy(nx, nz)) continue;
                if (k >= 4 && (!walkable(cx + ddx[k], cz) || !walkable(cx, cz + ddz[k]))) continue;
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

package com.iowexe.strike.gl;

import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.opengl.Matrix;

import com.iowexe.strike.Input;
import com.iowexe.strike.game.GameMap;
import com.iowexe.strike.game.Match;
import com.iowexe.strike.game.Player;
import com.iowexe.strike.game.Weapon;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

public final class GameRenderer implements GLSurfaceView.Renderer {
    private static final float SKY_R = 0.78f, SKY_G = 0.8f, SKY_B = 0.82f;
    public static final float FOV = 62, FOV_SCOPED = 17;

    private final Input input;
    private volatile Match match;
    public volatile float fov = FOV;
    public volatile Player cameraPlayer;
    public volatile boolean paused;

    private Shader sh;
    private Mesh mapMesh, cube;
    private int width = 1, height = 1;
    private long lastNs;

    private final float[] proj = new float[16], view = new float[16], vp = new float[16];
    private final float[] model = new float[16], mvp = new float[16], tmp = new float[16];
    private float camX, camY = 1.6f, camZ;
    private final float[] lineData = new float[2 * Mesh.STRIDE * 64];
    private final FloatBuffer lineBuf = ByteBuffer.allocateDirect(lineData.length * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer();

    public GameRenderer(Input input) {
        this.input = input;
    }

    public void setMatch(Match m) {
        match = m;
        lastNs = 0;
    }

    public Match getMatch() {
        return match;
    }

    @Override
    public void onSurfaceCreated(GL10 gl, EGLConfig config) {
        sh = new Shader();
        cube = new Mesh();
        cube.box(-0.5f, -0.5f, -0.5f, 0.5f, 0.5f, 0.5f, 1, 1, 1, Mesh.ALL, 1);
        cube.upload();
        mapMesh = buildMap(new GameMap());
        mapMesh.upload();
        GLES20.glClearColor(SKY_R, SKY_G, SKY_B, 1);
    }

    @Override
    public void onSurfaceChanged(GL10 gl, int w, int h) {
        width = w;
        height = h;
        GLES20.glViewport(0, 0, w, h);
    }

    @Override
    public void onDrawFrame(GL10 gl) {
        long now = System.nanoTime();
        float dt = lastNs == 0 ? 0 : (now - lastNs) / 1e9f;
        lastNs = now;
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);
        Match m = match;
        if (m == null) return;
        synchronized (m) {
            if (!paused) {
                applyInput(m);
                m.update(dt);
            }
            render(m);
        }
    }

    private void applyInput(Match m) {
        Player h = m.human;
        Match.Controls c = m.controlsOf(h);
        float[] look = input.consumeLook();
        boolean jump = input.consumeJump();
        if (!h.alive) {
            c.clear();
            return;
        }
        c.forward = input.moveY;
        c.right = input.moveX;
        c.fire = input.fire;
        c.use = input.use;
        c.crouch = input.crouch;
        c.jump = jump;
        h.yaw = wrap(h.yaw + look[0]);
        h.pitch = Math.max(-1.45f, Math.min(1.45f, h.pitch - look[1]));
    }

    private static float wrap(float a) {
        while (a > Math.PI) a -= (float) (2 * Math.PI);
        while (a < -Math.PI) a += (float) (2 * Math.PI);
        return a;
    }

    /** The player whose eyes we look through: you, or a teammate while you're dead. */
    private Player pickCamera(Match m) {
        if (m.human.alive) return m.human;
        java.util.List<Player> pool = new java.util.ArrayList<>();
        for (Player p : m.players) if (p.alive && p.team == m.human.team) pool.add(p);
        if (pool.isEmpty()) for (Player p : m.players) if (p.alive) pool.add(p);
        if (pool.isEmpty()) return null;
        int i = Math.floorMod(input.spectate, pool.size());
        return pool.get(i);
    }

    private void render(Match m) {
        Player cam = pickCamera(m);
        cameraPlayer = cam;
        float yaw, pitch;
        if (cam != null) {
            camX = cam.x;
            camY = cam.eyeY();
            camZ = cam.z;
            yaw = cam.yaw;
            pitch = cam.pitch + cam.punch * 0.35f;
        } else {
            yaw = 0;
            pitch = -0.3f;
        }
        boolean scoped = cam != null && cam.scoped && cam.current == Weapon.SNIPER;
        fov = scoped ? FOV_SCOPED : FOV;
        float aspect = width / (float) height;
        Matrix.perspectiveM(proj, 0, fov, aspect, 0.05f, 160f);
        float dx = Match.dirX(yaw, pitch), dy = Match.dirY(pitch), dz = Match.dirZ(yaw, pitch);
        Matrix.setLookAtM(view, 0, camX, camY, camZ, camX + dx, camY + dy, camZ + dz, 0, 1, 0);
        Matrix.multiplyMM(vp, 0, proj, 0, view, 0);

        GLES20.glEnable(GLES20.GL_DEPTH_TEST);
        GLES20.glDisable(GLES20.GL_CULL_FACE);
        GLES20.glUseProgram(sh.program);
        GLES20.glUniform3f(sh.uLight, -0.42f, -0.82f, -0.38f);
        GLES20.glUniform3f(sh.uCam, camX, camY, camZ);
        GLES20.glUniform3f(sh.uFog, SKY_R, SKY_G, SKY_B);
        GLES20.glUniform1f(sh.uFogDensity, 0.011f);

        Matrix.setIdentityM(model, 0);
        setModel(model, 1, 1, 1, false);
        mapMesh.draw(sh);

        for (Player p : m.players) {
            if (p == cam) continue;
            if (!p.alive && m.time - p.deathTime > 6) continue;
            if (!p.alive && m.state == Match.FREEZE) continue;
            drawPlayer(m, p);
        }
        drawBomb(m);
        for (Match.Grenade g : m.grenades) {
            box(g.x, g.y, g.z, 0.12f, 0.12f, 0.12f, 0.2f, 0.32f, 0.18f, false);
        }
        for (Match.Blast b : m.blasts) {
            float t = (m.time - b.born) / 0.5f;
            float r = t < 0.3f ? 1 + t / 0.3f * 5 : 6 * (1 - (t - 0.3f) / 0.7f);
            r = Math.max(0.05f, r);
            box(b.x, b.y, b.z, r, r * 0.8f, r, 1f, 0.55f + 0.3f * (1 - t), 0.15f, true);
        }
        drawTracers(m);
        if (cam != null && cam.alive && !scoped) drawViewModel(m, cam);
    }

    private void setModel(float[] mdl, float r, float g, float b, boolean unlit) {
        Matrix.multiplyMM(mvp, 0, vp, 0, mdl, 0);
        GLES20.glUniformMatrix4fv(sh.uMVP, 1, false, mvp, 0);
        GLES20.glUniformMatrix4fv(sh.uModel, 1, false, mdl, 0);
        GLES20.glUniform3f(sh.uTint, r, g, b);
        GLES20.glUniform1f(sh.uUnlit, unlit ? 1 : 0);
    }

    private void box(float x, float y, float z, float sx, float sy, float sz, float r, float g, float b, boolean unlit) {
        Matrix.setIdentityM(model, 0);
        Matrix.translateM(model, 0, x, y, z);
        Matrix.scaleM(model, 0, sx, sy, sz);
        setModel(model, r, g, b, unlit);
        cube.draw(sh);
    }

    /** Draws the unit cube transformed by base * translate(ox, oy, oz) * rot * scale. */
    private void part(float[] base, float ox, float oy, float oz, float rotX, float sx, float sy, float sz,
                      float r, float g, float b, boolean unlit) {
        System.arraycopy(base, 0, tmp, 0, 16);
        Matrix.translateM(tmp, 0, ox, oy, oz);
        if (rotX != 0) Matrix.rotateM(tmp, 0, rotX, 1, 0, 0);
        Matrix.scaleM(tmp, 0, sx, sy, sz);
        setModel(tmp, r, g, b, unlit);
        cube.draw(sh);
    }

    private final float[] base = new float[16], limb = new float[16];

    private void drawPlayer(Match m, Player p) {
        float k = p.crouch ? 0.72f : 1f;
        Matrix.setIdentityM(base, 0);
        Matrix.translateM(base, 0, p.x, p.y, p.z);
        Matrix.rotateM(base, 0, (float) Math.toDegrees(-p.yaw), 0, 1, 0);
        if (!p.alive) {
            float t = Math.min(1, (m.time - p.deathTime) / 0.45f);
            Matrix.rotateM(base, 0, 88 * t * t, 1, 0, 0);
        }
        boolean t = p.team == Player.T;
        float sr = t ? 0.58f : 0.22f, sg = t ? 0.47f : 0.3f, sb = t ? 0.3f : 0.45f;     // shirt
        float pr = t ? 0.36f : 0.15f, pg = t ? 0.31f : 0.18f, pb = t ? 0.22f : 0.26f;   // trousers
        float hs = (float) Math.sqrt(p.moveX * p.moveX + p.moveZ * p.moveZ);
        float swing = p.alive ? (float) Math.sin(p.walkPhase * 2.2f) * 32 * Math.min(1, hs / 4) : 0;

        // Legs swing from the hip.
        for (int s = -1; s <= 1; s += 2) {
            System.arraycopy(base, 0, limb, 0, 16);
            Matrix.translateM(limb, 0, s * 0.11f, 0.75f * k, 0);
            Matrix.rotateM(limb, 0, swing * s, 1, 0, 0);
            part(limb, 0, -0.375f * k, 0, 0, 0.17f, 0.75f * k, 0.2f, pr, pg, pb, false);
            part(limb, 0, -0.72f * k, -0.04f, 0, 0.18f, 0.08f, 0.28f, 0.12f, 0.1f, 0.08f, false);
        }
        part(base, 0, 0.75f * k + 0.33f * k, 0, 0, 0.48f, 0.66f * k, 0.28f, sr, sg, sb, false);
        part(base, 0, 1.62f * k, 0, 0, 0.26f, 0.28f, 0.27f, 0.86f, 0.68f, 0.55f, false);
        if (t) part(base, 0, 1.62f * k + 0.12f, 0, 0, 0.28f, 0.08f, 0.29f, 0.55f, 0.16f, 0.1f, false);
        else part(base, 0, 1.62f * k + 0.11f, 0, 0, 0.32f, 0.12f, 0.32f, 0.16f, 0.2f, 0.28f, false);
        if (p.hasBomb) part(base, 0, 1.1f * k, 0.2f, 0, 0.3f, 0.34f, 0.14f, 0.35f, 0.12f, 0.1f, false);

        // Arms and gun follow the aim.
        float aim = (float) Math.toDegrees(p.pitch);
        System.arraycopy(base, 0, limb, 0, 16);
        Matrix.translateM(limb, 0, 0, 1.32f * k, 0);
        Matrix.rotateM(limb, 0, p.alive ? aim : 0, 1, 0, 0);
        part(limb, 0.2f, 0, -0.18f, 0, 0.1f, 0.1f, 0.4f, sr, sg, sb, false);
        part(limb, -0.1f, -0.02f, -0.3f, 0, 0.1f, 0.1f, 0.38f, sr, sg, sb, false);
        float len = p.current == Weapon.SNIPER ? 0.95f : p.current.slot == 1 ? 0.72f : p.current.slot == 2 ? 0.3f : 0.25f;
        float gr = p.current == Weapon.AK ? 0.42f : 0.12f, gg = p.current == Weapon.AK ? 0.27f : 0.12f, gb = p.current == Weapon.AK ? 0.14f : 0.13f;
        if (p.current != Weapon.HE) part(limb, 0.08f, 0.02f, -0.3f - len / 2 + 0.15f, 0, 0.07f, 0.1f, len, gr, gg, gb, false);
        if (p.alive && m.time - p.lastFired < 0.05f && p.current.isGun()) {
            part(limb, 0.08f, 0.02f, -0.18f - len, 0, 0.16f, 0.16f, 0.16f, 1f, 0.85f, 0.35f, true);
        }
    }

    private void drawBomb(Match m) {
        if (m.bombPlanted && !m.bombExploded) {
            box(m.bombX, m.bombY + 0.08f, m.bombZ, 0.34f, 0.16f, 0.24f, 0.22f, 0.2f, 0.18f, false);
            float period = m.bombTimer > 10 ? 1f : m.bombTimer > 4 ? 0.5f : 0.2f;
            boolean on = (m.time % period) < period * 0.4f;
            box(m.bombX, m.bombY + 0.18f, m.bombZ, 0.06f, 0.06f, 0.06f, on ? 1f : 0.3f, 0.05f, 0.05f, on);
        } else if (m.bombDropped) {
            box(m.bombX, m.bombY + 0.08f, m.bombZ, 0.34f, 0.16f, 0.24f, 0.35f, 0.12f, 0.1f, false);
        }
    }

    private void drawTracers(Match m) {
        int n = 0;
        for (Match.Tracer t : m.tracers) {
            if (n + 2 * Mesh.STRIDE > lineData.length) break;
            n = putVertex(n, t.x0, t.y0, t.z0, 1f, 0.9f, 0.55f);
            n = putVertex(n, t.x1, t.y1, t.z1, 1f, 0.95f, 0.7f);
        }
        if (n == 0) return;
        Matrix.setIdentityM(model, 0);
        setModel(model, 1, 1, 1, true);
        lineBuf.position(0);
        lineBuf.put(lineData, 0, n).position(0);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
        GLES20.glLineWidth(2.5f);
        lineBuf.position(0);
        GLES20.glEnableVertexAttribArray(sh.aPos);
        GLES20.glVertexAttribPointer(sh.aPos, 3, GLES20.GL_FLOAT, false, Mesh.STRIDE * 4, lineBuf);
        lineBuf.position(3);
        GLES20.glEnableVertexAttribArray(sh.aNor);
        GLES20.glVertexAttribPointer(sh.aNor, 3, GLES20.GL_FLOAT, false, Mesh.STRIDE * 4, lineBuf);
        lineBuf.position(6);
        GLES20.glEnableVertexAttribArray(sh.aCol);
        GLES20.glVertexAttribPointer(sh.aCol, 3, GLES20.GL_FLOAT, false, Mesh.STRIDE * 4, lineBuf);
        GLES20.glDrawArrays(GLES20.GL_LINES, 0, n / Mesh.STRIDE);
    }

    private int putVertex(int n, float x, float y, float z, float r, float g, float b) {
        lineData[n++] = x; lineData[n++] = y; lineData[n++] = z;
        lineData[n++] = 0; lineData[n++] = 1; lineData[n++] = 0;
        lineData[n++] = r; lineData[n++] = g; lineData[n++] = b;
        return n;
    }

    private final float[] vmProj = new float[16], vmView = new float[16];

    /** The gun in your hands, drawn on top of the world. */
    private void drawViewModel(Match m, Player p) {
        GLES20.glClear(GLES20.GL_DEPTH_BUFFER_BIT);
        Matrix.perspectiveM(vmProj, 0, 58, width / (float) height, 0.02f, 10f);
        Matrix.setIdentityM(vmView, 0);
        Matrix.multiplyMM(vp, 0, vmProj, 0, vmView, 0);
        GLES20.glUniform3f(sh.uCam, 0, 0, 0);
        GLES20.glUniform1f(sh.uFogDensity, 0f);

        float hs = (float) Math.sqrt(p.moveX * p.moveX + p.moveZ * p.moveZ);
        float bob = (float) Math.sin(p.walkPhase * 2.2f) * 0.012f * Math.min(1, hs / 4);
        float bobY = (float) Math.abs(Math.cos(p.walkPhase * 2.2f)) * 0.01f * Math.min(1, hs / 4);
        float since = m.time - p.lastFired;
        float kick = since < 0.08f ? (0.08f - since) * 0.9f : 0;
        float drop = 0;
        if (p.reloading > 0) {
            float total = p.current.reload, done = total - p.reloading;
            float e = Math.min(1, Math.min(done, p.reloading) / 0.35f);
            drop = e * 0.18f;
        }
        Weapon w = p.current;
        Matrix.setIdentityM(base, 0);
        Matrix.translateM(base, 0, 0.2f + bob, -0.21f + bobY - drop, -0.42f + kick);
        Matrix.rotateM(base, 0, -drop * 120 + kick * 60, 1, 0, 0);
        Matrix.rotateM(base, 0, 4, 0, 1, 0);

        float skinR = 0.86f, skinG = 0.68f, skinB = 0.55f;
        boolean tSide = p.team == Player.T;
        float slR = tSide ? 0.58f : 0.22f, slG = tSide ? 0.47f : 0.3f, slB = tSide ? 0.3f : 0.45f;
        switch (w) {
            case KNIFE: {
                float slash = since < 0.3f ? (float) Math.sin(since / 0.3f * Math.PI) : 0;
                Matrix.rotateM(base, 0, -slash * 40, 0, 1, 0);
                part(base, 0, -0.02f, 0.05f, 0, 0.05f, 0.06f, 0.14f, 0.15f, 0.12f, 0.1f, false);
                part(base, 0, 0.0f, -0.12f, 0, 0.012f, 0.05f, 0.22f, 0.78f, 0.8f, 0.82f, false);
                part(base, 0, -0.04f, 0.12f, 0, 0.08f, 0.08f, 0.14f, skinR, skinG, skinB, false);
                part(base, 0, -0.05f, 0.3f, 0, 0.09f, 0.09f, 0.25f, slR, slG, slB, false);
                break;
            }
            case HE: {
                part(base, 0, 0, -0.05f, 0, 0.08f, 0.1f, 0.08f, 0.22f, 0.32f, 0.18f, false);
                part(base, 0, -0.03f, 0.08f, 0, 0.09f, 0.08f, 0.14f, skinR, skinG, skinB, false);
                part(base, 0, -0.04f, 0.26f, 0, 0.1f, 0.1f, 0.25f, slR, slG, slB, false);
                break;
            }
            default: {
                boolean pistol = w.slot == 2;
                float len = w == Weapon.SNIPER ? 0.62f : pistol ? 0.2f : 0.5f;
                float br = w == Weapon.AK ? 0.45f : 0.13f, bg = w == Weapon.AK ? 0.29f : 0.13f, bb = w == Weapon.AK ? 0.15f : 0.14f;
                if (w == Weapon.DEAGLE) { br = 0.55f; bg = 0.55f; bb = 0.57f; }
                // body and barrel
                part(base, 0, 0, -len / 2 + 0.06f, 0, 0.05f, 0.07f, len, br, bg, bb, false);
                part(base, 0, 0.012f, -len - 0.02f, 0, 0.025f, 0.025f, pistol ? 0.05f : 0.2f, 0.08f, 0.08f, 0.09f, false);
                if (!pistol) {
                    part(base, 0, -0.07f, -0.12f, 0, 0.035f, 0.11f, 0.06f, 0.1f, 0.1f, 0.11f, false);   // magazine
                    part(base, 0, -0.01f, 0.14f, 0, 0.045f, 0.08f, 0.18f, br * 0.9f, bg * 0.9f, bb * 0.9f, false); // stock
                }
                if (w == Weapon.SNIPER) part(base, 0, 0.065f, -0.2f, 0, 0.045f, 0.045f, 0.22f, 0.05f, 0.05f, 0.06f, false);
                part(base, 0, -0.06f, pistol ? 0.03f : 0.02f, 0, 0.05f, 0.1f, 0.06f, skinR, skinG, skinB, false);  // hand
                part(base, 0, -0.08f, 0.2f, 0, 0.08f, 0.08f, 0.25f, slR, slG, slB, false);                         // sleeve
                if (!pistol) part(base, -0.06f, -0.05f, -0.28f, 0, 0.06f, 0.06f, 0.1f, skinR, skinG, skinB, false);
                if (since < 0.05f) {
                    part(base, 0, 0.012f, -len - 0.16f, 0, 0.09f, 0.09f, 0.09f, 1f, 0.85f, 0.35f, true);
                }
            }
        }
    }

    // ------------------------------------------------------------------ map mesh

    private static float hash(int x, int z) {
        int h = x * 374761393 + z * 668265263;
        h = (h ^ (h >>> 13)) * 1274126177;
        return ((h ^ (h >>> 16)) & 0xffff) / 65535f;
    }

    private static Mesh buildMap(GameMap map) {
        Mesh mesh = new Mesh();
        float W = GameMap.WALL;
        for (int z = 0; z < map.h; z++) {
            for (int x = 0; x < map.w; x++) {
                float hgt = map.heightAt(x, z);
                float v = 0.9f + 0.14f * hash(x, z);
                int i = z * map.w + x;
                if (hgt >= W) {
                    int faces = 0;
                    if (map.heightAt(x, z - 1) < hgt) faces |= Mesh.NORTH;
                    if (map.heightAt(x, z + 1) < hgt) faces |= Mesh.SOUTH;
                    if (map.heightAt(x - 1, z) < hgt) faces |= Mesh.WEST;
                    if (map.heightAt(x + 1, z) < hgt) faces |= Mesh.EAST;
                    boolean pillar = hgt >= 5.5f;
                    if (faces != 0) {
                        // Sandstone blocks in courses: a darker base, banded layers, a lighter cap.
                        float r = pillar ? 0.86f : 0.82f, g = pillar ? 0.78f : 0.7f, b = pillar ? 0.64f : 0.5f;
                        mesh.box(x, 0, z, x + 1, 0.6f, z + 1, r * 0.72f * v, g * 0.72f * v, b * 0.72f * v, faces, 0.7f);
                        for (float y = 0.6f; y < hgt - 0.3f; y += 0.8f) {
                            float c = (((int) (y / 0.8f) + x + z) & 1) == 0 ? 1f : 0.93f;
                            float top = Math.min(hgt - 0.3f, y + 0.8f);
                            mesh.box(x, y, z, x + 1, top, z + 1, r * v * c, g * v * c, b * v * c, faces, 0.9f);
                        }
                        mesh.box(x - 0.02f, hgt - 0.3f, z - 0.02f, x + 1.02f, hgt, z + 1.02f,
                                r * 1.08f * v, g * 1.08f * v, b * 1.06f * v, faces, 0.85f);
                    }
                    mesh.box(x, 0, z, x + 1, hgt, z + 1, 0.7f * v, 0.6f * v, 0.44f * v, Mesh.TOP, 1);
                    continue;
                }
                int site = map.site[i];
                int obs = map.obstacle[i];
                if (hgt > 0) {
                    int faces = Mesh.TOP;
                    if (map.heightAt(x, z - 1) < hgt) faces |= Mesh.NORTH;
                    if (map.heightAt(x, z + 1) < hgt) faces |= Mesh.SOUTH;
                    if (map.heightAt(x - 1, z) < hgt) faces |= Mesh.WEST;
                    if (map.heightAt(x + 1, z) < hgt) faces |= Mesh.EAST;
                    if (obs == 1) {
                        float cr = 0.56f * v, cg = 0.38f * v, cb = 0.2f * v;
                        mesh.box(x + 0.02f, 0, z + 0.02f, x + 0.98f, hgt, z + 0.98f, cr, cg, cb, faces & ~Mesh.TOP, 0.7f);
                        mesh.box(x + 0.02f, 0, z + 0.02f, x + 0.98f, hgt, z + 0.98f, cr * 1.15f, cg * 1.15f, cb * 1.15f, Mesh.TOP, 1);
                        for (float yy = 0.48f; yy < hgt; yy += 1f) {
                            mesh.box(x + 0.01f, yy, z + 0.01f, x + 0.99f, yy + 0.05f, z + 0.99f, cr * 0.6f, cg * 0.6f, cb * 0.6f,
                                    faces & ~Mesh.TOP, 1);
                        }
                    } else if (obs == 2) {
                        // Broken low stone wall
                        float top = hgt - 0.12f * hash(x + 7, z + 3);
                        mesh.box(x, 0, z, x + 1, top, z + 1, 0.74f * v, 0.64f * v, 0.48f * v, faces, 0.72f);
                    } else {
                        // Platform or step: worn stone slabs
                        float c = ((x + z) & 1) == 0 ? 1f : 0.95f;
                        mesh.box(x, 0, z, x + 1, hgt, z + 1, 0.8f * v * c, 0.73f * v * c, 0.6f * v * c, faces, 0.75f);
                    }
                    continue;
                }
                float fr = 0.8f * v, fg = 0.68f * v, fb = 0.47f * v;
                if (site != 0) {
                    // Stone paving on the bomb sites
                    boolean tile = ((x / 2 + z / 2) & 1) == 0;
                    float c = tile ? 0.96f : 1.04f;
                    fr = 0.76f * v * c; fg = 0.69f * v * c; fb = 0.56f * v * c;
                }
                mesh.box(x, -0.1f, z, x + 1, 0, z + 1, fr, fg, fb, Mesh.TOP, 1);
                if (site != 0 && x % 5 == 0 && z % 5 == 0) {
                    mesh.box(x + 0.25f, 0.001f, z + 0.25f, x + 0.75f, 0.004f, z + 0.75f, 0.72f, 0.22f, 0.14f, Mesh.TOP, 1);
                }
            }
        }
        return mesh;
    }
}

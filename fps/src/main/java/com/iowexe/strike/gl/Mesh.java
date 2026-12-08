package com.iowexe.strike.gl;

import android.opengl.GLES20;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/** Interleaved position, normal, colour; built on the CPU then uploaded to a VBO. */
public final class Mesh {
    public static final int STRIDE = 9;

    private float[] data = new float[STRIDE * 256];
    private int floats;
    private int vbo;
    private int count;

    public int vertexCount() { return count; }

    private void vertex(float x, float y, float z, float nx, float ny, float nz, float r, float g, float b) {
        if (floats + STRIDE > data.length) {
            float[] d = new float[data.length * 2];
            System.arraycopy(data, 0, d, 0, floats);
            data = d;
        }
        data[floats++] = x; data[floats++] = y; data[floats++] = z;
        data[floats++] = nx; data[floats++] = ny; data[floats++] = nz;
        data[floats++] = r; data[floats++] = g; data[floats++] = b;
    }

    /** Quad from four corners in counter-clockwise order, with per-corner brightness for a gradient. */
    public void quad(float[] a, float[] b, float[] c, float[] d, float nx, float ny, float nz,
                     float r, float g, float bl, float shadeA, float shadeB, float shadeC, float shadeD) {
        vertex(a[0], a[1], a[2], nx, ny, nz, r * shadeA, g * shadeA, bl * shadeA);
        vertex(b[0], b[1], b[2], nx, ny, nz, r * shadeB, g * shadeB, bl * shadeB);
        vertex(c[0], c[1], c[2], nx, ny, nz, r * shadeC, g * shadeC, bl * shadeC);
        vertex(a[0], a[1], a[2], nx, ny, nz, r * shadeA, g * shadeA, bl * shadeA);
        vertex(c[0], c[1], c[2], nx, ny, nz, r * shadeC, g * shadeC, bl * shadeC);
        vertex(d[0], d[1], d[2], nx, ny, nz, r * shadeD, g * shadeD, bl * shadeD);
    }

    public static final int TOP = 1, BOTTOM = 2, NORTH = 4, SOUTH = 8, WEST = 16, EAST = 32, ALL = 63;

    /** Axis-aligned box. faces is a mask of which sides to emit. bottomShade darkens the lower edges. */
    public void box(float x0, float y0, float z0, float x1, float y1, float z1, float r, float g, float b,
                    int faces, float bottomShade) {
        float s = bottomShade;
        if ((faces & TOP) != 0)
            quad(new float[]{x0, y1, z1}, new float[]{x1, y1, z1}, new float[]{x1, y1, z0}, new float[]{x0, y1, z0},
                    0, 1, 0, r, g, b, 1, 1, 1, 1);
        if ((faces & BOTTOM) != 0)
            quad(new float[]{x0, y0, z0}, new float[]{x1, y0, z0}, new float[]{x1, y0, z1}, new float[]{x0, y0, z1},
                    0, -1, 0, r, g, b, s, s, s, s);
        if ((faces & NORTH) != 0)   // -z face
            quad(new float[]{x1, y0, z0}, new float[]{x0, y0, z0}, new float[]{x0, y1, z0}, new float[]{x1, y1, z0},
                    0, 0, -1, r, g, b, s, s, 1, 1);
        if ((faces & SOUTH) != 0)   // +z face
            quad(new float[]{x0, y0, z1}, new float[]{x1, y0, z1}, new float[]{x1, y1, z1}, new float[]{x0, y1, z1},
                    0, 0, 1, r, g, b, s, s, 1, 1);
        if ((faces & WEST) != 0)    // -x face
            quad(new float[]{x0, y0, z0}, new float[]{x0, y0, z1}, new float[]{x0, y1, z1}, new float[]{x0, y1, z0},
                    -1, 0, 0, r, g, b, s, s, 1, 1);
        if ((faces & EAST) != 0)    // +x face
            quad(new float[]{x1, y0, z1}, new float[]{x1, y0, z0}, new float[]{x1, y1, z0}, new float[]{x1, y1, z1},
                    1, 0, 0, r, g, b, s, s, 1, 1);
    }

    /** Uploads to the GPU. Call on the GL thread. */
    public void upload() {
        count = floats / STRIDE;
        FloatBuffer fb = ByteBuffer.allocateDirect(floats * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        fb.put(data, 0, floats).position(0);
        int[] ids = new int[1];
        GLES20.glGenBuffers(1, ids, 0);
        vbo = ids[0];
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo);
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, floats * 4, fb, GLES20.GL_STATIC_DRAW);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
        data = null;
    }

    public void draw(Shader sh) {
        draw(sh, GLES20.GL_TRIANGLES);
    }

    public void draw(Shader sh, int mode) {
        if (count == 0) return;
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo);
        GLES20.glEnableVertexAttribArray(sh.aPos);
        GLES20.glVertexAttribPointer(sh.aPos, 3, GLES20.GL_FLOAT, false, STRIDE * 4, 0);
        GLES20.glEnableVertexAttribArray(sh.aNor);
        GLES20.glVertexAttribPointer(sh.aNor, 3, GLES20.GL_FLOAT, false, STRIDE * 4, 12);
        GLES20.glEnableVertexAttribArray(sh.aCol);
        GLES20.glVertexAttribPointer(sh.aCol, 3, GLES20.GL_FLOAT, false, STRIDE * 4, 24);
        GLES20.glDrawArrays(mode, 0, count);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
    }
}

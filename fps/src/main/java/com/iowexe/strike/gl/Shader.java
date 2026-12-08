package com.iowexe.strike.gl;

import android.opengl.GLES20;
import android.util.Log;

/** Flat-coloured, directionally lit, fogged geometry. */
public final class Shader {
    private static final String VS =
            "uniform mat4 uMVP;\n" +
            "uniform mat4 uModel;\n" +
            "uniform vec3 uTint;\n" +
            "uniform vec3 uLight;\n" +
            "uniform vec3 uCam;\n" +
            "uniform float uFogDensity;\n" +
            "uniform float uUnlit;\n" +
            "attribute vec3 aPos;\n" +
            "attribute vec3 aNor;\n" +
            "attribute vec3 aCol;\n" +
            "varying vec3 vCol;\n" +
            "varying float vFog;\n" +
            "void main() {\n" +
            "  vec4 wp = uModel * vec4(aPos, 1.0);\n" +
            "  gl_Position = uMVP * vec4(aPos, 1.0);\n" +
            "  vec3 n = normalize((uModel * vec4(aNor, 0.0)).xyz);\n" +
            "  float d = max(dot(n, -uLight), 0.0);\n" +
            "  float sky = 0.5 + 0.5 * n.y;\n" +
            "  float light = 0.38 + 0.17 * sky + 0.62 * d;\n" +
            "  vCol = aCol * uTint * mix(light, 1.0, uUnlit);\n" +
            "  float dist = length(wp.xyz - uCam);\n" +
            "  vFog = clamp(1.0 - exp(-uFogDensity * dist), 0.0, 1.0);\n" +
            "}\n";

    private static final String FS =
            "precision mediump float;\n" +
            "uniform vec3 uFog;\n" +
            "varying vec3 vCol;\n" +
            "varying float vFog;\n" +
            "void main() {\n" +
            "  gl_FragColor = vec4(mix(vCol, uFog, vFog), 1.0);\n" +
            "}\n";

    public final int program;
    public final int aPos, aNor, aCol;
    public final int uMVP, uModel, uTint, uLight, uCam, uFog, uFogDensity, uUnlit;

    public Shader() {
        int vs = compile(GLES20.GL_VERTEX_SHADER, VS);
        int fs = compile(GLES20.GL_FRAGMENT_SHADER, FS);
        program = GLES20.glCreateProgram();
        GLES20.glAttachShader(program, vs);
        GLES20.glAttachShader(program, fs);
        GLES20.glLinkProgram(program);
        int[] ok = new int[1];
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) Log.e("Strike", "link: " + GLES20.glGetProgramInfoLog(program));
        aPos = GLES20.glGetAttribLocation(program, "aPos");
        aNor = GLES20.glGetAttribLocation(program, "aNor");
        aCol = GLES20.glGetAttribLocation(program, "aCol");
        uMVP = GLES20.glGetUniformLocation(program, "uMVP");
        uModel = GLES20.glGetUniformLocation(program, "uModel");
        uTint = GLES20.glGetUniformLocation(program, "uTint");
        uLight = GLES20.glGetUniformLocation(program, "uLight");
        uCam = GLES20.glGetUniformLocation(program, "uCam");
        uFog = GLES20.glGetUniformLocation(program, "uFog");
        uFogDensity = GLES20.glGetUniformLocation(program, "uFogDensity");
        uUnlit = GLES20.glGetUniformLocation(program, "uUnlit");
    }

    private static int compile(int type, String src) {
        int s = GLES20.glCreateShader(type);
        GLES20.glShaderSource(s, src);
        GLES20.glCompileShader(s);
        int[] ok = new int[1];
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) Log.e("Strike", "shader: " + GLES20.glGetShaderInfoLog(s));
        return s;
    }
}

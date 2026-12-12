package com.iowexe.yixin;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.SoundPool;

import com.iowexe.yixin.game.World;

import java.util.Random;

/** Table sounds: loudness and pitch follow how hard things collide. */
final class Sfx implements World.Sounds {
    private final SoundPool pool;
    private final int[] ball = new int[3];
    private final int cue, cushion, pocket;
    private final long[] lastAt = new long[3];
    private final float[] lastVol = new float[3];
    private final Random rnd = new Random();
    private int ballNext;
    boolean muted;
    float volume = 0.8f;

    Sfx(Context ctx) {
        AudioAttributes attrs = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build();
        pool = new SoundPool.Builder().setMaxStreams(10).setAudioAttributes(attrs).build();
        for (int i = 0; i < 3; i++) ball[i] = load(ctx, "ball_hit_" + i);
        cue = load(ctx, "cue_hit");
        cushion = load(ctx, "cushion");
        pocket = load(ctx, "pocket");
    }

    private int load(Context ctx, String name) {
        int id = ctx.getResources().getIdentifier(name, "raw", ctx.getPackageName());
        return id == 0 ? 0 : pool.load(ctx, id, 1);
    }

    /** The cue tip striking the cue ball; power 0..1. */
    void cue(double power) {
        play(cue, (float) (0.25 + 0.75 * Math.max(0, Math.min(1, power))), 1f);
    }

    @Override
    public void hit(int kind, double speed) {
        float vol;
        int id;
        switch (kind) {
            case BALL:
                if (speed < 20) return;
                vol = curve(speed / 2600);
                id = ball[ballNext];
                ballNext = (ballNext + 1) % 3;
                break;
            case CUSHION:
                if (speed < 30) return;
                vol = curve(speed / 2200) * 0.9f;
                id = cushion;
                break;
            default:
                vol = Math.max(0.4f, curve(speed / 1500));
                id = pocket;
                break;
        }
        // A cluster of contacts in the same instant (a rack breaking, a ball resting
        // against a cushion) should not stack into a roar: keep only the loudest.
        long now = System.nanoTime();
        if (now - lastAt[kind] < 30_000_000L && vol <= lastVol[kind] * 1.2f) return;
        lastAt[kind] = now;
        lastVol[kind] = vol;
        // Harder hits sound slightly brighter.
        float rate = 0.95f + 0.08f * vol + (rnd.nextFloat() - 0.5f) * 0.05f;
        play(id, vol, rate);
    }

    private static float curve(double x) {
        x = Math.max(0, Math.min(1, x));
        return (float) Math.sqrt(x);
    }

    private void play(int id, float vol, float rate) {
        vol *= volume;
        if (muted || id == 0 || vol <= 0.02f) return;
        pool.play(id, vol, vol, 1, 0, rate);
    }

    void release() {
        pool.release();
    }
}

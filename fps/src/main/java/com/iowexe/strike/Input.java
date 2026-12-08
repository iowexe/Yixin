package com.iowexe.strike;

/** Touch controls written by the HUD (UI thread) and read by the renderer (GL thread). */
public final class Input {
    public volatile float moveX, moveY;     // joystick, -1..1, y = forward
    public volatile boolean fire, use, crouch;
    private float lookX, lookY;
    private boolean jump;
    public volatile int spectate;

    public synchronized void look(float dx, float dy) {
        lookX += dx;
        lookY += dy;
    }

    public synchronized float[] consumeLook() {
        float[] r = {lookX, lookY};
        lookX = lookY = 0;
        return r;
    }

    public synchronized void jump() {
        jump = true;
    }

    public synchronized boolean consumeJump() {
        boolean j = jump;
        jump = false;
        return j;
    }

    public void reset() {
        moveX = moveY = 0;
        fire = use = crouch = false;
        consumeLook();
        consumeJump();
    }
}

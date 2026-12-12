// Pool physics for the admin replay viewer: a line-by-line port of the app's World.java, so a
// recorded shot (angle, power, spin) played from the recorded table reproduces what happened.
// replayLib is served to the browser as text via toString(), so keep it self-contained.
export function replayLib() {
  const N = 16, DT = 1 / 120, MAX_SPEED = 5200;
  const FRICTION_A = 180, FRICTION_K = 0.45, SLIDE_A = 2000, STOP_SPEED = 6;
  const BALL_E = 0.95, RAIL_E = 0.78, RAIL_TANGENT = 0.96, ENGLISH = 0.4;
  const W = 2540, H = 1270, R = 38;
  const POCKETS = [[0, 0], [W / 2, -30], [W, 0], [0, H], [W / 2, H + 30], [W, H]];
  const POCKET_R = [90, 80, 90, 90, 80, 90];

  function World() {
    this.x = new Float64Array(N); this.y = new Float64Array(N);
    this.vx = new Float64Array(N); this.vy = new Float64Array(N);
    this.on = new Array(N).fill(false);
    this.wx = 0; this.wy = 0; this.english = 0;
    this.pocketed = [];
  }
  World.prototype.load = function (balls) {
    for (let i = 0; i < N; i++) {
      this.on[i] = balls[i * 3] > 0.5; this.x[i] = balls[i * 3 + 1]; this.y[i] = balls[i * 3 + 2];
      this.vx[i] = this.vy[i] = 0;
    }
    this.wx = this.wy = this.english = 0;
  };
  World.prototype.moving = function () {
    for (let i = 0; i < N; i++) if (this.on[i] && (this.vx[i] !== 0 || this.vy[i] !== 0)) return true;
    return this.on[0] && (this.wx !== 0 || this.wy !== 0);
  };
  World.prototype.shoot = function (angle, power, spinX, spinY) {
    this.pocketed = [];
    const v = Math.max(0, Math.min(1.2, power)) * MAX_SPEED;   // up to the strongest cue
    this.vx[0] = Math.cos(angle) * v; this.vy[0] = Math.sin(angle) * v;
    const f = spinY >= 0 ? 1 + 1.4 * spinY : 1 + 2.8 * spinY;
    this.wx = this.vx[0] * f; this.wy = this.vy[0] * f;
    this.english = Math.max(-1, Math.min(1, spinX));
  };
  World.prototype.step = function () {
    let maxV = 0;
    for (let i = 0; i < N; i++) { if (!this.on[i]) continue; const s = Math.abs(this.vx[i]) + Math.abs(this.vy[i]); if (s > maxV) maxV = s; }
    if (this.on[0]) maxV = Math.max(maxV, Math.abs(this.wx) + Math.abs(this.wy));
    if (maxV === 0) return;
    const sub = Math.max(1, Math.ceil(maxV * DT / (R * 0.4)));
    const h = DT / sub;
    for (let k = 0; k < sub; k++) this.subStep(h);
  };
  World.prototype.subStep = function (h) {
    const { x, y, vx, vy, on } = this;
    for (let i = 0; i < N; i++) { if (!on[i]) continue; x[i] += vx[i] * h; y[i] += vy[i] * h; }
    for (let i = 0; i < N; i++) {
      if (!on[i]) continue;
      for (let p = 0; p < 6; p++) {
        const dx = x[i] - POCKETS[p][0], dy = y[i] - POCKETS[p][1];
        if (dx * dx + dy * dy < POCKET_R[p] * POCKET_R[p]) {
          on[i] = false; vx[i] = 0; vy[i] = 0;
          if (i === 0) { this.wx = this.wy = 0; this.english = 0; }
          this.pocketed.push(i);
          break;
        }
      }
    }
    const minD2 = 4 * R * R;
    for (let i = 0; i < N; i++) {
      if (!on[i]) continue;
      for (let j = i + 1; j < N; j++) {
        if (!on[j]) continue;
        const dx = x[j] - x[i], dy = y[j] - y[i], d2 = dx * dx + dy * dy;
        if (d2 >= minD2 || d2 < 1e-9) continue;
        const d = Math.sqrt(d2), nx = dx / d, ny = dy / d, push = (2 * R - d) / 2;
        x[i] -= nx * push; y[i] -= ny * push; x[j] += nx * push; y[j] += ny * push;
        const vrel = (vx[i] - vx[j]) * nx + (vy[i] - vy[j]) * ny;
        if (vrel > 0) {
          const imp = vrel * (1 + BALL_E) / 2;
          vx[i] -= imp * nx; vy[i] -= imp * ny; vx[j] += imp * nx; vy[j] += imp * ny;
        }
      }
    }
    for (let i = 0; i < N; i++) {
      if (!on[i]) continue;
      this.cushions(i);
      if (i === 0) this.cueFriction(h); else this.rollFriction(i, h);
    }
    this.english *= 1 - 0.3 * h;
  };
  World.prototype.cushions = function (i) {
    const cue = i === 0, x = this.x, y = this.y;
    if (x[i] < R) { x[i] = R; if (this.vx[i] < 0) this.bounce(i, true, cue); }
    else if (x[i] > W - R) { x[i] = W - R; if (this.vx[i] > 0) this.bounce(i, true, cue); }
    if (y[i] < R) { y[i] = R; if (this.vy[i] < 0) this.bounce(i, false, cue); }
    else if (y[i] > H - R) { y[i] = H - R; if (this.vy[i] > 0) this.bounce(i, false, cue); }
  };
  World.prototype.bounce = function (i, vertical, cue) {
    const vx = this.vx, vy = this.vy;
    const s = Math.sqrt(vx[i] * vx[i] + vy[i] * vy[i]);
    const rightX = s > 0 ? -vy[i] / s : 0, rightY = s > 0 ? vx[i] / s : 0;
    if (vertical) {
      const vn = Math.abs(vx[i]);
      vx[i] = -vx[i] * RAIL_E; vy[i] *= RAIL_TANGENT;
      if (cue) {
        this.wx = -this.wx * RAIL_E; this.wy *= RAIL_TANGENT;
        const kick = this.english * ENGLISH * vn * Math.sign(rightY);
        vy[i] += kick; this.wy += kick; this.english *= 0.4;
      }
    } else {
      const vn = Math.abs(vy[i]);
      vy[i] = -vy[i] * RAIL_E; vx[i] *= RAIL_TANGENT;
      if (cue) {
        this.wy = -this.wy * RAIL_E; this.wx *= RAIL_TANGENT;
        const kick = this.english * ENGLISH * vn * Math.sign(rightX);
        vx[i] += kick; this.wx += kick; this.english *= 0.4;
      }
    }
  };
  World.prototype.rollFriction = function (i, h) {
    const vx = this.vx, vy = this.vy;
    const s = Math.sqrt(vx[i] * vx[i] + vy[i] * vy[i]);
    if (s === 0) return;
    const ns = s - (FRICTION_A + FRICTION_K * s) * h;
    if (ns < STOP_SPEED) { vx[i] = 0; vy[i] = 0; }
    else { vx[i] *= ns / s; vy[i] *= ns / s; }
  };
  World.prototype.cueFriction = function (h) {
    const vx = this.vx, vy = this.vy;
    let sx = vx[0] - this.wx, sy = vy[0] - this.wy;
    const slide = Math.sqrt(sx * sx + sy * sy);
    if (slide > 0) {
      const dv = SLIDE_A * h;
      if (3.5 * dv >= slide) {
        const nx = (vx[0] + 0.4 * this.wx) / 1.4, ny = (vy[0] + 0.4 * this.wy) / 1.4;
        vx[0] = this.wx = nx; vy[0] = this.wy = ny;
      } else {
        sx /= slide; sy /= slide;
        vx[0] -= dv * sx; vy[0] -= dv * sy;
        this.wx += 2.5 * dv * sx; this.wy += 2.5 * dv * sy;
        return;
      }
    }
    this.rollFriction(0, h);
    this.wx = vx[0]; this.wy = vy[0];
  };
  return { World, N, W, H, R, POCKETS, DT };
}

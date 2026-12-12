// Yixin pool server: the only place that changes ranking scores, stats and moderation state.
// Runs on Cloudflare Workers. Data lives in the Firebase Realtime Database; this Worker writes
// to it with the database secret, which the database rules give to nobody else.

export const PROJECT = "ball-91e2a";
export const DB = "https://ball-91e2a-default-rtdb.asia-southeast1.firebasedatabase.app";

export const TIERS = ["铜", "银", "金", "白金", "钻石", "冠军"];
const QUEUE_STALE_MS = 15000;
const REPORT_WINDOW_MS = 7 * 24 * 3600 * 1000;
const AUTO_LIMIT = 3;            // distinct reporters before an automatic action
const MUTE_MS = 24 * 3600 * 1000;

// ------------------------------------------------------------------ test bots
// TEST ONLY, remove before launch: bot accounts that join the matchmaking pool when no real
// player is found. The human's phone plays the bot's shots with the built-in AI. Turned on and
// off, created and deleted from the /admin page (meta/bots, bots/{uid}).
const BOT_NAMES = ["小林", "Kevin", "阿杰", "星河", "Mika", "老王", "Leo", "柠檬茶", "阿宏", "Nova",
  "子轩", "Ryan", "小雨", "大熊", "Yuki", "阿伟", "Luna", "风之子", "Max", "小鱼"];
const BOT_RATINGS = [20, 60, 110, 150, 210, 250, 310, 350, 420, 470, 510, 540];
export const botLevel = (r) => Math.min(5, Math.floor((r || 0) / 100) + 1);   // AI 1..5 by tier

// ------------------------------------------------------------------ helpers

const json = (obj, status = 200) => new Response(JSON.stringify(obj), {
  status, headers: { "content-type": "application/json; charset=utf-8", "access-control-allow-origin": "*" },
});

class HttpError extends Error {
  constructor(status, msg) { super(msg); this.status = status; }
}

export function makeDb(env, fetchImpl = fetch) {
  const url = (path, query = "") => `${DB}/${path}.json?auth=${encodeURIComponent(env.FIREBASE_DB_SECRET)}${query}`;
  const call = async (method, path, body, headers = {}, query = "") => {
    const r = await fetchImpl(url(path, query), {
      method, headers, body: body === undefined ? undefined : JSON.stringify(body),
    });
    const text = await r.text();
    if (r.status === 412) return { conflict: true };
    if (r.status >= 400) throw new HttpError(502, `db ${method} ${path}: ${r.status} ${text}`);
    return { value: text ? JSON.parse(text) : null, etag: r.headers.get("ETag") };
  };
  return {
    get: async (path, query = "") => (await call("GET", path, undefined, {}, query)).value,
    getTagged: async (path) => call("GET", path, undefined, { "X-Firebase-ETag": "true" }),
    put: async (path, v) => { await call("PUT", path, v); },
    putIf: async (path, v, etag) => !(await call("PUT", path, v, { "if-match": etag })).conflict,
    patch: async (path, v) => { await call("PATCH", path, v); },
    del: async (path) => { await call("DELETE", path); },
  };
}

// ------------------------------------------------------------------ Firebase ID tokens

let jwkCache = null, jwkExpires = 0;

function b64urlToBytes(s) {
  s = s.replace(/-/g, "+").replace(/_/g, "/");
  while (s.length % 4) s += "=";
  const bin = atob(s);
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}

async function verifyToken(token, env, fetchImpl = fetch) {
  if (env.TEST_MODE && token.startsWith("test:")) return token.slice(5);
  const parts = token.split(".");
  if (parts.length !== 3) throw new HttpError(401, "bad token");
  const header = JSON.parse(new TextDecoder().decode(b64urlToBytes(parts[0])));
  const payload = JSON.parse(new TextDecoder().decode(b64urlToBytes(parts[1])));
  const now = Math.floor(Date.now() / 1000);
  if (payload.aud !== PROJECT || payload.iss !== `https://securetoken.google.com/${PROJECT}`) throw new HttpError(401, "wrong project");
  if (!(payload.exp > now - 30) || !payload.sub) throw new HttpError(401, "token expired");
  if (!jwkCache || Date.now() > jwkExpires) {
    const r = await fetchImpl("https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com");
    jwkCache = (await r.json()).keys;
    jwkExpires = Date.now() + 3600 * 1000;
  }
  const jwk = jwkCache.find((k) => k.kid === header.kid);
  if (!jwk) throw new HttpError(401, "unknown key");
  const key = await crypto.subtle.importKey("jwk", jwk, { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["verify"]);
  const ok = await crypto.subtle.verify("RSASSA-PKCS1-v1_5", key, b64urlToBytes(parts[2]),
    new TextEncoder().encode(parts[0] + "." + parts[1]));
  if (!ok) throw new HttpError(401, "bad signature");
  return payload.sub;
}

// ------------------------------------------------------------------ levels and ranks

/** XP needed to go from level n to n+1. */
const xpFor = (n) => 100 + 25 * (n - 1);

export function levelOf(xp) {
  let lv = 1;
  while (xp >= xpFor(lv)) { xp -= xpFor(lv); lv++; }
  return lv;
}

/** Score 0-99 copper, 100-199 silver, ... 400-499 diamond, 500+ champion range. */
export function tierOf(r) {
  const t = Math.min(5, Math.floor(r / 100));
  return { tier: TIERS[t], points: t < 5 ? r - t * 100 : r - 500 };
}

const clamp = (v, lo, hi) => Math.max(lo, Math.min(hi, v));

/**
 * Points for a finished ranked game from the agreed statistics.
 * stats[i] = {pots, bank, combo, fouls, left} for each seat; left = own-group balls still on the table.
 */
export function rankDelta(winner, stats, ratings, reason) {
  const W = winner, L = 1 - winner;
  if (reason === "left" || reason === "dc") return { gain: 12, loss: 20 };
  const sw = stats[W], sl = stats[L];
  // Winner: a dominant win (loser still has many balls), bank shots and combos earn more; fouls cost.
  const perfW = 3 * sl.left + 2 * sw.bank + 2 * sw.combo - 2 * sw.fouls + (sw.fouls === 0 ? 3 : 0);
  let gain = clamp(12 + perfW, 8, 32);
  // Loser: a close game and good shots soften the loss.
  const perfL = 2 * (7 - sl.left) + 2 * sl.bank + sl.combo - 2 * sl.fouls;
  let loss = clamp(16 - Math.round(perfL / 2), 5, 20);
  // Beating a much higher-rated player is worth more, and losing to one costs less.
  const diff = clamp((ratings[L] - ratings[W]) / 300, -0.5, 0.5);
  gain = Math.round(gain * (1 + diff));
  loss = Math.round(loss * (1 - diff));
  return { gain: Math.max(4, gain), loss: Math.max(3, loss) };
}

// ------------------------------------------------------------------ handlers

function cleanName(s) {
  if (typeof s !== "string") return null;
  s = s.replace(/[\u0000-\u001f\u007f]/g, "").trim();
  const len = [...s].length;
  if (len < 2 || len > 12) return null;
  return s;
}

// ------------------------------------------------------------------ unique names
// names/{key} -> uid. Names from before this index existed are found through ranks/{uid}/n.
export const nameKey = (n) => encodeURIComponent(String(n).trim().toLowerCase()).replace(/\./g, "%2E");

async function claimName(db, uid, name, oldName) {
  const k = nameKey(name);
  if (/^玩家\d+$/.test(name)) throw new HttpError(409, "这个名字保留给系统使用，换一个吧");
  const t = await db.getTagged(`names/${k}`);
  if (t.value && t.value !== uid) throw new HttpError(409, "这个名字已经有人用了，换一个吧");
  if (!t.value) {
    const ranks = (await db.get("ranks")) || {};
    for (const [u, r] of Object.entries(ranks)) {
      if (u !== uid && r && r.n && nameKey(r.n) === k) throw new HttpError(409, "这个名字已经有人用了，换一个吧");
    }
    if (!(await db.putIf(`names/${k}`, uid, t.etag))) throw new HttpError(409, "这个名字已经有人用了，换一个吧");
  }
  if (oldName && nameKey(oldName) !== k && (await db.get(`names/${nameKey(oldName)}`)) === uid) {
    await db.del(`names/${nameKey(oldName)}`);
  }
}

/** Frees a name for others when its owner loses it (rename by reports or by an admin). */
async function releaseName(db, uid, name) {
  if (name && (await db.get(`names/${nameKey(name)}`)) === uid) await db.del(`names/${nameKey(name)}`);
}

async function register(db, uid, body, now) {
  const name = cleanName(body.name);
  if (!name) throw new HttpError(400, "名字需要 2 到 12 个字");
  const pub = await db.get(`users/${uid}/public`);
  if (pub && pub.name === name) return pub;
  await claimName(db, uid, name, pub && pub.name);
  if (pub) {
    await db.patch(`users/${uid}/public`, { name });
    await db.patch(`ranks/${uid}`, { n: name });
    return { ...pub, name };
  }
  let code = null;
  for (let i = 0; i < 10 && code === null; i++) {
    const t = await db.getTagged("meta/nextCode");
    const next = (t.value || 100000) + 1;
    if (await db.putIf("meta/nextCode", next, t.etag)) code = String(next);
  }
  if (code === null) throw new HttpError(503, "busy, try again");
  const profile = { name, code, xp: 0, level: 1, r: 0, games: 0, wins: 0, rg: 0, rw: 0, cg: 0, cw: 0, created: now };
  await db.put(`codes/${code}`, uid);
  await db.put(`users/${uid}/public`, profile);
  await db.put(`ranks/${uid}`, { r: 0, n: name });
  return profile;
}

// ------------------------------------------------------------------ wallet, shop, chests
// users/{uid}/wallet = { coins, inv: { cueId: true } }, written only here (compare-and-set).
async function updateWallet(db, uid, fn) {
  for (let i = 0; i < 8; i++) {
    const t = await db.getTagged(`users/${uid}/wallet`);
    const w = t.value && typeof t.value === "object" ? t.value : {};
    w.coins = Number(w.coins) || 0;
    w.inv = w.inv || {};
    const out = fn(w);
    if (await db.putIf(`users/${uid}/wallet`, w, t.etag)) return { wallet: w, out };
  }
  throw new HttpError(503, "busy, try again");
}

async function buy(db, uid, body) {
  const cue = cueById(String(body.cue || ""));
  if (!cue || cue.source !== "shop") throw new HttpError(400, "这根球杆不能直接购买");
  const { wallet } = await updateWallet(db, uid, (w) => {
    if (w.inv[cue.id]) throw new HttpError(409, "你已经有这根球杆了");
    if (w.coins < cue.price) throw new HttpError(402, "金币不够");
    w.coins -= cue.price;
    w.inv[cue.id] = true;
  });
  return { ok: true, cue: cue.id, coins: wallet.coins };
}

const secureRandom = () => crypto.getRandomValues(new Uint32Array(1))[0] / 4294967296;

async function openChest(db, uid, body, rand = secureRandom) {
  const id = String(body.chest || "");
  const chest = CHESTS[id];
  if (!chest) throw new HttpError(400, "没有这种宝箱");
  const cue = rollChest(chest, rand);
  const { wallet, out } = await updateWallet(db, uid, (w) => {
    if (w.coins < chest.price) throw new HttpError(402, "金币不够");
    w.coins -= chest.price;
    if (w.inv[cue.id]) {
      w.coins += DUPLICATE_REFUND[cue.rarity];
      return { duplicate: true, refund: DUPLICATE_REFUND[cue.rarity] };
    }
    w.inv[cue.id] = true;
    return { duplicate: false, refund: 0 };
  });
  return { ok: true, cue: cue.id, rarity: cue.rarity, ...out, coins: wallet.coins };
}

async function findPlayer(db, to) {
  to = String(to || "").trim();
  let uid = to;
  if (/^\d{6}$/.test(to)) uid = await db.get(`codes/${to}`);
  const pub = uid ? await db.get(`users/${uid}/public`) : null;
  if (!pub) throw new HttpError(404, "找不到这个玩家");
  return { uid, pub };
}

async function checkVersion(db, appVersion) {
  const v = (await db.get("meta/version")) || {};
  if (v.min && !(appVersion >= v.min)) throw new HttpError(426, "你的游戏版本太旧，请更新到最新版本");
}

async function pickBot(db, rating) {
  const bots = (await db.get("bots")) || {};
  let best = null, bestDiff = Infinity;
  for (const b of Object.keys(bots)) {
    const rk = await db.get(`ranks/${b}`);
    if (!rk) continue;
    const d = Math.abs((rk.r || 0) - rating) + Math.random() * 40;   // some variety between equal bots
    if (d < bestDiff) { best = { uid: b, r: rk.r || 0, n: rk.n }; bestDiff = d; }
  }
  return best;
}

async function queue(db, uid, body, now) {
  const mode = body.mode === "ranked" ? "ranked" : "casual";
  const mod = (await db.get(`users/${uid}/mod`)) || {};
  if (mod.banned) throw new HttpError(403, "账号已被封禁");
  const pub = await db.get(`users/${uid}/public`);
  if (!pub) throw new HttpError(400, "请先设定名字");

  const m = await db.get(`users/${uid}/match`);
  if (m && m.mode === mode && now - m.t < 60000) {
    await db.del(`users/${uid}/match`);
    return { status: "matched", room: m.room };
  }
  for (let attempt = 0; attempt < 5; attempt++) {
    const t = await db.getTagged(`queue/${mode}`);
    const q = t.value || {};
    for (const k of Object.keys(q)) if (now - q[k].t > QUEUE_STALE_MS) delete q[k];
    const since = q[uid] ? q[uid].since : now;
    q[uid] = { r: pub.r || 0, n: pub.name, t: now, since };
    // Closest opponent within a rating window that widens the longer you wait.
    let best = null, bestDiff = Infinity;
    const myWait = (now - since) / 1000;
    for (const k of Object.keys(q)) {
      if (k === uid) continue;
      const theirWait = (now - q[k].since) / 1000;
      const window = mode === "ranked" ? 60 + 10 * Math.max(myWait, theirWait) : Infinity;
      const d = Math.abs(q[k].r - q[uid].r);
      if (d <= window && d < bestDiff) { best = k; bestDiff = d; }
    }
    if (!best && body.bots === true && myWait >= 1) {
      const cfg = (await db.get("meta/bots")) || {};
      if (cfg.enabled && myWait >= (cfg.after ?? 8)) {
        const bot = await pickBot(db, q[uid].r);
        if (bot) {
          delete q[uid];
          if (!(await db.putIf(`queue/${mode}`, Object.keys(q).length ? q : null, t.etag))) continue;
          const room = randomId();
          const botSeat = Math.random() < 0.5 ? 0 : 1;
          const human = { uid, name: pub.name, r: pub.r || 0 }, b = { uid: bot.uid, name: bot.n, r: bot.r };
          await db.put(`rooms/${room}`, {
            mode, p0: botSeat === 0 ? b : human, p1: botSeat === 0 ? human : b,
            seed: Math.floor(Math.random() * 2147483647), breaker: Math.random() < 0.5 ? 0 : 1, created: now,
            bot: { seat: botSeat, level: botLevel(bot.r) },
          });
          return { status: "matched", room };
        }
      }
    }
    if (!best) {
      if (await db.putIf(`queue/${mode}`, q, t.etag)) return { status: "waiting", wait: Math.round(myWait) };
      continue;
    }
    const opp = q[best];
    delete q[best];
    delete q[uid];
    if (!(await db.putIf(`queue/${mode}`, Object.keys(q).length ? q : null, t.etag))) continue;
    const room = randomId();
    const first = Math.random() < 0.5;
    const p0 = first ? { uid, name: pub.name, r: pub.r || 0 } : { uid: best, name: opp.n, r: opp.r };
    const p1 = first ? { uid: best, name: opp.n, r: opp.r } : { uid, name: pub.name, r: pub.r || 0 };
    await db.put(`rooms/${room}`, {
      mode, p0, p1, seed: Math.floor(Math.random() * 2147483647), breaker: Math.random() < 0.5 ? 0 : 1, created: now,
    });
    await db.put(`users/${best}/match`, { room, mode, t: now });
    return { status: "matched", room };
  }
  throw new HttpError(503, "busy, try again");
}

async function cancel(db, uid, body) {
  const mode = body.mode === "ranked" ? "ranked" : "casual";
  for (let attempt = 0; attempt < 5; attempt++) {
    const t = await db.getTagged(`queue/${mode}`);
    const q = t.value || {};
    if (!q[uid]) return { ok: true };
    delete q[uid];
    if (await db.putIf(`queue/${mode}`, Object.keys(q).length ? q : null, t.etag)) return { ok: true };
  }
  return { ok: false };
}

function randomId() {
  const c = "abcdefghijkmnpqrstuvwxyz23456789";
  let s = "";
  for (let i = 0; i < 12; i++) s += c[Math.floor(Math.random() * c.length)];
  return s;
}

const statKeys = ["pots", "bank", "combo", "fouls", "left"];

function sameResult(a, b) {
  if (a.winner !== b.winner) return false;
  for (let i = 0; i < 2; i++) for (const k of statKeys) if ((a.stats?.[i]?.[k] | 0) !== (b.stats?.[i]?.[k] | 0)) return false;
  return true;
}

function sanitizeReport(r) {
  const stats = [0, 1].map((i) => {
    const s = (r.stats && r.stats[i]) || {};
    const o = {};
    for (const k of statKeys) o[k] = clamp(Math.round(Number(s[k]) || 0), 0, 99);
    return o;
  });
  return {
    winner: r.winner === 1 ? 1 : 0,
    stats,
    reason: ["normal", "left", "dc"].includes(r.reason) ? r.reason : "normal",
    mismatch: clamp(Math.round(Number(r.mismatch) || 0), 0, 999),
  };
}

async function result(db, uid, body, now) {
  const roomId = String(body.room || "");
  if (!/^[a-z0-9]{6,20}$/.test(roomId)) throw new HttpError(400, "bad room");
  const room = await db.get(`rooms/${roomId}`);
  if (!room) throw new HttpError(404, "no room");
  const seat = room.p0?.uid === uid ? 0 : room.p1?.uid === uid ? 1 : -1;
  if (seat < 0) throw new HttpError(403, "not your game");
  if (room.done) return { status: "done", result: room.result || null };
  const mine = sanitizeReport(body.report || {});
  await db.put(`rooms/${roomId}/reports/p${seat}`, { ...mine, t: now });
  if (room.bot) {
    // Test bot game: only the human reports, and their phone played both sides.
    if (seat === room.bot.seat) throw new HttpError(403, "not your game");
    const final = { ...mine, reason: mine.reason === "left" ? "left" : "normal" };
    const res = await apply(db, room, final, now);
    res.bot = true;
    await db.patch(`rooms/${roomId}`, { done: true, result: res });
    return { status: "done", result: res };
  }
  const other = room.reports?.[`p${1 - seat}`];

  let final = null, note = null;
  if (other) {
    if (sameResult(mine, other)) final = mine;
    else note = "disputed";
  } else if (mine.reason === "left") {
    // Opponent pressed leave: their client marked it in the room.
    const leaver = room[`p${1 - mine.winner}`]?.uid;
    if (mine.winner === seat && room.left && room.left[leaver]) final = mine;
  } else if (mine.reason === "dc") {
    const last = room.last || {};
    const oppLast = last[`p${1 - seat}`] || room.created;
    if (mine.winner === seat && now - oppLast > 45000) final = mine;
  }
  if (!final && !note) return { status: "pending" };
  if (mine.mismatch > 1 || (other && other.mismatch > 1)) note = "suspicious";
  if (note) {
    await db.put(`flags/${roomId}`, { note, t: now, p0: room.p0.uid, p1: room.p1.uid, reports: { ...room.reports, [`p${seat}`]: mine } });
    await db.patch(`rooms/${roomId}`, { done: true, result: { void: note } });
    return { status: "void", note };
  }
  const res = await apply(db, room, final, now);
  await db.patch(`rooms/${roomId}`, { done: true, result: res });
  return { status: "done", result: res };
}

async function apply(db, room, rep, now) {
  const seats = [room.p0.uid, room.p1.uid];
  const pubs = await Promise.all(seats.map((u) => db.get(`users/${u}/public`)));
  const ratings = pubs.map((p) => (p && p.r) || 0);
  const ranked = room.mode === "ranked";
  const res = { mode: room.mode, winner: rep.winner, delta: [0, 0], xp: [0, 0] };
  if (ranked) {
    const d = rankDelta(rep.winner, rep.stats, ratings, rep.reason);
    res.delta[rep.winner] = d.gain;
    res.delta[1 - rep.winner] = -Math.min(d.loss, ratings[1 - rep.winner]);
  }
  for (let i = 0; i < 2; i++) {
    const p = pubs[i] || {};
    const win = i === rep.winner;
    const xpGain = (win ? 40 : 15) + 2 * (rep.stats[i].pots | 0);
    res.xp[i] = xpGain;
    const xp = (p.xp || 0) + xpGain;
    const upd = {
      xp, level: levelOf(xp), games: (p.games || 0) + 1, wins: (p.wins || 0) + (win ? 1 : 0),
    };
    if (ranked) {
      upd.r = Math.max(0, ratings[i] + res.delta[i]);
      upd.rg = (p.rg || 0) + 1;
      upd.rw = (p.rw || 0) + (win ? 1 : 0);
    } else {
      upd.cg = (p.cg || 0) + 1;
      upd.cw = (p.cw || 0) + (win ? 1 : 0);
    }
    await db.patch(`users/${seats[i]}/public`, upd);
    if (ranked) await db.patch(`ranks/${seats[i]}`, { r: upd.r });
    const coins = coinsFor(room.mode, win, rep.stats[i].pots);
    res.coins = res.coins || [0, 0];
    res.coins[i] = coins;
    await updateWallet(db, seats[i], (w) => { w.coins += coins; });
  }
  return res;
}

const REASONS = { name: "不当名字", cheat: "使用第三方程序", chat: "不当聊天内容" };

async function report(db, uid, body, now) {
  const target = String(body.target || "");
  const reason = String(body.reason || "");
  if (!REASONS[reason] || !/^[A-Za-z0-9]{10,40}$/.test(target) || target === uid) throw new HttpError(400, "bad report");
  const text = typeof body.text === "string" ? body.text.slice(0, 120) : "";
  await db.put(`reports/${target}/${uid}_${reason}`, { reason, t: now, room: String(body.room || "").slice(0, 20), text });
  const all = (await db.get(`reports/${target}`)) || {};
  const count = Object.values(all).filter((r) => r.reason === reason && now - r.t < REPORT_WINDOW_MS && !r.handled).length;
  let action = null;
  if (count >= AUTO_LIMIT && reason === "name") {
    const pub = await db.get(`users/${target}/public`);
    if (pub) {
      const name = "玩家" + pub.code;
      await releaseName(db, target, pub.name);
      await db.patch(`users/${target}/public`, { name });
      await db.patch(`ranks/${target}`, { n: name });
      action = "name_reset";
    }
    await markHandled(db, target, all, "name");
  } else if (count >= AUTO_LIMIT && reason === "chat") {
    await db.patch(`users/${target}/mod`, { mutedUntil: now + MUTE_MS });
    action = "muted";
    await markHandled(db, target, all, "chat");
  }
  return { ok: true, action };
}

async function markHandled(db, target, all, reason) {
  const upd = {};
  for (const [k, r] of Object.entries(all)) if (r.reason === reason && !r.handled) upd[`${k}/handled`] = true;
  if (Object.keys(upd).length) await db.patch(`reports/${target}`, upd);
}

// ------------------------------------------------------------------ admin

async function admin(db, env, body, now) {
  if (!env.ADMIN_KEY || body.key !== env.ADMIN_KEY) throw new HttpError(403, "wrong admin key");
  const target = String(body.target || "");
  switch (body.action) {
    case "list": {
      const reports = (await db.get("reports")) || {};
      const flags = (await db.get("flags")) || {};
      const out = [];
      // How often each player reports others, and how often they are reported themselves,
      // so a reporter who files many reports against many people stands out.
      const filed = {};
      for (const rs of Object.values(reports)) {
        for (const k of Object.keys(rs || {})) {
          const from = k.split("_")[0];
          filed[from] = (filed[from] || 0) + 1;
        }
      }
      const reporters = {};
      for (const [uid, rs] of Object.entries(reports)) {
        const pub = (await db.get(`users/${uid}/public`)) || {};
        const mod = (await db.get(`users/${uid}/mod`)) || {};
        out.push({ uid, name: pub.name, code: pub.code, r: pub.r, mod, reports: rs });
        for (const k of Object.keys(rs || {})) {
          const from = k.split("_")[0];
          if (reporters[from]) continue;
          const rp = (await db.get(`users/${from}/public`)) || {};
          const rm = (await db.get(`users/${from}/mod`)) || {};
          reporters[from] = {
            uid: from, name: rp.name || "（已删除）", code: rp.code || "", level: rp.level || 1,
            games: rp.games || 0, wins: rp.wins || 0, created: rp.created || 0, banned: !!rm.banned,
            filed: filed[from] || 0, reported: Object.keys(reports[from] || {}).length,
          };
        }
      }
      return { players: out, flags, reporters };
    }
    case "giveAll": {
      const { uid, pub } = await findPlayer(db, body.to);
      const { wallet } = await updateWallet(db, uid, (w) => {
        for (const c of CUES) w.inv[c.id] = true;
        w.coins += Math.max(0, Math.round(Number(body.coins) || 0));
      });
      return { ok: true, name: pub.name, coins: wallet.coins, cues: Object.keys(wallet.inv).length };
    }
    case "addCoins": {
      const { uid, pub } = await findPlayer(db, body.to);
      const n = Math.round(Number(body.amount) || 0);
      const { wallet } = await updateWallet(db, uid, (w) => { w.coins = Math.max(0, w.coins + n); });
      return { ok: true, name: pub.name, coins: wallet.coins };
    }
    case "wallet": {
      const { uid, pub } = await findPlayer(db, body.to);
      const w = (await db.get(`users/${uid}/wallet`)) || {};
      return { ok: true, name: pub.name, code: pub.code, coins: w.coins || 0, cues: Object.keys(w.inv || {}) };
    }
    case "room": {
      const id = String(body.room || "");
      if (!/^[a-z0-9]{6,20}$/.test(id)) throw new HttpError(400, "bad room");
      const room = await db.get(`rooms/${id}`);
      if (!room) throw new HttpError(404, "这局的记录已经不存在");
      return { room };
    }
    case "mailSend": {
      const title = String(body.title || "").trim().slice(0, 40);
      const text = String(body.body || "").trim().slice(0, 1000);
      if (!title || !text) throw new HttpError(400, "标题和内容都要填");
      const id = (now.toString(36) + randomId().slice(0, 4));
      const mail = { title, body: text, t: now };
      const to = String(body.to || "").trim();
      if (!to) {
        await db.put(`mailAll/${id}`, mail);
        await db.put(`mailLog/${id}`, { to: "all", toName: "全体玩家", title, t: now });
        return { ok: true, id, toName: "全体玩家" };
      }
      let uid = to;
      if (/^\d{6}$/.test(to)) uid = await db.get(`codes/${to}`);
      const pub = uid ? await db.get(`users/${uid}/public`) : null;
      if (!pub) throw new HttpError(404, "找不到这个玩家");
      await db.put(`mail/${uid}/${id}`, mail);
      await db.put(`mailLog/${id}`, { to: uid, toName: `${pub.name}（${pub.code}）`, title, t: now });
      return { ok: true, id, toName: pub.name };
    }
    case "mailList": {
      const log = (await db.get("mailLog")) || {};
      const list = Object.entries(log).map(([id, m]) => ({ id, ...m })).sort((a, b) => b.t - a.t).slice(0, 50);
      return { mails: list };
    }
    case "mailDelete": {
      const id = String(body.id || "");
      const log = await db.get(`mailLog/${id}`);
      if (!log) return { ok: false };
      if (log.to === "all") await db.del(`mailAll/${id}`);
      else await db.del(`mail/${log.to}/${id}`);
      await db.del(`mailLog/${id}`);
      return { ok: true };
    }
    case "ban": await db.patch(`users/${target}/mod`, { banned: true }); return { ok: true };
    case "unban": await db.patch(`users/${target}/mod`, { banned: false }); return { ok: true };
    case "mute": await db.patch(`users/${target}/mod`, { mutedUntil: now + MUTE_MS }); return { ok: true };
    case "unmute": await db.patch(`users/${target}/mod`, { mutedUntil: 0 }); return { ok: true };
    case "resetName": {
      const pub = await db.get(`users/${target}/public`);
      if (!pub) return { ok: false };
      await releaseName(db, target, pub.name);
      await db.patch(`users/${target}/public`, { name: "玩家" + pub.code });
      await db.patch(`ranks/${target}`, { n: "玩家" + pub.code });
      return { ok: true };
    }
    case "resetScore": {
      await db.patch(`users/${target}/public`, { r: 0 });
      await db.patch(`ranks/${target}`, { r: 0 });
      return { ok: true };
    }
    case "clearReports": await db.del(`reports/${target}`); return { ok: true };
    case "delReport": {
      const key = String(body.report || "");
      if (!/^[A-Za-z0-9]{6,40}_[a-z]{3,8}$/.test(key)) throw new HttpError(400, "bad report");
      await db.del(`reports/${target}/${key}`);
      return { ok: true };
    }
    case "clearFlag": await db.del(`flags/${String(body.room || "")}`); return { ok: true };
    case "botsStatus": {
      const cfg = (await db.get("meta/bots")) || {};
      const bots = (await db.get("bots")) || {};
      const list = [];
      for (const b of Object.keys(bots)) {
        const p = (await db.get(`users/${b}/public`)) || {};
        list.push({ uid: b, name: p.name, code: p.code, r: p.r || 0, games: p.games || 0, wins: p.wins || 0 });
      }
      return { enabled: !!cfg.enabled, after: cfg.after ?? 8, bots: list.sort((a, b) => a.r - b.r) };
    }
    case "botsConfig": {
      const after = clamp(Math.round(Number(body.after) || 8), 1, 120);
      await db.put("meta/bots", { enabled: !!body.enabled, after });
      return { ok: true };
    }
    case "botsCreate": {
      const have = (await db.get("bots")) || {};
      const used = new Set();
      for (const b of Object.keys(have)) { const p = await db.get(`users/${b}/public`); if (p) used.add(p.name); }
      const n = clamp(Math.round(Number(body.count) || 10), 1, 20);
      let made = 0;
      for (let i = 0; i < n; i++) {
        const name = BOT_NAMES.find((x) => !used.has(x));
        if (!name) break;
        used.add(name);
        const uid = "bot" + randomId();
        await register(db, uid, { name }, now);
        const r = BOT_RATINGS[(Object.keys(have).length + i) % BOT_RATINGS.length];
        await db.patch(`users/${uid}/public`, { r });
        await db.patch(`ranks/${uid}`, { r });
        await db.put(`bots/${uid}`, true);
        made++;
      }
      return { ok: true, made };
    }
    case "botsDelete": {
      // Removes every bot account completely, including friend entries pointing at them.
      const bots = Object.keys((await db.get("bots")) || {});
      const friends = (await db.get("friends")) || {};
      for (const b of bots) {
        const p = await db.get(`users/${b}/public`);
        if (p && p.code) await db.del(`codes/${p.code}`);
        if (p && p.name && (await db.get(`names/${nameKey(p.name)}`)) === b) await db.del(`names/${nameKey(p.name)}`);
        await db.del(`users/${b}`);
        await db.del(`ranks/${b}`);
        await db.del(`friendReq/${b}`);
        await db.del(`friends/${b}`);
        for (const owner of Object.keys(friends)) if (friends[owner] && friends[owner][b]) await db.del(`friends/${owner}/${b}`);
        await db.del(`bots/${b}`);
      }
      await db.put("meta/bots", { enabled: false, after: 8 });
      return { ok: true, deleted: bots.length };
    }
    default: throw new HttpError(400, "unknown action");
  }
}

import { ADMIN_HTML } from "./admin.js";
// Wrangler's bundler adds __name(fn, "name") calls inside functions. The admin scripts are sent to
// the browser via toString(), where that helper doesn't exist, so define a harmless one first.
const BROWSER_SHIM = "var __name = window.__name || function (f) { return f; };\n";
import { adminClient } from "./admin-client.js";
import { replayLib } from "./replay.js";
import { CUES, CHESTS, DUPLICATE_REFUND, coinsFor, cueById, rollChest } from "./cues.js";

// ------------------------------------------------------------------ entry

export async function handle(req, env, fetchImpl = fetch) {
  const url = new URL(req.url);
  if (req.method === "OPTIONS") {
    return new Response(null, { headers: {
      "access-control-allow-origin": "*", "access-control-allow-headers": "authorization, content-type",
      "access-control-allow-methods": "POST, GET, OPTIONS" } });
  }
  try {
    if (req.method === "GET" && url.pathname === "/admin") {
      return new Response(ADMIN_HTML, { headers: { "content-type": "text/html; charset=utf-8" } });
    }
    if (req.method === "GET" && url.pathname === "/admin/app.js") {
      return new Response(BROWSER_SHIM + "(" + adminClient.toString() + ")();", { headers: { "content-type": "application/javascript; charset=utf-8" } });
    }
    if (req.method === "GET" && url.pathname === "/admin/replay.js") {
      return new Response(BROWSER_SHIM + "window.ReplayLib = (" + replayLib.toString() + ")();", { headers: { "content-type": "application/javascript; charset=utf-8" } });
    }
    if (req.method === "GET" && url.pathname === "/") return json({ ok: true, service: "yixin" });
    if (req.method !== "POST") throw new HttpError(405, "POST only");
    const body = await req.json().catch(() => ({}));
    const db = makeDb(env, fetchImpl);
    const now = Date.now();
    if (url.pathname === "/admin") return json(await admin(db, env, body, now));
    const auth = req.headers.get("authorization") || "";
    const uid = await verifyToken(auth.replace(/^Bearer\s+/i, ""), env, fetchImpl);
    switch (url.pathname) {
      case "/register": return json(await register(db, uid, body, now));
      case "/queue":
        await checkVersion(db, Number(req.headers.get("x-app-version")) || 0);
        return json(await queue(db, uid, body, now));
      case "/cancel": return json(await cancel(db, uid, body));
      case "/result": return json(await result(db, uid, body, now));
      case "/report": return json(await report(db, uid, body, now));
      case "/buy": return json(await buy(db, uid, body));
      case "/chest": return json(await openChest(db, uid, body, env.TEST_RANDOM ? env.TEST_RANDOM : undefined));
      default: throw new HttpError(404, "not found");
    }
  } catch (e) {
    return json({ error: e.message }, e.status || 500);
  }
}

export default { fetch: (req, env) => handle(req, env) };

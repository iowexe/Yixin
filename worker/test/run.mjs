// Server logic tests against an in-memory stand-in for the Firebase REST API.
import { handle, levelOf, tierOf, rankDelta, DB } from "../src/index.js";
import * as adminPage from "../src/admin.js";

let failures = 0;
const check = (cond, msg) => { if (!cond) { failures++; console.log("FAIL:", msg); } else console.log("ok  ", msg); };

// ---------------------------------------------------------------- fake database
const root = {};
let clock = 1_000_000;
const parts = (p) => p.split("/").filter(Boolean);
const getAt = (p) => { let c = root; for (const k of parts(p)) { if (c == null || typeof c !== "object") return null; c = c[k]; } return c === undefined ? null : c; };
const clone = (v) => (v == null ? null : JSON.parse(JSON.stringify(v)));
const resolve = (v) => {
  if (v && typeof v === "object") {
    if (v[".sv"] === "timestamp") return clock;
    const o = Array.isArray(v) ? [] : {};
    for (const k of Object.keys(v)) { const r = resolve(v[k]); if (r !== null && r !== undefined) o[k] = r; }
    return Object.keys(o).length ? o : null;
  }
  return v;
};
const setAt = (p, v) => {
  const ks = parts(p); let c = root;
  for (let i = 0; i < ks.length - 1; i++) { if (c[ks[i]] == null || typeof c[ks[i]] !== "object") c[ks[i]] = {}; c = c[ks[i]]; }
  const last = ks[ks.length - 1];
  if (v === null || v === undefined) delete c[last]; else c[last] = v;
};
const etagOf = (p) => { const s = JSON.stringify(getAt(p)); let h = 0; for (const ch of s || "null") h = (h * 31 + ch.charCodeAt(0)) | 0; return "e" + h; };

async function fakeFetch(url, opt = {}) {
  await new Promise((r) => setTimeout(r, Math.random() * 3));
  const u = new URL(url);
  if (!url.startsWith(DB)) throw new Error("unexpected fetch " + url);
  if (u.searchParams.get("auth") !== "secret") return new Response("denied", { status: 401 });
  const path = decodeURIComponent(u.pathname.replace(/\.json$/, ""));
  const h = opt.headers || {};
  const method = opt.method || "GET";
  clock += 1;
  if (method === "GET") {
    return new Response(JSON.stringify(clone(getAt(path))), { status: 200, headers: { ETag: etagOf(path) } });
  }
  if (h["if-match"] && h["if-match"] !== etagOf(path)) return new Response("conflict", { status: 412 });
  const body = opt.body === undefined ? null : JSON.parse(opt.body);
  if (method === "PUT") setAt(path, resolve(body));
  else if (method === "PATCH") for (const [k, v] of Object.entries(body)) setAt(path + "/" + k, resolve(v));
  else if (method === "DELETE") setAt(path, null);
  return new Response(JSON.stringify(body), { status: 200 });
}

const env = { FIREBASE_DB_SECRET: "secret", ADMIN_KEY: "adm", TEST_MODE: "1" };
async function call(uid, path, body) {
  const req = new Request("https://w.example" + path, {
    method: "POST", headers: { authorization: "Bearer test:" + uid, "content-type": "application/json" }, body: JSON.stringify(body || {}),
  });
  const r = await handle(req, env, fakeFetch);
  return { status: r.status, body: await r.json() };
}

// ---------------------------------------------------------------- pure functions
check(levelOf(0) === 1 && levelOf(100) === 2 && levelOf(224) === 2 && levelOf(225) === 3, "levels");
check(tierOf(0).tier === "铜" && tierOf(150).tier === "银" && tierOf(150).points === 50 && tierOf(520).tier === "冠军" && tierOf(520).points === 20, "tiers");
const big = rankDelta(0, [{ pots: 7, bank: 2, combo: 1, fouls: 0, left: 0 }, { pots: 1, bank: 0, combo: 0, fouls: 3, left: 6 }], [100, 100], "normal");
const close = rankDelta(0, [{ pots: 7, bank: 0, combo: 0, fouls: 2, left: 0 }, { pots: 6, bank: 1, combo: 0, fouls: 0, left: 1 }], [100, 100], "normal");
check(big.gain > close.gain && big.loss > close.loss, `dominant win scores more (+${big.gain}/-${big.loss} vs +${close.gain}/-${close.loss})`);
const upset = rankDelta(0, [{ pots: 7, bank: 0, combo: 0, fouls: 0, left: 0 }, { pots: 3, bank: 0, combo: 0, fouls: 0, left: 4 }], [100, 400], "normal");
const norm = rankDelta(0, [{ pots: 7, bank: 0, combo: 0, fouls: 0, left: 0 }, { pots: 3, bank: 0, combo: 0, fouls: 0, left: 4 }], [100, 100], "normal");
check(upset.gain > norm.gain && upset.loss < norm.loss, "beating a stronger player is worth more");

// ---------------------------------------------------------------- register
let r = await call("uAAAAAAAAAAA", "/register", { name: "A" });
check(r.status === 400, "one-letter name rejected");
r = await call("uAAAAAAAAAAA", "/register", { name: "  阿明  " });
check(r.status === 200 && r.body.name === "阿明" && r.body.code === "100001", "register gets a friend code");
const users = ["uBBBBBBBBBBB", "uCCCCCCCCCCC", "uDDDDDDDDDDD", "uEEEEEEEEEEE", "uFFFFFFFFFFF"];
await Promise.all(users.map((u, i) => call(u, "/register", { name: "选手" + i })));
const codes = new Set(Object.values(root.users).map((x) => x.public.code));
check(codes.size === 6, "6 unique friend codes under concurrent sign-ups");
r = await call("uAAAAAAAAAAA", "/register", { name: "阿明二号" });
check(root.users.uAAAAAAAAAAA.public.name === "阿明二号" && root.users.uAAAAAAAAAAA.public.code === "100001", "rename keeps code");

// ---------------------------------------------------------------- matchmaking by rating
root.users.uCCCCCCCCCCC.public.r = 420;   // diamond
root.users.uDDDDDDDDDDD.public.r = 410;
root.users.uBBBBBBBBBBB.public.r = 30;
root.users.uAAAAAAAAAAA.public.r = 20;
const res = await Promise.all(["uAAAAAAAAAAA", "uBBBBBBBBBBB", "uCCCCCCCCCCC", "uDDDDDDDDDDD"].map((u) => call(u, "/queue", { mode: "ranked" })));
// Poll until all matched
const roomOf = {};
res.forEach((q, i) => { const u = ["uAAAAAAAAAAA", "uBBBBBBBBBBB", "uCCCCCCCCCCC", "uDDDDDDDDDDD"][i]; if (q.body.status === "matched") roomOf[u] = q.body.room; });
for (let round = 0; round < 6; round++) {
  for (const u of ["uAAAAAAAAAAA", "uBBBBBBBBBBB", "uCCCCCCCCCCC", "uDDDDDDDDDDD"]) {
    if (roomOf[u]) continue;
    const q = await call(u, "/queue", { mode: "ranked" });
    if (q.body.status === "matched") roomOf[u] = q.body.room;
  }
}
res.forEach((q, i) => { const u = ["uAAAAAAAAAAA", "uBBBBBBBBBBB", "uCCCCCCCCCCC", "uDDDDDDDDDDD"][i]; if (q.body.status === "matched") roomOf[u] = q.body.room; });
check(Object.keys(roomOf).length === 4, "all four ranked players matched");
check(roomOf.uAAAAAAAAAAA === roomOf.uBBBBBBBBBBB && roomOf.uCCCCCCCCCCC === roomOf.uDDDDDDDDDDD && roomOf.uAAAAAAAAAAA !== roomOf.uCCCCCCCCCCC,
  "paired by rating: copper with copper, diamond with diamond");
check(!root.queue || !root.queue.ranked, "queue empty after matching");

// Far apart players only match after waiting
root.users.uEEEEEEEEEEE.public.r = 0;
root.users.uFFFFFFFFFFF.public.r = 300;
await call("uEEEEEEEEEEE", "/queue", { mode: "ranked" });
let q = await call("uFFFFFFFFFFF", "/queue", { mode: "ranked" });
check(q.body.status === "waiting", "300 points apart: not matched straight away");
for (const k of Object.keys(root.queue.ranked)) root.queue.ranked[k].since -= 30000; // pretend 30 s passed
q = await call("uFFFFFFFFFFF", "/queue", { mode: "ranked" });
check(q.body.status === "matched", "window widens after waiting");
roomOf.uFFFFFFFFFFF = q.body.room;
await call("uEEEEEEEEEEE", "/queue", { mode: "ranked" });

// ---------------------------------------------------------------- results
const roomId = roomOf.uCCCCCCCCCCC;
const room = root.rooms[roomId];
const seatC = room.p0.uid === "uCCCCCCCCCCC" ? 0 : 1;
const rep = { winner: seatC, reason: "normal", mismatch: 0, stats: [] };
rep.stats[seatC] = { pots: 7, bank: 1, combo: 1, fouls: 0, left: 0 };
rep.stats[1 - seatC] = { pots: 2, bank: 0, combo: 0, fouls: 2, left: 5 };
r = await call("uCCCCCCCCCCC", "/result", { room: roomId, report: rep });
check(r.body.status === "pending", "one report alone waits for the other");
r = await call("uZZZZZZZZZZZ", "/result", { room: roomId, report: rep });
check(r.status === 403, "outsider can't report");
r = await call("uDDDDDDDDDDD", "/result", { room: roomId, report: rep });
check(r.body.status === "done", "matching reports are accepted");
const pc = root.users.uCCCCCCCCCCC.public, pd = root.users.uDDDDDDDDDDD.public;
check(pc.r > 420 && pd.r < 410 && pc.rw === 1 && pd.rg === 1 && pd.rw === 0, `scores applied (C ${pc.r}, D ${pd.r})`);
check(root.ranks.uCCCCCCCCCCC.r === pc.r, "leaderboard entry updated");
r = await call("uDDDDDDDDDDD", "/result", { room: roomId, report: rep });
check(root.users.uCCCCCCCCCCC.public.rg === 1, "re-sending a result doesn't count twice");

// Disagreeing reports are voided and flagged
const room2 = roomOf.uAAAAAAAAAAA, rm2 = root.rooms[room2];
const seatA = rm2.p0.uid === "uAAAAAAAAAAA" ? 0 : 1;
const s0 = [{ pots: 7, bank: 0, combo: 0, fouls: 0, left: 0 }, { pots: 7, bank: 0, combo: 0, fouls: 0, left: 0 }];
await call("uAAAAAAAAAAA", "/result", { room: room2, report: { winner: seatA, stats: s0 } });
r = await call("uBBBBBBBBBBB", "/result", { room: room2, report: { winner: 1 - seatA, stats: s0 } });
check(r.body.status === "void" && root.flags[room2] && !root.users.uAAAAAAAAAAA.public.rg, "conflicting reports are voided and flagged");

// Forfeit needs the leaver's own flag
const room3 = roomOf.uFFFFFFFFFFF || Object.keys(root.rooms).find((k) => k !== roomId && k !== room2);
const rm3 = root.rooms[room3];
const seatF = rm3.p0.uid === "uFFFFFFFFFFF" ? 0 : 1;
r = await call("uFFFFFFFFFFF", "/result", { room: room3, report: { winner: seatF, reason: "left", stats: s0 } });
check(r.body.status === "pending", "claiming opponent left without proof stays pending");
rm3.left = { uEEEEEEEEEEE: true };
r = await call("uFFFFFFFFFFF", "/result", { room: room3, report: { winner: seatF, reason: "left", stats: s0 } });
check(r.body.status === "done" && root.users.uFFFFFFFFFFF.public.rw === 1, "forfeit accepted once the leaver's flag is there");

// ---------------------------------------------------------------- reports
for (const u of ["uBBBBBBBBBBB", "uCCCCCCCCCCC"]) await call(u, "/report", { target: "uAAAAAAAAAAA", reason: "name" });
check(root.users.uAAAAAAAAAAA.public.name === "阿明二号", "two name reports: no action yet");
r = await call("uDDDDDDDDDDD", "/report", { target: "uAAAAAAAAAAA", reason: "name" });
check(r.body.action === "name_reset" && root.users.uAAAAAAAAAAA.public.name === "玩家100001", "three name reports reset the name");
await call("uDDDDDDDDDDD", "/report", { target: "uAAAAAAAAAAA", reason: "name" });
await call("uDDDDDDDDDDD", "/report", { target: "uAAAAAAAAAAA", reason: "name" });
check(Object.keys(root.reports.uAAAAAAAAAAA).length === 3, "one reporter counts once");
for (const u of ["uBBBBBBBBBBB", "uCCCCCCCCCCC", "uDDDDDDDDDDD"]) await call(u, "/report", { target: "uEEEEEEEEEEE", reason: "chat", text: "..." });
check(root.users.uEEEEEEEEEEE.mod.mutedUntil > clock, "three chat reports mute for 24h");
for (const u of ["uBBBBBBBBBBB", "uCCCCCCCCCCC", "uDDDDDDDDDDD", "uFFFFFFFFFFF"]) await call(u, "/report", { target: "uEEEEEEEEEEE", reason: "cheat" });
check(!root.users.uEEEEEEEEEEE.mod.banned, "cheat reports wait for admin review");

// ---------------------------------------------------------------- admin
const adminCall = async (body) => (await handle(new Request("https://w.example/admin", { method: "POST", body: JSON.stringify(body) }), env, fakeFetch)).json();
check((await adminCall({ key: "nope", action: "list" })).error, "admin needs the key");
const list = await adminCall({ key: "adm", action: "list" });
check(list.players.length === 2 && Object.keys(list.flags).length === 1, "admin lists reported players and flags");
await adminCall({ key: "adm", action: "ban", target: "uEEEEEEEEEEE" });
r = await call("uEEEEEEEEEEE", "/queue", { mode: "casual" });
check(r.status === 403, "banned player can't queue");

// ---------------------------------------------------------------- version gate
root.meta = { ...(root.meta || {}), version: { min: 30, url: "x" } };
const vcall = async (v) => (await handle(new Request("https://w.example/queue", { method: "POST",
  headers: { authorization: "Bearer test:uDDDDDDDDDDD", "x-app-version": String(v) }, body: JSON.stringify({ mode: "casual" }) }), env, fakeFetch)).status;
check((await vcall(29)) === 426 && (await vcall(0)) === 426, "old or missing app version is refused");
check((await vcall(30)) === 200, "current app version can queue");
await call("uDDDDDDDDDDD", "/cancel", { mode: "casual" });

// ---------------------------------------------------------------- test bots
delete root.meta.version;
let ad = await adminCall({ key: "adm", action: "botsCreate", count: 10 });
check(ad.made === 10 && Object.keys(root.bots).length === 10, "admin creates 10 bot accounts");
const botUids = Object.keys(root.bots);
check(botUids.every((b) => /^[A-Za-z0-9]{10,40}$/.test(b) && root.ranks[b] && root.users[b].public.code), "bots have ids, codes and leaderboard entries");
q = await call("uBBBBBBBBBBB", "/queue", { mode: "ranked", bots: true });
for (const k of Object.keys(root.queue.ranked)) root.queue.ranked[k].since -= 30000;
q = await call("uBBBBBBBBBBB", "/queue", { mode: "ranked", bots: true });
check(q.body.status === "waiting", "bots off: keeps waiting");
await adminCall({ key: "adm", action: "botsConfig", enabled: true, after: 8 });
q = await call("uBBBBBBBBBBB", "/queue", { mode: "ranked" });
check(q.body.status === "waiting", "old app without bot support never gets a bot");
q = await call("uBBBBBBBBBBB", "/queue", { mode: "ranked", bots: true });
check(q.body.status === "matched" && root.rooms[q.body.room].bot, "bots on: matched with a bot after waiting");
const br = root.rooms[q.body.room], bseat = br.bot.seat, hseat = 1 - bseat;
const botUid = br["p" + bseat].uid;
check(botUids.includes(botUid) && br["p" + hseat].uid === "uBBBBBBBBBBB" && br.bot.level >= 1 && br.bot.level <= 5, "room marks the bot seat and AI level");
check(!root.queue.ranked || !root.queue.ranked.uBBBBBBBBBBB, "human left the queue");
const bRating = root.users[botUid].public.r, hRating = root.users.uBBBBBBBBBBB.public.r;
r = await call(botUid, "/result", { room: q.body.room, report: { winner: bseat, stats: s0 } });
check(r.status === 403, "nobody can report as the bot");
const bs = []; bs[hseat] = { pots: 7, bank: 0, combo: 0, fouls: 0, left: 0 }; bs[bseat] = { pots: 3, bank: 0, combo: 0, fouls: 1, left: 4 };
r = await call("uBBBBBBBBBBB", "/result", { room: q.body.room, report: { winner: hseat, stats: bs } });
check(r.body.status === "done" && r.body.result.bot, "human's report alone settles a bot game");
check(root.users.uBBBBBBBBBBB.public.r > hRating && root.users[botUid].public.r <= bRating && root.users[botUid].public.rg === 1, "both scores updated");
const st = await adminCall({ key: "adm", action: "botsStatus" });
check(st.enabled && st.bots.length === 10, "admin sees bot status");
root.friends = { uBBBBBBBBBBB: { [botUid]: true, uCCCCCCCCCCC: true } };
ad = await adminCall({ key: "adm", action: "botsDelete" });
check(ad.deleted === 10 && !Object.keys(root.bots || {}).length && botUids.every((b) => !root.users[b] && !(root.ranks || {})[b]), "delete removes every bot");
check(root.friends.uBBBBBBBBBBB.uCCCCCCCCCCC && !root.friends.uBBBBBBBBBBB[botUid] && !root.meta.bots.enabled, "bot friend entries gone, bots switched off");
check(Object.values(root.codes).every((u) => !botUids.includes(u)), "bot friend codes released");

// ---------------------------------------------------------------- admin page
{
  // The page and both scripts must parse, exactly as the browser receives them.
  const get = async (path) => (await handle(new Request("https://w.example" + path), env, fakeFetch)).text();
  const html = await get("/admin");
  check(html.includes('src="/admin/app.js"') && html.includes('src="/admin/replay.js"'), "admin page loads its scripts");
  for (const path of ["/admin/app.js", "/admin/replay.js"]) {
    let ok = true;
    try { new Function(await get(path)); } catch (e) { ok = false; console.log("   " + path + ":", e.message); }
    check(ok, path + " has no syntax errors");
  }
  // Run the replay script the way a browser does, with __name calls like the bundler inserts.
  {
    const src = await get("/admin/replay.js");
    const win = {};
    let ok = true;
    try { new Function("window", src.replace(/function replayLib\(\) \{/, "function replayLib() { __name(function x() {}, 'x');"))(win); }
    catch (e) { ok = false; console.log("   replay.js at runtime:", e.message); }
    check(ok && win.ReplayLib && typeof win.ReplayLib.World === "function", "replay.js runs in a browser even with bundler helpers");
  }
}

// ---------------------------------------------------------------- replay physics = app physics
{
  const { replayLib } = await import("../src/replay.js");
  const L = replayLib();
  const cases = JSON.parse(await (await import("node:fs/promises")).readFile(new URL("./physics-cases.json", import.meta.url), "utf8"));
  let worst = 0, pockets = 0;
  for (const c of cases) {
    const w = new L.World(); w.load(c.b); w.shoot(...c.s);
    let n = 0; while (w.moving() && n < 4800) { w.step(); n++; }
    for (let i = 0; i < 16; i++) {
      if ((c.a[i * 3] > 0.5) !== w.on[i]) { pockets++; continue; }
      if (w.on[i]) worst = Math.max(worst, Math.hypot(w.x[i] - c.a[i * 3 + 1], w.y[i] - c.a[i * 3 + 2]));
    }
  }
  check(pockets === 0 && worst < 0.5, `replay physics matches the app (${cases.length} shots, worst ${worst.toFixed(3)} mm)`);
}

// ---------------------------------------------------------------- mail, reporters, replays
{
  const target = "uBBBBBBBBBBB";
  const code = root.users[target].public.code;
  let r = await adminCall({ key: env.ADMIN_KEY, action: "mailSend", to: code, title: "你好", body: "欢迎来玩" });
  check(r.ok && root.mail[target] && Object.values(root.mail[target])[0].title === "你好", "mail to one player by friend code");
  r = await adminCall({ key: env.ADMIN_KEY, action: "mailSend", to: "", title: "公告", body: "维护通知" });
  check(r.ok && Object.values(root.mailAll).some((m) => m.title === "公告"), "mail to everyone");
  r = await adminCall({ key: env.ADMIN_KEY, action: "mailSend", to: "999999", title: "x", body: "y" });
  check(r.error === "找不到这个玩家", "mail to unknown code refused");
  r = await adminCall({ key: env.ADMIN_KEY, action: "mailList" });
  check(r.mails.length === 2, "sent mail listed");
  const all = r.mails.find((m) => m.to === "all");
  await adminCall({ key: env.ADMIN_KEY, action: "mailDelete", id: all.id });
  check(!root.mailAll || !root.mailAll[all.id], "broadcast mail recalled");
  r = await adminCall({ key: env.ADMIN_KEY, action: "list" });
  check(r.reporters && Object.values(r.reporters).every((x) => typeof x.filed === "number" && "games" in x), "reporters come with their stats");
  root.rooms = root.rooms || {};
  root.rooms.abcdef123456 = { p0: { uid: "a", name: "A" }, p1: { uid: "b", name: "B" }, moves: { m0: { a: 0, p: 1 } } };
  r = await adminCall({ key: env.ADMIN_KEY, action: "room", room: "abcdef123456" });
  check(r.room && r.room.moves.m0.p === 1, "admin can load a room for replay");
  r = await adminCall({ key: "nope", action: "room", room: "abcdef123456" });
  check(!!r.error, "room needs the admin key");
}

// ---------------------------------------------------------------- unique names
{
  await call("uAAAAAAAAAAA", "/register", { name: "阿明二号" });
  let r = await call("uCCCCCCCCCCC", "/register", { name: "阿明二号" });
  check(r.status === 409 && root.users.uCCCCCCCCCCC.public.name !== "阿明二号", "a name in use can't be taken");
  r = await call("uCCCCCCCCCCC", "/register", { name: "阿明二號 " });
  check(r.status === 200, "a different name is fine");
  r = await call("uDDDDDDDDDDD", "/register", { name: "玩家123456" });
  check(r.status === 409, "system-style names are reserved");
  await call("uAAAAAAAAAAA", "/register", { name: "阿明三号" });
  r = await call("uDDDDDDDDDDD", "/register", { name: "阿明二号" });
  check(r.status === 200, "an old name is released after a rename");
  await adminCall({ key: env.ADMIN_KEY, action: "resetName", target: "uDDDDDDDDDDD" });
  r = await call("uFFFFFFFFFFF", "/register", { name: "阿明二号" });
  check(r.status === 200, "a name reset by the admin is released");
  root.ranks.uLEGACY00000 = { r: 0, n: "老玩家" };
  r = await call("uEEEEEEEEEEE", "/register", { name: "老玩家" });
  check(r.status === 409, "names from before the index are protected too");
  r = await call("uEEEEEEEEEEE", "/register", { name: "ABC" });
  const r2 = await call("uDDDDDDDDDDD", "/register", { name: "abc" });
  check(r.status === 200 && r2.status === 409, "names are compared ignoring case");
}

// ---------------------------------------------------------------- shop, chests, coins
{
  const { CUES, CHESTS, chestPool, rollChest } = await import("../src/cues.js");
  // The app's catalogue must list exactly the server's cues.
  const java = await (await import("node:fs/promises")).readFile(new URL("../../app/src/main/java/com/iowexe/yixin/game/Cues.java", import.meta.url), "utf8");
  const javaIds = [...java.matchAll(/cue\("([a-z]+)"/g)].map((m) => m[1]);
  check(javaIds.length === CUES.length && CUES.every((c) => javaIds.includes(c.id)), `app and server list the same ${CUES.length} cues`);
  const srcName = { pass: "PASS", shop: "SHOP", chest: "CHEST" };
  const javaCues = Object.fromEntries([...java.matchAll(/cue\("([a-z]+)", "[^"]+", (\d), (PASS|SHOP|CHEST), (\d+)/g)].map((m) => [m[1], m]));
  check(CUES.every((c) => { const j = javaCues[c.id]; return j && +j[2] === c.rarity && j[3] === srcName[c.source] && +j[4] === (c.level || c.price || 0); }),
    "app and server agree on each cue's rarity, source, level and price");
  const jp = java.match(/CHEST_PRICES = \{([^}]+)\}/)[1].split(",").map(Number);
  const jo = [...java.match(/CHEST_ODDS = \{(.+)\};/)[1].matchAll(/\{([^}]+)\}/g)].map((m) => m[1].split(",").map(Number));
  check(jp[0] === CHESTS.basic.price && jp[1] === CHESTS.gold.price && JSON.stringify(jo) === JSON.stringify([CHESTS.basic.odds, CHESTS.gold.odds]),
    "odds and prices shown in the app match the server");
  for (const [id, c] of Object.entries(CHESTS)) check(c.odds.reduce((a, b) => a + b, 0) === 100, `${id} chest odds add up to 100%`);
  // Odds really follow the table.
  let seed = 7; const rnd = () => ((seed = (seed * 16807) % 2147483647) / 2147483647);
  const n = 20000, hits = [0, 0, 0, 0, 0];
  for (let i = 0; i < n; i++) hits[rollChest(CHESTS.gold, rnd).rarity]++;
  check(hits.every((h, k) => Math.abs(h / n * 100 - CHESTS.gold.odds[k]) < 1.2), "gold chest odds as published (" + hits.map((h) => (h / n * 100).toFixed(1)).join("/") + ")");

  const me = "uBBBBBBBBBBB";
  let r = await call(me, "/buy", { cue: "sakura" });
  check(r.status === 402, "can't buy without coins");
  const code = root.users[me].public.code;
  r = await adminCall({ key: env.ADMIN_KEY, action: "addCoins", to: code, amount: 1000 });
  check(r.coins >= 1000, "admin adds coins");
  const before = root.users[me].wallet.coins;
  r = await call(me, "/buy", { cue: "sakura" });
  check(r.status === 200 && root.users[me].wallet.inv.sakura && root.users[me].wallet.coins === before - 400, "buy a shop cue");
  r = await call(me, "/buy", { cue: "sakura" });
  check(r.status === 409, "can't buy the same cue twice");
  r = await call(me, "/buy", { cue: "galaxy" });
  check(r.status === 400, "chest-only cues can't be bought");
  r = await call(me, "/buy", { cue: "dragon" });
  check(r.status === 400, "pass cues can't be bought");

  env.TEST_RANDOM = () => 0.999;   // top of the table: the rarest result
  const c0 = root.users[me].wallet.coins;
  r = await call(me, "/chest", { chest: "basic" });
  check(r.status === 200 && r.body.rarity === 3 && root.users[me].wallet.inv[r.body.cue] && root.users[me].wallet.coins === c0 - 300, "basic chest gives a legendary at most");
  const got = r.body.cue;
  r = await call(me, "/chest", { chest: "basic" });
  if (r.body.cue === got) check(r.body.duplicate && r.body.refund === 1000, "duplicate refunds coins");
  delete env.TEST_RANDOM;
  root.users[me].wallet.coins = 100;
  r = await call(me, "/chest", { chest: "gold" });
  check(r.status === 402, "not enough coins for a chest");
  check(chestPool(0).length === 4 && chestPool(4).length === 3, "chest pools: 4 common, 3 mythic");

  // Clients can't write coins: the rules keep users/* server-only.
  const rules = JSON.parse(await (await import("node:fs/promises")).readFile(new URL("../database.rules.json", import.meta.url), "utf8"));
  check(rules.rules.users.$uid[".write"] === false && !rules.rules.users[".write"], "players can't write their wallet");
  check(Object.values(root.users).some((u) => u.wallet && u.wallet.coins > 0 && !(u.wallet.inv || {}).sakura), "finished games paid out coins");

  r = await adminCall({ key: env.ADMIN_KEY, action: "giveAll", to: code, coins: 5000 });
  check(r.ok && Object.keys(root.users[me].wallet.inv).length === CUES.length && root.users[me].wallet.coins >= 5000, "admin gives every cue");
}

console.log(failures ? `\n${failures} FAILED` : "\nall server tests passed");
process.exit(failures ? 1 : 0);

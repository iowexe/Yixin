// Script of the /admin page. Served to the browser as text via toString(): keep it self-contained.
export function adminClient() {
  const REASON = { name: "不当名字", cheat: "使用第三方程序", chat: "不当聊天内容" };
  const COLORS = ["#f4f1e6", "#f2c200", "#1e56c8", "#d7261e", "#5b2a86", "#f07b12", "#127a3c", "#7a1f1f", "#151515"];
  const $ = (id) => document.getElementById(id);
  const esc = (s) => String(s == null ? "" : s).replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
  const day = (t) => (t ? new Date(t).toLocaleDateString() : "—");
  const time = (t) => (t ? new Date(t).toLocaleString() : "—");

  async function api(body) {
    body.key = $("key").value;
    const r = await fetch(location.origin + "/admin", { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify(body) });
    const j = await r.json().catch(() => ({ error: "HTTP " + r.status }));
    if (j.error) throw new Error(j.error);
    return j;
  }
  const btn = (label, act, data, cls) => {
    let attrs = "";
    for (const [k, v] of Object.entries(data || {})) attrs += " data-" + k + '="' + esc(v) + '"';
    return '<button data-act="' + act + '"' + attrs + (cls ? ' class="' + cls + '"' : "") + ">" + label + "</button>";
  };

  // ---------------------------------------------------------------- reports
  let reporters = {};
  async function loadReports() {
    const out = $("out");
    out.textContent = "载入中…";
    try {
      const d = await api({ action: "list" });
      reporters = d.reporters || {};
      let h = "";
      const players = d.players.sort((a, b) => Object.keys(b.reports).length - Object.keys(a.reports).length);
      if (!players.length) h += '<p class="muted">目前没有检举。</p>';
      for (const p of players) {
        const m = p.mod || {};
        h += '<div class="card"><h2>' + esc(p.name) + ' <span class="muted">#' + esc(p.code) + " · 分数 " + (p.r || 0) + "</span></h2>";
        if (m.banned) h += '<span class="tag" style="background:#5a2a2a">已封禁</span>';
        if (m.mutedUntil > Date.now()) h += '<span class="tag">禁言到 ' + time(m.mutedUntil) + "</span>";
        for (const [key, r] of Object.entries(p.reports)) {
          const from = key.split("_")[0];
          const rp = reporters[from] || { name: "未知", filed: 0, reported: 0 };
          h += '<div class="r"><span class="tag">' + (REASON[r.reason] || r.reason) + "</span>" + time(r.t)
            + (r.handled ? " · 已自动处理" : "") + (r.text ? " · 内容：“" + esc(r.text) + "”" : "")
            + (r.room ? " " + btn("看回放", "replay", { room: r.room }) : ' <span class="muted">（没有对局记录）</span>') + "</div>";
          const suspicious = rp.filed >= 5 || (rp.games < 3 && rp.filed >= 2);
          h += '<div class="rep">举报人：<b>' + esc(rp.name) + "</b> #" + esc(rp.code) + " · Lv " + (rp.level || 1)
            + " · " + rp.games + " 场 " + rp.wins + " 胜 · 注册于 " + day(rp.created)
            + ' · <span class="' + (suspicious ? "warn" : "") + '">共举报别人 ' + rp.filed + " 次</span>"
            + " · 自己被举报 " + rp.reported + " 次" + (rp.banned ? ' · <span class="warn">已封禁</span>' : "")
            + (suspicious ? ' <span class="warn">（举报次数偏多，可能是恶意举报）</span>' : "")
            + "<br>" + (rp.banned ? btn("解封举报人", "unban", { uid: from }) : btn("封禁举报人", "ban", { uid: from }, "bad"))
            + btn("删除这条检举", "delReport", { uid: p.uid, key }) + "</div>";
        }
        h += "<div>" + (m.banned ? btn("解封", "unban", { uid: p.uid }) : btn("封号", "ban", { uid: p.uid }, "bad"))
          + btn("重置名字", "resetName", { uid: p.uid }) + btn("禁言 24 小时", "mute", { uid: p.uid })
          + btn("解除禁言", "unmute", { uid: p.uid }) + btn("分数归零", "resetScore", { uid: p.uid })
          + btn("清除全部检举", "clearReports", { uid: p.uid }) + "</div></div>";
      }
      const flags = Object.entries(d.flags || {});
      if (flags.length) {
        h += "<h1>可疑对局</h1>";
        for (const [room, f] of flags) {
          h += '<div class="card"><div>对局 ' + esc(room) + " · " + (f.note === "disputed" ? "双方结果不一致" : "物理结果对不上") + " · " + time(f.t)
            + " " + btn("看回放", "replay", { room }) + '</div><div class="r">' + esc(f.p0) + " vs " + esc(f.p1) + "</div>"
            + btn("封 P1", "ban", { uid: f.p0 }, "bad") + btn("封 P2", "ban", { uid: f.p1 }, "bad") + btn("忽略", "clearFlag", { room }) + "</div>";
        }
      }
      out.innerHTML = h;
    } catch (e) {
      out.textContent = "错误：" + e.message;
    }
  }

  // ---------------------------------------------------------------- mail
  async function loadMail() {
    const el = $("mail");
    try {
      const d = await api({ action: "mailList" });
      let h = "<h2>邮件</h2>";
      h += '<div class="row"><input id="mto" placeholder="收件人好友码（6 位）· 留空＝全体玩家" style="flex:1;min-width:260px"></div>';
      h += '<div class="row" style="margin-top:6px"><input id="mtitle" maxlength="40" placeholder="标题（最多 40 字）" style="flex:1"></div>';
      h += '<div class="row" style="margin-top:6px"><textarea id="mbody" maxlength="1000" rows="4" placeholder="内容（最多 1000 字）" style="flex:1"></textarea></div>';
      h += '<div class="row" style="margin-top:6px">' + btn("发送", "mailSend", {}, "ok") + '<span id="mstatus" class="muted"></span></div>';
      h += '<div class="r" style="margin-top:10px">已发送：</div>';
      if (!d.mails.length) h += '<div class="muted">还没有发送过邮件。</div>';
      for (const m of d.mails) {
        h += '<div class="r"><span class="tag">' + esc(m.toName) + "</span>" + esc(m.title) + ' <span class="muted">' + time(m.t) + "</span> "
          + btn("撤回", "mailDelete", { id: m.id }) + "</div>";
      }
      el.innerHTML = h;
    } catch (e) {
      el.innerHTML = '<h2>邮件</h2><div class="muted">错误：' + esc(e.message) + "</div>";
    }
  }

  // ---------------------------------------------------------------- test bots
  async function loadBots() {
    const el = $("bots");
    try {
      const d = await api({ action: "botsStatus" });
      let h = '<h2>测试机器人 <span class="muted">（正式上架前删除）</span></h2>';
      h += '<p>状态：<b style="color:' + (d.enabled ? "#6fe39b" : "#e07070") + '">' + (d.enabled ? "已开启" : "已关闭") + "</b> · 等待 "
        + '<input id="after" type="number" min="1" max="120" value="' + d.after + '" style="width:70px"> 秒没配到真人就配机器人 '
        + btn(d.enabled ? "关闭" : "开启", "botCfg", { on: String(!d.enabled) }) + btn("储存秒数", "botCfg", { on: String(d.enabled) }) + "</p>";
      h += "<p>" + btn("新增 10 个机器人", "botsCreate") + btn("删除全部机器人", "botsDelete", {}, "bad") + "</p>";
      if (!d.bots.length) h += '<div class="muted">目前没有机器人帐号。</div>';
      for (const b of d.bots) h += '<div class="r"><span class="tag">' + esc(b.name) + "</span>#" + esc(b.code) + " · 分数 " + b.r + " · " + b.games + " 场 " + b.wins + " 胜</div>";
      el.innerHTML = h;
    } catch (e) {
      el.innerHTML = '<h2>测试机器人</h2><div class="muted">错误：' + esc(e.message) + "</div>";
    }
  }

  function loadAll() { loadMail(); loadBots(); loadReports(); }

  // ---------------------------------------------------------------- replay
  const L = window.ReplayLib;
  const RAIL = 100, HOLES = [[-20, -20, 78], [L.W / 2, -36, 66], [L.W + 20, -20, 78], [-20, L.H + 20, 78], [L.W / 2, L.H + 36, 66], [L.W + 20, L.H + 20, 78]];
  let rp = null;   // { room, shots, i, world, anim }

  async function openReplay(roomId) {
    $("modal").style.display = "block";
    $("rtitle").textContent = "载入对局 " + roomId + "…";
    $("rinfo").textContent = "";
    $("chatlog").innerHTML = "";
    try {
      const { room } = await api({ action: "room", room: roomId });
      const moves = room.moves || {}, states = room.states || {};
      let last = -1;
      for (const k of Object.keys(moves).concat(Object.keys(states))) last = Math.max(last, parseInt(k.slice(1), 10));
      const shots = [];
      for (let n = 0; n <= last; n++) {
        const before = n === 0 ? room.init : states["s" + (n - 1)];
        shots.push({ n, move: moves["m" + n] || null, before: before || null, after: states["s" + n] || null });
      }
      const names = [room.p0 && room.p0.name, room.p1 && room.p1.name];
      rp = { room, shots, names, i: 0, world: new L.World(), anim: null, all: false };
      const res = room.result ? " · 结果：" + (room.result.winner === 0 ? names[0] : room.result.winner === 1 ? names[1] : "—") + " 胜" : "";
      $("rtitle").textContent = (room.mode === "ranked" ? "排名战" : "休闲池") + "  " + names[0] + " vs " + names[1] + "  · " + time(room.created) + res
        + (room.bot ? "（测试机器人局）" : "");
      const chats = Object.values(room.chat || {}).sort((a, b) => (a.t || 0) - (b.t || 0));
      $("chatlog").innerHTML = chats.length ? "<b>聊天记录</b><br>" + chats.map((c) => '<span class="tag">' + esc(names[c.by] || "?") + "</span>" + esc(c.text) + (c.t ? ' <span class="muted">' + time(c.t) + "</span>" : "")).join("<br>") : '<span class="muted">没有聊天记录</span>';
      if (!shots.length) { $("rinfo").textContent = "这局还没有任何出杆记录。"; draw(); return; }
      show(0);
    } catch (e) {
      $("rtitle").textContent = "无法载入：" + e.message;
    }
  }

  function show(i) {
    stop();
    rp.i = Math.max(0, Math.min(rp.shots.length - 1, i));
    const s = rp.shots[rp.i];
    const start = s.before || s.after;
    if (start) rp.world.load(start.balls);
    rp.aim = s.move;
    info();
    draw();
  }

  function info(extra) {
    const s = rp.shots[rp.i], m = s.move;
    const who = m ? (m.who != null ? m.who : m.by) : null;
    let t = "第 " + (rp.i + 1) + " / " + rp.shots.length + " 杆 · ";
    if (!m) t += "超时（没出杆）";
    else t += "出杆：" + esc(rp.names[who] || "?") + " · 力度 " + Math.round(m.p * 100) + "% · 塞球 " + m.sx.toFixed(2) + ", " + m.sy.toFixed(2)
      + (m.call >= 0 ? " · 指定袋 " + (m.call + 1) : "");
    if (!s.before) t += ' · <span class="warn">缺少出杆前的球位，无法播放动画</span>';
    if (extra) t += " · " + extra;
    $("rinfo").innerHTML = t;
  }

  function play() {
    stop();
    const s = rp.shots[rp.i], m = s.move;
    if (!s.before || !m) { if (s.after) rp.world.load(s.after.balls); draw(); if (rp.all) next(); return; }
    const w = rp.world;
    w.load(s.before.balls);
    if (m.cx >= 0) { w.on[0] = true; w.x[0] = m.cx; w.y[0] = m.cy; }
    rp.aim = null;
    w.shoot(m.a, m.p, m.sx, m.sy);
    let acc = 0, lastT = performance.now(), steps = 0;
    const tick = (now) => {
      acc += Math.min(0.1, (now - lastT) / 1000) * Number($("rspeed").value);
      lastT = now;
      while (acc >= L.DT && w.moving() && steps < 120 * 60) { w.step(); acc -= L.DT; steps++; }
      draw();
      if (w.moving() && steps < 120 * 60) { rp.anim = requestAnimationFrame(tick); return; }
      rp.anim = null;
      // The recorded result is what counted in the game; show it in case it differs.
      const potted = w.pocketed.map((i) => (i === 0 ? "母球" : String(i))).join("、") || "无";
      if (s.after) {
        let drift = 0;
        for (let i = 0; i < L.N; i++) if (w.on[i]) drift = Math.max(drift, Math.hypot(w.x[i] - s.after.balls[i * 3 + 1], w.y[i] - s.after.balls[i * 3 + 2]));
        w.load(s.after.balls);
        draw();
        info("进袋：" + potted + (drift > 5 ? ' · <span class="warn">回放与记录的结果差 ' + Math.round(drift) + " mm</span>" : ""));
      } else info("进袋：" + potted);
      if (rp.all) setTimeout(next, 700);
    };
    rp.anim = requestAnimationFrame((t) => { lastT = t; tick(t); });
  }
  function next() { if (rp.i < rp.shots.length - 1) { show(rp.i + 1); setTimeout(play, 400); } else rp.all = false; }
  function stop() { if (rp && rp.anim) cancelAnimationFrame(rp.anim); if (rp) rp.anim = null; }

  function draw() {
    const cv = $("cv"), c = cv.getContext("2d");
    const sc = cv.width / (L.W + 2 * RAIL);
    const sx = (x) => (x + RAIL) * sc, sy = (y) => (y + RAIL) * sc;
    c.fillStyle = "#000"; c.fillRect(0, 0, cv.width, cv.height);
    c.fillStyle = "#6b3e1e"; roundRect(c, 0, 0, (L.W + 2 * RAIL) * sc, (L.H + 2 * RAIL) * sc, 30); c.fill();
    c.fillStyle = "#1e7a46"; c.fillRect(sx(0), sy(0), L.W * sc, L.H * sc);
    c.fillStyle = "#0a0a0a";
    for (const h of HOLES) { c.beginPath(); c.arc(sx(h[0]), sy(h[1]), h[2] * sc, 0, Math.PI * 2); c.fill(); }
    c.fillStyle = "#fff"; c.font = Math.round(22 * sc * 2) + "px sans-serif"; c.textAlign = "center";
    for (let p = 0; p < 6; p++) c.fillText(String(p + 1), sx(HOLES[p][0]), sy(HOLES[p][1] < 0 ? -RAIL * 0.15 : L.H + RAIL * 0.6));
    if (!rp) return;
    const w = rp.world, r = L.R * sc;
    if (rp.aim && w.on[0]) {
      const m = rp.aim, x0 = m.cx >= 0 ? m.cx : w.x[0], y0 = m.cx >= 0 ? m.cy : w.y[0];
      c.strokeStyle = "rgba(255,255,255,.7)"; c.lineWidth = 2; c.setLineDash([8, 6]);
      c.beginPath(); c.moveTo(sx(x0), sy(y0)); c.lineTo(sx(x0 + Math.cos(m.a) * 900), sy(y0 + Math.sin(m.a) * 900)); c.stroke(); c.setLineDash([]);
    }
    for (let i = 0; i < L.N; i++) {
      if (!w.on[i]) continue;
      const x = sx(w.x[i]), y = sy(w.y[i]);
      c.fillStyle = "rgba(0,0,0,.35)"; c.beginPath(); c.arc(x + r * 0.2, y + r * 0.3, r, 0, Math.PI * 2); c.fill();
      c.fillStyle = i >= 9 ? COLORS[0] : COLORS[i]; c.beginPath(); c.arc(x, y, r, 0, Math.PI * 2); c.fill();
      if (i >= 9) { c.save(); c.beginPath(); c.arc(x, y, r, 0, Math.PI * 2); c.clip(); c.fillStyle = COLORS[i - 8]; c.fillRect(x - r, y - r * 0.55, 2 * r, r * 1.1); c.restore(); }
      if (i > 0) {
        c.fillStyle = "#fff"; c.beginPath(); c.arc(x, y, r * 0.5, 0, Math.PI * 2); c.fill();
        c.fillStyle = "#111"; c.font = "bold " + Math.round(r * 0.62) + "px sans-serif"; c.textAlign = "center"; c.textBaseline = "middle";
        c.fillText(String(i), x, y + 1);
      }
    }
    c.textBaseline = "alphabetic";
  }
  function roundRect(c, x, y, w, h, r) { c.beginPath(); c.moveTo(x + r, y); c.arcTo(x + w, y, x + w, y + h, r); c.arcTo(x + w, y + h, x, y + h, r); c.arcTo(x, y + h, x, y, r); c.arcTo(x, y, x + w, y, r); c.closePath(); }

  // ---------------------------------------------------------------- clicks
  document.addEventListener("click", async (e) => {
    const b = e.target.closest("[data-act]");
    if (!b) return;
    const d = b.dataset;
    try {
      switch (d.act) {
        case "load": loadAll(); break;
        case "replay": openReplay(d.room); break;
        case "rclose": stop(); if (rp) rp.all = false; $("modal").style.display = "none"; break;
        case "rprev": if (rp) { rp.all = false; show(rp.i - 1); } break;
        case "rnext": if (rp) { rp.all = false; show(rp.i + 1); } break;
        case "rplay": if (rp) { rp.all = false; show(rp.i); play(); } break;
        case "rall": if (rp) { rp.all = true; show(rp.i); play(); } break;
        case "pWallet": {
          const r = await api({ action: "wallet", to: $("pcode").value });
          $("pout").innerHTML = "<b>" + esc(r.name) + "</b> #" + esc(r.code) + " · 金币 " + r.coins + " · 拥有 " + r.cues.length + " 根球杆：" + esc(r.cues.join("、") || "（无）");
          break;
        }
        case "pGiveAll": {
          if (!confirm("给予这个玩家全部球杆和 " + $("pcoins").value + " 金币？")) return;
          const r = await api({ action: "giveAll", to: $("pcode").value, coins: Number($("pcoins").value) || 0 });
          $("pout").textContent = "已给予 " + r.name + "：共 " + r.cues + " 根球杆，金币 " + r.coins;
          break;
        }
        case "pAddCoins": {
          const r = await api({ action: "addCoins", to: $("pcode").value, amount: Number($("pcoins").value) || 0 });
          $("pout").textContent = r.name + " 现在有 " + r.coins + " 金币";
          break;
        }
        case "mailSend": {
          const to = $("mto").value.trim();
          if (!confirm(to ? "发送给好友码 " + to + "？" : "发送给全体玩家？")) return;
          const r = await api({ action: "mailSend", to, title: $("mtitle").value, body: $("mbody").value });
          alert("已发送给 " + r.toName);
          loadMail();
          break;
        }
        case "mailDelete": if (confirm("撤回这封邮件？玩家那边也会消失。")) { await api({ action: "mailDelete", id: d.id }); loadMail(); } break;
        case "botCfg": await api({ action: "botsConfig", enabled: d.on === "true", after: Number($("after").value) || 8 }); loadBots(); break;
        case "botsCreate": await api({ action: "botsCreate", count: 10 }); loadBots(); break;
        case "botsDelete": if (confirm("删除全部机器人帐号和它们的战绩？无法复原")) { await api({ action: "botsDelete" }); loadBots(); } break;
        case "clearFlag": await api({ action: "clearFlag", room: d.room }); loadReports(); break;
        case "delReport": await api({ action: "delReport", target: d.uid, report: d.key }); loadReports(); break;
        case "ban": if (confirm("确定封号？")) { await api({ action: "ban", target: d.uid }); loadReports(); } break;
        default: await api({ action: d.act, target: d.uid }); loadReports();
      }
    } catch (err) {
      alert(err.message);
    }
  });
  draw();
}

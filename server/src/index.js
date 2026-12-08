// Murmur sync server - Cloudflare Worker + KV
// POST /notes  { text }        -> save a note (auth required)
// GET  /notes                 -> list recent notes (auth required)
// DELETE /notes/<key>         -> delete a note (auth required)
// GET  /murmur.apk            -> download the Android app
// GET  /                      -> web viewer page

import { APK_BASE64 } from "./apk.js";

const CORS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET, POST, DELETE, OPTIONS",
  "Access-Control-Allow-Headers": "Content-Type, Authorization",
};

function json(data, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { "Content-Type": "application/json", ...CORS },
  });
}

function authorized(request, env, url) {
  const token = env.MURMUR_TOKEN;
  if (!token) return true; // dev mode without token
  const header = request.headers.get("Authorization") || "";
  const bearer = header.startsWith("Bearer ") ? header.slice(7) : "";
  const q = url.searchParams.get("token") || "";
  return bearer === token || q === token;
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (request.method === "OPTIONS") return new Response(null, { headers: CORS });

    if (url.pathname === "/health") return json({ ok: true });

    if (url.pathname === "/murmur.apk") {
      const bytes = Uint8Array.from(atob(APK_BASE64), (c) => c.charCodeAt(0));
      return new Response(bytes, {
        headers: {
          "Content-Type": "application/vnd.android.package-archive",
          "Content-Disposition": 'attachment; filename="murmur.apk"',
          ...CORS,
        },
      });
    }

    if (url.pathname === "/") {
      return new Response(viewerHtml, {
        headers: { "Content-Type": "text/html; charset=utf-8" },
      });
    }

    if (!authorized(request, env, url)) return json({ error: "unauthorized" }, 401);

    if (url.pathname === "/notes" && request.method === "POST") {
      let body;
      try {
        body = await request.json();
      } catch {
        return json({ error: "invalid json" }, 400);
      }
      const text = (body.text || "").toString().trim();
      if (!text) return json({ error: "empty text" }, 400);
      const now = Date.now();
      const key = "note:" + String(now).padStart(13, "0") + ":" + Math.random().toString(36).slice(2, 8);
      await env.NOTES.put(
        key,
        JSON.stringify({
          text,
          createdAt: now,
          device: (body.device || "phone").toString().slice(0, 40),
        })
      );
      return json({ ok: true, key });
    }

    if (url.pathname === "/notes" && request.method === "GET") {
      const list = await env.NOTES.list({ prefix: "note:", limit: 500 });
      const keys = list.keys.map((k) => k.name).sort().reverse().slice(0, 100);
      const notes = [];
      for (const k of keys) {
        const v = await env.NOTES.get(k);
        if (v) {
          try {
            notes.push({ key: k, ...JSON.parse(v) });
          } catch {}
        }
      }
      return json({ notes });
    }

    if (url.pathname.startsWith("/notes/") && request.method === "DELETE") {
      const key = decodeURIComponent(url.pathname.slice("/notes/".length));
      await env.NOTES.delete(key);
      return json({ ok: true });
    }

    return json({ error: "not found" }, 404);
  },
};

const viewerHtml = `<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Murmur</title>
<style>
  :root {
    color-scheme: dark;
    --bg: #0B0B0D;
    --surface: #121215;
    --surface-2: #17171B;
    --line: #232329;
    --line-strong: #303038;
    --text: #EDEDEF;
    --muted: #9A9AA2;
    --faint: #5C5C66;
    --btn-bg: #EDEDEF;
    --btn-text: #0B0B0D;
  }
  @media (prefers-color-scheme: light) {
    :root {
      color-scheme: light;
      --bg: #F7F7F5;
      --surface: #FFFFFF;
      --surface-2: #F0F0EE;
      --line: #E4E4E0;
      --line-strong: #D2D2CC;
      --text: #161618;
      --muted: #66666E;
      --faint: #9A9AA0;
      --btn-bg: #161618;
      --btn-text: #F7F7F5;
    }
  }
  * { box-sizing: border-box; }
  body {
    margin: 0; background: var(--bg); color: var(--text);
    font: 15px/1.55 system-ui, -apple-system, "Segoe UI", Roboto, sans-serif;
  }
  .mono, h1, .pill, .btn, .chip, .section-label, .section-count, .note .idx,
  .empty, footer, input, .tokenbar p {
    font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, "Cascadia Mono", monospace;
  }
  header { border-bottom: 1px solid var(--line); }
  .header-inner {
    max-width: 760px; margin: 0 auto; padding: 22px 20px;
    display: flex; align-items: center; gap: 16px; flex-wrap: wrap;
  }
  .brand { min-width: 200px; flex: 1; }
  .brand h1 {
    margin: 0; font-size: 13px; font-weight: 600;
    letter-spacing: .24em; text-transform: uppercase;
  }
  .brand p { margin: 5px 0 0; font-size: 12px; color: var(--muted); }
  .actions { margin-left: auto; display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
  .pill {
    font-size: 10px; letter-spacing: .08em; text-transform: uppercase;
    color: var(--muted); padding: 7px 11px; border-radius: 999px;
    background: var(--surface-2); border: 1px solid var(--line);
    white-space: nowrap;
  }
  .pill::before { content: "● "; color: #4ADE80; }
  .pill.off::before { color: #F87171; }
  .btn {
    display: inline-block; text-decoration: none; cursor: pointer;
    font-size: 12px; font-weight: 500; line-height: 1;
    padding: 9px 13px; border-radius: 8px;
    border: 1px solid var(--line-strong); background: transparent; color: var(--muted);
    transition: color .12s, border-color .12s, opacity .12s;
  }
  .btn:hover { color: var(--text); border-color: var(--faint); }
  .btn-primary {
    background: var(--btn-bg); color: var(--btn-text); border-color: var(--btn-bg);
  }
  .btn-primary:hover { opacity: .85; color: var(--btn-text); border-color: var(--btn-bg); }

  .tokenbar { max-width: 760px; margin: 20px auto 0; padding: 0 20px; display: none; }
  .token-inner {
    background: var(--surface); border: 1px solid var(--line);
    border-radius: 12px; padding: 16px;
  }
  .tokenbar p { margin: 0 0 10px; font-size: 11px; color: var(--muted); }
  .tokenbar .row { display: flex; gap: 8px; }
  input {
    flex: 1; padding: 10px 12px; font-size: 13px;
    background: var(--surface-2); color: inherit;
    border: 1px solid var(--line); border-radius: 8px; outline: none;
    transition: border-color .12s;
  }
  input:focus { border-color: var(--faint); }
  button {
    cursor: pointer; font-family: inherit; color: inherit;
    transition: color .12s, border-color .12s, background .12s;
  }

  main { max-width: 760px; margin: 0 auto; padding: 28px 20px 90px; }
  .section-head {
    display: flex; align-items: center; justify-content: space-between;
    margin-bottom: 12px;
  }
  .section-label {
    margin: 0; font-size: 10px; letter-spacing: .18em;
    text-transform: uppercase; color: var(--faint);
  }
  .section-count {
    font-size: 10px; color: var(--muted);
    background: var(--surface-2); border: 1px solid var(--line);
    border-radius: 999px; padding: 2px 8px;
  }
  .note {
    position: relative;
    background: var(--surface); border: 1px solid var(--line);
    border-radius: 12px; padding: 16px 18px; margin-bottom: 10px;
    transition: border-color .15s;
  }
  .note:hover { border-color: var(--line-strong); }
  .note .idx {
    position: absolute; top: 16px; right: 16px;
    font-size: 10px; color: var(--faint);
  }
  .note .text { margin: 0; padding-right: 30px; white-space: pre-wrap; line-height: 1.6; }
  .meta { display: flex; align-items: center; gap: 8px; margin-top: 14px; flex-wrap: wrap; }
  .chip {
    font-size: 10px; color: var(--muted);
    background: var(--surface-2); border: 1px solid var(--line);
    border-radius: 999px; padding: 3px 9px;
  }
  .meta .spacer { flex: 1; }
  .copy {
    font-size: 11px; padding: 6px 11px; border-radius: 8px;
    background: var(--surface-2); border: 1px solid var(--line-strong); color: var(--text);
  }
  .copy:hover { border-color: var(--faint); }
  .copy.copied { color: #4ADE80; border-color: rgba(74,222,128,.4); }
  .del {
    font-size: 11px; padding: 6px 9px; border-radius: 8px;
    background: transparent; border: 1px solid transparent; color: var(--faint);
  }
  .del:hover { color: #F87171; border-color: rgba(248,113,113,.35); background: rgba(248,113,113,.08); }

  .empty {
    background: var(--surface); border: 1px dashed var(--line-strong);
    border-radius: 12px; padding: 70px 20px; text-align: center;
    color: var(--muted); font-size: 13px;
  }
  .empty p { margin: 0 0 8px; }
  .empty .hint { font-size: 11px; color: var(--faint); }

  footer { border-top: 1px solid var(--line); }
  .footer-inner {
    max-width: 760px; margin: 0 auto; padding: 18px 20px;
    font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
    font-size: 10px; color: var(--faint);
  }
  @media (max-width: 520px) {
    .header-inner { padding: 16px; }
    .actions { width: 100%; justify-content: space-between; }
  }
</style>
</head>
<body>
<header>
  <div class="header-inner">
    <div class="brand">
      <h1>Murmur</h1>
      <p>speak on your phone - read here</p>
    </div>
    <div class="actions">
      <span id="status" class="pill">connecting</span>
      <a class="btn btn-primary" href="/murmur.apk">get the android app</a>
    </div>
  </div>
</header>

<section id="tokenbar" class="tokenbar">
  <div class="token-inner">
    <p>private space - paste your murmur token once:</p>
    <div class="row">
      <input id="token" type="password" placeholder="mr-..." autocomplete="off">
      <button class="btn btn-primary" id="savetoken">unlock</button>
    </div>
  </div>
</section>

<main>
  <div class="section-head">
    <p class="section-label">notes</p>
    <span id="count" class="section-count">00</span>
  </div>
  <div id="notes"></div>
</main>

<footer>
  <div class="footer-inner">notes stay in your own cloudflare account</div>
</footer>

<script>
(function () {
  var qToken = new URLSearchParams(location.search).get("token");
  if (qToken) {
    localStorage.setItem("murmur_token", qToken);
    history.replaceState(null, "", "/");
  }
  var token = localStorage.getItem("murmur_token") || "";
  var tokenbar = document.getElementById("tokenbar");
  var tokenInput = document.getElementById("token");
  var statusEl = document.getElementById("status");
  var notesEl = document.getElementById("notes");
  var countEl = document.getElementById("count");
  var lastJson = "";

  if (!token) tokenbar.style.display = "block";
  document.getElementById("savetoken").onclick = function () {
    token = tokenInput.value.trim();
    localStorage.setItem("murmur_token", token);
    tokenbar.style.display = "none";
    refresh();
  };

  function authHeader() { return token ? { "Authorization": "Bearer " + token } : {}; }

  function ago(ts) {
    var s = Math.max(1, Math.round((Date.now() - ts) / 1000));
    if (s < 60) return s + "s ago";
    var m = Math.round(s / 60);
    if (m < 60) return m + "m ago";
    var h = Math.round(m / 60);
    if (h < 24) return h + "h ago";
    return Math.round(h / 24) + "d ago";
  }

  function pad(n) { return n < 10 ? "0" + n : "" + n; }

  function copyText(t, btn) {
    function done() {
      btn.classList.add("copied");
      btn.textContent = "copied";
      setTimeout(function () { btn.classList.remove("copied"); btn.textContent = "copy"; }, 1400);
    }
    if (navigator.clipboard && window.isSecureContext) {
      navigator.clipboard.writeText(t).then(done);
    } else {
      var ta = document.createElement("textarea");
      ta.value = t; document.body.appendChild(ta); ta.select();
      try { document.execCommand("copy"); done(); } catch (e) {}
      document.body.removeChild(ta);
    }
  }

  function el(tag, cls, txt) {
    var e = document.createElement(tag);
    if (cls) e.className = cls;
    if (txt !== undefined) e.textContent = txt;
    return e;
  }

  function render(notes) {
    countEl.textContent = pad(notes.length);
    notesEl.innerHTML = "";
    if (!notes.length) {
      var empty = el("div", "empty");
      empty.appendChild(el("p", null, "> no notes yet"));
      empty.appendChild(el("p", "hint", "tap the mic in the app, speak, hit save"));
      notesEl.appendChild(empty);
      return;
    }
    notes.forEach(function (n, i) {
      var card = el("article", "note");
      card.appendChild(el("span", "idx", pad(i + 1)));
      card.appendChild(el("p", "text", n.text));
      var meta = el("div", "meta");
      meta.appendChild(el("span", "chip", ago(n.createdAt)));
      if (n.device) meta.appendChild(el("span", "chip", n.device));
      meta.appendChild(el("span", "spacer"));
      var copy = el("button", "copy", "copy");
      copy.onclick = function () { copyText(n.text, copy); };
      var del = el("button", "del", "delete");
      del.onclick = function () {
        fetch("/notes/" + encodeURIComponent(n.key), { method: "DELETE", headers: authHeader() })
          .then(refresh);
      };
      meta.appendChild(copy);
      meta.appendChild(del);
      card.appendChild(meta);
      notesEl.appendChild(card);
    });
  }

  function refresh() {
    fetch("/notes", { headers: authHeader() })
      .then(function (r) {
        if (r.status === 401) {
          tokenbar.style.display = "block";
          statusEl.textContent = "token needed";
          statusEl.classList.add("off");
          throw new Error("unauthorized");
        }
        return r.json();
      })
      .then(function (data) {
        statusEl.textContent = "live";
        statusEl.classList.remove("off");
        var j = JSON.stringify(data.notes);
        if (j !== lastJson) { lastJson = j; render(data.notes); }
      })
      .catch(function () {
        if (token) {
          statusEl.textContent = "reconnecting";
          statusEl.classList.add("off");
        }
      });
  }

  refresh();
  setInterval(refresh, 3000);
})();
</script>
</body>
</html>`;

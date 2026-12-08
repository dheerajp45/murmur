// Murmur sync server - Cloudflare Worker + KV
// Multi-user: each person signs up and gets their own private note space.
//
// POST /auth/signup {username,password} -> {token, username}
// POST /auth/login  {username,password} -> {token, username}
// POST /auth/logout                    -> ok (auth required)
// GET  /auth/me                        -> {username} (auth required)
// POST /notes  { text }                -> save a note (auth required)
// GET  /notes                          -> list my notes (auth required)
// DELETE /notes/<key>                  -> delete my note (auth required)
// GET  /murmur.apk                     -> download the Android app
// GET  /                               -> web viewer page

import { APK_BASE64 } from "./apk.js";

const CORS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET, POST, DELETE, OPTIONS",
  "Access-Control-Allow-Headers": "Content-Type, Authorization",
};

const SESSION_DAYS = 30;
const USERNAME_RE = /^[a-z0-9_-]{3,30}$/;

function json(data, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { "Content-Type": "application/json", ...CORS },
  });
}

function randomHex(bytes) {
  const a = new Uint8Array(bytes);
  crypto.getRandomValues(a);
  return Array.from(a, (b) => b.toString(16).padStart(2, "0")).join("");
}

function b64ToBytes(b64) {
  return Uint8Array.from(atob(b64), (c) => c.charCodeAt(0));
}

function bytesToB64(bytes) {
  return btoa(String.fromCharCode(...bytes));
}

async function hashPassword(password, saltB64) {
  const enc = new TextEncoder();
  const key = await crypto.subtle.importKey(
    "raw",
    enc.encode(password),
    "PBKDF2",
    false,
    ["deriveBits"]
  );
  const bits = await crypto.subtle.deriveBits(
    { name: "PBKDF2", hash: "SHA-256", salt: b64ToBytes(saltB64), iterations: 100000 },
    key,
    256
  );
  return bytesToB64(new Uint8Array(bits));
}

async function getUser(env, username) {
  const raw = await env.NOTES.get("user:" + username);
  if (!raw) return null;
  try {
    return JSON.parse(raw);
  } catch {
    return null;
  }
}

async function createSession(env, username) {
  const token = randomHex(24);
  const now = Date.now();
  await env.NOTES.put(
    "session:" + token,
    JSON.stringify({ username, createdAt: now, expiresAt: now + SESSION_DAYS * 86400000 }),
    { expirationTtl: SESSION_DAYS * 86400 }
  );
  return token;
}

function bearer(request) {
  const header = request.headers.get("Authorization") || "";
  return header.startsWith("Bearer ") ? header.slice(7) : "";
}

async function sessionUser(request, env) {
  const token = bearer(request);
  if (!token) return null;
  const raw = await env.NOTES.get("session:" + token);
  if (!raw) return null;
  try {
    const s = JSON.parse(raw);
    if (s.expiresAt < Date.now()) {
      await env.NOTES.delete("session:" + token);
      return null;
    }
    return s.username;
  } catch {
    return null;
  }
}

async function readBody(request) {
  try {
    return await request.json();
  } catch {
    return null;
  }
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

    // ---- auth ----
    if (url.pathname === "/auth/signup" && request.method === "POST") {
      const body = await readBody(request);
      if (!body) return json({ error: "invalid json" }, 400);
      const username = (body.username || "").toString().trim().toLowerCase();
      const password = (body.password || "").toString();
      if (!USERNAME_RE.test(username))
        return json({ error: "username: 3-30 chars, letters/numbers/-/_ only" }, 400);
      if (password.length < 6) return json({ error: "password must be at least 6 characters" }, 400);
      if (await getUser(env, username)) return json({ error: "username already taken" }, 409);
      const salt = bytesToB64(crypto.getRandomValues(new Uint8Array(16)));
      const hash = await hashPassword(password, salt);
      await env.NOTES.put(
        "user:" + username,
        JSON.stringify({ username, salt, hash, createdAt: Date.now() })
      );
      const token = await createSession(env, username);
      return json({ token, username });
    }

    if (url.pathname === "/auth/login" && request.method === "POST") {
      const body = await readBody(request);
      if (!body) return json({ error: "invalid json" }, 400);
      const username = (body.username || "").toString().trim().toLowerCase();
      const password = (body.password || "").toString();
      const user = await getUser(env, username);
      if (!user) return json({ error: "wrong username or password" }, 401);
      const hash = await hashPassword(password, user.salt);
      if (hash !== user.hash) return json({ error: "wrong username or password" }, 401);
      const token = await createSession(env, username);
      return json({ token, username });
    }

    if (url.pathname === "/auth/logout" && request.method === "POST") {
      const token = bearer(request);
      if (token) await env.NOTES.delete("session:" + token);
      return json({ ok: true });
    }

    // ---- Google OAuth ----
    if (url.pathname === "/auth/google/start") {
      const clientId = env.GOOGLE_CLIENT_ID;
      if (!clientId) {
        return new Response("Google login is not configured on the server yet.", { status: 500 });
      }
      const state = randomHex(16);
      const redirect = url.searchParams.get("redirect") === "app" ? "app" : "web";
      await env.NOTES.put("oauthstate:" + state, JSON.stringify({ redirect }), { expirationTtl: 600 });
      const cb = new URL("/auth/google/callback", url.origin).toString();
      const authUrl = new URL("https://accounts.google.com/o/oauth2/v2/auth");
      authUrl.searchParams.set("client_id", clientId);
      authUrl.searchParams.set("redirect_uri", cb);
      authUrl.searchParams.set("response_type", "code");
      authUrl.searchParams.set("scope", "openid email profile");
      authUrl.searchParams.set("state", state);
      authUrl.searchParams.set("prompt", "select_account");
      return Response.redirect(authUrl.toString(), 302);
    }

    if (url.pathname === "/auth/google/callback") {
      const state = url.searchParams.get("state") || "";
      const code = url.searchParams.get("code") || "";
      const rawState = await env.NOTES.get("oauthstate:" + state);
      if (rawState) await env.NOTES.delete("oauthstate:" + state);
      if (!rawState || !code) {
        return new Response("Login failed - please try again from the app or website.", { status: 400 });
      }
      let redirect = "web";
      try {
        redirect = JSON.parse(rawState).redirect === "app" ? "app" : "web";
      } catch {}
      const clientId = env.GOOGLE_CLIENT_ID;
      const clientSecret = env.GOOGLE_CLIENT_SECRET;
      if (!clientId || !clientSecret) {
        return new Response("Google login is not configured on the server yet.", { status: 500 });
      }
      const cb = new URL("/auth/google/callback", url.origin).toString();
      const tokenRes = await fetch("https://oauth2.googleapis.com/token", {
        method: "POST",
        headers: { "Content-Type": "application/x-www-form-urlencoded" },
        body: new URLSearchParams({
          code,
          client_id: clientId,
          client_secret: clientSecret,
          redirect_uri: cb,
          grant_type: "authorization_code",
        }),
      });
      if (!tokenRes.ok) {
        return new Response("Google token exchange failed - please try again.", { status: 400 });
      }
      const tokens = await tokenRes.json();
      const infoRes = await fetch("https://www.googleapis.com/oauth2/v2/userinfo", {
        headers: { Authorization: "Bearer " + tokens.access_token },
      });
      if (!infoRes.ok) return new Response("Could not read your Google profile.", { status: 400 });
      const info = await infoRes.json();
      const email = (info.email || "").toString().toLowerCase();
      if (!email) return new Response("Your Google account has no email.", { status: 400 });
      const userKey = "user:google:" + info.id;
      if (!(await env.NOTES.get(userKey))) {
        await env.NOTES.put(
          userKey,
          JSON.stringify({ username: email, name: info.name || email, createdAt: Date.now() })
        );
      }
      const token = await createSession(env, email);
      if (redirect === "app") {
        return Response.redirect(
          "murmur://auth?token=" + encodeURIComponent(token) + "&username=" + encodeURIComponent(email),
          302
        );
      }
      return Response.redirect("/?token=" + encodeURIComponent(token), 302);
    }

    // ---- everything below needs a session ----
    const username = await sessionUser(request, env);
    if (!username) return json({ error: "unauthorized" }, 401);

    if (url.pathname === "/auth/me") return json({ username });

    const prefix = "note:" + username + ":";

    if (url.pathname === "/notes" && request.method === "POST") {
      const body = await readBody(request);
      if (!body) return json({ error: "invalid json" }, 400);
      const text = (body.text || "").toString().trim();
      if (!text) return json({ error: "empty text" }, 400);
      const now = Date.now();
      const key = prefix + String(now).padStart(13, "0") + ":" + randomHex(3);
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
      const list = await env.NOTES.list({ prefix, limit: 500 });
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
      if (!key.startsWith(prefix)) return json({ error: "not your note" }, 403);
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
  h1, .pill, .btn, .chip, .section-label, .section-count, .note .idx,
  .empty, footer, input, .mono {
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
  .btn-link { border: none; background: none; padding: 0; color: var(--muted); text-decoration: underline; }
  .btn-link:hover { color: var(--text); }

  .authwrap { max-width: 380px; margin: 70px auto 0; padding: 0 20px; }
  .authcard {
    background: var(--surface); border: 1px solid var(--line);
    border-radius: 12px; padding: 22px;
  }
  .authcard h2 { margin: 0 0 4px; font-size: 14px; letter-spacing: .02em; }
  .authcard .sub { margin: 0 0 18px; font-size: 12px; color: var(--muted); }
  .authcard label { display: block; font-size: 10px; letter-spacing: .14em;
    text-transform: uppercase; color: var(--faint); margin: 12px 0 6px;
    font-family: ui-monospace, Menlo, Consolas, monospace; }
  input {
    width: 100%; padding: 10px 12px; font-size: 13px;
    background: var(--surface-2); color: inherit;
    border: 1px solid var(--line); border-radius: 8px; outline: none;
    transition: border-color .12s;
  }
  input:focus { border-color: var(--faint); }
  .authcard .btn-primary { width: 100%; margin-top: 18px; padding: 11px; text-align: center; }
  .authcard .swap { margin: 14px 0 0; font-size: 12px; color: var(--muted); text-align: center; }
  .autherr { min-height: 18px; margin: 10px 0 0; font-size: 12px; color: #F87171; }

  main { max-width: 760px; margin: 0 auto; padding: 28px 20px 90px; }
  .section-head { display: flex; align-items: center; justify-content: space-between; margin-bottom: 12px; }
  .section-label { margin: 0; font-size: 10px; letter-spacing: .18em; text-transform: uppercase; color: var(--faint); }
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
  .note .idx { position: absolute; top: 16px; right: 16px; font-size: 10px; color: var(--faint); }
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
    font-size: 10px; color: var(--faint);
    font-family: ui-monospace, Menlo, Consolas, monospace;
  }
  .hidden { display: none !important; }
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
      <span id="status" class="pill off">offline</span>
      <a class="btn btn-primary" href="/murmur.apk">get the android app</a>
      <button id="logout" class="btn hidden">log out</button>
    </div>
  </div>
</header>

<section id="authwrap" class="authwrap hidden">
  <div class="authcard">
    <h2>Welcome</h2>
    <p class="sub">Log in with Google to see your notes.</p>
    <a id="authbtn" class="btn btn-primary" style="display:block;text-align:center;padding:12px"
       href="/auth/google/start?redirect=web">continue with Google</a>
    <p id="autherr" class="autherr"></p>
  </div>
</section>

<main id="main" class="hidden">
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
    localStorage.setItem("murmur_session", qToken);
    history.replaceState(null, "", "/");
  }
  var session = localStorage.getItem("murmur_session") || "";
  var username = localStorage.getItem("murmur_user") || "";

  var statusEl = document.getElementById("status");
  var authwrap = document.getElementById("authwrap");
  var mainEl = document.getElementById("main");
  var logoutBtn = document.getElementById("logout");
  var notesEl = document.getElementById("notes");
  var countEl = document.getElementById("count");
  var authErr = document.getElementById("autherr");
  var lastJson = "";

  function authHeader() { return session ? { "Authorization": "Bearer " + session } : {}; }

  function showAuth() {
    session = ""; username = "";
    localStorage.removeItem("murmur_session");
    localStorage.removeItem("murmur_user");
    authwrap.classList.remove("hidden");
    mainEl.classList.add("hidden");
    logoutBtn.classList.add("hidden");
    statusEl.textContent = "signed out";
    statusEl.classList.add("off");
  }

  function showNotes() {
    authwrap.classList.add("hidden");
    mainEl.classList.remove("hidden");
    logoutBtn.classList.remove("hidden");
    lastJson = "";
    loadMe();
    refresh();
  }

  function loadMe() {
    fetch("/auth/me", { headers: authHeader() })
      .then(function (r) {
        if (r.status === 401) { showAuth(); throw new Error("unauthorized"); }
        return r.json();
      })
      .then(function (d) {
        username = d.username;
        localStorage.setItem("murmur_user", username);
      })
      .catch(function () {});
  }

  logoutBtn.onclick = function () {
    fetch("/auth/logout", { method: "POST", headers: authHeader() }).then(showAuth);
  };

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
    if (!session) return;
    fetch("/notes", { headers: authHeader() })
      .then(function (r) {
        if (r.status === 401) { showAuth(); throw new Error("unauthorized"); }
        return r.json();
      })
      .then(function (data) {
        statusEl.textContent = "live - " + username;
        statusEl.classList.remove("off");
        var j = JSON.stringify(data.notes);
        if (j !== lastJson) { lastJson = j; render(data.notes); }
      })
      .catch(function () {
        if (session) {
          statusEl.textContent = "reconnecting";
          statusEl.classList.add("off");
        }
      });
  }

  if (session) showNotes(); else showAuth();
  setInterval(refresh, 3000);
})();
</script>
</body>
</html>`;

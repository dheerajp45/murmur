var __defProp = Object.defineProperty;
var __name = (target, value) => __defProp(target, "name", { value, configurable: true });

// src/index.js
var CORS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET, POST, DELETE, OPTIONS",
  "Access-Control-Allow-Headers": "Content-Type, Authorization"
};
function json(data, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { "Content-Type": "application/json", ...CORS }
  });
}
__name(json, "json");
function authorized(request, env, url) {
  const token = env.MURMUR_TOKEN;
  if (!token) return true;
  const header = request.headers.get("Authorization") || "";
  const bearer = header.startsWith("Bearer ") ? header.slice(7) : "";
  const q = url.searchParams.get("token") || "";
  return bearer === token || q === token;
}
__name(authorized, "authorized");
var src_default = {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (request.method === "OPTIONS") return new Response(null, { headers: CORS });
    if (url.pathname === "/health") return json({ ok: true });
    if (url.pathname === "/") {
      return new Response(viewerHtml, {
        headers: { "Content-Type": "text/html; charset=utf-8" }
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
          device: (body.device || "phone").toString().slice(0, 40)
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
          } catch {
          }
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
  }
};
var viewerHtml = `<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Murmur - your spoken notes</title>
<style>
  :root { color-scheme: dark; }
  * { box-sizing: border-box; }
  body { margin: 0; font-family: system-ui, -apple-system, "Segoe UI", Roboto, sans-serif;
         background: #0f1115; color: #e7e9ee; }
  header { padding: 20px 24px; border-bottom: 1px solid #23262e; display: flex;
           align-items: baseline; gap: 12px; flex-wrap: wrap; }
  h1 { margin: 0; font-size: 20px; letter-spacing: .3px; }
  h1 span { color: #8a8f9c; font-weight: 400; font-size: 13px; margin-left: 8px; }
  #status { margin-left: auto; font-size: 12px; color: #8a8f9c; }
  #tokenbar { padding: 14px 24px; display: none; gap: 8px; align-items: center;
              border-bottom: 1px solid #23262e; }
  #tokenbar input { flex: 1; max-width: 420px; padding: 8px 10px; border-radius: 8px;
                    border: 1px solid #2c303a; background: #151821; color: inherit; }
  button { cursor: pointer; border: 1px solid #2c303a; background: #1b1f29; color: inherit;
           border-radius: 8px; padding: 8px 12px; font-size: 13px; }
  button:hover { background: #232838; }
  button.primary { background: #5b5bd6; border-color: #5b5bd6; }
  main { max-width: 820px; margin: 0 auto; padding: 20px 24px 80px; }
  .note { background: #151821; border: 1px solid #23262e; border-radius: 12px;
          padding: 14px 16px; margin-bottom: 12px; }
  .note .text { white-space: pre-wrap; line-height: 1.5; font-size: 15px; }
  .note .meta { display: flex; align-items: center; gap: 10px; margin-top: 10px;
                font-size: 12px; color: #8a8f9c; }
  .note .meta .spacer { flex: 1; }
  .empty { color: #8a8f9c; text-align: center; padding: 60px 0; }
  .copied { color: #4ade80 !important; }
</style>
</head>
<body>
<header>
  <h1>Murmur<span>speak on your phone, read here</span></h1>
  <div id="status">connecting...</div>
</header>
<div id="tokenbar">
  <input id="token" type="password" placeholder="Paste your Murmur token">
  <button class="primary" id="savetoken">Save</button>
</div>
<main id="notes"><div class="empty">Loading...</div></main>
<script>
(function () {
  var token = localStorage.getItem("murmur_token") || "";
  var tokenbar = document.getElementById("tokenbar");
  var tokenInput = document.getElementById("token");
  var statusEl = document.getElementById("status");
  var notesEl = document.getElementById("notes");
  var lastJson = "";

  if (!token) tokenbar.style.display = "flex";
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

  function copyText(t, btn) {
    function done() {
      var old = btn.textContent;
      btn.textContent = "Copied!";
      btn.classList.add("copied");
      setTimeout(function () { btn.textContent = old; btn.classList.remove("copied"); }, 1200);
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

  function render(notes) {
    if (!notes.length) {
      notesEl.innerHTML = '<div class="empty">No notes yet. Tap the mic in the Murmur app, speak, and hit Save.</div>';
      return;
    }
    notesEl.innerHTML = "";
    notes.forEach(function (n) {
      var div = document.createElement("div");
      div.className = "note";
      var p = document.createElement("div");
      p.className = "text";
      p.textContent = n.text;
      var meta = document.createElement("div");
      meta.className = "meta";
      var when = document.createElement("span");
      when.textContent = ago(n.createdAt) + " - " + new Date(n.createdAt).toLocaleString();
      var spacer = document.createElement("span");
      spacer.className = "spacer";
      var copy = document.createElement("button");
      copy.textContent = "Copy";
      copy.onclick = function () { copyText(n.text, copy); };
      var del = document.createElement("button");
      del.textContent = "Delete";
      del.onclick = function () {
        fetch("/notes/" + encodeURIComponent(n.key), { method: "DELETE", headers: authHeader() })
          .then(refresh);
      };
      meta.appendChild(when); meta.appendChild(spacer); meta.appendChild(copy); meta.appendChild(del);
      div.appendChild(p); div.appendChild(meta);
      notesEl.appendChild(div);
    });
  }

  function refresh() {
    fetch("/notes", { headers: authHeader() })
      .then(function (r) {
        if (r.status === 401) {
          tokenbar.style.display = "flex";
          statusEl.textContent = "token needed";
          throw new Error("unauthorized");
        }
        return r.json();
      })
      .then(function (data) {
        statusEl.textContent = "live - updated " + new Date().toLocaleTimeString();
        var j = JSON.stringify(data.notes);
        if (j !== lastJson) { lastJson = j; render(data.notes); }
      })
      .catch(function () {
        statusEl.textContent = "offline - retrying...";
      });
  }

  refresh();
  setInterval(refresh, 3000);
})();
<\/script>
</body>
</html>`;

// ../../../../../AppData/Roaming/npm/node_modules/wrangler/templates/middleware/middleware-ensure-req-body-drained.ts
var drainBody = /* @__PURE__ */ __name(async (request, env, _ctx, middlewareCtx) => {
  try {
    return await middlewareCtx.next(request, env);
  } finally {
    try {
      if (request.body !== null && !request.bodyUsed) {
        const reader = request.body.getReader();
        while (!(await reader.read()).done) {
        }
      }
    } catch (e) {
      console.error("Failed to drain the unused request body.", e);
    }
  }
}, "drainBody");
var middleware_ensure_req_body_drained_default = drainBody;

// ../../../../../AppData/Roaming/npm/node_modules/wrangler/templates/middleware/middleware-miniflare3-json-error.ts
function reduceError(e) {
  return {
    name: e?.name,
    message: e?.message ?? String(e),
    stack: e?.stack,
    cause: e?.cause === void 0 ? void 0 : reduceError(e.cause)
  };
}
__name(reduceError, "reduceError");
var jsonError = /* @__PURE__ */ __name(async (request, env, _ctx, middlewareCtx) => {
  try {
    return await middlewareCtx.next(request, env);
  } catch (e) {
    const error = reduceError(e);
    return Response.json(error, {
      status: 500,
      headers: { "MF-Experimental-Error-Stack": "true" }
    });
  }
}, "jsonError");
var middleware_miniflare3_json_error_default = jsonError;

// .wrangler/tmp/bundle-hS0enJ/middleware-insertion-facade.js
var __INTERNAL_WRANGLER_MIDDLEWARE__ = [
  middleware_ensure_req_body_drained_default,
  middleware_miniflare3_json_error_default
];
var middleware_insertion_facade_default = src_default;

// ../../../../../AppData/Roaming/npm/node_modules/wrangler/templates/middleware/common.ts
var __facade_middleware__ = [];
function __facade_register__(...args) {
  __facade_middleware__.push(...args.flat());
}
__name(__facade_register__, "__facade_register__");
function __facade_invokeChain__(request, env, ctx, dispatch, middlewareChain) {
  const [head, ...tail] = middlewareChain;
  const middlewareCtx = {
    dispatch,
    next(newRequest, newEnv) {
      return __facade_invokeChain__(newRequest, newEnv, ctx, dispatch, tail);
    }
  };
  return head(request, env, ctx, middlewareCtx);
}
__name(__facade_invokeChain__, "__facade_invokeChain__");
function __facade_invoke__(request, env, ctx, dispatch, finalMiddleware) {
  return __facade_invokeChain__(request, env, ctx, dispatch, [
    ...__facade_middleware__,
    finalMiddleware
  ]);
}
__name(__facade_invoke__, "__facade_invoke__");

// .wrangler/tmp/bundle-hS0enJ/middleware-loader.entry.ts
var __Facade_ScheduledController__ = class ___Facade_ScheduledController__ {
  constructor(scheduledTime, cron, noRetry) {
    this.scheduledTime = scheduledTime;
    this.cron = cron;
    this.#noRetry = noRetry;
  }
  static {
    __name(this, "__Facade_ScheduledController__");
  }
  #noRetry;
  noRetry() {
    if (!(this instanceof ___Facade_ScheduledController__)) {
      throw new TypeError("Illegal invocation");
    }
    this.#noRetry();
  }
};
function wrapExportedHandler(worker) {
  if (__INTERNAL_WRANGLER_MIDDLEWARE__ === void 0 || __INTERNAL_WRANGLER_MIDDLEWARE__.length === 0) {
    return worker;
  }
  for (const middleware of __INTERNAL_WRANGLER_MIDDLEWARE__) {
    __facade_register__(middleware);
  }
  const fetchDispatcher = /* @__PURE__ */ __name(function(request, env, ctx) {
    if (worker.fetch === void 0) {
      throw new Error("Handler does not export a fetch() function.");
    }
    return worker.fetch(request, env, ctx);
  }, "fetchDispatcher");
  return {
    ...worker,
    fetch(request, env, ctx) {
      const dispatcher = /* @__PURE__ */ __name(function(type, init) {
        if (type === "scheduled" && worker.scheduled !== void 0) {
          const controller = new __Facade_ScheduledController__(
            Date.now(),
            init.cron ?? "",
            () => {
            }
          );
          return worker.scheduled(controller, env, ctx);
        }
      }, "dispatcher");
      return __facade_invoke__(request, env, ctx, dispatcher, fetchDispatcher);
    }
  };
}
__name(wrapExportedHandler, "wrapExportedHandler");
function wrapWorkerEntrypoint(klass) {
  if (__INTERNAL_WRANGLER_MIDDLEWARE__ === void 0 || __INTERNAL_WRANGLER_MIDDLEWARE__.length === 0) {
    return klass;
  }
  for (const middleware of __INTERNAL_WRANGLER_MIDDLEWARE__) {
    __facade_register__(middleware);
  }
  return class extends klass {
    #fetchDispatcher = /* @__PURE__ */ __name((request, env, ctx) => {
      this.env = env;
      this.ctx = ctx;
      if (super.fetch === void 0) {
        throw new Error("Entrypoint class does not define a fetch() function.");
      }
      return super.fetch(request);
    }, "#fetchDispatcher");
    #dispatcher = /* @__PURE__ */ __name((type, init) => {
      if (type === "scheduled" && super.scheduled !== void 0) {
        const controller = new __Facade_ScheduledController__(
          Date.now(),
          init.cron ?? "",
          () => {
          }
        );
        return super.scheduled(controller);
      }
    }, "#dispatcher");
    fetch(request) {
      return __facade_invoke__(
        request,
        this.env,
        this.ctx,
        this.#dispatcher,
        this.#fetchDispatcher
      );
    }
  };
}
__name(wrapWorkerEntrypoint, "wrapWorkerEntrypoint");
var WRAPPED_ENTRY;
if (typeof middleware_insertion_facade_default === "object") {
  WRAPPED_ENTRY = wrapExportedHandler(middleware_insertion_facade_default);
} else if (typeof middleware_insertion_facade_default === "function") {
  WRAPPED_ENTRY = wrapWorkerEntrypoint(middleware_insertion_facade_default);
}
var middleware_loader_entry_default = WRAPPED_ENTRY;
export {
  __INTERNAL_WRANGLER_MIDDLEWARE__,
  middleware_loader_entry_default as default
};
//# sourceMappingURL=index.js.map

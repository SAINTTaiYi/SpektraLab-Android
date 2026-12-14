/**
 * SpektraLab update manifest service.
 *
 * One job: tell an installed build what the newest release is, and whether a
 * byte-level patch from *its* version exists. The page, `/latest.json` and the
 * APK mirror stay on `spektralab-update`; this Worker is mounted under
 * `/api/*` so adding it cannot change a byte of what 839 and 1071 already read.
 *
 * Bindings: DB (D1, spektralab-logs) + SPEKTRALAB_KV (fallback manifest) +
 * ADMIN_TOKEN (secret, for POST /admin/release).
 */

const CACHE_SECONDS = 300;

function json(body, status, extra) {
  return new Response(typeof body === "string" ? body : JSON.stringify(body), {
    status: status || 200,
    headers: {
      "content-type": "application/json; charset=utf-8",
      "cache-control": "no-store",
      ...(extra || {}),
    },
  });
}

function groupOf(note) {
  const s = String(note || "");
  if (s.startsWith("新增") || s.startsWith("增加")) return "added";
  if (s.startsWith("优化") || s.startsWith("改进") || s.startsWith("提升")) return "improved";
  if (s.startsWith("修复") || s.startsWith("修正")) return "fixed";
  return "other";
}

function titleOf(note) {
  return String(note || "")
    .replace(/^(新增|增加|优化|改进|提升|修复|修正)\s*[·•:：丨|]\s*/, "")
    .replace(/^下载地址.*$/, "");
}

function changelogOf(notes) {
  const out = [];
  for (const n of notes || []) {
    const title = titleOf(n);
    if (!title) continue;
    const at = title.indexOf("：");
    out.push({
      group: groupOf(n),
      title: at > 0 ? title.slice(0, at) : title,
      desc: at > 0 ? title.slice(at + 1) : "",
    });
  }
  return out;
}

function releaseResponse(row, patch, manualUrl) {
  let changelog = [];
  try { changelog = JSON.parse(row.changelog || "[]"); } catch (e) { changelog = []; }
  return {
    versionCode: row.version_code,
    versionName: row.version_name,
    buildDate: row.build_date || "",
    summary: row.summary || "",
    changelog,
    manualUrl: row.manual_url || manualUrl,
    full: {
      url: row.full_url,
      size: row.full_size,
      sha256: row.full_sha256,
    },
    patch: patch ? {
      fromVersionCode: patch.from_code,
      url: patch.url,
      size: patch.size,
      sha256: patch.sha256,
    } : null,
  };
}

async function fallback(env, origin) {
  // The old endpoint is still the source of truth until the first release is
  // written to D1. It has no patch, so a client gets a full download.
  const raw = await env.SPEKTRALAB_KV.get("latest");
  let o = {};
  try { o = JSON.parse(raw || "{}"); } catch (e) { o = {}; }
  const code = Number(o.latest_version_code || 0);
  if (!code) return null;
  const fullUrl = origin + "/gh/apk";
  return {
    versionCode: code,
    versionName: o.latest_version_name || String(code),
    buildDate: (o.updated_at || "").slice(0, 10),
    summary: o.headline || "",
    changelog: changelogOf(o.notes || []),
    manualUrl: origin + "/download",
    full: {
      url: fullUrl,
      size: Number(o.apk_size || 0),
      sha256: o.apk_sha256 || "",
    },
    patch: null,
  };
}

export default {
  async fetch(request, env, ctx) {
    const url = new URL(request.url);

    if (request.method === "OPTIONS") return new Response(null, { status: 204 });

    if (url.pathname === "/api/update/latest") {
      if (request.method !== "GET" && request.method !== "HEAD") return json({ error: "method" }, 405);
      const vc = parseInt(url.searchParams.get("vc") || "0", 10) || 0;
      const abi = url.searchParams.get("abi") || "arm64-v8a";
      const key = new Request(url.origin + "/__update/" + vc + "/" + abi);
      try {
        const hit = await caches.default.match(key);
        if (hit) return hit;
      } catch (e) { }

      let body = null;
      try {
        if (env.DB) {
          const row = await env.DB.prepare(
            "SELECT version_code, version_name, build_date, summary, changelog, " +
            "full_url, full_size, full_sha256, manual_url FROM releases " +
            "ORDER BY version_code DESC LIMIT 1").first();
          if (row) {
            let patch = null;
            if (vc > 0 && vc < row.version_code) {
              patch = await env.DB.prepare(
                "SELECT from_code, url, size, sha256 FROM patches " +
                "WHERE from_code = ? AND to_code = ?").bind(vc, row.version_code).first();
            }
            body = releaseResponse(row, patch || null, url.origin + "/download");
          }
        }
      } catch (e) {
        body = null;
      }
      if (!body) {
        try { body = await fallback(env, url.origin); } catch (e) { body = null; }
      }
      if (!body) return json({ error: "no release" }, 503);

      const bytes = new TextEncoder().encode(JSON.stringify(body));
      const headers = {
        "content-type": "application/json; charset=utf-8",
        "content-length": String(bytes.byteLength),
        "cache-control": "public, max-age=" + CACHE_SECONDS,
        "access-control-allow-origin": "*",
      };
      try {
        ctx.waitUntil(caches.default.put(key, new Response(bytes.slice(0), { headers })));
      } catch (e) { }
      return new Response(bytes, { headers });
    }

    if (url.pathname === "/admin/release") {
      if (request.method !== "POST") return json({ error: "method" }, 405);
      const auth = request.headers.get("authorization") || "";
      if (!env.ADMIN_TOKEN || auth !== "Bearer " + env.ADMIN_TOKEN) return json({ error: "unauthorized" }, 401);
      if (!env.DB) return json({ error: "no DB binding" }, 503);
      const text = await request.text();
      if (!text || text.length > 64 * 1024) return json({ error: "body" }, 400);
      let p;
      try { p = JSON.parse(text); } catch (e) { return json({ error: "json" }, 400); }

      const code = Number(p.versionCode | 0);
      const name = String(p.versionName || "");
      const full = p.full || {};
      if (!code || !name || !full.url || !full.sha256 || !(Number(full.size) > 0)) {
        return json({ error: "versionCode/versionName/full{url,size,sha256} required" }, 400);
      }
      const changelog = Array.isArray(p.changelog) ? p.changelog : [];
      try {
        await env.DB.prepare(
          "INSERT INTO releases(version_code, version_name, build_date, summary, changelog, " +
          "full_url, full_size, full_sha256, manual_url, ts) VALUES(?,?,?,?,?,?,?,?,?,?) " +
          "ON CONFLICT(version_code) DO UPDATE SET version_name=excluded.version_name, " +
          "build_date=excluded.build_date, summary=excluded.summary, changelog=excluded.changelog, " +
          "full_url=excluded.full_url, full_size=excluded.full_size, " +
          "full_sha256=excluded.full_sha256, manual_url=excluded.manual_url, ts=excluded.ts")
          .bind(code, name, String(p.buildDate || ""), String(p.summary || ""),
                JSON.stringify(changelog), String(full.url), Number(full.size),
                String(full.sha256), String(p.manualUrl || ""), Date.now()).run();

        const patches = Array.isArray(p.patches) ? p.patches.slice(0, 40) : [];
        await env.DB.prepare("DELETE FROM patches WHERE to_code = ?").bind(code).run();
        for (const x of patches) {
          const from = Number(x.fromVersionCode | 0);
          if (!from || !x.url || !x.sha256 || !(Number(x.size) > 0)) continue;
          await env.DB.prepare(
            "INSERT INTO patches(from_code, to_code, url, size, sha256, ts) " +
            "VALUES(?,?,?,?,?,?) ON CONFLICT(from_code,to_code) DO UPDATE SET " +
            "url=excluded.url, size=excluded.size, sha256=excluded.sha256, ts=excluded.ts")
            .bind(from, code, String(x.url), Number(x.size), String(x.sha256), Date.now()).run();
        }
        // Keep the manifest small: the newest five *releases* survive; every source
        // of the newest release is kept (up to 40), which is what a tester on an
        // unreleased build needs.
        await env.DB.prepare(
          "DELETE FROM patches WHERE to_code < (SELECT version_code FROM releases " +
          "ORDER BY version_code DESC LIMIT 1 OFFSET 4)").run();
      } catch (e) {
        return json({ error: "db: " + e }, 500);
      }
      return json({ ok: true, versionCode: code, patches: (p.patches || []).length });
    }

    return json({ error: "not found" }, 404);
  },
};

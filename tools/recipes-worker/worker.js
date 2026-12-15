// SpektraLab public recipe index. Append-only, no accounts, D1.
const CORS = {
  "access-control-allow-origin": "*",
  "access-control-allow-headers": "content-type, x-owner",
  "access-control-allow-methods": "GET,POST,DELETE,OPTIONS",
};
const J = (o, s = 200, c = 0) => new Response(JSON.stringify(o), {
  status: s,
  headers: {
    "content-type": "application/json; charset=utf-8",
    "cache-control": c ? "public, max-age=" + c : "no-store",
    ...CORS,
  },
});
function clean(v, n) {
  let out = "";
  for (const ch of String(v == null ? "" : v)) {
    const c = ch.codePointAt(0);
    out += c < 32 || c === 127 ? " " : ch;
  }
  return out.replace(/\s+/g, " ").trim().slice(0, n);
}
// **The controls' own ranges, not a guess.** 相机曝光 is a ±4 EV slider,
// 颗粒 0..2 and 光晕 0..4; the schema used to stop at ±3 / 0..1, so a preset
// fired at +4 EV and 1.8 grain was filed as 3 and 1 -- and the app, reading
// the row back, printed the clamped number as if it were the picture's.
// `tempK` / `contrast` / `sat` already travel divided by 100 (the -1..1 those
// fields are written in), so their ranges stay.
const RANGES = { ev: [-4, 4], grain: [0, 2], halation: [0, 4], tempK: [-1, 1], contrast: [-1, 1], sat: [-1, 1] };
function params(p) {
  const o = {};
  if (!p || typeof p !== "object") return o;
  for (const k of Object.keys(RANGES)) {
    const v = Number(p[k]);
    if (Number.isFinite(v)) o[k] = Math.round(Math.max(RANGES[k][0], Math.min(RANGES[k][1], v)) * 1000) / 1000;
  }
  const lat = Math.trunc(Number(p.latitude));
  o.latitude = Number.isFinite(lat) ? Math.max(0, Math.min(4, lat)) : 1;
  return o;
}
function swatches(a) {
  if (!Array.isArray(a)) return [];
  return a.slice(0, 4)
    .map((x) => String(x).replace(/[^0-9a-fA-F]/g, "").slice(0, 6).toUpperCase())
    .filter((x) => x.length === 6);
}
const ID = /^[a-zA-Z0-9_-]{6,64}$/;
export default {
  async fetch(req, env, ctx) {
    const u = new URL(req.url);
    if (req.method === "OPTIONS") return new Response(null, { status: 204, headers: CORS });
    try {
      if (u.pathname === "/health") {
        const r = await env.DB.prepare("SELECT COUNT(*) AS n, COALESCE(MAX(ts),0) AS last FROM recipes WHERE hidden=0").first();
        return J({ ok: true, recipes: r ? r.n : 0, last: r ? r.last : 0 }, 200, 30);
      }
      if (req.method === "GET" && u.pathname === "/recipes") {
        const n = Math.max(1, Math.min(100, parseInt(u.searchParams.get("limit") || "60", 10) || 60));
        const rows = await env.DB.prepare(
          "SELECT id,ts,title,base,film,print,author,body,uses,img,descr FROM recipes WHERE hidden=0 ORDER BY ts DESC LIMIT ?"
        ).bind(n).all();
        return J({ ok: true, recipes: rows.results || [] }, 200, 60);
      }
      if (req.method === "POST" && u.pathname === "/recipes") {
        const raw = await req.text();
        // 16 KB: a filed look is 2.6-7.7 KB of JSON; a nine-number row is tiny.
        if (raw.length > 16384) return J({ ok: false, error: "too_large" }, 413);
        let o;
        try { o = JSON.parse(raw); } catch (e) { return J({ ok: false, error: "bad_json" }, 400); }
        const id = String(o.id || "");
        if (!ID.test(id)) return J({ ok: false, error: "bad_id" }, 400);
        const title = clean(o.title, 48);
        const base = clean(o.base, 64);
        const film = clean(o.film, 64);
        const print = clean(o.print, 64);
        const author = clean(o.author, 24) || "@SPK";
        // The note the author leaves on the recipe: what it is for, what it does
        // to skin, what to try it on. 200 characters is a paragraph.
        const descr = clean(o.descr, 200);
        // **The only credential in the system.** There are no accounts; this is
        // the token the submitter keeps, and the only way to take their own
        // recipe down again. Never returned by any GET.
        const owner = String(o.owner || "").replace(/[^0-9a-fA-F]/g, "").slice(0, 64);
        if (!title) return J({ ok: false, error: "bad_title" }, 400);
        if (!base || !film) return J({ ok: false, error: "bad_stock" }, 400);
        const now = Date.now();
        const recent = await env.DB.prepare("SELECT COUNT(*) AS n FROM recipes WHERE ts > ?").bind(now - 3600000).first();
        if (recent && recent.n > 120) return J({ ok: false, error: "busy" }, 429);
        const total = await env.DB.prepare("SELECT COUNT(*) AS n FROM recipes").first();
        if (total && total.n > 20000) return J({ ok: false, error: "full" }, 507);
        // **The whole preset, not only the nine numbers (989).** A look is the
        // export page's full document; rows filed before this have none and
        // keep applying their nine numbers.
        const look = (o.look && typeof o.look === "object" && !Array.isArray(o.look)) ? o.look : null;
        const body = JSON.stringify(look
          ? { params: params(o.params), swatches: swatches(o.swatches), look }
          : { params: params(o.params), swatches: swatches(o.swatches) });
        if (body.length > 14000) return J({ ok: false, error: "too_large" }, 413);
        const ts = Math.trunc(Number(o.ts));
        const when = Number.isFinite(ts) && ts > 1500000000000 && ts < now + 86400000 ? ts : now;
        await env.DB.prepare(
          "INSERT OR IGNORE INTO recipes (id,ts,title,base,film,print,author,body,uses,hidden,descr,owner) VALUES (?,?,?,?,?,?,?,?,0,0,?,?)"
        ).bind(id, when, title, base, film, print, author, body, descr, owner).run();
        const row = await env.DB.prepare("SELECT uses FROM recipes WHERE id=?").bind(id).first();
        return J({ ok: true, id, uses: row ? row.uses : 0 });
      }
      // ── the compare strip ────────────────────────────────────────────
      //
      // One JPEG per recipe: two full frames side by side, original | graded,
      // so the slider can crop either half and stay pixel-locked to the other.
      // The bytes live in KV, never in D1 -- D1's free tier is billed by rows
      // read, and a 90 KB blob on every SELECT would be the whole bill. D1
      // keeps one flag.
      //
      // Written once: an id is a recipe, and letting a second write replace the
      // picture on someone else's row is not a trade this makes.
      const im = u.pathname.match(/^\/img\/([a-zA-Z0-9_-]{6,64})$/);
      if (im) {
        const key = "img:" + im[1];
        const cache = caches.default;
        if (req.method === "GET") {
          const hit = await cache.match(req);
          if (hit) return hit;
          const body = await env.IMG.get(key, "arrayBuffer");
          if (!body) return J({ ok: false, error: "no_image" }, 404);
          const res = new Response(body, {
            headers: {
              "content-type": "image/jpeg",
              "cache-control": "public, max-age=31536000, immutable",
              "access-control-allow-origin": "*",
            },
          });
          ctx.waitUntil(cache.put(req, res.clone()));
          return res;
        }
        if (req.method === "POST") {
          const len = Number(req.headers.get("content-length") || "0");
          if (len > 400 * 1024) return J({ ok: false, error: "too_large" }, 413);
          const buf = new Uint8Array(await req.arrayBuffer());
          if (buf.length < 1024 || buf.length > 400 * 1024) return J({ ok: false, error: "bad_size" }, 400);
          if (buf[0] !== 0xFF || buf[1] !== 0xD8 || buf[2] !== 0xFF) return J({ ok: false, error: "not_jpeg" }, 415);
          const row = await env.DB.prepare("SELECT img FROM recipes WHERE id=?").bind(im[1]).first();
          if (!row) return J({ ok: false, error: "no_recipe" }, 404);
          if (row.img) return J({ ok: false, error: "exists" }, 409);
          await env.IMG.put(key, buf);
          await env.DB.prepare("UPDATE recipes SET img=1 WHERE id=?").bind(im[1]).run();
          return J({ ok: true, bytes: buf.length }, 200);
        }
        return J({ ok: false, error: "method" }, 405);
      }
      const m = u.pathname.match(/^\/recipes\/([a-zA-Z0-9_-]{6,64})\/use$/);
      if (req.method === "POST" && m) {
        // **`?d=-1` takes the like back.** The count floors at zero, so a
        // retried unlike cannot drive a row negative, and the row's own number
        // is always what the next list shows.
        const d = Number(u.searchParams.get("d") || "1") < 0 ? -1 : 1;
        await env.DB.prepare("UPDATE recipes SET uses=MAX(0, uses+?) WHERE id=? AND hidden=0").bind(d, m[1]).run();
        const row = await env.DB.prepare("SELECT uses FROM recipes WHERE id=?").bind(m[1]).first();
        return J({ ok: true, uses: row ? row.uses : null });
      }

      // ── taking one's own recipe down ────────────────────────────────
      //
      // Only the submitter can: the token they were handed at upload travels in
      // `x-owner`. A wrong or missing token answers 403 without saying whether
      // the row exists, and the compare strip goes with the row.
      const del = u.pathname.match(/^\/recipes\/([a-zA-Z0-9_-]{6,64})$/);
      if (req.method === "DELETE" && del) {
        const owner = String(req.headers.get("x-owner") || "").replace(/[^0-9a-fA-F]/g, "").slice(0, 64);
        if (!owner) return J({ ok: false, error: "no_owner" }, 403);
        const row = await env.DB.prepare("SELECT owner FROM recipes WHERE id=?").bind(del[1]).first();
        if (!row || !row.owner || row.owner !== owner) return J({ ok: false, error: "not_yours" }, 403);
        await env.DB.prepare("DELETE FROM recipes WHERE id=?").bind(del[1]).run();
        try { await env.IMG.delete("img:" + del[1]); } catch (e) { /* the row is already gone */ }
        return J({ ok: true });
      }
      return J({ ok: false, error: "not_found" }, 404);
    } catch (e) {
      return J({ ok: false, error: "server", detail: String((e && e.message) || e) }, 500);
    }
  },
};

// Cadangan Multi Akun. Sesi login diterima hanya dalam bentuk terenkripsi (vault).
// Binding: DB (D1), secret: SYNC_TOKEN.
const KEEP = 20;
const MAX_BODY = 512 * 1024;
const THEMES = ["SYSTEM", "LIGHT", "DARK"];
const STATUSES = ["UNKNOWN", "AVAILABLE", "LIMITED", "LOGGED_OUT"];

const reply = (status, body) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { "content-type": "application/json", "cache-control": "no-store" },
  });

async function authorized(request, env) {
  if (!env.SYNC_TOKEN) return false;
  const encode = (s) => crypto.subtle.digest("SHA-256", new TextEncoder().encode(s));
  const [a, b] = await Promise.all([
    encode(request.headers.get("authorization") || ""),
    encode("Bearer " + env.SYNC_TOKEN),
  ]);
  const x = new Uint8Array(a), y = new Uint8Array(b);
  let diff = 0;
  for (let i = 0; i < x.length; i++) diff |= x[i] ^ y[i];
  return diff === 0;
}

const isText = (v, max) => typeof v === "string" && v.length > 0 && v.length <= max;

// Hanya kolom yang dikenal yang disimpan, agar data lain (misalnya cookie) tidak ikut.
function cleanAccounts(list) {
  if (!Array.isArray(list) || list.length < 1 || list.length > 50) return null;
  const out = [];
  for (const a of list) {
    if (!a || !/^acc_\d{1,20}$/.test(a.id) || !isText(a.name, 200)) return null;
    if (!STATUSES.includes(a.status)) return null;
    if (!Number.isInteger(a.percent) || a.percent < -1 || a.percent > 100) return null;
    if (!Number.isSafeInteger(a.resetAt) || a.resetAt < 0) return null;
    out.push({ id: a.id, name: a.name, status: a.status, percent: a.percent, resetAt: a.resetAt });
  }
  return out;
}

export default {
  async fetch(request, env) {
    if (new URL(request.url).pathname !== "/v1/backup") return reply(404, { error: "not_found" });
    if (!(await authorized(request, env))) return reply(401, { error: "unauthorized" });
    try {
      if (request.method === "GET") {
        const row = await env.DB.prepare(
          "SELECT created_at, device, theme, accounts, vault FROM backups ORDER BY id DESC LIMIT 1",
        ).first();
        if (!row) return reply(404, { error: "no_backup" });
        return reply(200, {
          updatedAt: row.created_at,
          device: row.device,
          theme: row.theme,
          accounts: JSON.parse(row.accounts),
          vault: row.vault,
        });
      }
      if (request.method === "PUT") {
        const raw = await request.text();
        if (raw.length > MAX_BODY) return reply(413, { error: "too_large" });
        let body;
        try { body = JSON.parse(raw); } catch { return reply(400, { error: "bad_json" }); }
        const accounts = cleanAccounts(body?.accounts);
        if (!accounts || !THEMES.includes(body.theme) || !isText(body.device, 100) ||
            !isText(body.vault, MAX_BODY) || body.vault.length < 60 ||
            !/^[A-Za-z0-9+/]+={0,2}$/.test(body.vault)) {
          return reply(400, { error: "bad_data" });
        }
        const now = Date.now();
        await env.DB.batch([
          env.DB.prepare(
            "INSERT INTO backups (created_at, device, theme, accounts, vault) VALUES (?, ?, ?, ?, ?)",
          ).bind(now, body.device, body.theme, JSON.stringify(accounts), body.vault),
          env.DB.prepare(
            "DELETE FROM backups WHERE id NOT IN (SELECT id FROM backups ORDER BY id DESC LIMIT ?)",
          ).bind(KEEP),
        ]);
        return reply(200, { updatedAt: now });
      }
      return reply(405, { error: "method_not_allowed" });
    } catch (e) {
      console.error(e);
      return reply(500, { error: "server_error" });
    }
  },
};

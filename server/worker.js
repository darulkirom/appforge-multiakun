// Cadangan dan papan tugas Multi Akun. Sesi login diterima hanya dalam bentuk terenkripsi (vault).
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

const ACCOUNT = /^acc_\d{1,20}$/;
const TEAM = /^team_\d{1,20}$/;
const TASK_STATUSES = ["TODO", "DOING", "DONE"];

async function readJson(request) {
  const raw = await request.text();
  if (raw.length > MAX_BODY) return null;
  try {
    const body = JSON.parse(raw);
    return body && typeof body === "object" && !Array.isArray(body) ? body : null;
  } catch {
    return null;
  }
}

async function board(env) {
  const teams = await env.DB.prepare("SELECT id, name, lead, members FROM teams ORDER BY id").all();
  const tasks = await env.DB.prepare(
    "SELECT id, team_id, account_id, title, body, status, result, chat_url, updated_at FROM tasks ORDER BY id",
  ).all();
  return reply(200, {
    teams: teams.results.map((t) => ({ ...t, members: JSON.parse(t.members) })),
    tasks: tasks.results.map((t) => ({
      id: t.id, teamId: t.team_id, accountId: t.account_id, title: t.title, body: t.body,
      status: t.status, result: t.result, chatUrl: t.chat_url, updatedAt: t.updated_at,
    })),
  });
}

async function teamRoute(request, env, id) {
  if (request.method === "DELETE") {
    await env.DB.batch([
      env.DB.prepare("DELETE FROM tasks WHERE team_id = ?").bind(id),
      env.DB.prepare("DELETE FROM teams WHERE id = ?").bind(id),
    ]);
    return reply(200, {});
  }
  if (request.method !== "PUT") return reply(405, { error: "method_not_allowed" });
  const body = await readJson(request);
  const members = body?.members;
  if (!body || !isText(body.name, 60) || !Array.isArray(members) || members.length < 1 ||
      members.length > 50 || !members.every((m) => typeof m === "string" && ACCOUNT.test(m)) ||
      new Set(members).size !== members.length || !members.includes(body.lead)) {
    return reply(400, { error: "bad_data" });
  }
  await env.DB.prepare(
    "INSERT INTO teams (id, name, lead, members) VALUES (?, ?, ?, ?) " +
    "ON CONFLICT(id) DO UPDATE SET name = excluded.name, lead = excluded.lead, members = excluded.members",
  ).bind(id, body.name, body.lead, JSON.stringify(members)).run();
  return reply(200, {});
}

// Kolom tugas: nama di API, nama kolom, dan syarat nilainya.
const TASK_FIELDS = [
  ["accountId", "account_id", (v) => typeof v === "string" && ACCOUNT.test(v)],
  ["title", "title", (v) => isText(v, 120)],
  ["body", "body", (v) => isText(v, 20000)],
  ["status", "status", (v) => TASK_STATUSES.includes(v)],
  ["result", "result", (v) => typeof v === "string" && v.length <= 100000],
  ["chatUrl", "chat_url", (v) => typeof v === "string" && v.length <= 500 &&
    (v === "" || v.startsWith("https://claude.ai/chat/"))],
];

async function isMember(env, teamId, accountId) {
  const team = await env.DB.prepare("SELECT members FROM teams WHERE id = ?").bind(teamId).first();
  return !!team && JSON.parse(team.members).includes(accountId);
}

async function createTask(request, env) {
  if (request.method !== "POST") return reply(405, { error: "method_not_allowed" });
  const body = await readJson(request);
  const required = TASK_FIELDS.slice(0, 3);
  if (!body || !required.every(([key, , ok]) => ok(body[key])) ||
      !(await isMember(env, body.teamId, body.accountId))) {
    return reply(400, { error: "bad_data" });
  }
  await env.DB.prepare(
    "INSERT INTO tasks (team_id, account_id, title, body, status, result, chat_url, updated_at) " +
    "VALUES (?, ?, ?, ?, 'TODO', '', '', ?)",
  ).bind(body.teamId, body.accountId, body.title, body.body, Date.now()).run();
  return reply(200, {});
}

async function taskRoute(request, env, id) {
  if (request.method === "DELETE") {
    await env.DB.prepare("DELETE FROM tasks WHERE id = ?").bind(id).run();
    return reply(200, {});
  }
  if (request.method !== "PATCH") return reply(405, { error: "method_not_allowed" });
  const body = await readJson(request);
  const task = await env.DB.prepare("SELECT team_id FROM tasks WHERE id = ?").bind(id).first();
  if (!task) return reply(404, { error: "no_task" });
  const changes = TASK_FIELDS.filter(([key]) => body && body[key] !== undefined);
  if (!changes.length || !changes.every(([key, , ok]) => ok(body[key])) ||
      (body.accountId !== undefined && !(await isMember(env, task.team_id, body.accountId)))) {
    return reply(400, { error: "bad_data" });
  }
  const columns = changes.map(([, column]) => column + " = ?").join(", ");
  await env.DB.prepare(`UPDATE tasks SET ${columns}, updated_at = ? WHERE id = ?`)
    .bind(...changes.map(([key]) => body[key]), Date.now(), id).run();
  return reply(200, {});
}

async function backupRoute(request, env) {
  if (request.method === "GET") {
    const row = await env.DB.prepare(
      "SELECT id, created_at, device, theme, accounts, vault FROM backups ORDER BY id DESC LIMIT 1",
    ).first();
    if (!row) return reply(404, { error: "no_backup" });
    return reply(200, {
      id: row.id,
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
    // baseId: id cadangan terakhir yang dilihat klien (0 bila belum ada).
    if (!accounts || !THEMES.includes(body.theme) || !isText(body.device, 100) ||
        !Number.isSafeInteger(body.baseId) || body.baseId < 0 ||
        !isText(body.vault, MAX_BODY) || body.vault.length < 60 ||
        !/^[A-Za-z0-9+/]+={0,2}$/.test(body.vault)) {
      return reply(400, { error: "bad_data" });
    }
    const now = Date.now();
    // Sisipkan hanya jika cadangan terbaru di server masih yang dilihat klien (atomik).
    const insert = await env.DB.prepare(
      "INSERT INTO backups (created_at, device, theme, accounts, vault) " +
      "SELECT ?, ?, ?, ?, ? WHERE COALESCE((SELECT MAX(id) FROM backups), 0) = ?",
    ).bind(now, body.device, body.theme, JSON.stringify(accounts), body.vault, body.baseId).run();
    if (!insert.meta.changes) {
      const latest = await env.DB.prepare("SELECT MAX(id) AS id FROM backups").first();
      return reply(409, { error: "stale", latestId: latest?.id ?? 0 });
    }
    await env.DB.prepare(
      "DELETE FROM backups WHERE id NOT IN (SELECT id FROM backups ORDER BY id DESC LIMIT ?)",
    ).bind(KEEP).run();
    return reply(200, { updatedAt: now, id: insert.meta.last_row_id });
  }
  return reply(405, { error: "method_not_allowed" });
}

export default {
  async fetch(request, env) {
    const path = new URL(request.url).pathname;
    if (!path.startsWith("/v1/")) return reply(404, { error: "not_found" });
    if (!(await authorized(request, env))) return reply(401, { error: "unauthorized" });
    try {
      if (path === "/v1/backup") return await backupRoute(request, env);
      if (path === "/v1/board" && request.method === "GET") return await board(env);
      if (path === "/v1/tasks") return await createTask(request, env);
      const [, , kind, id, extra] = path.split("/");
      if (kind === "teams" && TEAM.test(id) && !extra) return await teamRoute(request, env, id);
      if (kind === "tasks" && /^\d{1,15}$/.test(id) && !extra) {
        return await taskRoute(request, env, Number(id));
      }
      return reply(404, { error: "not_found" });
    } catch (e) {
      console.error(e);
      return reply(500, { error: "server_error" });
    }
  },
};

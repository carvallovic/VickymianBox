const ALLOWED_EVENTS = new Set([
  "app_open",
  "console_open",
  "download_start",
  "download_complete",
  "download_fail",
  "game_play_start",
  "game_play_end",
  "core_switch",
  "feature_used"
]);

const ALLOWED_PLATFORMS = new Set(["android", "windows"]);
const MAX_BATCH = 20;
const MAX_BODY_BYTES = 16 * 1024;

function cleanText(value, maxLen) {
  if (typeof value !== "string") return "";
  return value.replace(/[\u0000-\u001F\u007F]/g, " ").trim().slice(0, maxLen);
}

function cleanConsoleId(value) {
  return cleanText(value, 32).toLowerCase().replace(/[^a-z0-9_-]/g, "");
}

function cleanInt(value, min, max) {
  const n = Number(value);
  if (!Number.isFinite(n)) return min;
  return Math.max(min, Math.min(max, Math.round(n)));
}

function utcDayFromMs(tsMs) {
  return new Date(tsMs).toISOString().slice(0, 10);
}

function constantTimeEquals(a, b) {
  if (typeof a !== "string" || typeof b !== "string" || a.length === 0) return false;
  const enc = new TextEncoder();
  const ba = enc.encode(a);
  const bb = enc.encode(b);
  if (ba.length !== bb.length) return false;
  let diff = 0;
  for (let i = 0; i < ba.length; i++) diff |= ba[i] ^ bb[i];
  return diff === 0;
}

function isAuthorizedDashboard(request, env) {
  const expected = env.DASHBOARD_TOKEN || "";
  if (!expected) return false;
  const auth = request.headers.get("authorization") || "";
  if (auth.startsWith("Bearer ") && constantTimeEquals(auth.slice(7).trim(), expected)) {
    return true;
  }
  const url = new URL(request.url);
  const queryToken = url.searchParams.get("token") || "";
  return constantTimeEquals(queryToken, expected);
}

function sanitizeEvent(raw, country, nowMs) {
  if (!raw || typeof raw !== "object" || Array.isArray(raw)) return null;
  const event = cleanText(raw.event, 32);
  if (!ALLOWED_EVENTS.has(event)) return null;
  const platform = cleanText(raw.platform, 16).toLowerCase();
  if (!ALLOWED_PLATFORMS.has(platform)) return null;

  const appVersion = cleanText(raw.appVersion || raw.app_version, 24) || "0.0.0";
  const consoleId = cleanConsoleId(raw.consoleId || raw.console_id);
  const gameName = cleanText(raw.gameName || raw.game_name, 120);
  const core = cleanText(raw.core, 48).toLowerCase().replace(/[^a-z0-9_.-]/g, "");
  const detail = cleanText(raw.detail, 80);
  const durationSec = cleanInt(raw.durationSec ?? raw.duration_sec ?? 0, 0, 86400);
  const sessionToken = cleanText(raw.sessionToken || raw.session_token, 24).replace(/[^a-zA-Z0-9_-]/g, "");
  const deviceManufacturer = event === "app_open" ? cleanText(raw.deviceManufacturer || raw.device_manufacturer, 64) : "";
  const deviceModel = event === "app_open" ? cleanText(raw.deviceModel || raw.device_model, 64) : "";

  return {
    ts: nowMs,
    day: utcDayFromMs(nowMs),
    event,
    platform,
    appVersion,
    consoleId,
    gameName,
    core,
    detail,
    durationSec,
    country: cleanText(country, 4).toUpperCase(),
    sessionToken,
    deviceManufacturer,
    deviceModel
  };
}

async function handleIngest(request, env) {
  const contentLength = Number(request.headers.get("content-length") || "0");
  if (contentLength > MAX_BODY_BYTES) {
    return Response.json({ ok: false, error: "Payload demasiado grande" }, { status: 413 });
  }

  let bodyText;
  try {
    bodyText = await request.text();
  } catch {
    return Response.json({ ok: false, error: "No se pudo leer el cuerpo" }, { status: 400 });
  }
  if (bodyText.length > MAX_BODY_BYTES) {
    return Response.json({ ok: false, error: "Payload demasiado grande" }, { status: 413 });
  }

  let parsed;
  try {
    parsed = JSON.parse(bodyText);
  } catch {
    return Response.json({ ok: false, error: "JSON inválido" }, { status: 400 });
  }

  const rawList = Array.isArray(parsed?.events) ? parsed.events.slice(0, MAX_BATCH) : [parsed];
  const country = request.cf?.country || "";
  const nowMs = Date.now();

  const valid = [];
  for (const item of rawList) {
    const clean = sanitizeEvent(item, country, nowMs);
    if (clean) valid.push(clean);
  }

  if (valid.length === 0) {
    return Response.json({ ok: false, error: "Sin eventos válidos" }, { status: 400 });
  }

  const statements = [];
  for (const ev of valid) {
    statements.push(
      env.DB.prepare(
        `INSERT INTO events (ts, day, event, platform, app_version, console_id, game_name, core, detail, duration_sec, country, session_token, device_manufacturer, device_model)
         VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`
      ).bind(
        ev.ts, ev.day, ev.event, ev.platform, ev.appVersion,
        ev.consoleId, ev.gameName, ev.core, ev.detail,
        ev.durationSec, ev.country, ev.sessionToken, ev.deviceManufacturer, ev.deviceModel
      )
    );

    statements.push(
      env.DB.prepare(
        `INSERT INTO daily_metrics (day, platform, event, count)
         VALUES (?, ?, ?, 1)
         ON CONFLICT(day, platform, event) DO UPDATE SET count = count + 1`
      ).bind(ev.day, ev.platform, ev.event)
    );

    if (ev.consoleId && ev.gameName && (
      ev.event === "download_complete" ||
      ev.event === "download_fail" ||
      ev.event === "game_play_start" ||
      ev.event === "game_play_end" ||
      ev.event === "core_switch"
    )) {
      const dlOk = ev.event === "download_complete" ? 1 : 0;
      const dlFail = ev.event === "download_fail" ? 1 : 0;
      const plays = ev.event === "game_play_start" ? 1 : 0;
      const playSec = ev.event === "game_play_end" ? ev.durationSec : 0;
      const switches = ev.event === "core_switch" ? 1 : 0;

      statements.push(
        env.DB.prepare(
          `INSERT INTO game_stats (console_id, game_name, downloads_complete, downloads_fail, plays, play_seconds, core_switches, last_seen_day)
           VALUES (?, ?, ?, ?, ?, ?, ?, ?)
           ON CONFLICT(console_id, game_name) DO UPDATE SET
             downloads_complete = downloads_complete + excluded.downloads_complete,
             downloads_fail = downloads_fail + excluded.downloads_fail,
             plays = plays + excluded.plays,
             play_seconds = play_seconds + excluded.play_seconds,
             core_switches = core_switches + excluded.core_switches,
             last_seen_day = excluded.last_seen_day`
        ).bind(ev.consoleId, ev.gameName, dlOk, dlFail, plays, playSec, switches, ev.day)
      );
    }
  }

  await env.DB.batch(statements);
  return Response.json({ ok: true, accepted: valid.length }, { status: 202 });
}

async function handleBugReport(request, env) {
  const length = Number(request.headers.get("content-length") || "0");
  if (length > MAX_BODY_BYTES) return Response.json({ ok: false, error: "Payload demasiado grande" }, { status: 413 });
  let text;
  try {
    text = await request.text();
  } catch {
    return Response.json({ ok: false, error: "No se pudo leer el cuerpo" }, { status: 400 });
  }
  if (new TextEncoder().encode(text).length > MAX_BODY_BYTES) {
    return Response.json({ ok: false, error: "Payload demasiado grande" }, { status: 413 });
  }
  let raw;
  try {
    raw = JSON.parse(text);
  } catch {
    return Response.json({ ok: false, error: "JSON inválido" }, { status: 400 });
  }
  if (!raw || typeof raw !== "object" || Array.isArray(raw)) {
    return Response.json({ ok: false, error: "Reporte inválido" }, { status: 400 });
  }
  const source = cleanText(raw.source, 16);
  const platform = cleanText(raw.platform, 16).toLowerCase();
  const appVersion = cleanText(raw.appVersion, 24);
  const manufacturer = cleanText(raw.deviceManufacturer, 64);
  const model = cleanText(raw.deviceModel, 64);
  const consoleName = cleanText(raw.console, 64);
  const game = cleanText(raw.game, 120);
  const core = cleanText(raw.core, 80);
  const description = cleanText(raw.description, 2000);
  if (!["automatic", "manual"].includes(source) || !ALLOWED_PLATFORMS.has(platform) ||
      !appVersion || !manufacturer || !model || !consoleName || !game || !description) {
    return Response.json({ ok: false, error: "Faltan campos obligatorios" }, { status: 400 });
  }
  await env.DB.prepare(
    `INSERT INTO bug_reports (ts, source, platform, app_version, device_manufacturer, device_model, console, game, core, description)
     VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`
  ).bind(Date.now(), source, platform, appVersion, manufacturer, model, consoleName, game, core, description).run();
  return Response.json({ ok: true }, { status: 201 });
}

function renderBugReportsHtml(reports, token, hasMore) {
  const esc = s => String(s ?? "").replace(/[&<>"']/g, c => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", "\"": "&quot;", "'": "&#39;" }[c]));
  return `<!doctype html><html lang="es"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>VickymianBox · Reportes</title>
<style>
body{background:#080b1b;color:#edf2ff;font:14px system-ui;margin:0;padding:20px}
main{max-width:1180px;margin:auto} a{color:#2be4ff} h1{font-size:22px}
article{background:#121735;border:1px solid #252f5d;border-radius:14px;padding:16px;margin:12px 0}
dt{color:#98a4d4;font-size:12px} dd{margin:2px 0 10px;overflow-wrap:anywhere}
.meta{display:grid;grid-template-columns:repeat(auto-fit,minmax(170px,1fr));gap:4px 16px}
</style></head><body><main>
<a href="/dashboard?token=${encodeURIComponent(token)}">← Panel de uso</a>
<h1>Reportes de errores</h1><p>Reportes ordenados por fecha de recepción.</p>
${reports.length ? reports.map(r => `<article>
<div class="meta"><div><dt>Fecha (UTC)</dt><dd>${esc(new Date(r.ts).toISOString())}</dd></div>
<div><dt>Origen</dt><dd>${r.source === "manual" ? "Manual" : "Automático"}</dd></div>
<div><dt>Versión / plataforma</dt><dd>${esc(r.app_version)} · ${esc(r.platform)}</dd></div>
<div><dt>Dispositivo</dt><dd>${esc(r.device_manufacturer)} ${esc(r.device_model)}</dd></div>
<div><dt>Consola</dt><dd>${esc(r.console)}</dd></div><div><dt>Juego</dt><dd>${esc(r.game)}</dd></div>
<div><dt>Core</dt><dd>${esc(r.core || "No disponible")}</dd></div></div>
<dt>Descripción</dt><dd>${esc(r.description)}</dd></article>`).join("") : "<p>Sin reportes todavía.</p>"}
${hasMore ? `<a href="/dashboard/bugs?token=${encodeURIComponent(token)}&amp;before=${reports[reports.length - 1].id}">Ver reportes anteriores →</a>` : ""}
</main></body></html>`;
}

async function queryStats(env, days) {
  const safeDays = cleanInt(days, 1, 365);
  const sinceMs = Date.now() - safeDays * 86400 * 1000;
  const sinceDay = utcDayFromMs(sinceMs);

  const [
    totals,
    uniqueSessions,
    topDownloaded,
    topPlayed,
    topConsoles,
    topCores,
    coreSwitches,
    features,
    countries,
    daily,
    versions,
    devices,
    accountMetricsResponse
  ] = await Promise.all([
    env.DB.prepare(
      `SELECT event, SUM(count) AS total FROM daily_metrics WHERE day >= ? GROUP BY event`
    ).bind(sinceDay).all(),
    env.DB.prepare(
      `SELECT COUNT(DISTINCT session_token) AS sessions FROM events WHERE day >= ? AND session_token != ''`
    ).bind(sinceDay).first(),
    env.DB.prepare(
      `SELECT console_id, game_name, downloads_complete, downloads_fail, plays, play_seconds
       FROM game_stats WHERE downloads_complete > 0
       ORDER BY downloads_complete DESC, plays DESC LIMIT 30`
    ).all(),
    env.DB.prepare(
      `SELECT console_id, game_name, plays, play_seconds, downloads_complete
       FROM game_stats WHERE plays > 0
       ORDER BY plays DESC, play_seconds DESC LIMIT 30`
    ).all(),
    env.DB.prepare(
      `SELECT console_id,
              SUM(CASE WHEN event = 'console_open' THEN 1 ELSE 0 END) AS opens,
              SUM(CASE WHEN event = 'download_complete' THEN 1 ELSE 0 END) AS downloads,
              SUM(CASE WHEN event = 'game_play_start' THEN 1 ELSE 0 END) AS plays
       FROM events WHERE day >= ? AND console_id != ''
       GROUP BY console_id
       ORDER BY (downloads * 3 + plays * 2 + opens) DESC LIMIT 25`
    ).bind(sinceDay).all(),
    env.DB.prepare(
      `SELECT core, COUNT(*) AS plays
       FROM events WHERE day >= ? AND event = 'game_play_start' AND core != ''
       GROUP BY core ORDER BY plays DESC LIMIT 20`
    ).bind(sinceDay).all(),
    env.DB.prepare(
      `SELECT console_id, game_name, detail, COUNT(*) AS switches
       FROM events WHERE day >= ? AND event = 'core_switch'
       GROUP BY console_id, game_name, detail ORDER BY switches DESC LIMIT 20`
    ).bind(sinceDay).all(),
    env.DB.prepare(
      `SELECT detail AS feature, COUNT(*) AS uses
       FROM events WHERE day >= ? AND event = 'feature_used' AND detail != ''
       GROUP BY detail ORDER BY uses DESC LIMIT 20`
    ).bind(sinceDay).all(),
    env.DB.prepare(
      `SELECT country, COUNT(DISTINCT session_token) AS sessions, COUNT(*) AS events
       FROM events WHERE day >= ? AND country != ''
       GROUP BY country ORDER BY sessions DESC, events DESC LIMIT 20`
    ).bind(sinceDay).all(),
    env.DB.prepare(
      `SELECT day, event, SUM(count) AS total
       FROM daily_metrics WHERE day >= ?
       GROUP BY day, event ORDER BY day DESC LIMIT 120`
    ).bind(sinceDay).all(),
    env.DB.prepare(
      `SELECT platform, app_version, COUNT(DISTINCT session_token) AS sessions
       FROM events WHERE day >= ? AND event = 'app_open'
       GROUP BY platform, app_version ORDER BY sessions DESC LIMIT 15`
    ).bind(sinceDay).all(),
    env.DB.prepare(
      `SELECT COALESCE(NULLIF(device_manufacturer, ''), 'No informado') AS manufacturer,
              COALESCE(NULLIF(device_model, ''), 'No informado') AS model,
              COUNT(DISTINCT NULLIF(session_token, '')) AS sessions,
              COUNT(*) AS opens
       FROM events WHERE day >= ? AND event = 'app_open'
       GROUP BY manufacturer, model ORDER BY sessions DESC, opens DESC LIMIT 25`
    ).bind(sinceDay).all(),
    env.ACCOUNTS_METRICS.fetch("https://accounts.internal/v1/internal/metrics", {
      headers: { Authorization: `Bearer ${env.ACCOUNTS_METRICS_TOKEN}` }
    })
  ]);
  if (!accountMetricsResponse.ok) throw new Error("No se pudieron consultar las métricas de cuentas.");
  const accountMetrics = await accountMetricsResponse.json();
  if (!Number.isSafeInteger(accountMetrics.activeAccounts) || accountMetrics.activeAccounts < 0 ||
      !Number.isSafeInteger(accountMetrics.activeTrials) || accountMetrics.activeTrials < 0) {
    throw new Error("El servicio devolvió métricas de cuentas inválidas.");
  }

  const totalsMap = {};
  for (const row of totals.results || []) {
    totalsMap[row.event] = Number(row.total) || 0;
  }

  return {
    days: safeDays,
    sinceDay,
    generatedAt: new Date().toISOString(),
    summary: {
      uniqueSessions: Number(uniqueSessions?.sessions) || 0,
      appOpens: totalsMap.app_open || 0,
      downloadsCompleted: totalsMap.download_complete || 0,
      downloadsFailed: totalsMap.download_fail || 0,
      gamesPlayed: totalsMap.game_play_start || 0,
      coreSwitches: totalsMap.core_switch || 0,
      activeAccounts: accountMetrics.activeAccounts,
      activeTrials: accountMetrics.activeTrials
    },
    topDownloaded: topDownloaded.results || [],
    topPlayed: topPlayed.results || [],
    topConsoles: topConsoles.results || [],
    topCores: topCores.results || [],
    coreSwitches: coreSwitches.results || [],
    features: features.results || [],
    countries: countries.results || [],
    versions: versions.results || [],
    devices: devices.results || [],
    daily: daily.results || []
  };
}

async function queryUsers(env) {
  const response = await env.ACCOUNTS_METRICS.fetch("https://accounts.internal/v1/internal/users", {
    headers: { Authorization: `Bearer ${env.ACCOUNTS_METRICS_TOKEN}` }
  });
  if (!response.ok) throw new Error("No se pudieron consultar los usuarios.");
  const users = await response.json();
  if (!Array.isArray(users.accounts) || !Array.isArray(users.trials)) {
    throw new Error("El servicio devolvió una lista de usuarios inválida.");
  }
  return users;
}

const DASHBOARD_STYLES = `
  :root { color-scheme: dark; --bg:#080b1b; --card:#121735; --border:#252f5d; --cyan:#2be4ff; --mag:#ff48c4; --em:#29f2a3; --amb:#ffbe3b; --txt:#edf2ff; --sub:#98a4d4; }
  * { box-sizing: border-box; font-family: system-ui, -apple-system, Segoe UI, Roboto, sans-serif; }
  body { margin: 0; background: var(--bg); color: var(--txt); padding: 20px; }
  .wrap { max-width: 1180px; margin: 0 auto; }
  header { display: flex; flex-wrap: wrap; justify-content: space-between; align-items: center; gap: 12px; margin-bottom: 18px; }
  h1 { margin: 0; font-size: 22px; }
  .tag { color: var(--mag); font-size: 11px; font-weight: 700; letter-spacing: 1.2px; text-transform: uppercase; }
  .sub { color: var(--sub); font-size: 12px; }
  .tabs { display: flex; flex-wrap: wrap; gap: 8px; margin-bottom: 16px; }
  .tabs a { color: var(--cyan); text-decoration: none; padding: 8px 14px; border: 1px solid var(--border); border-radius: 10px; font-size: 13px; font-weight: 600; }
  .tabs a.active { background: var(--cyan); color: var(--bg); }
  .kpis { display: grid; grid-template-columns: repeat(auto-fit, minmax(160px, 1fr)); gap: 12px; margin-bottom: 18px; }
  .kpi { background: var(--card); border: 1px solid var(--border); border-radius: 14px; padding: 14px; }
  .kpi .label { color: var(--sub); font-size: 11px; text-transform: uppercase; }
  .kpi .val { font-size: 26px; font-weight: 800; color: var(--cyan); margin-top: 4px; }
  .kpi.em .val { color: var(--em); }
  .kpi.mag .val { color: var(--mag); }
  .kpi.amb .val { color: var(--amb); }
  .grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(340px, 1fr)); gap: 14px; }
  .card { background: var(--card); border: 1px solid var(--border); border-radius: 14px; padding: 14px; overflow-x: auto; margin-bottom: 14px; }
  .grid .card { margin-bottom: 0; }
  .card h2 { margin: 0 0 10px; font-size: 14px; color: var(--cyan); text-transform: uppercase; letter-spacing: .6px; }
  table { width: 100%; border-collapse: collapse; font-size: 13px; }
  th, td { text-align: left; padding: 7px 6px; border-bottom: 1px solid rgba(255,255,255,0.06); vertical-align: top; }
  th { color: var(--sub); font-size: 11px; text-transform: uppercase; }
  .badge { display: inline-block; padding: 2px 7px; border-radius: 6px; background: rgba(43,228,255,0.14); color: var(--cyan); font-size: 11px; font-weight: 600; }
  .badge.em { background: rgba(41,242,163,0.14); color: var(--em); }
  .badge.amb { background: rgba(255,190,59,0.14); color: var(--amb); }
  .badge.mag { background: rgba(255,72,196,0.14); color: var(--mag); }
  .empty { color: var(--sub); text-align: center; padding: 16px; }
  .num { text-align: right; font-variant-numeric: tabular-nums; }
`;

function renderTabs(active, query) {
  return `<nav class="tabs">${[
    ["/dashboard", "Resumen de uso"], ["/dashboard/users", "Usuarios"], ["/dashboard/bugs", "Reportes de errores"]
  ].map(([path, label]) =>
    `<a ${path === active ? 'class="active" ' : ""}href="${path}${query.replace(/&/g, "&amp;")}">${label}</a>`
  ).join("")}</nav>`;
}

function renderUsersHtml({ accounts, trials, truncated }, query, view) {
  const esc = s => String(s ?? "").replace(/[&<>"']/g, c => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", "\"": "&quot;", "'": "&#39;" }[c]));
  const date = ms => new Date(ms).toISOString().slice(0, 10);
  const remaining = expiresAt => {
    const days = Math.ceil(Math.abs(expiresAt - Date.now()) / 86400000);
    return `${expiresAt > Date.now() ? "quedan" : "hace"} ${days} ${days === 1 ? "día" : "días"}`;
  };
  const category = user => user.status !== "vigente" ? "vencidos" : user.free ? "gratis" : "vigentes";
  const badge = (tone, text) => `<span class="badge ${tone}">${text}</span>`;
  const accountBadge = account => account.status === "suspendida" ? badge("mag", "Suspendida")
    : account.status === "vencida" ? badge("amb", account.free ? "Vencida · era gratis" : "Vencida")
      : account.free ? badge("", "Gratis") : badge("em", "Vigente");
  const trialUsers = trials.map(trial => ({ ...trial, free: true }));
  const count = (items, name) => items.filter(user => category(user) === name).length;
  const shown = items => view === "todos" ? items : items.filter(user => category(user) === view);
  const filterHref = name => {
    const params = new URLSearchParams(query);
    params.set("ver", name);
    return `/dashboard/users?${esc(params)}`;
  };
  const shownAccounts = shown(accounts);
  const shownTrials = shown(trialUsers);

  return `<!doctype html>
<html lang="es">
<head>
<meta charset="utf-8" />
<meta name="viewport" content="width=device-width,initial-scale=1" />
<title>VickymianBox · Usuarios</title>
<style>${DASHBOARD_STYLES}</style>
</head>
<body>
<div class="wrap">
  <header>
    <div>
      <div class="tag">VickymianBox · Cuentas y pruebas</div>
      <h1>Usuarios</h1>
      <div class="sub">Datos personales: no compartas esta página ni su enlace.</div>
    </div>
  </header>
  ${renderTabs("/dashboard/users", query)}

  <section class="kpis">
    <div class="kpi em"><div class="label">Cuentas vigentes</div><div class="val">${count(accounts, "vigentes")}</div></div>
    <div class="kpi"><div class="label">Cuentas gratis</div><div class="val">${count(accounts, "gratis")}</div></div>
    <div class="kpi mag"><div class="label">Pruebas sin registro activas</div><div class="val">${count(trialUsers, "gratis")}</div></div>
    <div class="kpi amb"><div class="label">Cuentas vencidas o suspendidas</div><div class="val">${count(accounts, "vencidos")}</div></div>
    <div class="kpi amb"><div class="label">Pruebas terminadas</div><div class="val">${count(trialUsers, "vencidos")}</div></div>
  </section>
  <p class="sub">"Gratis": la cuenta solo tiene sus 3 días iniciales. "Vigente": se le agregaron días desde el administrador (no se registran pagos). Tu cuenta de propietario no aparece. Fechas en UTC.</p>
  ${truncated ? '<p class="sub">⚠ La lista está recortada; los totales solo incluyen lo mostrado.</p>' : ""}

  <nav class="tabs">${[["todos", "Todos"], ["vigentes", "Vigentes"], ["gratis", "Gratuitos"], ["vencidos", "Vencidos"]]
    .map(([name, label]) => `<a ${name === view ? 'class="active" ' : ""}href="${filterHref(name)}">${label}</a>`).join("")}</nav>

  <div class="card">
    <h2>Cuentas registradas</h2>
    <table>
      <thead><tr><th>Correo</th><th>Estado</th><th>Registro</th><th>Vencimiento</th><th>Dispositivos · último uso</th></tr></thead>
      <tbody>
        ${shownAccounts.length ? shownAccounts.map(account => `<tr>
          <td>${esc(account.email)}</td>
          <td>${accountBadge(account)}</td>
          <td>${date(account.createdAt)}</td>
          <td>${date(account.expiresAt)}<div class="sub">${remaining(account.expiresAt)}</div></td>
          <td><div class="sub">${account.devices.length} de ${Number(account.deviceLimit)}</div>${account.devices
            .map(device => `<div>${esc(device.label)} · ${date(device.lastSeenAt)}</div>`).join("")}</td>
        </tr>`).join("") : '<tr><td colspan="5" class="empty">No hay cuentas en esta vista</td></tr>'}
      </tbody>
    </table>
  </div>

  <div class="card">
    <h2>Pruebas sin registro (un equipo por fila)</h2>
    <table>
      <thead><tr><th>Equipo (código)</th><th>Plataforma</th><th>Estado</th><th>Inicio</th><th>Vencimiento</th></tr></thead>
      <tbody>
        ${shownTrials.length ? shownTrials.map(trial => `<tr>
          <td>${esc(trial.id)}</td>
          <td>${trial.platform === "android" ? "Android" : "Windows"}</td>
          <td>${trial.status === "vigente" ? badge("", "Prueba activa") : badge("amb", "Terminada")}</td>
          <td>${date(trial.startedAt)}</td>
          <td>${date(trial.expiresAt)}<div class="sub">${remaining(trial.expiresAt)}</div></td>
        </tr>`).join("") : '<tr><td colspan="5" class="empty">No hay pruebas en esta vista</td></tr>'}
      </tbody>
    </table>
  </div>
</div>
</body>
</html>`;
}

function renderDashboardHtml(stats) {
  const esc = s => String(s ?? "").replace(/[&<>"']/g, c => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", "\"": "&quot;", "'": "&#39;" }[c]));
  const fmtMin = sec => {
    const m = Math.round((Number(sec) || 0) / 60);
    return m >= 60 ? `${Math.floor(m / 60)}h ${m % 60}m` : `${m}m`;
  };
  const rowsOrEmpty = (items, cols, fn) => items.length
    ? items.map(fn).join("")
    : `<tr><td colspan="${cols}" class="empty">Sin datos aún en este período</td></tr>`;

  return `<!doctype html>
<html lang="es">
<head>
<meta charset="utf-8" />
<meta name="viewport" content="width=device-width,initial-scale=1" />
<title>VickymianBox · Analítica Anónima</title>
<style>${DASHBOARD_STYLES}</style>
</head>
<body>
<div class="wrap">
  <header>
    <div>
      <div class="tag">VickymianBox · Estadísticas de uso (Cloudflare D1)</div>
      <h1>Panel de Uso y Descargas</h1>
      <div class="sub">Últimos ${stats.days} días (desde ${esc(stats.sinceDay)}) · Sin IP ni identificadores personales</div>
    </div>
  </header>
  ${renderTabs("/dashboard", stats.dashboardQuery)}

  <section class="kpis">
    <div class="kpi em"><div class="label">Cuentas vigentes</div><div class="val">${stats.summary.activeAccounts}</div></div>
    <div class="kpi"><div class="label">Dispositivos en prueba vigente</div><div class="val">${stats.summary.activeTrials}</div></div>
    <div class="kpi"><div class="label">Sesiones</div><div class="val">${stats.summary.uniqueSessions}</div></div>
    <div class="kpi"><div class="label">Aperturas</div><div class="val">${stats.summary.appOpens}</div></div>
    <div class="kpi em"><div class="label">Descargas OK</div><div class="val">${stats.summary.downloadsCompleted}</div></div>
    <div class="kpi mag"><div class="label">Partidas iniciadas</div><div class="val">${stats.summary.gamesPlayed}</div></div>
    <div class="kpi amb"><div class="label">Cambios de core</div><div class="val">${stats.summary.coreSwitches}</div></div>
    <div class="kpi"><div class="label">Fallos descarga</div><div class="val">${stats.summary.downloadsFailed}</div></div>
  </section>
  <p class="sub">Cuentas no suspendidas y vigentes, sin incluir al propietario. Las pruebas son dispositivos con plazo vigente; pueden coincidir con una cuenta. Estos conteos no dependen de la analítica opcional y no representan usuarios únicos.</p>

  <section class="grid">
    <div class="card">
      <h2>Top Juegos Descargados</h2>
      <table>
        <thead><tr><th>Consola</th><th>Juego</th><th class="num">Descargas</th><th class="num">Partidas</th></tr></thead>
        <tbody>
          ${rowsOrEmpty(stats.topDownloaded, 4, r => `<tr><td><span class="badge">${esc(r.console_id)}</span></td><td>${esc(r.game_name)}</td><td class="num">${r.downloads_complete}</td><td class="num">${r.plays}</td></tr>`)}
        </tbody>
      </table>
    </div>

    <div class="card">
      <h2>Top Juegos Jugados</h2>
      <table>
        <thead><tr><th>Consola</th><th>Juego</th><th class="num">Partidas</th><th class="num">Tiempo</th></tr></thead>
        <tbody>
          ${rowsOrEmpty(stats.topPlayed, 4, r => `<tr><td><span class="badge">${esc(r.console_id)}</span></td><td>${esc(r.game_name)}</td><td class="num">${r.plays}</td><td class="num">${fmtMin(r.play_seconds)}</td></tr>`)}
        </tbody>
      </table>
    </div>

    <div class="card">
      <h2>Consolas Más Usadas</h2>
      <table>
        <thead><tr><th>Consola</th><th class="num">Vistas</th><th class="num">Descargas</th><th class="num">Partidas</th></tr></thead>
        <tbody>
          ${rowsOrEmpty(stats.topConsoles, 4, r => `<tr><td><span class="badge">${esc(r.console_id)}</span></td><td class="num">${r.opens}</td><td class="num">${r.downloads}</td><td class="num">${r.plays}</td></tr>`)}
        </tbody>
      </table>
    </div>

    <div class="card">
      <h2>Cores Libretro Más Usados</h2>
      <table>
        <thead><tr><th>Core</th><th class="num">Partidas</th></tr></thead>
        <tbody>
          ${rowsOrEmpty(stats.topCores, 2, r => `<tr><td>${esc(r.core)}</td><td class="num">${r.plays}</td></tr>`)}
        </tbody>
      </table>
    </div>

    <div class="card">
      <h2>Funciones Usadas</h2>
      <table>
        <thead><tr><th>Función</th><th class="num">Usos</th></tr></thead>
        <tbody>
          ${rowsOrEmpty(stats.features, 2, r => `<tr><td>${esc(r.feature)}</td><td class="num">${r.uses}</td></tr>`)}
        </tbody>
      </table>
    </div>

    <div class="card">
      <h2>Cambios de Core (Diagnóstico)</h2>
      <table>
        <thead><tr><th>Consola</th><th>Juego</th><th>Cambio</th><th class="num">Veces</th></tr></thead>
        <tbody>
          ${rowsOrEmpty(stats.coreSwitches, 4, r => `<tr><td><span class="badge">${esc(r.console_id)}</span></td><td>${esc(r.game_name)}</td><td>${esc(r.detail)}</td><td class="num">${r.switches}</td></tr>`)}
        </tbody>
      </table>
    </div>

    <div class="card">
      <h2>Versiones y Plataformas</h2>
      <table>
        <thead><tr><th>Plataforma</th><th>Versión</th><th class="num">Sesiones</th></tr></thead>
        <tbody>
          ${rowsOrEmpty(stats.versions, 3, r => `<tr><td>${esc(r.platform)}</td><td>v${esc(r.app_version)}</td><td class="num">${r.sessions}</td></tr>`)}
        </tbody>
      </table>
    </div>

    <div class="card">
      <h2>Dispositivos</h2>
      <table>
        <thead><tr><th>Fabricante</th><th>Modelo</th><th class="num">Sesiones</th><th class="num">Aperturas</th></tr></thead>
        <tbody>
          ${rowsOrEmpty(stats.devices, 4, r => `<tr><td>${esc(r.manufacturer)}</td><td>${esc(r.model)}</td><td class="num">${r.sessions}</td><td class="num">${r.opens}</td></tr>`)}
        </tbody>
      </table>
    </div>

    <div class="card">
      <h2>Países (Agregado, Sin IP)</h2>
      <table>
        <thead><tr><th>País</th><th class="num">Sesiones</th><th class="num">Eventos</th></tr></thead>
        <tbody>
          ${rowsOrEmpty(stats.countries, 3, r => `<tr><td><span class="badge">${esc(r.country)}</span></td><td class="num">${r.sessions}</td><td class="num">${r.events}</td></tr>`)}
        </tbody>
      </table>
    </div>
  </section>
</div>
</body>
</html>`;
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);

    if (url.pathname === "/health" && request.method === "GET") {
      return Response.json({ ok: true, service: "vickymianbox-analytics" });
    }

    if (url.pathname === "/v1/events" && request.method === "POST") {
      return handleIngest(request, env);
    }

    if (url.pathname === "/v1/bugs" && request.method === "POST") {
      return handleBugReport(request, env);
    }

    if (url.pathname === "/dashboard/bugs" && request.method === "GET") {
      if (!isAuthorizedDashboard(request, env)) {
        return new Response("Acceso restringido.", { status: 401 });
      }
      const before = cleanInt(url.searchParams.get("before") || Number.MAX_SAFE_INTEGER, 1, Number.MAX_SAFE_INTEGER);
      const reports = await env.DB.prepare(
        "SELECT id, ts, source, platform, app_version, device_manufacturer, device_model, console, game, core, description FROM bug_reports WHERE id < ? ORDER BY id DESC LIMIT 101"
      ).bind(before).all();
      const rows = reports.results || [];
      const token = url.searchParams.get("token") || "";
      return new Response(renderBugReportsHtml(rows.slice(0, 100), token, rows.length > 100), {
        headers: { "Content-Type": "text/html; charset=utf-8", "Cache-Control": "no-store", "Referrer-Policy": "no-referrer" }
      });
    }

    if (url.pathname === "/dashboard/users" && request.method === "GET") {
      if (!isAuthorizedDashboard(request, env)) {
        return new Response("Acceso restringido.", { status: 401 });
      }
      const query = url.searchParams.has("token") ? `?token=${encodeURIComponent(url.searchParams.get("token"))}` : "";
      const requested = url.searchParams.get("ver");
      const view = ["vigentes", "gratis", "vencidos"].includes(requested) ? requested : "todos";
      return new Response(renderUsersHtml(await queryUsers(env), query, view), {
        headers: { "Content-Type": "text/html; charset=utf-8", "Cache-Control": "no-store", "Referrer-Policy": "no-referrer" }
      });
    }

    if (url.pathname === "/v1/stats" && request.method === "GET") {
      if (!isAuthorizedDashboard(request, env)) {
        return Response.json({ ok: false, error: "No autorizado" }, { status: 401 });
      }
      const stats = await queryStats(env, url.searchParams.get("days") || "30");
      return Response.json(stats, {
        headers: { "Cache-Control": "no-store" }
      });
    }

    if (url.pathname === "/dashboard" && request.method === "GET") {
      if (!isAuthorizedDashboard(request, env)) {
        return new Response("Acceso restringido. Agrega ?token=TU_TOKEN en la URL.", {
          status: 401,
          headers: { "Content-Type": "text/plain; charset=utf-8" }
        });
      }
      const stats = await queryStats(env, url.searchParams.get("days") || "30");
      stats.dashboardQuery = url.searchParams.has("token") ? `?token=${encodeURIComponent(url.searchParams.get("token"))}` : "";
      return new Response(renderDashboardHtml(stats), {
        headers: {
          "Content-Type": "text/html; charset=utf-8",
          "Cache-Control": "no-store"
        }
      });
    }

    return Response.json({ ok: false, error: "Ruta no encontrada" }, { status: 404 });
  }
};

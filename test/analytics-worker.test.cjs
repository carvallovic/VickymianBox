const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");

let DatabaseSync;
try {
  ({ DatabaseSync } = require("node:sqlite"));
} catch {
  // Node versions without the built-in SQLite module can run the remaining tests.
}

const root = path.join(__dirname, "..", "workers", "analytics");

test("migrates existing events and reports sanitized device models", { skip: !DatabaseSync }, async () => {
  const schema = fs.readFileSync(path.join(root, "schema.sql"), "utf8");
  const oldSchema = schema.replace(
    ",\n  device_manufacturer TEXT NOT NULL DEFAULT '',\n  device_model TEXT NOT NULL DEFAULT ''",
    ""
  );
  assert.notEqual(oldSchema, schema);
  const db = new DatabaseSync(":memory:");
  try {
    db.exec(oldSchema);
    db.exec("DROP TABLE bug_reports");
    const now = Date.now();
    const day = new Date(now).toISOString().slice(0, 10);
    db.prepare("INSERT INTO events (ts, day, event, platform, app_version, session_token) VALUES (?, ?, ?, ?, ?, ?)")
      .run(now, day, "app_open", "android", "old", "old-session");
    db.exec(fs.readFileSync(path.join(root, "migrations", "0001_add_device.sql"), "utf8"));
    db.exec(fs.readFileSync(path.join(root, "migrations", "0002_bug_reports.sql"), "utf8"));
    db.exec(fs.readFileSync(path.join(root, "migrations", "0002_bug_reports.sql"), "utf8"));

    const DB = {
      prepare(sql) {
        return {
          bind(...args) {
            return {
              all: async () => ({ results: db.prepare(sql).all(...args) }),
              first: async () => db.prepare(sql).get(...args),
              run: () => db.prepare(sql).run(...args)
            };
          },
          all: async () => ({ results: db.prepare(sql).all() })
        };
      },
      batch: async statements => statements.map(statement => statement.run())
    };
    const source = fs.readFileSync(path.join(root, "src", "index.js"));
    const worker = (await import(`data:text/javascript;base64,${source.toString("base64")}`)).default;
    const env = {
      DB, DASHBOARD_TOKEN: "test-token", ACCOUNTS_METRICS_TOKEN: "metrics-token",
      ACCOUNTS_METRICS: { fetch: async (url, options) => {
        assert.equal(options.headers.Authorization, "Bearer metrics-token");
        if (!url.endsWith("/users")) return Response.json({ activeAccounts: 3, activeTrials: 2 });
        const later = Date.now() + 86400000;
        const account = { status: "vigente", createdAt: 0, expiresAt: later, deviceLimit: 1 };
        return Response.json({
          accounts: [
            { ...account, email: "paid@example.invalid", free: false, devices: [{ label: "<Odin>", lastSeenAt: 0 }] },
            { ...account, email: "free@example.invalid", free: true, devices: [] }
          ],
          trials: [{ id: "abcd1234", platform: "windows", status: "vigente", startedAt: 0, expiresAt: later }],
          truncated: false
        });
      } }
    };
    const event = {
      event: "app_open", platform: "android", appVersion: "1.0", sessionToken: "new-session",
      deviceManufacturer: " AYN\u0000 ", deviceModel: " <Odin>\u007f " + "x".repeat(80)
    };
    const ingest = await worker.fetch(new Request("https://example.test/v1/events", {
      method: "POST",
      body: JSON.stringify({ events: [event, { ...event, event: "game_play_start" }] })
    }), env);
    assert.equal(ingest.status, 202);
    const stored = db.prepare("SELECT event, device_manufacturer, device_model FROM events WHERE session_token = ? ORDER BY id")
      .all("new-session");
    assert.equal(stored[0].device_manufacturer, "AYN");
    assert.equal(stored[0].device_model, ("<Odin>  " + "x".repeat(80)).slice(0, 64));
    assert.equal(stored[1].device_manufacturer, "");
    assert.equal(stored[1].device_model, "");

    const statsResponse = await worker.fetch(new Request("https://example.test/v1/stats?days=30", {
      headers: { Authorization: "Bearer test-token" }
    }), env);
    const stats = await statsResponse.json();
    assert.equal(statsResponse.status, 200);
    assert.equal(stats.summary.activeAccounts, 3);
    assert.equal(stats.summary.activeTrials, 2);
    assert.equal(stats.devices.length, 2);
    const device = stats.devices.find(row => row.manufacturer === "AYN");
    assert.equal(device.model, stored[0].device_model);
    assert.equal(device.sessions, 1);
    assert.equal(device.opens, 1);
    assert.equal(stats.devices.find(row => row.manufacturer === "No informado").sessions, 1);

    const dashboard = await worker.fetch(new Request("https://example.test/dashboard?token=test-token"), env);
    const html = await dashboard.text();
    assert.match(html, /Dispositivos/);
    assert.match(html, /Cuentas vigentes/);
    assert.match(html, /Dispositivos en prueba vigente/);
    assert.match(html, /&lt;Odin&gt;/);
    assert.doesNotMatch(html, /<Odin>/);

    const bug = {
      source: "manual", platform: "android", appVersion: "1.0", deviceManufacturer: "AYN",
      deviceModel: "<Odin>", console: "Nintendo DS", game: "Un juego", core: "",
      description: "Se cerró <script>alert(1)</script>"
    };
    const sendBug = body => worker.fetch(new Request("https://example.test/v1/bugs", {
      method: "POST", body: JSON.stringify(body)
    }), env);
    assert.equal((await sendBug({ ...bug, game: " " })).status, 400);
    assert.equal((await sendBug({ ...bug, source: "other" })).status, 400);
    assert.equal((await sendBug(bug)).status, 201);
    assert.equal((await sendBug({ ...bug, source: "automatic", game: "No disponible" })).status, 201);
    assert.equal(db.prepare("SELECT COUNT(*) AS n FROM bug_reports").get().n, 2);
    assert.equal((await worker.fetch(new Request("https://example.test/dashboard/bugs"), env)).status, 401);
    const bugsPage = await worker.fetch(new Request("https://example.test/dashboard/bugs?token=test-token"), env);
    assert.equal(bugsPage.status, 200);
    assert.equal(bugsPage.headers.get("cache-control"), "no-store");
    const bugsHtml = await bugsPage.text();
    assert.match(bugsHtml, /&lt;script&gt;alert\(1\)&lt;\/script&gt;/);
    assert.doesNotMatch(bugsHtml, /<script>/);
    assert.match(bugsHtml, /&lt;Odin&gt;/);
    assert.match(html, /\/dashboard\/bugs\?token=test-token/);

    assert.equal((await worker.fetch(new Request("https://example.test/dashboard/users"), env)).status, 401);
    const usersPage = async view => (await worker.fetch(
      new Request(`https://example.test/dashboard/users?token=test-token&ver=${view}`), env
    )).text();
    const allUsers = await usersPage("todos");
    assert.match(allUsers, /paid@example\.invalid[\s\S]*free@example\.invalid[\s\S]*abcd1234/);
    assert.match(allUsers, /&lt;Odin&gt;/);
    assert.doesNotMatch(allUsers, /<Odin>/);
    const freeUsers = await usersPage("gratis");
    assert.match(freeUsers, /free@example\.invalid[\s\S]*abcd1234/);
    assert.doesNotMatch(freeUsers, /paid@example/);
    const activeUsers = await usersPage("vigentes");
    assert.match(activeUsers, /paid@example/);
    assert.doesNotMatch(activeUsers, /free@example|abcd1234/);
    const insertBug = db.prepare(`INSERT INTO bug_reports
      (ts, source, platform, app_version, device_manufacturer, device_model, console, game, description)
      VALUES (?, 'automatic', 'android', '1', 'A', 'B', 'DS', 'Juego', 'Error')`);
    for (let i = 0; i < 100; i++) insertBug.run(now + i);
    const firstPage = await (await worker.fetch(new Request("https://example.test/dashboard/bugs?token=test-token"), env)).text();
    assert.match(firstPage, /before=3/);
    assert.doesNotMatch(firstPage, /&lt;script&gt;/);
    const nextPage = await (await worker.fetch(new Request("https://example.test/dashboard/bugs?token=test-token&before=3"), env)).text();
    assert.match(nextPage, /&lt;script&gt;/);
    assert.doesNotMatch(nextPage, /Ver reportes anteriores/);
  } finally {
    db.close();
  }
});

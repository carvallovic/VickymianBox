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
    const now = Date.now();
    const day = new Date(now).toISOString().slice(0, 10);
    db.prepare("INSERT INTO events (ts, day, event, platform, app_version, session_token) VALUES (?, ?, ?, ?, ?, ?)")
      .run(now, day, "app_open", "android", "old", "old-session");
    db.exec(fs.readFileSync(path.join(root, "migrations", "0001_add_device.sql"), "utf8"));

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
    const env = { DB, DASHBOARD_TOKEN: "test-token" };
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
    assert.equal(stats.devices.length, 2);
    const device = stats.devices.find(row => row.manufacturer === "AYN");
    assert.equal(device.model, stored[0].device_model);
    assert.equal(device.sessions, 1);
    assert.equal(device.opens, 1);
    assert.equal(stats.devices.find(row => row.manufacturer === "No informado").sessions, 1);

    const dashboard = await worker.fetch(new Request("https://example.test/dashboard?token=test-token"), env);
    const html = await dashboard.text();
    assert.match(html, /Dispositivos/);
    assert.match(html, /&lt;Odin&gt;/);
    assert.doesNotMatch(html, /<Odin>/);
  } finally {
    db.close();
  }
});

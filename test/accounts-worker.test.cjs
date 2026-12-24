const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const { generateKeyPairSync, sign } = require("node:crypto");

let DatabaseSync;
try {
  ({ DatabaseSync } = require("node:sqlite"));
} catch {
  // Node versions without the built-in SQLite module can run the remaining tests.
}

test("distinguishes rejected credentials from identity-service failures", async () => {
  const { createWorker } = await import("../workers/accounts/src/index.mjs");
  const request = () => new Request("https://accounts.example/v1/challenge", { method: "POST" });
  const env = { DB: {}, OWNER_UID: "owner", LICENSE_PRIVATE_KEY: "configured" };
  assert.equal((await createWorker(async () => null).fetch(request(), env)).status, 401);
  const invalidToken = new Request("https://accounts.example/v1/challenge", {
    method: "POST", headers: { Authorization: "Bearer invalid" }
  });
  assert.equal((await createWorker().fetch(invalidToken, env)).status, 401);
  const originalError = console.error;
  try {
    console.error = () => {};
    assert.equal((await createWorker(async () => { throw new Error("Identity service unavailable"); })
      .fetch(request(), env)).status, 503);
  } finally {
    console.error = originalError;
  }
});

test("serves public logo metadata to email clients making HEAD requests", async () => {
  const { createWorker } = await import("../workers/accounts/src/index.mjs");
  const response = await createWorker().fetch(
    new Request("https://accounts.example/LogoVickymianBox.png", { method: "HEAD" }),
    { ASSETS: { fetch: async request => {
      assert.equal(request.method, "GET");
      return new Response("logo", { headers: { "Content-Type": "image/png" } });
    } } }
  );
  assert.equal(response.status, 200);
  assert.equal(response.headers.get("Content-Type"), "image/png");
  assert.equal(await response.text(), "");
});

test("checks Firebase session status, revocation time and account identity", async () => {
  const { verifyFirebaseSession } = await import("../workers/accounts/src/index.mjs");
  const request = new Request("https://accounts.example/v1/admin", {
    headers: { Authorization: "Bearer firebase-token" }
  });
  const identity = { uid: "uid", email: "u@example.invalid", authTime: 100 };
  const env = { FIREBASE_WEB_API_KEY: "public-test-key" };
  const user = { localId: "uid", email: "u@example.invalid", emailVerified: true, validSince: "100" };
  const lookup = (response, status = 200) => async (url, options) => {
    assert.match(url, /^https:\/\/identitytoolkit\.googleapis\.com\/v1\/accounts:lookup\?/);
    assert.deepEqual(JSON.parse(options.body), { idToken: "firebase-token" });
    return Response.json(response, { status });
  };
  assert.equal(await verifyFirebaseSession(request, identity, env, lookup({ users: [user] })), true);
  assert.equal(await verifyFirebaseSession(request, identity, env,
    lookup({ users: [{ ...user, validSince: "101" }] })), false);
  for (const changes of [
    { disabled: true }, { emailVerified: false }, { localId: "other" }, { email: "other@example.invalid" }
  ]) {
    assert.equal(await verifyFirebaseSession(request, identity, env,
      lookup({ users: [{ ...user, ...changes }] })), false);
  }
  assert.equal(await verifyFirebaseSession(request, identity, env,
    lookup({ error: { message: "TOKEN_EXPIRED" } }, 400)), false);
  assert.equal(await verifyFirebaseSession(request, identity, env,
    lookup({ error: { message: "USER_DISABLED" } }, 400)), false);
  await assert.rejects(verifyFirebaseSession(request, identity, env,
    lookup({ error: { message: "QUOTA_EXCEEDED" } }, 429)), /HTTP 429/);
  await assert.rejects(verifyFirebaseSession(request, identity, env,
    lookup({ users: [{ ...user, validSince: "invalid" }] })), /fecha de validez/);
  await assert.rejects(verifyFirebaseSession(request, identity, env,
    async () => { throw new Error("network"); }), /network/);
  assert.equal(await verifyFirebaseSession(request, identity, env,
    lookup({ users: [{ ...user, emailVerified: false }] })), false);
  assert.equal(await verifyFirebaseSession(request, identity, env,
    lookup({ users: [{ ...user, emailVerified: false }] }), true), true);
  assert.equal(await verifyFirebaseSession(request, identity, env,
    lookup({ users: [user] }), true), false);
});

test("rejects revoked sessions before any account or administrative operation", async () => {
  const { createWorker } = await import("../workers/accounts/src/index.mjs");
  const DB = { prepare() { throw new Error("Revoked session reached the database"); } };
  const env = { DB, OWNER_UID: "owner", LICENSE_PRIVATE_KEY: "configured" };
  const worker = createWorker(async request => ({
    uid: request.headers.get("X-Test-User"), email: "u@example.invalid",
    authTime: 100, owner: request.headers.get("X-Test-User") === "owner"
  }), async () => false);
  for (const [uid, route, method] of [
    ["owner", "/v1/admin/accounts", "GET"],
    ["owner", "/v1/admin", "POST"],
    ["owner", "/v1/challenge", "POST"],
    ["owner", "/v1/activate", "POST"],
    ["normal", "/v1/activate", "POST"]
  ]) {
    const response = await worker.fetch(new Request(`https://accounts.example${route}`, {
      method, headers: { "X-Test-User": uid }
    }), env);
    assert.equal(response.status, 401, `${uid} ${route}`);
  }
  const unavailable = createWorker(async () => ({
    uid: "owner", email: "u@example.invalid", authTime: 100, owner: true
  }), async () => { throw new Error("Firebase unavailable"); });
  const originalError = console.error;
  try {
    console.error = () => {};
    assert.equal((await unavailable.fetch(new Request("https://accounts.example/v1/admin/accounts"), env)).status, 503);
  } finally {
    console.error = originalError;
  }
});

test("sends a Spanish verification email only to the authenticated user through Brevo", async () => {
  const { sendVerificationEmail } = await import("../workers/accounts/src/verification.mjs");
  const { jwtVerify, importSPKI } = await import("jose");
  const signing = generateKeyPairSync("rsa", { modulusLength: 2048 });
  const env = {
    FIREBASE_SERVICE_ACCOUNT: JSON.stringify({
      project_id: "vickymianbox", client_email: "service@example.invalid",
      private_key: signing.privateKey.export({ type: "pkcs8", format: "pem" })
    }),
    BREVO_API_KEY: "test-secret", BREVO_SENDER_EMAIL: "sender@example.invalid"
  };
  const requests = [];
  const fakeFetch = async (url, options) => {
    requests.push(url);
    if (url === "https://oauth2.googleapis.com/token") {
      const assertion = new URLSearchParams(options.body).get("assertion");
      const publicKey = await importSPKI(signing.publicKey.export({ type: "spki", format: "pem" }), "RS256");
      const { payload } = await jwtVerify(assertion, publicKey, {
        audience: url, issuer: "service@example.invalid"
      });
      assert.equal(payload.scope, "https://www.googleapis.com/auth/identitytoolkit");
      return Response.json({ access_token: "google-token" });
    }
    if (url.includes("accounts:sendOobCode")) {
      assert.equal(options.headers.Authorization, "Bearer google-token");
      assert.deepEqual(JSON.parse(options.body), {
        requestType: "VERIFY_EMAIL", email: "u@example.invalid", returnOobLink: true
      });
      return Response.json({ oobLink: "https://vickymianbox.firebaseapp.com/__/auth/action?mode=verifyEmail&oobCode=code" });
    }
    if (url === "https://api.brevo.com/v3/smtp/email") {
      assert.equal(options.headers["api-key"], "test-secret");
      const body = JSON.parse(options.body);
      assert.deepEqual(body.to, [{ email: "u@example.invalid" }]);
      assert.equal(body.sender.email, "sender@example.invalid");
      assert.match(body.htmlContent, /Hola, &lt;jugador&gt;\./);
      assert.match(body.htmlContent, /mode=verifyEmail&amp;oobCode=code/);
      assert.match(body.htmlContent, /LogoVickymianBox\.png/);
      assert.match(body.htmlContent, /#4be8ff/);
      assert.doesNotMatch(body.htmlContent, /#ffd36c|#e8ad45/i);
      assert.match(body.textContent, /Confirma tu correo/);
      return Response.json({ messageId: "message-id" }, { status: 201 });
    }
    throw new Error("Unexpected request");
  };
  await sendVerificationEmail(env, { email: "u@example.invalid", name: "<jugador>" }, fakeFetch);
  assert.equal(requests.length, 3);
  await assert.rejects(sendVerificationEmail(env, { email: "u@example.invalid" }, async (url, options) => {
    if (url === "https://api.brevo.com/v3/smtp/email") return Response.json({ message: "no" }, { status: 403 });
    return fakeFetch(url, options);
  }), /Brevo rechazó la solicitud/);
});

test("password reset uses the same cyan design and conceals unknown accounts", async () => {
  const { sendPasswordResetEmail } = await import("../workers/accounts/src/verification.mjs");
  const signing = generateKeyPairSync("rsa", { modulusLength: 2048 });
  const env = {
    FIREBASE_SERVICE_ACCOUNT: JSON.stringify({
      project_id: "vickymianbox", client_email: "service@example.invalid",
      private_key: signing.privateKey.export({ type: "pkcs8", format: "pem" })
    }),
    BREVO_API_KEY: "test-key", BREVO_SENDER_EMAIL: "sender@example.invalid"
  };
  let unknown = false;
  let deliveries = 0;
  const fakeFetch = async (url, options) => {
    if (url === "https://oauth2.googleapis.com/token") return Response.json({ access_token: "token" });
    if (url.includes("accounts:sendOobCode")) {
      assert.deepEqual(JSON.parse(options.body), {
        requestType: "PASSWORD_RESET", email: "u@example.invalid", returnOobLink: true
      });
      return unknown
        ? Response.json({ error: { message: "EMAIL_NOT_FOUND" } }, { status: 400 })
        : Response.json({ oobLink: "https://vickymianbox.firebaseapp.com/__/auth/action?mode=resetPassword&oobCode=code" });
    }
    assert.equal(url, "https://api.brevo.com/v3/smtp/email");
    const body = JSON.parse(options.body);
    assert.deepEqual(body.to, [{ email: "u@example.invalid" }]);
    assert.match(body.subject, /Recupera tu contraseña/);
    assert.match(body.htmlContent, /RECUPERAR MI CONTRASEÑA/);
    assert.match(body.htmlContent, /#4be8ff/);
    assert.match(body.htmlContent, /LogoVickymianBox\.png/);
    assert.match(body.textContent, /Si no solicitaste/);
    deliveries++;
    return Response.json({ messageId: "sent" });
  };
  await sendPasswordResetEmail(env, "u@example.invalid", fakeFetch);
  unknown = true;
  await sendPasswordResetEmail(env, "u@example.invalid", fakeFetch);
  await sendPasswordResetEmail(env, "u@example.invalid", async (url, options) => {
    if (url.includes("accounts:sendOobCode")) {
      return Response.json({
        kind: "identitytoolkit#GetOobConfirmationCodeResponse", email: "u@example.invalid"
      });
    }
    return fakeFetch(url, options);
  });
  await assert.rejects(sendPasswordResetEmail(env, "u@example.invalid", async (url, options) => {
    if (url.includes("accounts:sendOobCode")) return Response.json({});
    return fakeFetch(url, options);
  }), /enlace válido/);
  assert.equal(deliveries, 1);
});

test("applies verification limits atomically and keeps Firebase fallback explicit", { skip: !DatabaseSync }, async () => {
  const { createWorker } = await import("../workers/accounts/src/index.mjs");
  const { reservePasswordReset, reserveVerification } = await import("../workers/accounts/src/verification.mjs");
  const db = new DatabaseSync(":memory:");
  db.exec(fs.readFileSync(path.join(__dirname, "..", "workers", "accounts", "schema.sql"), "utf8"));
  const DB = {
    prepare(sql) {
      return {
        bind(...args) {
          return { run: async () => ({ meta: { changes: Number(db.prepare(sql).run(...args).changes) } }) };
        }
      };
    },
    batch: async statements => {
      const results = [];
      for (const statement of statements) results.push(await statement.run());
      return results;
    }
  };
  try {
    const now = Date.UTC(2026, 11, 24, 12);
    for (let i = 0; i < 3; i++) assert.equal(await reserveVerification({ DB }, "uid", now + i), true);
    assert.equal(await reserveVerification({ DB }, "uid", now + 3), false);
    assert.equal(await reserveVerification({ DB }, "uid", now + 3600001), true);
    db.exec("DELETE FROM verification_requests");
    const insert = db.prepare("INSERT INTO verification_requests (uid, created_at) VALUES (?, ?)");
    for (let i = 0; i < 250; i++) insert.run(`user-${i}`, now);
    assert.equal(await reserveVerification({ DB }, "other", now + 1), false);
    assert.equal(await reserveVerification({ DB }, "other", Date.UTC(2026, 11, 25)), true);
    const rateEnv = { DB, EMAIL_RATE_LIMIT_KEY: "test-secret-key" };
    db.exec("DELETE FROM verification_requests; DELETE FROM password_reset_requests");
    for (let i = 0; i < 3; i++) {
      assert.equal(await reservePasswordReset(rateEnv, "User@example.invalid", "127.0.0.1", now + i), true);
    }
    assert.equal(await reservePasswordReset(rateEnv, "user@example.invalid", "127.0.0.2", now + 4), false);
    for (let i = 0; i < 7; i++) {
      assert.equal(await reservePasswordReset(rateEnv, `user${i}@example.invalid`, "127.0.0.1", now + i), true);
    }
    assert.equal(await reservePasswordReset(rateEnv, "other@example.invalid", "127.0.0.1", now + 10), false);
    const stored = db.prepare("SELECT email_hash, ip_hash FROM password_reset_requests LIMIT 1").get();
    assert.match(stored.email_hash, /^[0-9a-f]{64}$/);
    assert.match(stored.ip_hash, /^[0-9a-f]{64}$/);
    db.exec("DELETE FROM password_reset_requests");
    for (let i = 0; i < 249; i++) insert.run(`user-${i}`, now);
    assert.equal(await reservePasswordReset(rateEnv, "u@example.invalid", "127.0.0.1", now), true);
    assert.equal(await reserveVerification({ DB }, "other", now), false);
    db.exec("DELETE FROM verification_requests; DELETE FROM password_reset_requests");

    const request = () => new Request("https://accounts.example/v1/verification", { method: "POST" });
    const fallback = await createWorker().fetch(request(), {});
    assert.deepEqual(await fallback.json(), { ok: true, delivery: "firebase" });
    const resetRequest = (email, ip = "127.0.0.1") => new Request("https://accounts.example/v1/password-reset", {
      method: "POST", headers: ip ? { "CF-Connecting-IP": ip } : {},
      body: JSON.stringify({ email })
    });
    assert.deepEqual(await (await createWorker().fetch(resetRequest("u@example.invalid"), {})).json(),
      { ok: true, delivery: "firebase" });
    const env = { DB, OWNER_UID: "owner", LICENSE_PRIVATE_KEY: "key", CUSTOM_EMAIL_ENABLED: "true" };
    const worker = createWorker(async (_, __, unverified) => {
      assert.equal(unverified, true);
      return { uid: "uid", email: "u@example.invalid" };
    }, async (_, __, ___, ____, unverified) => {
      assert.equal(unverified, true);
      return false;
    });
    assert.equal((await worker.fetch(request(), env)).status, 401);
    const configuredSession = createWorker(async () => ({ uid: "uid", email: "u@example.invalid" }), async () => true);
    assert.equal((await configuredSession.fetch(request(), env)).status, 503);

    db.exec("DELETE FROM verification_requests");
    const signing = generateKeyPairSync("rsa", { modulusLength: 2048 });
    env.FIREBASE_SERVICE_ACCOUNT = JSON.stringify({
      project_id: "vickymianbox", client_email: "service@example.invalid",
      private_key: signing.privateKey.export({ type: "pkcs8", format: "pem" })
    });
    env.BREVO_API_KEY = "test-key";
    env.BREVO_SENDER_EMAIL = "sender@example.invalid";
    env.EMAIL_RATE_LIMIT_KEY = "rate-limit-key";
    const originalFetch = global.fetch;
    let deliveryCount = 0;
    let unknown = false;
    try {
      global.fetch = async (url, options) => {
        if (url === "https://oauth2.googleapis.com/token") return Response.json({ access_token: "google-token" });
        if (url.includes("accounts:sendOobCode")) {
          assert.equal(JSON.parse(options.body).email, unknown ? "unknown@example.invalid" : "u@example.invalid");
          if (unknown) return Response.json({ error: { message: "EMAIL_NOT_FOUND" } }, { status: 400 });
          return Response.json({ oobLink: "https://vickymianbox.firebaseapp.com/__/auth/action?oobCode=code" });
        }
        assert.equal(url, "https://api.brevo.com/v3/smtp/email");
        assert.deepEqual(JSON.parse(options.body).to, [{ email: "u@example.invalid" }]);
        deliveryCount++;
        return Response.json({ messageId: "sent" });
      };
      for (let i = 0; i < 3; i++) {
        const response = await configuredSession.fetch(new Request("https://accounts.example/v1/verification", {
          method: "POST", body: JSON.stringify({ email: "attacker-chosen@example.invalid" })
        }), env);
        assert.deepEqual(await response.json(), { ok: true, delivery: "brevo" });
      }
      assert.equal((await configuredSession.fetch(request(), env)).status, 429);
      assert.equal(deliveryCount, 3);
      assert.equal((await configuredSession.fetch(resetRequest("invalid"), env)).status, 400);
      assert.equal((await configuredSession.fetch(resetRequest("u@example.invalid", ""), env)).status, 503);
      for (let i = 0; i < 3; i++) {
        const response = await configuredSession.fetch(resetRequest("u@example.invalid"), env);
        assert.deepEqual(await response.json(), { ok: true, delivery: "brevo" });
      }
      assert.equal((await configuredSession.fetch(resetRequest("u@example.invalid"), env)).status, 429);
      assert.equal(deliveryCount, 6);
      unknown = true;
      assert.deepEqual(await (await configuredSession.fetch(resetRequest("unknown@example.invalid"), env)).json(),
        { ok: true, delivery: "brevo" });
      assert.equal(deliveryCount, 6);
    } finally {
      global.fetch = originalFetch;
    }
  } finally {
    db.close();
  }
});

test("enforces trial, device limits, owner exemption and one-time challenges", { skip: !DatabaseSync }, async () => {
  const { createWorker } = await import("../workers/accounts/src/index.mjs");
  const { exportJWK, jwtVerify, importSPKI, calculateJwkThumbprint } = await import("jose");
  const db = new DatabaseSync(":memory:");
  db.exec(fs.readFileSync(path.join(__dirname, "..", "workers", "accounts", "schema.sql"), "utf8"));
  const DB = {
    prepare(sql) {
      return {
        bind(...args) {
          return {
            run: async () => ({ meta: { changes: Number(db.prepare(sql).run(...args).changes) } }),
            first: async () => db.prepare(sql).get(...args) || null,
            all: async () => ({ results: db.prepare(sql).all(...args) })
          };
        },
        all: async () => ({ results: db.prepare(sql).all() })
      };
    },
    batch: async statements => Promise.all(statements.map(s => s.run()))
  };
  const signing = generateKeyPairSync("rsa", { modulusLength: 2048 });
  const privatePem = signing.privateKey.export({ type: "pkcs8", format: "pem" });
  const publicPem = signing.publicKey.export({ type: "spki", format: "pem" });
  const env = { DB, OWNER_UID: "owner", LICENSE_PRIVATE_KEY: privatePem };
  const worker = createWorker(async request => {
    const uid = request.headers.get("X-Test-User");
    return uid ? { uid, email: `${uid}@example.invalid`, owner: uid === "owner" } : null;
  }, async () => true);
  async function call(uid, route, body) {
    return worker.fetch(new Request(`https://accounts.example${route}`, {
      method: body === undefined ? "GET" : "POST",
      headers: { "X-Test-User": uid },
      ...(body === undefined ? {} : { body: JSON.stringify(body) })
    }), env);
  }
  async function newDevice() {
    const keys = generateKeyPairSync("rsa", { modulusLength: 2048 });
    const pub = await exportJWK(keys.publicKey);
    return { publicKey: pub, privateKey: keys.privateKey };
  }
  async function activate(uid, device, suppliedNonce) {
    const nonce = suppliedNonce || (await (await call(uid, "/v1/challenge", {})).json()).nonce;
    const proof = sign("RSA-SHA256", Buffer.from(`${uid}:${nonce}`), device.privateKey).toString("base64url");
    return call(uid, "/v1/activate", { nonce, proof, deviceKey: device.publicKey, deviceLabel: "Test" });
  }

  try {
    const device1 = await newDevice();
    const device2 = await newDevice();
    const nonce = (await (await call("normal", "/v1/challenge", {})).json()).nonce;
    const first = await activate("normal", device1, nonce);
    assert.equal(first.status, 200);
    const license = await first.json();
    const verified = await jwtVerify(license.license, await importSPKI(publicPem, "RS256"), {
      issuer: "vickymianbox-accounts", audience: "vickymianbox-app"
    });

    test("anonymous trials survive reinstallations, expire without renewal and expose protected aggregate metrics", { skip: !DatabaseSync }, async () => {
      const { createWorker } = await import("../workers/accounts/src/index.mjs");
      const { jwtVerify, importSPKI, calculateJwkThumbprint } = await import("jose");
      const db = new DatabaseSync(":memory:");
      db.exec(fs.readFileSync(path.join(__dirname, "..", "workers", "accounts", "schema.sql"), "utf8"));
      const DB = {
        prepare(sql) {
          return {
            bind(...args) {
              return {
                all: async () => ({ results: db.prepare(sql).all(...args) }),
                run: async () => ({ meta: { changes: Number(db.prepare(sql).run(...args).changes) } }),
                first: async () => db.prepare(sql).get(...args) || null
              };
            },
            all: async () => ({ results: db.prepare(sql).all() })
          };
        },
        batch: async statements => Promise.all(statements.map(statement => statement.run()))
      };
      const signing = generateKeyPairSync("rsa", { modulusLength: 2048 });
      const env = {
        DB, OWNER_UID: "owner", LICENSE_PRIVATE_KEY: signing.privateKey.export({ type: "pkcs8", format: "pem" }),
        TRIAL_ID_KEY: "t".repeat(32), ACCOUNTS_METRICS_TOKEN: "m".repeat(32),
        TRIAL_RATE_LIMIT: { limit: async () => ({ success: true }) }
      };
      const worker = createWorker();
      const identity = { platform: "android", deviceId: "a".repeat(64) };
      const call = (route, body) => worker.fetch(new Request(`https://accounts.example${route}`, {
        method: "POST", headers: { "CF-Connecting-IP": "192.0.2.1" }, body: JSON.stringify(body)
      }), env);
      const device = () => {
        const keys = generateKeyPairSync("rsa", { modulusLength: 2048 });
        return { privateKey: keys.privateKey, publicKey: keys.publicKey.export({ format: "jwk" }) };
      };
      const activate = async (keys, nonce) => {
        if (!nonce) nonce = (await (await call("/v1/trial/challenge", identity)).json()).nonce;
        const proof = sign("RSA-SHA256", Buffer.from(`trial:android:${identity.deviceId}:${nonce}`), keys.privateKey)
          .toString("base64url");
        return call("/v1/trial/activate", { ...identity, nonce, proof, deviceKey: keys.publicKey });
      };
      try {
        const firstDevice = device();
        const first = await activate(firstDevice);
        assert.equal(first.status, 200);
        const firstBody = await first.json();
        assert.ok(firstBody.expiresAt > Date.now() + 2.99 * 86400000);
        const publicKey = await importSPKI(signing.publicKey.export({ type: "spki", format: "pem" }), "RS256");
        const verified = await jwtVerify(firstBody.license, publicKey, {
          issuer: "vickymianbox-accounts", audience: "vickymianbox-app", subject: `trial:android:${identity.deviceId}`
        });
        assert.equal(verified.payload.trial, true);
        assert.equal(verified.payload.owner, false);
        assert.equal(verified.payload.device, await calculateJwkThumbprint(firstDevice.publicKey));
        assert.equal(db.prepare("SELECT COUNT(*) AS n FROM anonymous_trials WHERE device_hash = ?").get(identity.deviceId).n, 0);

        const replacement = device();
        const nonce = (await (await call("/v1/trial/challenge", identity)).json()).nonce;
        const [reinstalled, replay] = await Promise.all([activate(replacement, nonce), activate(replacement, nonce)]);
        assert.deepEqual([reinstalled.status, replay.status].sort(), [200, 401]);
        const resumed = await (reinstalled.status === 200 ? reinstalled : replay).json();
        assert.equal(resumed.expiresAt, firstBody.expiresAt);
        assert.equal((await jwtVerify(resumed.license, publicKey)).payload.device, await calculateJwkThumbprint(replacement.publicKey));

        const now = Date.now();
        const insert = db.prepare("INSERT INTO accounts (uid, email, created_at, expires_at, suspended) VALUES (?, ?, ?, ?, ?)");
        insert.run("owner", "owner@example.invalid", now, now + 100000, 0);
        insert.run("active", "active@example.invalid", now, now + 100000, 0);
        insert.run("expired", "expired@example.invalid", now - 100000, now - 1, 0);
        insert.run("suspended", "suspended@example.invalid", now, now + 100000, 1);
        const metricRequest = token => new Request("https://accounts.example/v1/internal/metrics", {
          headers: { Authorization: `Bearer ${token}` }
        });
        assert.equal((await worker.fetch(metricRequest("wrong"), env)).status, 401);
        const stats = await (await worker.fetch(metricRequest("m".repeat(32)), env)).json();
        assert.deepEqual(stats, { activeAccounts: 1, activeTrials: 1 });
        db.prepare("UPDATE anonymous_trials SET expires_at = ?").run(now - 1);
        const expired = await activate(replacement);
        assert.equal(expired.status, 403);
        assert.match((await expired.json()).error, /ha terminado/);
        assert.equal(db.prepare("SELECT expires_at FROM anonymous_trials").get().expires_at, now - 1);
        assert.equal((await (await worker.fetch(metricRequest("m".repeat(32)), env)).json()).activeTrials, 0);

        insert.run("extended", "extended@example.invalid", now, now + 30 * 86400000, 0);
        const addDevice = db.prepare(
          "INSERT INTO devices (uid, fingerprint, public_key, label, created_at, last_seen_at) VALUES (?, ?, 'secret-key', ?, ?, ?)"
        );
        addDevice.run("extended", "secret-fingerprint", "Odin", now, now);
        addDevice.run("owner", "owner-fingerprint", "Owner PC", now, now);
        const usersRequest = token => new Request("https://accounts.example/v1/internal/users", {
          headers: { Authorization: `Bearer ${token}` }
        });
        assert.equal((await worker.fetch(usersRequest("wrong"), env)).status, 401);
        const usersText = await (await worker.fetch(usersRequest("m".repeat(32)), env)).text();
        assert.doesNotMatch(usersText, /secret-|owner@|Owner PC/);
        const users = JSON.parse(usersText);
        assert.deepEqual(users.accounts.map(account => [account.email.split("@")[0], account.status, account.free]).sort(), [
          ["active", "vigente", true], ["expired", "vencida", true],
          ["extended", "vigente", false], ["suspended", "suspendida", true]
        ]);
        assert.deepEqual(users.accounts.find(account => !account.free).devices, [{ label: "Odin", lastSeenAt: now }]);
        assert.deepEqual(users.trials.map(trial => [trial.platform, trial.status, trial.id.length]), [["android", "vencida", 8]]);
      } finally {
        db.close();
      }
    });
    assert.equal(verified.payload.device, await calculateJwkThumbprint(device1.publicKey));
    assert.equal(verified.payload.owner, false);
    assert.ok(verified.payload.exp <= Math.floor(license.subscriptionExpiresAt / 1000));
    assert.equal((await activate("normal", device1, nonce)).status, 401);
    assert.equal((await activate("normal", device1)).status, 200);
    assert.equal((await activate("normal", device2)).status, 403);
    assert.equal((await call("normal", "/v1/admin", { action: "update", uid: "normal" })).status, 403);
    assert.equal((await call("owner", "/v1/admin", {
      action: "update", uid: "normal", expiresAt: Date.now() + 10 * 86400000, deviceLimit: 2, suspended: false
    })).status, 200);
    assert.equal((await activate("normal", device2)).status, 200);
    assert.equal((await call("owner", "/v1/admin", {
      action: "update", uid: "normal", expiresAt: Date.now() + 10 * 86400000, deviceLimit: 2, suspended: true
    })).status, 200);
    assert.equal((await activate("normal", device1)).status, 403);
    assert.equal((await activate("owner", device1)).status, 200);
    const owner = await (await activate("owner", device2)).json();
    const ownerClaims = await jwtVerify(owner.license, await importSPKI(publicPem, "RS256"), {
      issuer: "vickymianbox-accounts", audience: "vickymianbox-app"
    });
    assert.equal(ownerClaims.payload.owner, true);
    assert.equal(ownerClaims.payload.exp, undefined);
  } finally {
    db.close();
  }
});

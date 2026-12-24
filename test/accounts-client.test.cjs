const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs/promises");
const os = require("node:os");
const path = require("node:path");
const crypto = require("node:crypto");
const { AccountsClient, AccountsServiceError, isConsoleLocked } = require("../src/accounts.cjs");

test("Firebase errors and password reset emails use Spanish", async () => {
  let fail = true;
  const client = new AccountsClient({
    directory: "unused", safeStorage: {}, config: { webApiKey: "test", serviceUrl: "https://accounts.example" },
    fetchImpl: async (url, options) => {
      if (fail) return Response.json({ error: { message: "INVALID_LOGIN_CREDENTIALS" } }, { status: 400 });
      if (url.endsWith("/v1/password-reset")) {
        assert.deepEqual(JSON.parse(options.body), { email: "u@example.invalid" });
        return Response.json({ delivery: "firebase" });
      }
      assert.equal(options.headers["X-Firebase-Locale"], "es");
      assert.equal(JSON.parse(options.body).requestType, "PASSWORD_RESET");
      return Response.json({});
    }
  });
  await assert.rejects(client.signIn("u@example.invalid", "wrong"), /Correo o contraseña incorrectos/);
  fail = false;
  await client.resetPassword("u@example.invalid");
});

test("password recovery uses Brevo and does not fall back after an error", async () => {
  let response = Response.json({ delivery: "brevo" });
  let calls = 0;
  const client = new AccountsClient({
    directory: "unused", safeStorage: {},
    config: { webApiKey: "test", serviceUrl: "https://accounts.example" },
    fetchImpl: async (url, options) => {
      calls++;
      assert.equal(url, "https://accounts.example/v1/password-reset");
      assert.deepEqual(JSON.parse(options.body), { email: "u@example.invalid" });
      return response;
    }
  });
  await client.resetPassword(" u@example.invalid ");
  assert.equal(calls, 1);
  response = Response.json({ error: "No disponible" }, { status: 503 });
  await assert.rejects(client.resetPassword("u@example.invalid"), /No disponible/);
  assert.equal(calls, 2);
});

test("registration saves the display name and retries verification without creating another account", async t => {
  const dir = await fs.mkdtemp(path.join(os.tmpdir(), "vickymian-registration-"));
  t.after(async () => {
    for (const file of await fs.readdir(dir)) await fs.unlink(path.join(dir, file));
    await fs.rmdir(dir);
  });
  const safeStorage = {
    isEncryptionAvailable: () => true,
    encryptString: value => Buffer.from(value),
    decryptString: value => value.toString()
  };
  let signups = 0;
  let updates = 0;
  let verificationAttempts = 0;
  const fetchImpl = async (url, options) => {
    if (url.includes("signUp")) {
      signups++;
      const body = JSON.parse(options.body);
      assert.equal(body.email, "u@example.invalid");
      return Response.json({ localId: "uid", email: body.email, refreshToken: "refresh", idToken: "initial" });
    }
    if (url.includes("securetoken.googleapis.com")) {
      const token = new URLSearchParams(options.body).get("refresh_token");
      assert.equal(token, updates === 0 ? "refresh" : "rotated");
      return Response.json({ user_id: "uid", id_token: "refreshed", refresh_token: token });
    }
    if (url.includes("accounts:update")) {
      updates++;
      const body = JSON.parse(options.body);
      assert.equal(body.idToken, "refreshed");
      assert.equal(body.displayName, "Jugador");
      return Response.json({ idToken: "updated", refreshToken: "rotated" });
    }
    if (url.endsWith("/v1/verification")) {
      assert.equal(options.headers.Authorization, "Bearer updated");
      return Response.json({ ok: true, delivery: "firebase" });
    }
    if (url.includes("sendOobCode")) {
      verificationAttempts++;
      assert.equal(options.headers["X-Firebase-Locale"], "es");
      assert.deepEqual(JSON.parse(options.body), { requestType: "VERIFY_EMAIL", idToken: "updated" });
      if (verificationAttempts === 1) return Response.json({ error: { message: "QUOTA_EXCEEDED" } }, { status: 429 });
      return Response.json({});
    }
    throw new Error(`Unexpected request: ${url}`);
  };
  const client = new AccountsClient({
    directory: dir, safeStorage, config: { webApiKey: "test", serviceUrl: "https://accounts.example" }, fetchImpl
  });
  assert.deepEqual(await client.register(" u@example.invalid ", "password"), { email: "u@example.invalid" });
  assert.equal(JSON.stringify(client.state).includes("password"), false);
  await assert.rejects(client.completeRegistration(" Jugador "), /límite de solicitudes/);
  await client.completeRegistration(" Jugador ");
  assert.equal(signups, 1);
  assert.equal(updates, 2);
  assert.equal(verificationAttempts, 2);
  await client.signOut();
  assert.deepEqual(await client.prepareSession(), { signedOut: true });
});

test("verification uses Brevo when enabled and never falls back after a delivery error", async () => {
  let calls = [];
  let result = Response.json({ ok: true, delivery: "brevo" });
  const client = new AccountsClient({
    directory: "unused", safeStorage: {},
    config: { webApiKey: "test", serviceUrl: "https://accounts.example" },
    fetchImpl: async (url, options) => {
      calls.push({ url, options });
      return result;
    }
  });
  await client.sendVerification("id-token");
  assert.equal(calls.length, 1);
  assert.equal(calls[0].options.headers.Authorization, "Bearer id-token");
  calls = [];
  result = Response.json({ error: "No se pudo enviar" }, { status: 503 });
  await assert.rejects(client.sendVerification("id-token"), /No se pudo enviar/);
  assert.equal(calls.length, 1);
  calls = [];
  result = Response.json({ ok: true });
  await assert.rejects(client.sendVerification("id-token"), /no confirmó/);
  assert.equal(calls.length, 1);
});

test("Windows login binds the device, limits offline access and preserves owner access", async t => {
  const { SignJWT, importPKCS8, calculateJwkThumbprint } = await import("jose");
  const dir = await fs.mkdtemp(path.join(os.tmpdir(), "vickymian-accounts-"));
  t.after(async () => {
    for (const file of await fs.readdir(dir)) await fs.unlink(path.join(dir, file));
    await fs.rmdir(dir);
  });

  test("Windows anonymous trial works offline and a reinstall retains the server expiration", async t => {
    const { SignJWT, importPKCS8, calculateJwkThumbprint } = await import("jose");
    const dirs = await Promise.all([0, 1].map(() => fs.mkdtemp(path.join(os.tmpdir(), "vmb-trial-"))));
    t.after(async () => {
      for (const dir of dirs) {
        for (const file of await fs.readdir(dir)) await fs.unlink(path.join(dir, file));
        await fs.rmdir(dir);
      }
    });
    const signing = crypto.generateKeyPairSync("rsa", { modulusLength: 2048 });
    const signingKey = await importPKCS8(signing.privateKey.export({ type: "pkcs8", format: "pem" }), "RS256");
    const config = {
      serviceUrl: "https://accounts.example",
      licensePublicKey: signing.publicKey.export({ type: "spki", format: "pem" })
    };
    const safeStorage = {
      isEncryptionAvailable: () => true,
      encryptString: value => Buffer.from(value),
      decryptString: value => value.toString()
    };
    const deviceId = "b".repeat(64);
    const expiresAt = Math.floor(Date.now() / 1000) + 3600;
    let offline = false;
    let expired = false;
    let requests = 0;
    const fetchImpl = async (url, options) => {
      requests++;
      if (offline) throw new TypeError("Network unavailable");
      const body = JSON.parse(options.body);
      assert.equal(body.deviceId, deviceId);
      assert.equal(body.platform, "windows");
      if (url.endsWith("/challenge")) return Response.json({ nonce: "nonce" });
      if (expired) return Response.json({ error: "La prueba gratuita ha terminado." }, { status: 403 });
      assert.ok(crypto.verify("RSA-SHA256", Buffer.from(`trial:windows:${deviceId}:nonce`),
        crypto.createPublicKey({ key: body.deviceKey, format: "jwk" }), Buffer.from(body.proof, "base64url")));
      const fingerprint = await calculateJwkThumbprint(body.deviceKey);
      const license = await new SignJWT({ device: fingerprint, owner: false, trial: true })
        .setProtectedHeader({ alg: "RS256" }).setIssuer("vickymianbox-accounts").setAudience("vickymianbox-app")
        .setSubject(`trial:windows:${deviceId}`).setIssuedAt().setExpirationTime(expiresAt).sign(signingKey);
      return Response.json({ license, expiresAt: expiresAt * 1000 });
    };
    const options = { safeStorage, config, fetchImpl, trialIdProvider: async () => deviceId };
    const original = new AccountsClient({ ...options, directory: dirs[0] });
    const first = await original.startTrial();
    assert.equal(first.trial, true);
    assert.equal(first.expiresAt, expiresAt * 1000);
    offline = true;
    const reopened = new AccountsClient({ ...options, directory: dirs[0] });
    const before = requests;
    assert.equal((await reopened.startTrial()).trial, true);
    assert.equal(requests, before);
    assert.equal((await reopened.assertAccess()).trial, true);
    const restarted = new AccountsClient({ ...options, directory: dirs[0] });
    const resumed = await restarted.prepareSession();
    assert.equal(resumed.trial, true);
    assert.equal(isConsoleLocked(resumed, "PS2"), true);
    assert.equal(isConsoleLocked(resumed, "snes"), false);
    await restarted.signOut();
    assert.deepEqual(await restarted.prepareSession(), { signedOut: true });
    reopened.state.trialLastCheck = Date.now() - 120000;
    await reopened.save();
    reopened.lastSaveAt = Date.now() - 61000;
    await reopened.assertAccess();
    const saved = JSON.parse((await fs.readFile(path.join(dirs[0], "accounts.bin"))).toString());
    assert.equal(saved.trialLastCheck, reopened.state.trialLastCheck);
    assert.ok(saved.trialLastCheck > Date.now() - 5000);
    reopened.state.trialLastCheck = Date.now() + 3600000;
    await assert.rejects(reopened.assertAccess(), /fecha/);

    offline = false;
    const reinstalled = new AccountsClient({ ...options, directory: dirs[1] });
    const second = await reinstalled.startTrial();
    assert.equal(second.expiresAt, first.expiresAt);
    assert.notEqual(reinstalled.state.devicePrivateKey, original.state.devicePrivateKey);
    reinstalled.state.trialLicense = null;
    expired = true;
    await assert.rejects(reinstalled.startTrial(), /terminado/);
    assert.equal(reinstalled.access, null);
    assert.match((await reinstalled.prepareSession()).trialError, /terminado/);
    assert.equal(reinstalled.state.resumeTrial, undefined);
  });
  const signing = crypto.generateKeyPairSync("rsa", { modulusLength: 2048 });
  const signingKey = await importPKCS8(signing.privateKey.export({ type: "pkcs8", format: "pem" }), "RS256");
  const config = {
    serviceUrl: "https://accounts.example", webApiKey: "test",
    licensePublicKey: signing.publicKey.export({ type: "spki", format: "pem" })
  };
  const safeStorage = {
    isEncryptionAvailable: () => true,
    encryptString: value => Buffer.from(value),
    decryptString: value => value.toString()
  };
  let owner = false;
  let offline = false;
  let requests = 0;
  const fetchImpl = async (url, options) => {
    requests++;
    if (offline) throw new TypeError("Network unavailable");
    const body = options.body ? JSON.parse(options.body) : {};
    if (url.includes("signInWithPassword")) {
      return Response.json({ localId: "uid", email: "u@example.invalid", refreshToken: "refresh", idToken: "id" });
    }
    if (url.includes("lookup")) return Response.json({ users: [{ localId: "uid", emailVerified: true }] });
    if (url.endsWith("/v1/challenge")) return Response.json({ nonce: "nonce" });
    if (url.endsWith("/v1/activate")) {
      const key = crypto.createPublicKey({ key: body.deviceKey, format: "jwk" });
      assert.ok(crypto.verify("RSA-SHA256", Buffer.from("uid:nonce"), key, Buffer.from(body.proof, "base64url")));
      const fingerprint = await calculateJwkThumbprint(body.deviceKey);
      let jwt = new SignJWT({ device: fingerprint, owner }).setProtectedHeader({ alg: "RS256" })
        .setIssuer("vickymianbox-accounts").setAudience("vickymianbox-app").setSubject("uid").setIssuedAt();
      if (!owner) jwt = jwt.setExpirationTime("3d");
      return Response.json({ license: await jwt.sign(signingKey) });
    }
    throw new Error(`Unexpected request: ${url}`);
  };
  const client = new AccountsClient({ directory: dir, safeStorage, config, fetchImpl });
  const access = await client.signIn("u@example.invalid", "password", true);
  assert.equal(access.owner, false);
  assert.equal(access.remembered, true);
  assert.ok(access.expiresAt > Date.now());
  assert.equal((await client.assertAccess()).email, "u@example.invalid");
  offline = true;
  const normalOffline = new AccountsClient({ directory: dir, safeStorage, config, fetchImpl });
  const beforeContinue = requests;
  assert.deepEqual(await normalOffline.prepareSession(), { remembered: true, email: "u@example.invalid" });
  assert.equal(requests, beforeContinue);
  await assert.rejects(normalOffline.assertAccess(), /Inicia sesión/);
  assert.equal((await normalOffline.continueRemembered()).owner, false);
  normalOffline.activate = async () => { throw new AccountsServiceError("Servicio no disponible", 503); };
  assert.equal((await normalOffline.restore()).owner, false);
  normalOffline.activate = async () => { throw new AccountsServiceError("Suscripción suspendida", 403); };
  await assert.rejects(normalOffline.restore(), /suspendida/);
  assert.equal(normalOffline.state.license, undefined);
  offline = false;
  client.state.lastCheck = Date.now() + 3600000;
  await assert.rejects(client.verifyCached(), /fecha/);
  client.state.lastCheck = Date.now();
  owner = true;
  const ownerAccess = await client.activate("id");
  assert.equal(ownerAccess.owner, true);
  offline = true;
  const before = requests;
  const restored = new AccountsClient({ directory: dir, safeStorage, config, fetchImpl });
  assert.equal((await restored.restore()).owner, true);
  assert.equal(requests, before);
  await restored.signOut();
  assert.deepEqual(await restored.restore(), { signedOut: true });

  offline = false;
  owner = false;
  await restored.signIn("u@example.invalid", "password", false);
  const notRemembered = new AccountsClient({ directory: dir, safeStorage, config, fetchImpl });
  assert.deepEqual(await notRemembered.prepareSession(), { signedOut: true });
  await assert.rejects(notRemembered.continueRemembered(), /No hay una sesión recordada/);
  assert.equal(notRemembered.state.refreshToken, undefined);

  await restored.signIn("u@example.invalid", "password", true);
  restored.state.rememberedUid = "another-user";
  await restored.save();
  const differentUser = new AccountsClient({ directory: dir, safeStorage, config, fetchImpl });
  assert.deepEqual(await differentUser.prepareSession(), { signedOut: true });
});

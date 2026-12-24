import { calculateJwkThumbprint, createRemoteJWKSet, errors, importJWK, importPKCS8, jwtVerify, SignJWT } from "jose";
import {
  reservePasswordReset, reserveVerification, sendPasswordResetEmail, sendVerificationEmail
} from "./verification.mjs";

const firebaseKeys = createRemoteJWKSet(new URL(
  "https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com"
));
const DAY = 24 * 60 * 60 * 1000;
const MAX_BODY_BYTES = 16 * 1024;
const PROJECT_ID = "vickymianbox";
const LICENSE_ISSUER = "vickymianbox-accounts";
const LICENSE_AUDIENCE = "vickymianbox-app";

function error(message, status) {
  return Response.json({ ok: false, error: message }, { status, headers: { "Cache-Control": "no-store" } });
}

async function authenticate(request, env, allowUnverified = false) {
  const authorization = request.headers.get("Authorization") || "";
  if (!authorization.startsWith("Bearer ")) return null;
  try {
    const { payload } = await jwtVerify(authorization.slice(7), firebaseKeys, {
      algorithms: ["RS256"],
      audience: PROJECT_ID,
      issuer: `https://securetoken.google.com/${PROJECT_ID}`,
      requiredClaims: ["sub", "exp", "iat", "auth_time"]
    });
    if (typeof payload.sub !== "string" || payload.sub.length < 1 || payload.sub.length > 128 ||
        typeof payload.auth_time !== "number" || payload.auth_time > Math.floor(Date.now() / 1000) ||
        typeof payload.email !== "string" || (!allowUnverified && payload.email_verified !== true) ||
        (allowUnverified && payload.email_verified !== false)) return null;
    return {
      uid: payload.sub, email: payload.email, authTime: payload.auth_time,
      emailVerified: payload.email_verified === true,
      owner: payload.sub === env.OWNER_UID
    };
  } catch (cause) {
    if (cause instanceof errors.JWTExpired || cause instanceof errors.JWTClaimValidationFailed ||
        cause instanceof errors.JWTInvalid || cause instanceof errors.JWSInvalid ||
        cause instanceof errors.JWSSignatureVerificationFailed || cause instanceof errors.JWKSNoMatchingKey ||
        cause instanceof errors.JOSENotSupported) return null;
    throw cause;
  }
}

export async function verifyFirebaseSession(request, identity, env, fetchImpl = fetch, allowUnverified = false) {
  if (!env.FIREBASE_WEB_API_KEY) throw new Error("Falta configurar Firebase Authentication");
  const authorization = request.headers.get("Authorization") || "";
  if (!authorization.startsWith("Bearer ")) return false;
  const response = await fetchImpl(
    `https://identitytoolkit.googleapis.com/v1/accounts:lookup?key=${encodeURIComponent(env.FIREBASE_WEB_API_KEY)}`,
    {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ idToken: authorization.slice(7) }),
      signal: AbortSignal.timeout(8000)
    }
  );
  const payload = await response.json();
  if (!response.ok) {
    const code = payload.error?.message;
    if ([400, 401, 403].includes(response.status) && [
      "INVALID_ID_TOKEN", "INVALID_USER_TOKEN", "TOKEN_EXPIRED", "USER_DISABLED",
      "USER_NOT_FOUND", "CREDENTIAL_TOO_OLD_LOGIN_AGAIN"
    ].includes(code)) return false;
    throw new Error(`Firebase no pudo consultar la sesión (HTTP ${response.status})`);
  }
  if (!Array.isArray(payload.users) || payload.users.length !== 1) {
    throw new Error("Firebase devolvió una respuesta de cuenta inválida");
  }
  const user = payload.users[0];
  if (!user || user.localId !== identity.uid || user.email !== identity.email ||
      (allowUnverified ? user.emailVerified === true : user.emailVerified !== true) ||
      user.disabled === true) return false;
  if (typeof user.validSince !== "string" || !/^\d+$/.test(user.validSince) ||
      !Number.isSafeInteger(Number(user.validSince))) {
    throw new Error("Firebase no devolvió la fecha de validez de la sesión");
  }
  identity.name = typeof user.displayName === "string" ? user.displayName.slice(0, 100) : "";
  return identity.authTime >= Number(user.validSince);
}

async function readJson(request) {
  const length = Number(request.headers.get("Content-Length") || 0);
  if (length > MAX_BODY_BYTES) throw new RangeError("Solicitud demasiado grande");
  const text = await request.text();
  if (new TextEncoder().encode(text).length > MAX_BODY_BYTES) throw new RangeError("Solicitud demasiado grande");
  const value = JSON.parse(text);
  if (!value || typeof value !== "object" || Array.isArray(value)) throw new TypeError("Solicitud inválida");
  return value;
}

async function challenge(env, identity) {
  const nonce = crypto.randomUUID();
  const now = Date.now();
  await env.DB.batch([
    env.DB.prepare("DELETE FROM challenges WHERE expires_at < ?").bind(now),
    env.DB.prepare("INSERT INTO challenges (nonce, uid, expires_at) VALUES (?, ?, ?)")
      .bind(nonce, identity.uid, now + 5 * 60 * 1000)
  ]);
  return Response.json({ ok: true, nonce }, { headers: { "Cache-Control": "no-store" } });
}

function deviceInputError(body) {
  if (typeof body.nonce !== "string" || body.nonce.length > 64 ||
      typeof body.proof !== "string" || !/^[A-Za-z0-9_-]{342,683}$/.test(body.proof) ||
      !body.deviceKey || typeof body.deviceKey !== "object" || Array.isArray(body.deviceKey)) {
    return "Datos del dispositivo inválidos";
  }
  const { kty, n, e } = body.deviceKey;
  if (kty !== "RSA" || typeof n !== "string" || n.length < 342 || n.length > 683 || e !== "AQAB") {
    return "Clave del dispositivo inválida";
  }
  return null;
}

async function deviceProof(body, message) {
  if (deviceInputError(body)) return null;
  const { kty, n, e } = body.deviceKey;
  const deviceKey = { kty, n, e };
  try {
    const key = await importJWK(deviceKey, "RS256");
    const encoded = body.proof.replace(/-/g, "+").replace(/_/g, "/");
    const signature = Uint8Array.from(atob(encoded), c => c.charCodeAt(0));
    const verified = await crypto.subtle.verify(
      { name: "RSASSA-PKCS1-v1_5" }, key, signature,
      new TextEncoder().encode(message)
    );
    if (!verified) return null;
    return { deviceKey, fingerprint: await calculateJwkThumbprint(deviceKey) };
  } catch {
    return null;
  }
}

async function activate(request, env, identity, body) {
  const invalid = deviceInputError(body);
  if (invalid) return error(invalid, 400);
  const verified = await deviceProof(body, `${identity.uid}:${body.nonce}`);
  if (!verified) return error("No se pudo verificar el dispositivo", 401);
  const { deviceKey, fingerprint } = verified;
  const now = Date.now();
  const consumed = await env.DB.prepare(
    "DELETE FROM challenges WHERE nonce = ? AND uid = ? AND expires_at >= ? RETURNING nonce"
  ).bind(body.nonce, identity.uid, now).first();
  if (!consumed) return error("Desafío vencido o utilizado", 401);

  const previous = await env.DB.prepare(
    "SELECT uid FROM accounts WHERE email = ? COLLATE NOCASE AND uid != ?"
  ).bind(identity.email, identity.uid).first();
  if (previous) return error("Este correo ya tiene una suscripción. Contacta al administrador.", 409);
  await env.DB.prepare(
    `INSERT INTO accounts (uid, email, created_at, expires_at)
     VALUES (?, ?, ?, ?) ON CONFLICT(uid) DO UPDATE SET email = excluded.email`
  ).bind(identity.uid, identity.email, now, now + 3 * DAY).run();
  const account = await env.DB.prepare(
    "SELECT uid, expires_at, device_limit, suspended FROM accounts WHERE uid = ?"
  ).bind(identity.uid).first();
  if (!account) throw new Error("No se pudo cargar la cuenta");
  if (!identity.owner && (account.suspended || account.expires_at <= now)) {
    return error(account.suspended ? "Suscripción suspendida" : "Suscripción vencida", 403);
  }
  const label = typeof body.deviceLabel === "string"
    ? body.deviceLabel.replace(/[\u0000-\u001f\u007f]/g, " ").trim().slice(0, 100)
    : "";
  const result = await env.DB.prepare(
    `INSERT INTO devices (uid, fingerprint, public_key, label, created_at, last_seen_at)
     SELECT ?, ?, ?, ?, ?, ?
     WHERE ? = 1 OR (
       EXISTS (SELECT 1 FROM accounts WHERE uid = ? AND suspended = 0 AND expires_at > ?)
       AND (EXISTS (SELECT 1 FROM devices WHERE uid = ? AND fingerprint = ?) OR
            (SELECT COUNT(*) FROM devices WHERE uid = ?) <
            (SELECT device_limit FROM accounts WHERE uid = ?))
     )
     ON CONFLICT(uid, fingerprint) DO UPDATE SET last_seen_at = excluded.last_seen_at, label = excluded.label`
  ).bind(
    identity.uid, fingerprint, JSON.stringify(deviceKey), label || "Dispositivo", now, now,
    identity.owner ? 1 : 0, identity.uid, now, identity.uid, fingerprint, identity.uid, identity.uid
  ).run();
  if (!result.meta?.changes) {
    return error("Suscripción inactiva o límite de dispositivos alcanzado", 403);
  }
  const key = await importPKCS8(env.LICENSE_PRIVATE_KEY, "RS256");
  let token = new SignJWT({ device: fingerprint, owner: identity.owner, email: identity.email })
    .setProtectedHeader({ alg: "RS256", typ: "JWT" })
    .setIssuer(LICENSE_ISSUER).setAudience(LICENSE_AUDIENCE).setSubject(identity.uid)
    .setIssuedAt(Math.floor(now / 1000));
  if (!identity.owner) token = token.setExpirationTime(Math.floor(Math.min(now + 3 * DAY, account.expires_at) / 1000));
  const license = await token.sign(key);
  return Response.json({
    ok: true, license, subscriptionExpiresAt: identity.owner ? null : account.expires_at,
    deviceLimit: identity.owner ? null : account.device_limit
  }, { headers: { "Cache-Control": "no-store" } });
}

async function trialDeviceHash(env, platform, deviceId) {
  const key = await crypto.subtle.importKey(
    "raw", new TextEncoder().encode(env.TRIAL_ID_KEY),
    { name: "HMAC", hash: "SHA-256" }, false, ["sign"]
  );
  const bytes = await crypto.subtle.sign(
    "HMAC", key, new TextEncoder().encode(`trial-v1:${platform}:${deviceId}`)
  );
  return Array.from(new Uint8Array(bytes), value => value.toString(16).padStart(2, "0")).join("");
}

async function trial(request, env, path) {
  if (typeof env.TRIAL_ID_KEY !== "string" || new TextEncoder().encode(env.TRIAL_ID_KEY).length < 32 ||
      !env.TRIAL_RATE_LIMIT) return error("Servicio de prueba sin configurar", 503);
  const ip = request.headers.get("CF-Connecting-IP");
  if (!ip || ip.length > 45) return error("No se pudo validar la conexión", 503);
  if (!(await env.TRIAL_RATE_LIMIT.limit({ key: ip })).success) {
    return error("Demasiados intentos. Prueba más tarde.", 429);
  }
  let body;
  try {
    body = await readJson(request);
  } catch (cause) {
    if (cause instanceof RangeError) return error("Solicitud demasiado grande", 413);
    if (cause instanceof SyntaxError || cause instanceof TypeError) return error("Solicitud inválida", 400);
    throw cause;
  }
  if (!["android", "windows"].includes(body.platform) ||
      typeof body.deviceId !== "string" || !/^[0-9a-f]{64}$/.test(body.deviceId)) {
    return error("Datos del dispositivo inválidos", 400);
  }
  const deviceHash = await trialDeviceHash(env, body.platform, body.deviceId);
  const subject = `trial:${body.platform}:${body.deviceId}`;
  if (path === "/v1/trial/challenge") return challenge(env, { uid: `trial:${deviceHash}` });
  const verified = await deviceProof(body, `${subject}:${body.nonce}`);
  if (!verified) return error("No se pudo verificar el dispositivo", 401);
  const now = Date.now();
  const consumed = await env.DB.prepare(
    "DELETE FROM challenges WHERE nonce = ? AND uid = ? AND expires_at >= ? RETURNING nonce"
  ).bind(body.nonce, `trial:${deviceHash}`, now).first();
  if (!consumed) return error("Desafío vencido o utilizado", 401);
  await env.DB.prepare(
    `INSERT INTO anonymous_trials (device_hash, platform, started_at, expires_at)
     VALUES (?, ?, ?, ?) ON CONFLICT(device_hash) DO NOTHING`
  ).bind(deviceHash, body.platform, now, now + 3 * DAY).run();
  const record = await env.DB.prepare(
    "SELECT expires_at FROM anonymous_trials WHERE device_hash = ?"
  ).bind(deviceHash).first();
  if (!record) throw new Error("No se pudo cargar la prueba gratuita");
  if (record.expires_at <= now) {
    return error("La prueba gratuita ha terminado. Crea una cuenta o inicia sesión para continuar.", 403);
  }
  const key = await importPKCS8(env.LICENSE_PRIVATE_KEY, "RS256");
  const license = await new SignJWT({ device: verified.fingerprint, owner: false, trial: true })
    .setProtectedHeader({ alg: "RS256", typ: "JWT" })
    .setIssuer(LICENSE_ISSUER).setAudience(LICENSE_AUDIENCE).setSubject(subject)
    .setIssuedAt(Math.floor(now / 1000)).setExpirationTime(Math.floor(record.expires_at / 1000))
    .sign(key);
  return Response.json({ ok: true, license, expiresAt: record.expires_at }, {
    headers: { "Cache-Control": "no-store" }
  });
}

async function metricsAccessError(request, env) {
  if (typeof env.ACCOUNTS_METRICS_TOKEN !== "string" ||
      new TextEncoder().encode(env.ACCOUNTS_METRICS_TOKEN).length < 32) return error("Métricas sin configurar", 503);
  const supplied = request.headers.get("Authorization") || "";
  const encoder = new TextEncoder();
  const [expectedHash, suppliedHash] = await Promise.all([
    crypto.subtle.digest("SHA-256", encoder.encode(`Bearer ${env.ACCOUNTS_METRICS_TOKEN}`)),
    crypto.subtle.digest("SHA-256", encoder.encode(supplied))
  ]);
  const a = new Uint8Array(expectedHash);
  const b = new Uint8Array(suppliedHash);
  let difference = 0;
  for (let i = 0; i < a.length; i++) difference |= a[i] ^ b[i];
  return difference === 0 ? null : error("Acceso restringido", 401);
}

async function metrics(env) {
  const now = Date.now();
  const [accounts, trials] = await Promise.all([
    env.DB.prepare("SELECT COUNT(*) AS count FROM accounts WHERE suspended = 0 AND expires_at > ? AND uid != ?")
      .bind(now, env.OWNER_UID).first(),
    env.DB.prepare("SELECT COUNT(*) AS count FROM anonymous_trials WHERE expires_at > ?").bind(now).first()
  ]);
  return Response.json({ activeAccounts: accounts.count, activeTrials: trials.count }, {
    headers: { "Cache-Control": "no-store" }
  });
}

async function users(env) {
  const now = Date.now();
  const [accounts, devices, trials] = await Promise.all([
    env.DB.prepare(
      `SELECT uid, email, created_at, expires_at, device_limit, suspended FROM accounts
       WHERE uid != ? ORDER BY expires_at DESC LIMIT 500`
    ).bind(env.OWNER_UID).all(),
    env.DB.prepare(
      "SELECT uid, label, last_seen_at FROM devices WHERE uid != ? ORDER BY last_seen_at DESC LIMIT 2000"
    ).bind(env.OWNER_UID).all(),
    env.DB.prepare(
      `SELECT substr(device_hash, 1, 8) AS id, platform, started_at, expires_at
       FROM anonymous_trials ORDER BY started_at DESC LIMIT 500`
    ).all()
  ]);
  return Response.json({
    accounts: accounts.results.map(account => ({
      email: account.email,
      status: account.suspended ? "suspendida" : account.expires_at > now ? "vigente" : "vencida",
      // Sin registro de pagos: solo se distingue si se añadieron días a los 3 iniciales.
      free: account.expires_at - account.created_at <= 3 * DAY,
      createdAt: account.created_at,
      expiresAt: account.expires_at,
      deviceLimit: account.device_limit,
      devices: devices.results.filter(device => device.uid === account.uid)
        .map(device => ({ label: device.label, lastSeenAt: device.last_seen_at }))
    })),
    trials: trials.results.map(trialRecord => ({
      id: trialRecord.id,
      platform: trialRecord.platform,
      status: trialRecord.expires_at > now ? "vigente" : "vencida",
      startedAt: trialRecord.started_at,
      expiresAt: trialRecord.expires_at
    })),
    truncated: accounts.results.length === 500 || devices.results.length === 2000 || trials.results.length === 500
  }, { headers: { "Cache-Control": "no-store" } });
}

async function admin(env, body) {
  const uid = typeof body.uid === "string" ? body.uid.trim() : "";
  if (!uid || uid.length > 128) return error("UID inválido", 400);
  if (body.action === "update") {
    if (!Number.isSafeInteger(body.expiresAt) || body.expiresAt < 0 ||
        !Number.isSafeInteger(body.deviceLimit) || body.deviceLimit < 1 || body.deviceLimit > 1000 ||
        typeof body.suspended !== "boolean") return error("Datos de suscripción inválidos", 400);
    const result = await env.DB.prepare(
      "UPDATE accounts SET expires_at = ?, device_limit = ?, suspended = ? WHERE uid = ?"
    ).bind(body.expiresAt, body.deviceLimit, body.suspended ? 1 : 0, uid).run();
    if (!result.meta?.changes) return error("Cuenta no encontrada", 404);
    return Response.json({ ok: true });
  }
  if (body.action === "remove_device") {
    if (typeof body.fingerprint !== "string" || !/^[A-Za-z0-9_-]{43}$/.test(body.fingerprint)) {
      return error("Dispositivo inválido", 400);
    }
    const result = await env.DB.prepare("DELETE FROM devices WHERE uid = ? AND fingerprint = ?")
      .bind(uid, body.fingerprint).run();
    if (!result.meta?.changes) return error("Dispositivo no encontrado", 404);
    return Response.json({ ok: true });
  }
  return error("Acción inválida", 400);
}

export function createWorker(verifyIdentity = authenticate, verifySession = verifyFirebaseSession) {
  return { async fetch(request, env) {
    const url = new URL(request.url);
    if (url.pathname === "/LogoVickymianBox.png" && request.method === "HEAD" && env.ASSETS) {
      const asset = await env.ASSETS.fetch(new Request(url, { method: "GET" }));
      return new Response(null, { status: asset.status, headers: asset.headers });
    }
    if (url.pathname === "/health" && request.method === "GET") return Response.json({ ok: true });
    const verification = request.method === "POST" && url.pathname === "/v1/verification";
    const reset = request.method === "POST" && url.pathname === "/v1/password-reset";
    if ((verification || reset) && env.CUSTOM_EMAIL_ENABLED !== "true") {
      return Response.json({ ok: true, delivery: "firebase" }, { headers: { "Cache-Control": "no-store" } });
    }
    if (!env.OWNER_UID || !env.LICENSE_PRIVATE_KEY || !env.DB) return error("Servicio sin configurar", 503);
    if (request.method === "GET" && ["/v1/internal/metrics", "/v1/internal/users"].includes(url.pathname)) {
      return await metricsAccessError(request, env) ||
        (url.pathname === "/v1/internal/users" ? users(env) : metrics(env));
    }
    if (request.method === "POST" && ["/v1/trial/challenge", "/v1/trial/activate"].includes(url.pathname)) {
      return trial(request, env, url.pathname);
    }
    if (reset) {
      if (!env.BREVO_API_KEY || !env.BREVO_SENDER_EMAIL || !env.FIREBASE_SERVICE_ACCOUNT ||
          !env.EMAIL_RATE_LIMIT_KEY) return error("El servicio de correo no está configurado", 503);
      const ip = request.headers.get("CF-Connecting-IP");
      if (!ip || ip.length > 45) return error("No se pudo validar la conexión", 503);
      let body;
      try {
        body = await readJson(request);
      } catch (cause) {
        if (cause instanceof RangeError) return error("Solicitud demasiado grande", 413);
        if (cause instanceof SyntaxError || cause instanceof TypeError) return error("Solicitud inválida", 400);
        throw cause;
      }
      const email = typeof body.email === "string" ? body.email.trim() : "";
      if (email.length > 254 || !/^[^\s@]+@[^\s@]+$/.test(email)) {
        return error("Introduce un correo electrónico válido.", 400);
      }
      let stage = "límites";
      try {
        if (!await reservePasswordReset(env, email, ip)) {
          return error("Se alcanzó el límite de solicitudes. Inténtalo más tarde.", 429);
        }
        stage = "envío";
        await sendPasswordResetEmail(env, email);
        return Response.json({ ok: true, delivery: "brevo" }, { headers: { "Cache-Control": "no-store" } });
      } catch (cause) {
        const detail = cause instanceof Error &&
          (/^(Google|Firebase|Brevo) rechazó la solicitud \(HTTP \d{3}\)$/.test(cause.message) ||
            /^Firebase no devolvió un enlace válido$/.test(cause.message) ||
            /^Firebase devolvió un enlace de verificación inesperado$/.test(cause.message) ||
            /^Credenciales del servicio de Firebase inválidas$/.test(cause.message))
          ? cause.message : "Error interno o de conexión";
        console.error(`No se pudo solicitar la recuperación de contraseña (${stage}):`, detail);
        return error("No se pudo solicitar la recuperación. Inténtalo más tarde.", 503);
      }
    }
    let identity;
    try {
      identity = await verifyIdentity(request, env, verification);
      if (identity && !await verifySession(request, identity, env, fetch, verification)) identity = null;
    } catch (cause) {
      console.error("No se pudo verificar la identidad con Firebase:", cause);
      return error("No se pudo conectar al servicio de identidad", 503);
    }
    if (!identity) return error("Inicia sesión y verifica tu correo electrónico", 401);
    if (verification) {
      if (!env.BREVO_API_KEY || !env.BREVO_SENDER_EMAIL || !env.FIREBASE_SERVICE_ACCOUNT) {
        return error("El servicio de correo no está configurado", 503);
      }
      try {
        if (!await reserveVerification(env, identity.uid)) {
          return error("Se alcanzó el límite de correos de verificación. Inténtalo más tarde.", 429);
        }
        await sendVerificationEmail(env, identity);
        return Response.json({ ok: true, delivery: "brevo" }, { headers: { "Cache-Control": "no-store" } });
      } catch (cause) {
        const detail = cause instanceof Error &&
          /^(Google|Firebase|Brevo) rechazó la solicitud \(HTTP \d{3}\)$/.test(cause.message)
          ? cause.message : "Error interno o de conexión";
        console.error("No se pudo enviar el correo de verificación:", detail);
        return error("No se pudo enviar el correo de verificación. Inténtalo más tarde.", 503);
      }
    }
    if (request.method === "POST" && url.pathname === "/v1/challenge") return challenge(env, identity);
    if (request.method === "GET" && url.pathname === "/v1/admin/accounts") {
      if (!identity.owner) return error("Acceso restringido", 403);
      const accounts = await env.DB.prepare(
        `SELECT uid, email, created_at, expires_at, device_limit, suspended,
         (SELECT COUNT(*) FROM devices WHERE devices.uid = accounts.uid) AS device_count
         FROM accounts ORDER BY created_at DESC LIMIT 500`
      ).all();
      const devices = await env.DB.prepare(
        "SELECT uid, fingerprint, label, created_at, last_seen_at FROM devices ORDER BY last_seen_at DESC LIMIT 2000"
      ).all();
      return Response.json({ ok: true, accounts: accounts.results, devices: devices.results }, {
        headers: { "Cache-Control": "no-store" }
      });
    }
    if (request.method !== "POST" || !["/v1/activate", "/v1/admin"].includes(url.pathname)) {
      return error("Ruta no encontrada", 404);
    }
    let body;
    try {
      body = await readJson(request);
    } catch (e) {
      if (e instanceof RangeError) return error("Solicitud demasiado grande", 413);
      if (e instanceof SyntaxError || e instanceof TypeError) return error("Solicitud inválida", 400);
      throw e;
    }
    if (url.pathname === "/v1/admin") {
      if (!identity.owner) return error("Acceso restringido", 403);
      return admin(env, body);
    }
    return activate(request, env, identity, body);
  } };
}

export default createWorker();

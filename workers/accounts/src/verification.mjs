import { importPKCS8, SignJWT } from "jose";

const PROJECT_ID = "vickymianbox";
const LOGO_URL = "https://vickymianbox-accounts.vickymianbox.workers.dev/LogoVickymianBox.png";
const HOUR = 60 * 60 * 1000;
const DAY = 24 * HOUR;

function escapeHtml(value) {
  return value.replace(/[&<>"']/g, character => ({
    "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;"
  })[character]);
}

async function jsonResponse(response, service) {
  if (!response.ok) throw new Error(`${service} rechazó la solicitud (HTTP ${response.status})`);
  try {
    return await response.json();
  } catch (cause) {
    throw new Error(`${service} devolvió una respuesta inválida`, { cause });
  }
}

async function googleAccessToken(env, fetchImpl) {
  let credentials;
  try {
    credentials = JSON.parse(env.FIREBASE_SERVICE_ACCOUNT);
  } catch (cause) {
    throw new Error("Credenciales del servicio de Firebase inválidas", { cause });
  }
  if (credentials.project_id !== PROJECT_ID || typeof credentials.client_email !== "string" ||
      typeof credentials.private_key !== "string") {
    throw new Error("Credenciales del servicio de Firebase inválidas");
  }
  const now = Math.floor(Date.now() / 1000);
  const assertion = await new SignJWT({
    scope: "https://www.googleapis.com/auth/identitytoolkit"
  }).setProtectedHeader({ alg: "RS256", typ: "JWT" })
    .setIssuer(credentials.client_email)
    .setSubject(credentials.client_email)
    .setAudience("https://oauth2.googleapis.com/token")
    .setIssuedAt(now)
    .setExpirationTime(now + 3600)
    .sign(await importPKCS8(credentials.private_key, "RS256"));
  const response = await fetchImpl("https://oauth2.googleapis.com/token", {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer", assertion
    }).toString(),
    signal: AbortSignal.timeout(8000)
  });
  const payload = await jsonResponse(response, "Google");
  if (typeof payload.access_token !== "string" || !payload.access_token) {
    throw new Error("Google no devolvió un token de servicio válido");
  }
  return payload.access_token;
}

async function generateLink(env, email, requestType, fetchImpl) {
  const token = await googleAccessToken(env, fetchImpl);
  const response = await fetchImpl(
    `https://identitytoolkit.googleapis.com/v1/projects/${PROJECT_ID}/accounts:sendOobCode`,
    {
      method: "POST",
      headers: { Authorization: `Bearer ${token}`, "Content-Type": "application/json" },
      body: JSON.stringify({ requestType, email, returnOobLink: true }),
      signal: AbortSignal.timeout(8000)
    }
  );
  if (!response.ok && requestType === "PASSWORD_RESET" && response.status === 400) {
    let payload;
    try {
      payload = await response.clone().json();
    } catch (cause) {
      throw new Error("Firebase devolvió una respuesta inválida", { cause });
    }
    if (["EMAIL_NOT_FOUND", "USER_DISABLED"].includes(payload.error?.message)) return null;
  }
  const payload = await jsonResponse(response, "Firebase");
  if (requestType === "PASSWORD_RESET" && !payload.oobLink && !payload.oobCode &&
      payload.kind === "identitytoolkit#GetOobConfirmationCodeResponse" &&
      typeof payload.email === "string" && payload.email.toLowerCase() === email.toLowerCase()) {
    return null;
  }
  let link;
  try {
    link = new URL(payload.oobLink);
  } catch (cause) {
    throw new Error("Firebase no devolvió un enlace válido", { cause });
  }
  if (link.protocol !== "https:" || link.hostname !== `${PROJECT_ID}.firebaseapp.com`) {
    throw new Error("Firebase devolvió un enlace de verificación inesperado");
  }
  link.searchParams.set("lang", "es");
  return link.href;
}

export async function reserveVerification(env, uid, now = Date.now()) {
  const dayStart = Math.floor(now / DAY) * DAY;
  const results = await env.DB.batch([
    env.DB.prepare("DELETE FROM verification_requests WHERE created_at < ?").bind(now - DAY),
    env.DB.prepare("DELETE FROM password_reset_requests WHERE created_at < ?").bind(now - DAY),
    env.DB.prepare(
      `INSERT INTO verification_requests (uid, created_at)
       SELECT ?, ?
       WHERE (SELECT COUNT(*) FROM verification_requests WHERE uid = ? AND created_at > ?) < 3
         AND ((SELECT COUNT(*) FROM verification_requests WHERE created_at >= ?)
           + (SELECT COUNT(*) FROM password_reset_requests WHERE created_at >= ?)) < 250`
    ).bind(uid, now, uid, now - HOUR, dayStart, dayStart)
  ]);
  return results[2].meta?.changes === 1;
}

async function hashLimitKey(secret, kind, value) {
  const encoder = new TextEncoder();
  const key = await crypto.subtle.importKey(
    "raw", encoder.encode(secret), { name: "HMAC", hash: "SHA-256" }, false, ["sign"]
  );
  const digest = await crypto.subtle.sign("HMAC", key, encoder.encode(`${kind}:${value}`));
  return Array.from(new Uint8Array(digest), byte => byte.toString(16).padStart(2, "0")).join("");
}

export async function reservePasswordReset(env, email, ip, now = Date.now()) {
  const [emailHash, ipHash] = await Promise.all([
    hashLimitKey(env.EMAIL_RATE_LIMIT_KEY, "email", email.toLowerCase()),
    hashLimitKey(env.EMAIL_RATE_LIMIT_KEY, "ip", ip)
  ]);
  const dayStart = Math.floor(now / DAY) * DAY;
  const results = await env.DB.batch([
    env.DB.prepare("DELETE FROM verification_requests WHERE created_at < ?").bind(now - DAY),
    env.DB.prepare("DELETE FROM password_reset_requests WHERE created_at < ?").bind(now - DAY),
    env.DB.prepare(
      `INSERT INTO password_reset_requests (email_hash, ip_hash, created_at)
       SELECT ?, ?, ?
       WHERE (SELECT COUNT(*) FROM password_reset_requests WHERE email_hash = ? AND created_at > ?) < 3
         AND (SELECT COUNT(*) FROM password_reset_requests WHERE ip_hash = ? AND created_at > ?) < 10
         AND ((SELECT COUNT(*) FROM verification_requests WHERE created_at >= ?)
           + (SELECT COUNT(*) FROM password_reset_requests WHERE created_at >= ?)) < 250`
    ).bind(emailHash, ipHash, now, emailHash, now - HOUR, ipHash, now - HOUR, dayStart, dayStart)
  ]);
  return results[2].meta?.changes === 1;
}

async function sendEmail(env, email, name, requestType, fetchImpl) {
  const reset = requestType === "PASSWORD_RESET";
  const link = await generateLink(env, email, requestType, fetchImpl);
  if (!link) return;
  const safeLink = escapeHtml(link);
  const greeting = name ? `Hola, ${name}.` : "¡Hola!";
  const title = reset ? "Recupera tu contraseña" : "¡Bienvenido a VickymianBox!";
  const instruction = reset
    ? "Solicitaste recuperar tu contraseña. Elige una nueva para volver a tu aventura."
    : "Confirma tu correo para activar tu cuenta y comenzar a jugar.";
  const button = reset ? "RECUPERAR MI CONTRASEÑA" : "CONFIRMAR MI CORREO";
  const ignore = reset
    ? "Si no solicitaste este cambio, puedes ignorar este mensaje. Tu contraseña no cambiará."
    : "Si no creaste esta cuenta, puedes ignorar este mensaje.";
  const html = `<!doctype html><html lang="es"><body style="margin:0;background:#111426;color:#f8f2dc;font-family:Arial,sans-serif">
<table role="presentation" width="100%" cellpadding="0" cellspacing="0"><tr><td align="center" style="padding:24px 12px">
<table role="presentation" width="100%" cellpadding="0" cellspacing="0" style="max-width:560px;background:#1d2240;border:3px solid #4be8ff">
<tr><td align="center" style="padding:24px 20px 8px"><img src="${LOGO_URL}" width="160" alt="VickymianBox" style="display:block;max-width:100%;height:auto"></td></tr>
<tr><td style="padding:16px 28px 30px"><h1 style="color:#4be8ff;font-size:24px">${title}</h1>
<p>${escapeHtml(greeting)}</p><p>${instruction}</p>
<p style="margin:28px 0"><a href="${safeLink}" style="display:inline-block;background:#4be8ff;color:#041320;padding:14px 20px;font-weight:bold;text-decoration:none;border:2px solid #bdf6ff">${button}</a></p>
<p>${ignore}</p>
<p style="font-size:12px;color:#c5c6d9">Si el botón no funciona, copia este enlace en tu navegador:<br><a href="${safeLink}" style="color:#4be8ff;word-break:break-all">${safeLink}</a></p>
</td></tr></table></td></tr></table></body></html>`;
  const text = `${greeting}\n\n${title}\n${instruction}\n${link}\n\n${ignore}`;
  const response = await fetchImpl("https://api.brevo.com/v3/smtp/email", {
    method: "POST",
    headers: { "api-key": env.BREVO_API_KEY, "Content-Type": "application/json" },
    body: JSON.stringify({
      sender: { email: env.BREVO_SENDER_EMAIL, name: "VickymianBox" },
      to: [{ email }],
      subject: reset ? "Recupera tu contraseña - VickymianBox" : "Confirma tu correo - VickymianBox",
      htmlContent: html,
      textContent: text
    }),
    signal: AbortSignal.timeout(8000)
  });
  const result = await jsonResponse(response, "Brevo");
  if (typeof result.messageId !== "string" || !result.messageId) {
    throw new Error("Brevo no confirmó el envío");
  }
}

export async function sendVerificationEmail(env, identity, fetchImpl = fetch) {
  await sendEmail(env, identity.email, identity.name, "VERIFY_EMAIL", fetchImpl);
}

export async function sendPasswordResetEmail(env, email, fetchImpl = fetch) {
  await sendEmail(env, email, "", "PASSWORD_RESET", fetchImpl);
}

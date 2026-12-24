const fs = require("node:fs/promises");
const path = require("node:path");
const crypto = require("node:crypto");
const { execFile } = require("node:child_process");
const { promisify } = require("node:util");
const trialLockedConsoles = require("../config/trial-locked-consoles.json");

function isConsoleLocked(access, consoleId) {
  const id = String(consoleId || "").toLowerCase().replace(/[^a-z0-9_-]/g, "");
  return access?.lockedConsoles?.includes(id) === true;
}

async function windowsTrialId() {
  if (process.platform !== "win32") throw new Error("La prueba gratuita solo está disponible en Windows.");
  const registry = path.join(process.env.SystemRoot || "C:\\Windows", "System32", "reg.exe");
  const { stdout } = await promisify(execFile)(registry, [
    "query", "HKLM\\SOFTWARE\\Microsoft\\Cryptography", "/v", "MachineGuid", "/reg:64"
  ], { timeout: 5000, windowsHide: true });
  const match = stdout.match(/MachineGuid\s+REG_SZ\s+([0-9a-f-]{36})\s*$/im);
  if (!match || !/^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}$/i.test(match[1])) {
    throw new Error("No se pudo identificar este equipo para la prueba gratuita.");
  }
  return crypto.createHash("sha256").update(`VickymianBox:trial:windows:${match[1].toLowerCase()}`).digest("hex");
}

class AccountsNetworkError extends Error {}
class TrialCacheInvalidError extends Error {}
class AccountsServiceError extends Error {
  constructor(message, status) {
    super(message);
    this.status = status;
  }
}

class AccountsClient {
  constructor({ directory, safeStorage, config, fetchImpl = fetch, trialIdProvider = windowsTrialId }) {
    this.file = path.join(directory, "accounts.bin");
    this.safeStorage = safeStorage;
    this.config = config;
    this.fetch = fetchImpl;
    this.trialIdProvider = trialIdProvider;
    this.state = null;
    this.access = null;
    this.lastSaveAt = 0;
    this.jose = import("jose");
  }

  async load() {
    if (this.state) return this.state;
    if (!this.safeStorage.isEncryptionAvailable()) throw new Error("Windows no permite cifrar la cuenta local.");
    try {
      this.state = JSON.parse(this.safeStorage.decryptString(await fs.readFile(this.file)));
    } catch (error) {
      if (error.code !== "ENOENT") throw new Error("No se pudo leer la cuenta cifrada.", { cause: error });
      this.state = {};
    }
    return this.state;
  }

  async save() {
    if (!this.safeStorage.isEncryptionAvailable()) throw new Error("Windows no permite cifrar la cuenta local.");
    await fs.mkdir(path.dirname(this.file), { recursive: true });
    const temporary = `${this.file}.${crypto.randomUUID()}.tmp`;
    try {
      await fs.writeFile(temporary, this.safeStorage.encryptString(JSON.stringify(this.state)));
      await fs.rename(temporary, this.file);
      this.lastSaveAt = Date.now();
    } catch (error) {
      try {
        await fs.unlink(temporary);
      } catch (cleanupError) {
        if (cleanupError.code !== "ENOENT") console.error("No se pudo quitar el archivo temporal de cuenta.", cleanupError);
      }
      throw error;
    }
  }

  async ensureDevice() {
    const state = await this.load();
    if (!state.devicePrivateKey) {
      const { privateKey } = crypto.generateKeyPairSync("rsa", {
        modulusLength: 2048,
        privateKeyEncoding: { type: "pkcs8", format: "pem" },
        publicKeyEncoding: { type: "spki", format: "pem" }
      });
      state.devicePrivateKey = privateKey;
      await this.save();
    }
    const privateKey = crypto.createPrivateKey(state.devicePrivateKey);
    const publicKey = crypto.createPublicKey(privateKey).export({ format: "jwk" });
    const { calculateJwkThumbprint } = await this.jose;
    return { privateKey, publicKey, fingerprint: await calculateJwkThumbprint(publicKey) };
  }

  async request(url, { method = "POST", body, token, form = false, locale, timeout = 10000 } = {}) {
    if (!url.startsWith("https://")) throw new Error("El servicio de cuentas debe usar HTTPS.");
    let response;
    try {
      response = await this.fetch(url, {
        method,
        headers: {
          ...(body !== undefined ? { "Content-Type": form ? "application/x-www-form-urlencoded" : "application/json" } : {}),
          ...(token ? { Authorization: `Bearer ${token}` } : {}),
          ...(locale ? { "X-Firebase-Locale": locale } : {})
        },
        ...(body !== undefined ? { body: form ? body : JSON.stringify(body) } : {}),
        signal: AbortSignal.timeout(timeout)
      });
    } catch (error) {
      throw new AccountsNetworkError("No se pudo conectar al servicio de cuentas.", { cause: error });
    }
    let payload;
    try {
      payload = await response.json();
    } catch (error) {
      throw new AccountsServiceError("El servicio devolvió una respuesta inválida.", response.status);
    }
    if (!response.ok) {
      const errorCode = typeof payload.error === "string" ? payload.error : payload.error?.message;
      const known = {
        INVALID_LOGIN_CREDENTIALS: "Correo o contraseña incorrectos.",
        INVALID_CREDENTIAL: "Correo o contraseña incorrectos.",
        INVALID_PASSWORD: "Correo o contraseña incorrectos.",
        INVALID_EMAIL: "Introduce un correo electrónico válido.",
        EMAIL_EXISTS: "Ya existe una cuenta con ese correo.",
        TOO_MANY_ATTEMPTS_TRY_LATER: "Demasiados intentos. Prueba más tarde.",
        QUOTA_EXCEEDED: "Se alcanzó el límite de solicitudes. Prueba más tarde.",
        USER_DISABLED: "La cuenta está desactivada.",
        EMAIL_NOT_FOUND: "Correo o contraseña incorrectos.",
        WEAK_PASSWORD: "La contraseña es demasiado corta."
      };
      const code = typeof errorCode === "string" ? errorCode.split(" : ")[0] : "";
      const isFirebase = url.startsWith("https://identitytoolkit.googleapis.com/") ||
        url.startsWith("https://securetoken.googleapis.com/");
      if (isFirebase && !known[code]) console.error("Firebase rechazó una solicitud de cuentas:", code || response.status);
      throw new AccountsServiceError(
        known[code] || (isFirebase ? "No se pudo completar la operación de cuenta. Inténtalo nuevamente." : errorCode) ||
          "No se pudo validar la cuenta.",
        response.status
      );
    }
    return payload;
  }

  firebaseUrl(method) {
    return `https://identitytoolkit.googleapis.com/v1/accounts:${method}?key=${encodeURIComponent(this.config.webApiKey)}`;
  }

  async signIn(email, password, remember = false) {
    this.access = null;
    const result = await this.request(this.firebaseUrl("signInWithPassword"), {
      body: { email: email.trim(), password, returnSecureToken: true }
    });
    const state = await this.load();
    if (state.uid !== result.localId) {
      delete state.license;
      delete state.lastCheck;
    }
    state.uid = result.localId;
    state.email = result.email;
    state.displayName = result.displayName || null;
    state.refreshToken = result.refreshToken;
    delete state.rememberedUid;
    await this.save();
    return this.activateAndRemember(remember, result.idToken);
  }

  async register(email, password) {
    this.access = null;
    const state = await this.load();
    const result = await this.request(this.firebaseUrl("signUp"), {
      body: { email: email.trim(), password, returnSecureToken: true }
    });
    delete state.license;
    delete state.lastCheck;
    delete state.rememberedUid;
    state.uid = result.localId;
    state.email = result.email;
    state.displayName = result.displayName || null;
    state.refreshToken = result.refreshToken;
    try {
      await this.save();
    } catch (error) {
      throw new Error("La cuenta se creó, pero no se pudo guardar la sesión. Inicia sesión para solicitar la verificación.", { cause: error });
    }
    return { email: state.email };
  }

  async completeRegistration(name) {
    const displayName = typeof name === "string" ? name.trim() : "";
    if (!displayName || displayName.length > 100) throw new Error("Introduce un nombre de usuario válido.");
    const idToken = await this.refreshToken();
    const result = await this.request(this.firebaseUrl("update"), {
      body: { idToken, displayName, returnSecureToken: true }
    });
    if (!result.idToken) throw new Error("Firebase no devolvió una sesión válida para verificar el correo.");
    if (result.refreshToken) {
      const state = await this.load();
      state.refreshToken = result.refreshToken;
      await this.save();
    }
    await this.sendVerification(result.idToken);
  }

  async sendVerification(idToken) {
    const token = idToken || await this.refreshToken();
    const result = await this.request(`${this.config.serviceUrl}/v1/verification`, {
      token, body: {}, timeout: 35000
    });
    if (result.delivery === "firebase") {
      await this.request(this.firebaseUrl("sendOobCode"), {
        body: { requestType: "VERIFY_EMAIL", idToken: token }, locale: "es"
      });
    } else if (result.delivery !== "brevo") {
      throw new Error("El servicio no confirmó el envío del correo de verificación.");
    }
  }

  async resetPassword(email) {
    const trimmed = email.trim();
    const result = await this.request(`${this.config.serviceUrl}/v1/password-reset`, {
      body: { email: trimmed }, timeout: 35000
    });
    if (result.delivery === "firebase") {
      await this.request(this.firebaseUrl("sendOobCode"), {
        body: { requestType: "PASSWORD_RESET", email: trimmed }, locale: "es"
      });
    } else if (result.delivery !== "brevo") {
      throw new Error("El servicio no confirmó la solicitud de recuperación.");
    }
  }

  async refreshToken() {
    const state = await this.load();
    if (!state.refreshToken) throw new AccountsServiceError("Inicia sesión para continuar.", 401);
    const result = await this.request(
      `https://securetoken.googleapis.com/v1/token?key=${encodeURIComponent(this.config.webApiKey)}`,
      { body: new URLSearchParams({ grant_type: "refresh_token", refresh_token: state.refreshToken }).toString(), form: true }
    );
    if (result.user_id !== state.uid || !result.id_token || !result.refresh_token) {
      throw new AccountsServiceError("La sesión de Firebase no es válida.", 401);
    }
    state.refreshToken = result.refresh_token;
    await this.save();
    return result.id_token;
  }

  async activate(idToken) {
    const token = idToken || await this.refreshToken();
    const state = await this.load();
    const profile = await this.request(this.firebaseUrl("lookup"), { body: { idToken: token } });
    if (!profile.users?.[0]?.emailVerified) return { needsVerification: true, email: state.email };
    state.email = profile.users[0].email || state.email;
    state.displayName = profile.users[0].displayName || state.displayName || null;
    const device = await this.ensureDevice();
    const challenge = await this.request(`${this.config.serviceUrl}/v1/challenge`, { token, body: {} });
    const proof = crypto.sign("RSA-SHA256", Buffer.from(`${state.uid}:${challenge.nonce}`), device.privateKey).toString("base64url");
    const result = await this.request(`${this.config.serviceUrl}/v1/activate`, {
      token,
      body: { nonce: challenge.nonce, proof, deviceKey: device.publicKey, deviceLabel: "Windows" }
    });
    state.license = result.license;
    state.lastCheck = Date.now();
    delete state.resumeTrial;
    const access = await this.verifyCached();
    await this.save();
    this.access = access;
    return access;
  }

  async verifyCached(trial = false) {
    const state = await this.load();
    const license = trial ? state.trialLicense : state.license;
    const subject = trial ? `trial:windows:${await this.trialIdProvider()}` : state.uid;
    if (!license || !subject) throw new Error(trial
      ? "Se necesita conexión para iniciar la prueba gratuita."
      : "Se necesita conexión para validar esta cuenta por primera vez.");
    const device = await this.ensureDevice();
    const { jwtVerify, importSPKI } = await this.jose;
    const key = await importSPKI(this.config.licensePublicKey, "RS256");
    const { payload } = await jwtVerify(license, key, {
      algorithms: ["RS256"], issuer: "vickymianbox-accounts", audience: "vickymianbox-app",
      subject, requiredClaims: ["sub", "iat", "device"]
    });
    if (payload.device !== device.fingerprint) {
      const ErrorType = trial ? TrialCacheInvalidError : Error;
      throw new ErrorType("La licencia no corresponde a este dispositivo.");
    }
    const owner = payload.owner === true;
    if ((payload.trial === true) !== trial || (trial && owner)) {
      const ErrorType = trial ? TrialCacheInvalidError : Error;
      throw new ErrorType("El tipo de licencia no es válido.");
    }
    const lastCheck = trial ? state.trialLastCheck : state.lastCheck;
    if (typeof payload.iat !== "number" || (!owner && (typeof payload.exp !== "number" || payload.iat > Math.floor(Date.now() / 1000) + 60 ||
        Date.now() + 60000 < (lastCheck || 0)))) {
      const ErrorType = trial ? TrialCacheInvalidError : Error;
      throw new ErrorType("La licencia venció o cambió la fecha del equipo. Conéctate para verificarla.");
    }
    if (trial) state.trialLastCheck = Date.now();
    else state.lastCheck = Date.now();
    return {
      owner, trial, lockedConsoles: trial ? trialLockedConsoles : [],
      email: trial ? null : state.email, displayName: trial ? null : owner ? "Vickymian" : state.displayName,
      remembered: !trial && state.rememberedUid === state.uid, expiresAt: payload.exp ? payload.exp * 1000 : null
    };
  }

  async startTrial() {
    this.access = null;
    const state = await this.load();
    if (state.trialLicense) {
      let access;
      try {
        access = await this.verifyCached(true);
      } catch (error) {
        const { errors } = await this.jose;
        if (!(error instanceof errors.JOSEError) && !(error instanceof TrialCacheInvalidError)) throw error;
        console.warn("No se pudo usar la prueba guardada; se verificará en línea.", error.message);
      }
      if (access) {
        await this.signOut();
        state.resumeTrial = true;
        await this.save();
        this.access = access;
        return access;
      }
    }
    const deviceId = await this.trialIdProvider();
    const identity = { platform: "windows", deviceId };
    const device = await this.ensureDevice();
    const challenge = await this.request(`${this.config.serviceUrl}/v1/trial/challenge`, { body: identity });
    const proof = crypto.sign("RSA-SHA256", Buffer.from(`trial:windows:${deviceId}:${challenge.nonce}`),
      device.privateKey).toString("base64url");
    const result = await this.request(`${this.config.serviceUrl}/v1/trial/activate`, {
      body: { ...identity, nonce: challenge.nonce, proof, deviceKey: device.publicKey }
    });
    state.trialLicense = result.license;
    state.trialLastCheck = Date.now();
    const access = await this.verifyCached(true);
    await this.signOut();
    state.resumeTrial = true;
    await this.save();
    this.access = access;
    return access;
  }

  async activateAndRemember(remember, idToken) {
    const result = await this.activate(idToken);
    if (result.needsVerification) return result;
    const state = await this.load();
    if (remember === true) state.rememberedUid = state.uid;
    else delete state.rememberedUid;
    try {
      await this.save();
    } catch (error) {
      this.access = null;
      throw error;
    }
    this.access = { ...result, remembered: remember === true };
    return this.access;
  }

  async prepareSession() {
    this.access = null;
    const state = await this.load();
    if (state.uid && state.rememberedUid === state.uid) {
      return { remembered: true, email: state.email };
    }
    if (state.resumeTrial && !this.trialResumeSkipped) {
      try {
        return await this.startTrial();
      } catch (error) {
        if (error instanceof AccountsServiceError && error.status === 403) delete state.resumeTrial;
        await this.signOut();
        return { signedOut: true, trialError: error.message };
      }
    }
    if (state.uid || state.refreshToken || state.license || state.rememberedUid) await this.signOut();
    return { signedOut: true };
  }

  async continueRemembered() {
    const state = await this.load();
    if (!state.uid || state.rememberedUid !== state.uid) {
      throw new Error("No hay una sesión recordada en este dispositivo.");
    }
    return this.restore();
  }

  async restore() {
    const state = await this.load();
    if (!state.uid) return { signedOut: true };
    if (state.license) {
      try {
        const cached = await this.verifyCached();
        if (cached.owner) {
          this.access = cached;
          return cached;
        }
      } catch (error) {
        console.warn("No se pudo validar la licencia guardada.", error.message);
      }
    }
    try {
      return await this.activate();
    } catch (error) {
      if (error instanceof AccountsNetworkError || (error instanceof AccountsServiceError && error.status >= 500)) {
        this.access = await this.verifyCached();
        await this.save();
        return this.access;
      }
      if (error instanceof AccountsServiceError && error.status >= 400 && error.status < 500) {
        delete state.license;
        await this.save();
      }
      throw error;
    }
  }

  async assertAccess() {
    if (!this.access) throw new Error("Inicia sesión para usar la aplicación.");
    const trial = this.access.trial === true;
    try {
      this.access = await this.verifyCached(trial);
    } catch (error) {
      this.access = null;
      throw error;
    }
    if (Date.now() - this.lastSaveAt >= 60000) await this.save();
    return this.access;
  }

  async signOut() {
    const state = await this.load();
    // Al salir de la prueba para iniciar sesión, no retomarla hasta volver a abrir la app.
    if (this.access?.trial) this.trialResumeSkipped = true;
    delete state.uid;
    delete state.email;
    delete state.displayName;
    delete state.refreshToken;
    delete state.license;
    delete state.lastCheck;
    delete state.rememberedUid;
    this.access = null;
    await this.save();
  }
}

module.exports = { AccountsClient, AccountsNetworkError, AccountsServiceError, isConsoleLocked };

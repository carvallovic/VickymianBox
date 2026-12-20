const ARCHIVE_LOGIN_URL = "https://archive.org/services/xauthn/?op=login";
const REQUIRED_COOKIE_NAMES = ["logged-in-user", "logged-in-sig"];
const BROWSER_USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

function isArchiveOrgHost(value) {
  let url;
  try {
    url = new URL(value);
  } catch {
    return false;
  }
  if (url.protocol !== "https:") return false;
  const hostname = url.hostname.toLowerCase();
  return hostname === "archive.org" || hostname.endsWith(".archive.org");
}

function getSetCookieHeaders(headers) {
  if (typeof headers.getSetCookie === "function") return headers.getSetCookie();
  const combined = headers.get("set-cookie");
  return combined ? combined.split(/,(?=\s*[^;,=\s]+=[^;,]*)/) : [];
}

function getArchiveCookieHeader(headers) {
  const cookies = new Map();
  for (const header of getSetCookieHeaders(headers)) {
    const [cookie, ...attributes] = header.split(";");
    const separator = cookie.indexOf("=");
    if (separator <= 0) continue;

    const name = cookie.slice(0, separator).trim().toLowerCase();
    if (!REQUIRED_COOKIE_NAMES.includes(name)) continue;
    const domainAttribute = attributes.find(attribute => /^\s*domain=/i.test(attribute));
    if (domainAttribute) {
      const domain = domainAttribute.slice(domainAttribute.indexOf("=") + 1).trim().replace(/^\./, "").toLowerCase();
      if (domain !== "archive.org") continue;
    }
    cookies.set(name, cookie.trim());
  }

  if (!REQUIRED_COOKIE_NAMES.every(name => cookies.has(name))) return "";
  return REQUIRED_COOKIE_NAMES.map(name => cookies.get(name)).join("; ");
}

async function loginArchiveOrg(email, password, fetchImpl = fetch) {
  const normalizedEmail = typeof email === "string" ? email.trim() : "";
  if (!normalizedEmail || normalizedEmail.length > 254 || /[\r\n]/.test(normalizedEmail)) {
    throw new TypeError("El correo de Archive.org no es válido.");
  }
  if (typeof password !== "string" || !password || password.length > 4096) {
    throw new TypeError("La contraseña de Archive.org no es válida.");
  }

  let response;
  try {
    response = await fetchImpl(ARCHIVE_LOGIN_URL, {
      method: "POST",
      headers: {
        "content-type": "application/x-www-form-urlencoded",
        "User-Agent": BROWSER_USER_AGENT,
        Accept: "application/json, text/plain, */*"
      },
      body: new URLSearchParams({ email: normalizedEmail, password }).toString(),
      redirect: "manual",
      signal: AbortSignal.timeout(30000)
    });
  } catch (error) {
    throw new Error(`No se pudo conectar con Archive.org para iniciar sesión: ${error.cause?.message || error.message}`);
  }

  let result;
  try {
    result = await response.json();
  } catch {
    result = null;
  }
  if (!response.ok || result?.success === false) {
    const reason = result?.values?.reason;
    const details = reason === "account_not_found"
      ? "No se encontró la cuenta. Revisa el correo."
      : reason === "account_bad_password"
        ? "La contraseña es incorrecta."
        : typeof reason === "string"
          ? reason
          : typeof result?.error === "string"
            ? result.error
            : typeof result?.message === "string"
              ? result.message
              : "";
    throw new Error(details ? `Archive.org rechazó el inicio de sesión: ${details}` : `Archive.org respondió con HTTP ${response.status} al iniciar sesión.`);
  }

  const cookies = result?.values?.cookies;
  const userCookie = typeof cookies?.["logged-in-user"] === "string" ? cookies["logged-in-user"] : "";
  const signatureCookie = typeof cookies?.["logged-in-sig"] === "string" ? cookies["logged-in-sig"] : "";
  const cookieValuesAreSafe = userCookie && signatureCookie && !/[;\r\n]/.test(userCookie) && !/[;\r\n]/.test(signatureCookie);
  const cookieHeader = cookieValuesAreSafe
    ? `logged-in-user=${userCookie}; logged-in-sig=${signatureCookie}`
    : getArchiveCookieHeader(response.headers);
  if (!cookieHeader) {
    throw new Error("Archive.org no devolvió una sesión válida. Verifica tu cuenta y vuelve a intentarlo.");
  }
  return cookieHeader;
}

async function fetchWithArchiveCookie(target, cookieHeader = "", fetchImpl = fetch, requestOptions = {}) {
  let url = new URL(target);
  if (!["http:", "https:"].includes(url.protocol) || url.username || url.password) {
    throw new TypeError("La URL debe usar HTTP o HTTPS y no incluir credenciales.");
  }

  const { headers: requestHeaders = {}, signal: requestSignal, timeoutMs = 300000, ...fetchOptions } = requestOptions;
  const timeoutSignal = AbortSignal.timeout(timeoutMs);
  const signal = requestSignal ? AbortSignal.any([requestSignal, timeoutSignal]) : timeoutSignal;
  for (let redirects = 0; redirects <= 10; redirects += 1) {
    const headers = {
      "User-Agent": BROWSER_USER_AGENT,
      Accept: "*/*",
      ...requestHeaders
    };
    for (const name of Object.keys(headers)) {
      if (name.toLowerCase() === "cookie") delete headers[name];
    }
    if (isArchiveOrgHost(url.href)) {
      if (cookieHeader) headers.Cookie = cookieHeader;
      if (!Object.keys(headers).some(name => name.toLowerCase() === "referer")) {
        headers.Referer = "https://archive.org/";
      }
    }
    const response = await fetchImpl(url, {
      ...fetchOptions,
      headers,
      redirect: "manual",
      signal
    });
    const location = response.headers.get("location");
    if (![301, 302, 303, 307, 308].includes(response.status) || !location) return response;

    if (redirects === 10) {
      await response.body?.cancel();
      throw new Error("Archive.org realizó demasiadas redirecciones.");
    }
    const nextUrl = new URL(location, url);
    if (!["http:", "https:"].includes(nextUrl.protocol) || nextUrl.username || nextUrl.password) {
      await response.body?.cancel();
      throw new TypeError("El servidor redirigió a una URL no permitida.");
    }
    await response.body?.cancel();
    url = nextUrl;
  }
  throw new Error("No se pudo completar la redirección de Archive.org.");
}

module.exports = { fetchWithArchiveCookie, getArchiveCookieHeader, isArchiveOrgHost, loginArchiveOrg };

const assert = require("node:assert/strict");
const test = require("node:test");
const { fetchWithArchiveCookie, getArchiveCookieHeader, isArchiveOrgHost, loginArchiveOrg } = require("../src/archive-auth.cjs");

const sessionCookies = "logged-in-user=person%40example.com; logged-in-sig=signature";

test("limits Archive.org authentication to archive.org and its subdomains", () => {
  assert.equal(isArchiveOrgHost("https://archive.org/download/item/file.zip"), true);
  assert.equal(isArchiveOrgHost("https://ia801.us.archive.org/file.zip"), true);
  assert.equal(isArchiveOrgHost("https://archive.org.example.net/file.zip"), false);
  assert.equal(isArchiveOrgHost("http://archive.org/download/item/file.zip"), false);
  assert.equal(isArchiveOrgHost("file:///archive.org"), false);
});

test("keeps only the Archive.org login cookies scoped to Archive.org", () => {
  const headers = {
    getSetCookie: () => [
      "logged-in-user=person%40example.com; Domain=.archive.org; Path=/; Secure",
      "logged-in-sig=signature; Domain=archive.org; Path=/; Secure",
      "tracking=value; Domain=.archive.org; Path=/",
      "logged-in-sig=external; Domain=example.net; Path=/"
    ]
  };
  assert.equal(getArchiveCookieHeader(headers), sessionCookies);
  assert.equal(getArchiveCookieHeader({ getSetCookie: () => ["logged-in-user=only; Domain=.archive.org"] }), "");
});

test("logs in over HTTPS and returns only the required session cookies", async () => {
  let request;
  const cookieHeader = await loginArchiveOrg(" person@example.com ", "password with spaces", async (url, options) => {
    request = { url: String(url), options };
    return {
      ok: true,
      status: 200,
      json: async () => ({
        success: true,
        values: { cookies: { "logged-in-user": "person%40example.com", "logged-in-sig": "signature" } }
      }),
      headers: { getSetCookie: () => [] }
    };
  });

  assert.equal(request.url, "https://archive.org/services/xauthn/?op=login");
  assert.equal(request.options.method, "POST");
  assert.equal(request.options.redirect, "manual");
  assert.equal(new URLSearchParams(request.options.body).get("email"), "person@example.com");
  assert.equal(new URLSearchParams(request.options.body).get("password"), "password with spaces");
  assert.equal(cookieHeader, sessionCookies);
});

test("reports invalid Archive.org credentials without accepting an incomplete response", async () => {
  await assert.rejects(
    loginArchiveOrg("person@example.com", "wrong password", async () => ({
      ok: true,
      status: 200,
      json: async () => ({ success: false, values: { reason: "account_bad_password" } }),
      headers: { getSetCookie: () => [] }
    })),
    /La contraseña es incorrecta/
  );
  await assert.rejects(
    loginArchiveOrg("person@example.com", "password", async () => ({
      ok: true,
      status: 200,
      json: async () => ({ success: true, values: { cookies: {} } }),
      headers: { getSetCookie: () => [] }
    })),
    /no devolvió una sesión válida/
  );
});

test("does not forward Archive.org cookies to external redirect hosts", async () => {
  const requested = [];
  const response = await fetchWithArchiveCookie("https://archive.org/download/item/file.zip", sessionCookies, async (url, options) => {
    requested.push({ host: new URL(url).hostname, cookie: options.headers?.Cookie || "" });
    if (requested.length === 1) return new Response(null, { status: 302, headers: { location: "https://ia801.us.archive.org/file.zip" } });
    if (requested.length === 2) return new Response(null, { status: 302, headers: { location: "https://cdn.example.net/file.zip" } });
    return new Response("file data");
  });

  assert.equal(response.status, 200);
  assert.deepEqual(requested, [
    { host: "archive.org", cookie: sessionCookies },
    { host: "ia801.us.archive.org", cookie: sessionCookies },
    { host: "cdn.example.net", cookie: "" }
  ]);
});

test("forwards byte-range headers through redirects without leaking Archive.org cookies", async () => {
  const requested = [];
  await fetchWithArchiveCookie(
    "https://archive.org/download/item/file.zip",
    sessionCookies,
    async (url, options) => {
      requested.push({
        host: new URL(url).hostname,
        cookie: options.headers?.Cookie || "",
        range: options.headers?.Range || ""
      });
      if (requested.length === 1) {
        return new Response(null, { status: 302, headers: { location: "https://cdn.example.net/file.zip" } });
      }
      return new Response("rest of file", { status: 206 });
    },
    { headers: { Range: "bytes=128-", "If-Range": '"file-v1"' } }
  );

  assert.deepEqual(requested, [
    { host: "archive.org", cookie: sessionCookies, range: "bytes=128-" },
    { host: "cdn.example.net", cookie: "", range: "bytes=128-" }
  ]);
});

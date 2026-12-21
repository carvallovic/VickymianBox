const test = require("node:test");
const assert = require("node:assert/strict");
const crypto = require("node:crypto");
const fs = require("node:fs/promises");
const os = require("node:os");
const path = require("node:path");

const {
  DEFAULT_R2_BASE_URL,
  DEFAULT_UPDATE_MANIFEST_URL,
  checkForWindowsUpdate,
  compareSemver,
  downloadAndVerifyWindowsUpdate,
  validateTrustedHttpsUrl,
  validateUpdateManifest
} = require("../src/auto-updater.cjs");

const TRUSTED_HOST = new URL(DEFAULT_R2_BASE_URL).hostname;
const VALID_SHA = "a".repeat(64);

function makeReadableStream(chunks) {
  let idx = 0;
  return new ReadableStream({
    pull(controller) {
      if (idx >= chunks.length) {
        controller.close();
        return;
      }
      controller.enqueue(chunks[idx]);
      idx += 1;
    }
  });
}

test("compareSemver compares major, minor, patch and v-prefix correctly", () => {
  assert.equal(compareSemver("1.2.0", "1.1.0"), 1);
  assert.equal(compareSemver("1.10.0", "1.2.0"), 1);
  assert.equal(compareSemver("v1.1.0", "1.1.0"), 0);
  assert.equal(compareSemver("1.0.9", "1.1.0"), -1);
  assert.equal(compareSemver("invalid", "1.1.0"), 0);
});

test("validateTrustedHttpsUrl enforces HTTPS and trusted R2 host", () => {
  const ok = validateTrustedHttpsUrl(
    `${DEFAULT_R2_BASE_URL}/releases/v1.2.0/VickymianBox.exe`,
    TRUSTED_HOST
  );
  assert.equal(ok, `${DEFAULT_R2_BASE_URL}/releases/v1.2.0/VickymianBox.exe`);

  assert.throws(
    () => validateTrustedHttpsUrl(`http://${TRUSTED_HOST}/releases/app.exe`, TRUSTED_HOST),
    /HTTPS/i
  );
  assert.throws(
    () => validateTrustedHttpsUrl("https://evil.example.com/releases/app.exe", TRUSTED_HOST),
    /origen de actualización/i
  );
  assert.throws(
    () => validateTrustedHttpsUrl(`https://user:pass@${TRUSTED_HOST}/app.exe`, TRUSTED_HOST),
    /HTTPS/i
  );
});

test("validateUpdateManifest validates SHA-256 and trusted download URL", () => {
  const valid = validateUpdateManifest(
    {
      version: "v1.2.0",
      releasedAt: "2026-12-21T15:00:00Z",
      notes: "Auto-update desde Cloudflare R2",
      windows: {
        url: `${DEFAULT_R2_BASE_URL}/releases/v1.2.0/VickymianBox.exe`,
        filename: "VickymianBox ROM Manager 1.2.0.exe",
        sha256: VALID_SHA.toUpperCase(),
        size: 123456
      }
    },
    TRUSTED_HOST
  );

  assert.equal(valid.version, "1.2.0");
  assert.equal(valid.windows.sha256, VALID_SHA);
  assert.equal(valid.windows.size, 123456);

  assert.throws(
    () =>
      validateUpdateManifest(
        {
          version: "1.2.0",
          windows: {
            url: `${DEFAULT_R2_BASE_URL}/releases/v1.2.0/VickymianBox.exe`,
            sha256: "short-sha"
          }
        },
        TRUSTED_HOST
      ),
    /SHA-256/i
  );

  assert.throws(
    () =>
      validateUpdateManifest(
        {
          version: "1.2.0",
          windows: {
            url: "https://untrusted.example.org/app.exe",
            sha256: VALID_SHA
          }
        },
        TRUSTED_HOST
      ),
    /origen de actualización/i
  );
});

test("checkForWindowsUpdate handles 404 gracefully and detects newer versions", async () => {
  const notFound = await checkForWindowsUpdate({
    currentVersion: "1.1.0",
    manifestUrl: DEFAULT_UPDATE_MANIFEST_URL,
    fetchImpl: async () => new Response("Not Found", { status: 404 })
  });
  assert.equal(notFound.available, false);
  assert.equal(notFound.latestVersion, "1.1.0");
  assert.equal(notFound.artifact, null);

  const newer = await checkForWindowsUpdate({
    currentVersion: "1.1.0",
    manifestUrl: DEFAULT_UPDATE_MANIFEST_URL,
    fetchImpl: async () =>
      new Response(
        JSON.stringify({
          version: "1.2.0",
          notes: "Mejoras de auto-actualización",
          windows: {
            url: `${DEFAULT_R2_BASE_URL}/releases/v1.2.0/VickymianBox.exe`,
            filename: "VickymianBox ROM Manager 1.2.0.exe",
            sha256: VALID_SHA,
            size: 512
          }
        }),
        { status: 200, headers: { "content-type": "application/json" } }
      )
  });
  assert.equal(newer.available, true);
  assert.equal(newer.latestVersion, "1.2.0");
  assert.equal(newer.artifact.sha256, VALID_SHA);

  const upToDate = await checkForWindowsUpdate({
    currentVersion: "1.2.0",
    manifestUrl: DEFAULT_UPDATE_MANIFEST_URL,
    fetchImpl: async () =>
      new Response(
        JSON.stringify({
          version: "1.2.0",
          windows: {
            url: `${DEFAULT_R2_BASE_URL}/releases/v1.2.0/VickymianBox.exe`,
            sha256: VALID_SHA,
            size: 512
          }
        }),
        { status: 200, headers: { "content-type": "application/json" } }
      )
  });
  assert.equal(upToDate.available, false);
  assert.equal(upToDate.artifact, null);
});

test("downloadAndVerifyWindowsUpdate verifies SHA-256 and deletes corrupted files", async () => {
  const tempDir = await fs.mkdtemp(path.join(os.tmpdir(), "vmb-updater-test-"));
  try {
    const payload = Buffer.from("vickymianbox-portable-binary-payload-v1.2.0");
    const expectedSha = crypto.createHash("sha256").update(payload).digest("hex");
    const progressEvents = [];

    const result = await downloadAndVerifyWindowsUpdate({
      artifact: {
        url: `${DEFAULT_R2_BASE_URL}/releases/v1.2.0/VickymianBox.exe`,
        filename: "VickymianBox ROM Manager 1.2.0.exe",
        sha256: expectedSha,
        size: payload.length
      },
      targetDir: tempDir,
      expectedHost: TRUSTED_HOST,
      onProgress: evt => progressEvents.push(evt),
      fetchImpl: async () =>
        new Response(makeReadableStream([payload.subarray(0, 12), payload.subarray(12)]), {
          status: 200,
          headers: { "content-length": String(payload.length) }
        })
    });

    assert.equal(result.sha256, expectedSha);
    assert.equal(result.bytes, payload.length);
    assert.equal(progressEvents.at(-1).percent, 100);
    const saved = await fs.readFile(result.filePath);
    assert.deepEqual(saved, payload);

    // Corrupted payload must fail SHA-256 check and leave no .tmp file behind
    await assert.rejects(
      () =>
        downloadAndVerifyWindowsUpdate({
          artifact: {
            url: `${DEFAULT_R2_BASE_URL}/releases/v1.2.0/VickymianBox-bad.exe`,
            filename: "VickymianBox-bad.exe",
            sha256: VALID_SHA,
            size: payload.length
          },
          targetDir: tempDir,
          expectedHost: TRUSTED_HOST,
          fetchImpl: async () =>
            new Response(makeReadableStream([payload]), {
              status: 200,
              headers: { "content-length": String(payload.length) }
            })
        }),
      /SHA-256/i
    );

    const remaining = await fs.readdir(tempDir);
    assert.equal(
      remaining.some(name => name.endsWith(".tmp") || name === "VickymianBox-bad.exe"),
      false
    );
  } finally {
    await fs.rm(tempDir, { recursive: true, force: true });
  }
});

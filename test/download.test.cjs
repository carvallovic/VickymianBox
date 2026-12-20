const assert = require("node:assert/strict");
const http = require("node:http");
const fs = require("node:fs/promises");
const os = require("node:os");
const path = require("node:path");
const test = require("node:test");
const { downloadToFile, getSafeFilename, validateDownloadUrl } = require("../src/download.cjs");

async function withServer(handler, callback) {
  const server = http.createServer(handler);
  await new Promise((resolve, reject) => {
    server.once("error", reject);
    server.listen(0, "127.0.0.1", resolve);
  });
  try {
    const { port } = server.address();
    return await callback(`http://127.0.0.1:${port}`);
  } finally {
    await new Promise((resolve, reject) => server.close(error => error ? reject(error) : resolve()));
  }
}

test("downloads a file from an arbitrary HTTP server", async t => {
  const directory = await fs.mkdtemp(path.join(os.tmpdir(), "vickymianbox-download-"));
  t.after(() => fs.rm(directory, { recursive: true, force: true }));

  await withServer((_request, response) => {
    response.writeHead(200, { "content-type": "application/octet-stream", "content-length": "8" });
    response.end("rom data");
  }, async baseUrl => {
    const destination = path.join(directory, "game.zip");
    await fs.writeFile(destination, "previous file");
    const progressEvents = [];
    const result = await downloadToFile(`${baseUrl}/game.zip`, destination, progress => progressEvents.push(progress));
    assert.equal(result.filePath, destination);
    assert.equal(result.bytes, 8);
    assert.equal(await fs.readFile(destination, "utf8"), "rom data");
    assert.deepEqual(progressEvents.at(-1), { downloadedBytes: 8, totalBytes: 8 });
  });
});

test("reports HTTP errors and leaves no partial file", async t => {
  const directory = await fs.mkdtemp(path.join(os.tmpdir(), "vickymianbox-download-"));
  t.after(() => fs.rm(directory, { recursive: true, force: true }));

  await withServer((_request, response) => {
    response.writeHead(503, { "content-type": "text/plain" });
    response.end("unavailable");
  }, async baseUrl => {
    const destination = path.join(directory, "game.zip");
    await fs.writeFile(destination, "previous file");
    await assert.rejects(downloadToFile(`${baseUrl}/game.zip`, destination), /HTTP 503/);
    assert.equal(await fs.readFile(destination, "utf8"), "previous file");
    assert.deepEqual((await fs.readdir(directory)).sort(), ["game.zip"]);
  });
});

test("resumes a partial file using validated HTTP byte ranges", async t => {
  const directory = await fs.mkdtemp(path.join(os.tmpdir(), "vickymianbox-download-"));
  t.after(() => fs.rm(directory, { recursive: true, force: true }));
  const contents = Buffer.from("0123456789-rest-of-the-rom");
  const partialPath = path.join(directory, "game.zip.vickymianbox.partial");
  await fs.writeFile(partialPath, contents.subarray(0, 10));
  let receivedRange = "";
  let receivedIfRange = "";

  await withServer((request, response) => {
    receivedRange = request.headers.range || "";
    receivedIfRange = request.headers["if-range"] || "";
    const offset = Number(receivedRange.match(/^bytes=(\d+)-$/)?.[1]);
    response.writeHead(206, {
      "content-type": "application/octet-stream",
      "content-range": `bytes ${offset}-${contents.length - 1}/${contents.length}`,
      "content-length": String(contents.length - offset),
      etag: '"rom-v1"'
    });
    response.end(contents.subarray(offset));
  }, async baseUrl => {
    const destination = path.join(directory, "game.zip");
    const result = await downloadToFile(`${baseUrl}/game.zip`, destination, undefined, {
      resume: true,
      partialPath,
      keepPartial: true,
      etag: '"rom-v1"'
    });
    assert.equal(result.bytes, contents.length);
    assert.equal(receivedRange, "bytes=10-");
    assert.equal(receivedIfRange, '"rom-v1"');
    assert.deepEqual(await fs.readFile(destination), contents);
    await assert.rejects(fs.access(partialPath), { code: "ENOENT" });
  });
});

test("restarts safely when a server ignores a byte-range request", async t => {
  const directory = await fs.mkdtemp(path.join(os.tmpdir(), "vickymianbox-download-"));
  t.after(() => fs.rm(directory, { recursive: true, force: true }));
  const contents = Buffer.from("the server returned a complete file");
  const partialPath = path.join(directory, "game.zip.vickymianbox.partial");
  await fs.writeFile(partialPath, "old partial bytes");
  let receivedRange = "";

  await withServer((request, response) => {
    receivedRange = request.headers.range || "";
    response.writeHead(200, {
      "content-type": "application/octet-stream",
      "content-length": String(contents.length),
      etag: '"rom-v2"'
    });
    response.end(contents);
  }, async baseUrl => {
    const destination = path.join(directory, "game.zip");
    const result = await downloadToFile(`${baseUrl}/game.zip`, destination, undefined, {
      resume: true,
      partialPath,
      keepPartial: true,
      etag: '"rom-v1"'
    });
    assert.equal(receivedRange, `bytes=${Buffer.byteLength("old partial bytes")}-`);
    assert.equal(result.restartedFromZero, true);
    assert.deepEqual(await fs.readFile(destination), contents);
  });
});

test("restricts downloads to HTTP(S) and strips path components from names", () => {
  assert.equal(validateDownloadUrl("https://cdn.example.net/game.zip"), "https://cdn.example.net/game.zip");
  assert.throws(() => validateDownloadUrl("file:///C:/game.zip"), /HTTP o HTTPS/);
  assert.equal(getSafeFilename("..\\..\\rom.zip"), "rom.zip");
});

test("retries transient HTTP 500 errors and sends browser-like headers", async t => {
  const directory = await fs.mkdtemp(path.join(os.tmpdir(), "vickymianbox-retry-"));
  t.after(() => fs.rm(directory, { recursive: true, force: true }));
  let attempts = 0;
  let seenUserAgent = "";

  await withServer((request, response) => {
    attempts += 1;
    seenUserAgent = request.headers["user-agent"] || "";
    if (attempts < 3) {
      response.writeHead(500, { "content-type": "text/plain" });
      response.end("temporary server error");
      return;
    }
    response.writeHead(200, { "content-type": "application/octet-stream", "content-length": "12" });
    response.end("recovered ok");
  }, async baseUrl => {
    const destination = path.join(directory, "game.7z");
    const result = await downloadToFile(`${baseUrl}/game.7z`, destination, undefined, {
      retryDelaysMs: [10, 20, 30]
    });
    assert.equal(attempts, 3);
    assert.match(seenUserAgent, /Mozilla\/5\.0/);
    assert.equal(result.bytes, 12);
    assert.equal(await fs.readFile(destination, "utf8"), "recovered ok");
  });
});

test("detects a stalled HTTP stream and automatically reconnects using byte ranges", async t => {
  const directory = await fs.mkdtemp(path.join(os.tmpdir(), "vickymianbox-stall-"));
  t.after(() => fs.rm(directory, { recursive: true, force: true }));
  const payload = Buffer.from("0123456789abcdefghijklmnopqrstuvwxyz");
  let requests = 0;
  let resumedRange = "";
  const stalledSockets = [];

  await withServer((request, response) => {
    requests += 1;
    if (requests === 1) {
      stalledSockets.push(response);
      response.writeHead(200, {
        "content-type": "application/octet-stream",
        "content-length": String(payload.length),
        etag: '"stall-v1"'
      });
      // Send first 10 bytes and then stall indefinitely without closing the socket
      response.write(payload.subarray(0, 10));
      return;
    }
    resumedRange = request.headers.range || "";
    const offset = Number(resumedRange.match(/^bytes=(\d+)-$/)?.[1] || 0);
    response.writeHead(206, {
      "content-type": "application/octet-stream",
      "content-range": `bytes ${offset}-${payload.length - 1}/${payload.length}`,
      "content-length": String(payload.length - offset),
      etag: '"stall-v1"'
    });
    response.end(payload.subarray(offset));
  }, async baseUrl => {
    const destination = path.join(directory, "stalled.7z");
    const result = await downloadToFile(`${baseUrl}/stalled.7z`, destination, undefined, {
      stallTimeoutMs: 120,
      retryDelaysMs: [20],
      maxReconnects: 2
    });
    for (const stalled of stalledSockets) stalled.destroy();
    assert.equal(requests, 2);
    assert.equal(resumedRange, "bytes=10-");
    assert.equal(result.bytes, payload.length);
    assert.deepEqual(await fs.readFile(destination), payload);
  });
});


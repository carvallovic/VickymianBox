const assert = require("node:assert/strict");
const http = require("node:http");
const fs = require("node:fs/promises");
const os = require("node:os");
const path = require("node:path");
const test = require("node:test");
const { DownloadManager, createProgressEstimator } = require("../src/download-manager.cjs");

function createSafeStorage() {
  return {
    isEncryptionAvailable: () => true,
    encryptString: value => Buffer.from(value, "utf8").toString("base64"),
    decryptString: value => Buffer.from(value.toString(), "base64").toString("utf8")
  };
}

async function withRangeServer(contents, callback) {
  const requests = [];
  const server = http.createServer((request, response) => {
    requests.push({ range: request.headers.range || "", ifRange: request.headers["if-range"] || "" });
    const offsetMatch = /^bytes=(\d+)-$/.exec(request.headers.range || "");
    const offset = offsetMatch ? Number(offsetMatch[1]) : 0;
    const status = offset ? 206 : 200;
    const body = contents.subarray(offset);
    response.writeHead(status, {
      "content-type": "application/octet-stream",
      "content-length": String(body.length),
      etag: '"download-v1"',
      ...(offset ? { "content-range": `bytes ${offset}-${contents.length - 1}/${contents.length}` } : {})
    });

    let position = 0;
    const timer = setInterval(() => {
      if (response.destroyed) {
        clearInterval(timer);
        return;
      }
      const end = Math.min(position + 32768, body.length);
      response.write(body.subarray(position, end));
      position = end;
      if (position === body.length) {
        clearInterval(timer);
        response.end();
      }
    }, 8);
    response.on("close", () => clearInterval(timer));
  });
  await new Promise((resolve, reject) => {
    server.once("error", reject);
    server.listen(0, "127.0.0.1", resolve);
  });
  try {
    return await callback(`http://127.0.0.1:${server.address().port}`, requests);
  } finally {
    server.closeAllConnections();
    await new Promise((resolve, reject) => server.close(error => error ? reject(error) : resolve()));
  }
}

async function waitForPartial(partialPath) {
  const deadline = Date.now() + 5000;
  while (Date.now() < deadline) {
    try {
      if ((await fs.stat(partialPath)).size > 0) return;
    } catch (error) {
      if (error.code !== "ENOENT") throw error;
    }
    await new Promise(resolve => setTimeout(resolve, 10));
  }
  throw new Error("La descarga no escribió datos parciales a tiempo.");
}

test("persists paused downloads and resumes them after manager recovery", async t => {
  const directory = await fs.mkdtemp(path.join(os.tmpdir(), "vickymianbox-queue-"));
  t.after(() => fs.rm(directory, { recursive: true, force: true }));
  const statePath = path.join(directory, "downloads.bin");
  const destination = path.join(directory, "game.zip");
  const partialPath = `${destination}.vickymianbox.partial`;
  const contents = Buffer.alloc(3 * 1024 * 1024, 0x5a);
  const url = "http://127.0.0.1/private-tokenized-download.zip";

  await withRangeServer(contents, async (baseUrl, requests) => {
    const manager = new DownloadManager(statePath, createSafeStorage());
    await manager.initialize();
    await manager.create({
      id: "resume-me",
      url: `${baseUrl}/private-tokenized-download.zip`,
      destination,
      filename: "game.zip",
      name: "Test game"
    });
    const starting = manager.start("resume-me");
    await waitForPartial(partialPath);
    const paused = await manager.pause("resume-me");
    await starting;
    assert.equal(paused.status, "paused");
    assert.ok((await fs.stat(partialPath)).size > 0);

    const encryptedState = await fs.readFile(statePath, "utf8");
    assert.equal(encryptedState.includes("private-tokenized-download"), false);
    const recovered = new DownloadManager(statePath, createSafeStorage());
    await recovered.initialize();
    assert.equal(recovered.get("resume-me").status, "paused");

    const completed = await recovered.start("resume-me");
    assert.equal(completed.status, "completed");
    assert.deepEqual(await fs.readFile(destination), contents);
    assert.match(requests[1].range, /^bytes=\d+-$/);
    assert.equal(requests[1].ifRange, '"download-v1"');
  });
});

test("keeps a cancelled download in history and allows starting it over", async t => {
  const directory = await fs.mkdtemp(path.join(os.tmpdir(), "vickymianbox-queue-"));
  t.after(() => fs.rm(directory, { recursive: true, force: true }));
  const statePath = path.join(directory, "downloads.bin");
  const destination = path.join(directory, "cancelled.zip");
  const partialPath = `${destination}.vickymianbox.partial`;
  const contents = Buffer.alloc(2 * 1024 * 1024, 0x21);

  await withRangeServer(contents, async (baseUrl, requests) => {
    const manager = new DownloadManager(statePath, createSafeStorage());
    await manager.create({
      id: "cancel-me",
      url: `${baseUrl}/cancel.zip`,
      destination,
      filename: "cancel.zip",
      name: "Cancel test"
    });
    const starting = manager.start("cancel-me");
    await waitForPartial(partialPath);
    assert.equal((await manager.cancel("cancel-me")).status, "cancelled");
    await starting;
    assert.equal(manager.get("cancel-me").status, "cancelled");
    await assert.rejects(fs.access(partialPath), { code: "ENOENT" });
    await assert.rejects(fs.access(destination), { code: "ENOENT" });

    const recovered = new DownloadManager(statePath, createSafeStorage());
    await recovered.initialize();
    assert.equal(recovered.get("cancel-me").status, "cancelled");
    const restarted = await recovered.start("cancel-me");
    assert.equal(restarted.status, "completed");
    assert.equal(requests[1].range, "");
    assert.deepEqual(await fs.readFile(destination), contents);
    assert.equal(await recovered.remove("cancel-me"), true);
    assert.equal(recovered.get("cancel-me"), null);
  });
});

test("does not mistake an unchanged pre-existing destination for a completed download", async t => {
  const directory = await fs.mkdtemp(path.join(os.tmpdir(), "vickymianbox-queue-"));
  t.after(() => fs.rm(directory, { recursive: true, force: true }));
  const statePath = path.join(directory, "downloads.bin");
  const destination = path.join(directory, "existing.zip");
  await fs.writeFile(destination, "previous file");

  const manager = new DownloadManager(statePath, createSafeStorage());
  await manager.create({
    id: "finalizing-me",
    url: "https://example.net/file.zip",
    destination,
    filename: "existing.zip",
    name: "Existing file"
  });
  const record = manager.getPrivate("finalizing-me");
  record.status = "finalizing";
  record.totalBytes = Buffer.byteLength("previous file");
  await manager.persist();

  const recovered = new DownloadManager(statePath, createSafeStorage());
  await recovered.initialize();
  assert.equal(recovered.get("finalizing-me").status, "paused");
});

test("migrates partial files created by the previous app name", async t => {
  const directory = await fs.mkdtemp(path.join(os.tmpdir(), "vickymianbox-queue-"));
  t.after(() => fs.rm(directory, { recursive: true, force: true }));
  const statePath = path.join(directory, "downloads.bin");
  const destination = path.join(directory, "legacy.zip");
  const legacyPartialPath = `${destination}.pixel-vault.partial`;
  const partialContents = Buffer.from("partly downloaded");

  const manager = new DownloadManager(statePath, createSafeStorage());
  await manager.create({
    id: "legacy-partial",
    url: "https://example.net/legacy.zip",
    destination,
    filename: "legacy.zip",
    name: "Legacy partial"
  });
  await fs.writeFile(legacyPartialPath, partialContents);

  const recovered = new DownloadManager(statePath, createSafeStorage());
  await recovered.initialize();

  assert.equal(recovered.get("legacy-partial").downloadedBytes, partialContents.length);
  assert.deepEqual(await fs.readFile(`${destination}.vickymianbox.partial`), partialContents);
  await assert.rejects(fs.access(legacyPartialPath), { code: "ENOENT" });
});

test("estimates smoothed speed and ETA for both HTTP and torrent downloads", () => {
  let now = 1000;
  const httpEstimate = createProgressEstimator(0, () => now);
  const first = httpEstimate({ downloadedBytes: 100_000, totalBytes: 1_000_000 });
  assert.equal(first.etaSeconds, null);

  now += 1000;
  const second = httpEstimate({ downloadedBytes: 200_000, totalBytes: 1_000_000 });
  assert.equal(second.downloadSpeed, 200_000);
  assert.equal(second.etaSeconds, 4);
  assert.equal(second.stalled, false);

  // If no bytes arrive for 5 seconds, speed drops to 0 and marks stalled
  now += 5500;
  const stalledTick = httpEstimate({ downloadedBytes: 200_000, totalBytes: 1_000_000 });
  assert.equal(stalledTick.downloadSpeed, 0);
  assert.equal(stalledTick.etaSeconds, null);
  assert.equal(stalledTick.stalled, true);

  const torrentEstimate = createProgressEstimator(0, () => now);
  const torrentTick = torrentEstimate({
    downloadedBytes: 500_000,
    totalBytes: 2_500_000,
    downloadSpeed: 500_000
  });
  assert.equal(torrentTick.downloadSpeed, 500_000);
  assert.equal(torrentTick.etaSeconds, 4);

  const doneTick = torrentEstimate({
    downloadedBytes: 2_500_000,
    totalBytes: 2_500_000,
    downloadSpeed: 500_000
  });
  assert.equal(doneTick.etaSeconds, 0);
});

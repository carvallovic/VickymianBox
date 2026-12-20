const assert = require("node:assert/strict");
const crypto = require("node:crypto");
const fs = require("node:fs/promises");
const http = require("node:http");
const os = require("node:os");
const path = require("node:path");
const test = require("node:test");
const { loadCatalogDirectory } = require("../src/catalog-loader.cjs");
const { DownloadManager } = require("../src/download-manager.cjs");
const {
  extractMediaFireDownloadUrl,
  fetchTorrentMetadata,
  findTargetTorrentFile,
  verifyTargetPiecesOnDisk
} = require("../src/torrent-download.cjs");

const fakeSafeStorage = {
  isEncryptionAvailable: () => true,
  encryptString: value => Buffer.from(value, "utf8"),
  decryptString: buffer => buffer.toString("utf8")
};

async function createMultiFileFixture(rootDir) {
  const { default: createTorrent } = await import("create-torrent");
  const { default: parseTorrent } = await import("parse-torrent");
  const packDir = path.join(rootDir, "GamePack");
  await fs.mkdir(path.join(packDir, "TargetGame.xci"), { recursive: true });

  const file1 = crypto.randomBytes(40 * 1024);
  const file2 = crypto.randomBytes(96 * 1024);
  const file3 = crypto.randomBytes(44 * 1024);

  await fs.writeFile(path.join(packDir, "OtherBefore.bin"), file1);
  await fs.writeFile(path.join(packDir, "TargetGame.xci", "TargetGame.xci"), file2);
  await fs.writeFile(path.join(packDir, "OtherAfter.bin"), file3);

  const torrentBuffer = await new Promise((resolve, reject) => {
    createTorrent(packDir, {
      name: "GamePack",
      pieceLength: 16 * 1024,
      announceList: []
    }, (err, buf) => (err ? reject(err) : resolve(buf)));
  });

  const parsed = await parseTorrent(torrentBuffer);
  return { packDir, torrentBuffer, parsed, file1, file2, file3 };
}

test("extracts direct download links from MediaFire HTML pages safely", () => {
  const html = `
    <html><body>
      <a class="input popsok" aria-label="Download file"
         href="https://download2388.mediafire.com/abc123/windows.torrent?a=1&amp;b=2"
         id="downloadButton" rel="nofollow">Download</a>
    </body></html>
  `;
  assert.equal(
    extractMediaFireDownloadUrl(html, "https://www.mediafire.com/file/xyz/windows.torrent"),
    "https://download2388.mediafire.com/abc123/windows.torrent?a=1&b=2"
  );
  assert.equal(
    extractMediaFireDownloadUrl('<a id="downloadButton" href="https://evil.example.net/x.torrent"></a>'),
    ""
  );
});

test("matches torrent target files across root-prefixed and nested paths", () => {
  const parsed = {
    name: "MIG Switch Game Collection",
    pieceLength: 32 * 1024,
    files: [
      { path: "MIG Switch Game Collection\\1 2 Switch.xci\\1 2 Switch.xci", offset: 0, length: 100000 },
      { path: "MIG Switch Game Collection\\Absolum.xci\\Absolum.xci", offset: 100000, length: 200000 }
    ]
  };
  const found = findTargetTorrentFile(parsed, "Absolum.xci/Absolum.xci");
  assert.equal(found.index, 1);
  assert.equal(found.file.length, 200000);
  assert.throws(() => findTargetTorrentFile(parsed, "Missing.xci"), /No se encontró el archivo/);
});

test("exposes torrent metadata and clean filenames from catalog entries", async t => {
  const directory = await fs.mkdtemp(path.join(os.tmpdir(), "vickymianbox-torrent-cat-"));
  t.after(() => fs.rm(directory, { recursive: true, force: true }));
  await fs.writeFile(path.join(directory, "switch.txt"), JSON.stringify({
    p: "1 2 Switch.xci.torrent",
    n: "1 2 Switch",
    ext: ".xci",
    urls: [{ u: "https://www.mediafire.com/file/ma4ent5u9o0ozfm/file", size_bytes: 1884283904 }],
    t: "1 2 Switch.xci/1 2 Switch.xci",
    size_bytes: 1884283904,
    torrent: 1
  }), "utf8");

  const result = await loadCatalogDirectory(directory);
  assert.equal(result.games.length, 1);
  assert.equal(result.games[0].isTorrent, true);
  assert.equal(result.games[0].torrentFilePath, "1 2 Switch.xci/1 2 Switch.xci");
  assert.equal(result.games[0].downloadFilename, "1 2 Switch.xci");
  assert.equal(result.games[0].sizeBytes, 1884283904);
});

test("downloads only the selected file from a multi-file torrent, recovers from simulated power cut with corrupted piece, and cleans staging on cancel", async t => {
  const rootDir = await fs.mkdtemp(path.join(os.tmpdir(), "vickymianbox-torrent-e2e-"));
  t.after(() => fs.rm(rootDir, { recursive: true, force: true }));

  const { packDir, torrentBuffer, parsed, file2 } = await createMultiFileFixture(rootDir);

  let torrentFetchCount = 0;
  const server = http.createServer((req, res) => {
    if (req.url === "/pack.torrent") {
      torrentFetchCount += 1;
      res.writeHead(200, { "content-type": "application/x-bittorrent" });
      res.end(torrentBuffer);
      return;
    }
    res.writeHead(404);
    res.end();
  });
  await new Promise(resolve => server.listen(0, "127.0.0.1", resolve));
  t.after(() => new Promise(resolve => server.close(resolve)));
  const torrentUrl = `http://127.0.0.1:${server.address().port}/pack.torrent`;

  // Verify local .torrent cache avoids redundant HTTP fetches
  const cacheDir = path.join(rootDir, "torrents-cache");
  const firstMeta = await fetchTorrentMetadata(torrentUrl, { cacheDir });
  assert.equal(firstMeta.fromCache, false);
  const secondMeta = await fetchTorrentMetadata(torrentUrl, { cacheDir });
  assert.equal(secondMeta.fromCache, true);
  assert.equal(torrentFetchCount, 1);

  // Start local BitTorrent seeder (offline loopback only)
  const { default: WebTorrent } = await import("webtorrent");
  const seeder = new WebTorrent({ dht: false, lsd: false, tracker: false, utp: false, webSeeds: false });
  t.after(() => new Promise(resolve => seeder.destroy(() => resolve())));

  const seedTorrent = await new Promise((resolve, reject) => {
    const tr = seeder.add(torrentBuffer, {
      path: rootDir,
      skipVerify: true,
      destroyStoreOnDestroy: false
    });
    tr.once("error", reject);
    tr.once("ready", () => resolve(tr));
  });
  assert.equal(seedTorrent.infoHash, parsed.infoHash);
  const seederAddress = `127.0.0.1:${seeder.torrentPort}`;

  // 1. Simulate a power outage mid-download with partial + corrupted data on disk
  const statePath = path.join(rootDir, "downloads.bin");
  const destination = path.join(rootDir, "output", "TargetGame.xci");
  const stagingDir = `${destination}.vickymianbox.torrent.partial`;

  const manager1 = new DownloadManager(statePath, fakeSafeStorage, { torrentCacheDir: cacheDir });
  await manager1.initialize();
  await manager1.create({
    id: "torrent-1",
    url: torrentUrl,
    destination,
    name: "Target Game",
    filename: "TargetGame.xci",
    downloadType: "torrent",
    torrentFilePath: "TargetGame.xci/TargetGame.xci",
    totalBytes: file2.length
  });

  // Write partially downloaded files in stagingDir and corrupt one interior piece (simulating sudden power loss)
  await fs.mkdir(path.join(stagingDir, "GamePack", "TargetGame.xci"), { recursive: true });
  await fs.copyFile(path.join(packDir, "OtherBefore.bin"), path.join(stagingDir, "GamePack", "OtherBefore.bin"));
  const corruptedTarget = Buffer.from(file2);
  // Corrupt bytes in the middle of the file (piece 4)
  corruptedTarget[32 * 1024] ^= 0xff;
  corruptedTarget[32 * 1024 + 1] ^= 0xaa;
  // Truncate the tail so the last piece is also missing
  await fs.writeFile(path.join(stagingDir, "GamePack", "TargetGame.xci", "TargetGame.xci"), corruptedTarget.subarray(0, file2.length - 8192));

  // Verify SHA-1 scanner detects valid pieces and rejects corrupted + truncated pieces
  const targetMeta = findTargetTorrentFile(parsed, "TargetGame.xci/TargetGame.xci");
  const preCheck = await verifyTargetPiecesOnDisk(parsed, targetMeta, stagingDir);
  assert.equal(preCheck.allVerified, false);
  assert.ok(preCheck.verifiedBytes > 0 && preCheck.verifiedBytes < file2.length);

  // Force persisted state to "downloading" as if power was cut while downloading
  const rec = manager1.getPrivate("torrent-1");
  rec.status = "downloading";
  rec.downloadedBytes = preCheck.verifiedBytes;
  await manager1.persist();

  // 2. Restart DownloadManager (recovery after power loss) -> must restore as "paused"
  const recoveredManager = new DownloadManager(statePath, fakeSafeStorage, { torrentCacheDir: cacheDir });
  await recoveredManager.initialize();
  const recovered = recoveredManager.get("torrent-1");
  assert.equal(recovered.status, "paused");
  assert.equal(recovered.downloadType, "torrent");
  assert.equal(recovered.downloadedBytes, preCheck.verifiedBytes);

  // 3. Resume download -> repairs corrupted piece, downloads missing tail, commits exact file & cleans staging
  const progressEvents = [];
  const completed = await recoveredManager.start("torrent-1", {
    onProgress: p => progressEvents.push(p),
    torrentOptions: {
      clientOptions: { dht: false, lsd: false, tracker: false, utp: false, webSeeds: false },
      torrentOptions: { peers: [seederAddress] }
    }
  });
  assert.equal(completed.status, "completed", `Expected completed, got error: ${completed.error}`);
  assert.equal(completed.downloadedBytes, file2.length);
  assert.equal(completed.totalBytes, file2.length);
  assert.ok(progressEvents.length > 0);

  const finalBytes = await fs.readFile(destination);
  assert.deepEqual(finalBytes, file2);

  // Ensure staging directory (and neighbor boundary fragments) were removed completely
  await assert.rejects(fs.access(stagingDir));
  const outputEntries = await fs.readdir(path.dirname(destination));
  assert.deepEqual(outputEntries, ["TargetGame.xci"]);

  // 4. Cancel cleans up staging directory cleanly
  const cancelDest = path.join(rootDir, "output", "CancelledGame.xci");
  await recoveredManager.create({
    id: "torrent-cancel",
    url: torrentUrl,
    destination: cancelDest,
    name: "Cancelled Game",
    filename: "CancelledGame.xci",
    downloadType: "torrent",
    torrentFilePath: "TargetGame.xci/TargetGame.xci"
  });
  const cancelStaging = `${cancelDest}.vickymianbox.torrent.partial`;
  await fs.mkdir(cancelStaging, { recursive: true });
  await fs.writeFile(path.join(cancelStaging, "partial.bin"), Buffer.from("abc"));

  const cancelled = await recoveredManager.cancel("torrent-cancel");
  assert.equal(cancelled.status, "cancelled");
  assert.equal(cancelled.downloadedBytes, 0);
  await assert.rejects(fs.access(cancelStaging));
});

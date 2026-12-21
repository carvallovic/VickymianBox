const crypto = require("node:crypto");
const fs = require("node:fs");
const fsp = require("node:fs/promises");
const https = require("node:https");
const path = require("node:path");
const { DEFAULT_R2_BASE_URL } = require("../src/auto-updater.cjs");

const rootDir = path.join(__dirname, "..");
const releaseDir = path.join(rootDir, "release");
const buildDataDir = path.join(rootDir, "build-data");
const CHUNK_SIZE = 20 * 1024 * 1024; // 20 MB por parte (compatible con R2 multipart y límite de Worker)

function computeVersionCode(versionName) {
  const parts = String(versionName || "1.0.0").split("-", 1)[0].split(".").map(n => Number(n));
  const major = Number.isFinite(parts[0]) ? parts[0] : 1;
  const minor = Number.isFinite(parts[1]) ? parts[1] : 0;
  const patch = Number.isFinite(parts[2]) ? parts[2] : 0;
  return major * 10000 + minor * 100 + patch;
}

function sha256File(filePath) {
  return new Promise((resolve, reject) => {
    const hash = crypto.createHash("sha256");
    const stream = fs.createReadStream(filePath);
    stream.on("data", chunk => hash.update(chunk));
    stream.on("end", () => resolve(hash.digest("hex").toLowerCase()));
    stream.on("error", reject);
  });
}

function requestWorker(url, { method = "POST", headers = {}, body = null }) {
  return new Promise((resolve, reject) => {
    const parsed = new URL(url);
    const reqHeaders = { ...headers };
    if (body) reqHeaders["Content-Length"] = body.length;
    const req = https.request({
      hostname: parsed.hostname,
      port: parsed.port || 443,
      path: `${parsed.pathname}${parsed.search}`,
      method,
      headers: reqHeaders,
      timeout: 120000
    }, res => {
      const chunks = [];
      res.on("data", chunk => chunks.push(chunk));
      res.on("end", () => {
        const text = Buffer.concat(chunks).toString("utf8");
        if (res.statusCode >= 200 && res.statusCode < 300) {
          try {
            resolve(JSON.parse(text));
          } catch {
            resolve(text);
          }
        } else {
          reject(new Error(`Worker respondió HTTP ${res.statusCode}: ${text.slice(0, 300)}`));
        }
      });
    });
    req.on("timeout", () => req.destroy(new Error("Timeout enviando datos al Worker de publicación R2")));
    req.on("error", reject);
    if (body) req.write(body);
    req.end();
  });
}

async function uploadSmallViaWorker({ workerUrl, secret, key, body, contentType, cacheControl }) {
  const target = new URL("/put", workerUrl);
  target.searchParams.set("key", key);
  await requestWorker(target.toString(), {
    method: "POST",
    headers: {
      "x-upload-secret": secret,
      "Content-Type": contentType,
      "x-cache-control": cacheControl
    },
    body
  });
}

async function uploadMultipartViaWorker({ workerUrl, secret, key, filePath, contentType, cacheControl }) {
  const stat = await fsp.stat(filePath);
  if (stat.size <= CHUNK_SIZE) {
    const buf = await fsp.readFile(filePath);
    await uploadSmallViaWorker({ workerUrl, secret, key, body: buf, contentType, cacheControl });
    return;
  }

  const createUrl = new URL("/mpu/create", workerUrl);
  createUrl.searchParams.set("key", key);
  const { uploadId } = await requestWorker(createUrl.toString(), {
    method: "POST",
    headers: {
      "x-upload-secret": secret,
      "x-content-type": contentType,
      "x-cache-control": cacheControl
    }
  });

  const uploadedParts = [];
  const fh = await fsp.open(filePath, "r");
  try {
    let offset = 0;
    let partNumber = 1;
    const totalParts = Math.ceil(stat.size / CHUNK_SIZE);
    while (offset < stat.size) {
      const length = Math.min(CHUNK_SIZE, stat.size - offset);
      const buf = Buffer.allocUnsafe(length);
      let readTotal = 0;
      while (readTotal < length) {
        const { bytesRead } = await fh.read(buf, readTotal, length - readTotal, offset + readTotal);
        if (bytesRead <= 0) break;
        readTotal += bytesRead;
      }
      const partBuf = readTotal === length ? buf : buf.subarray(0, readTotal);
      const partUrl = new URL("/mpu/part", workerUrl);
      partUrl.searchParams.set("key", key);
      partUrl.searchParams.set("uploadId", uploadId);
      partUrl.searchParams.set("partNumber", String(partNumber));

      let partResult = null;
      for (let attempt = 1; attempt <= 4; attempt += 1) {
        try {
          partResult = await requestWorker(partUrl.toString(), {
            method: "POST",
            headers: {
              "x-upload-secret": secret,
              "Content-Type": "application/octet-stream"
            },
            body: partBuf
          });
          break;
        } catch (err) {
          if (attempt === 4) throw err;
          await new Promise(r => setTimeout(r, 1500 * attempt));
        }
      }
      uploadedParts.push({ partNumber, etag: partResult.etag });
      console.log(`  [${partNumber}/${totalParts}] ${key} (${((offset + readTotal) / (1024 * 1024)).toFixed(1)} MB)`);
      offset += readTotal;
      partNumber += 1;
    }

    const completeUrl = new URL("/mpu/complete", workerUrl);
    completeUrl.searchParams.set("key", key);
    completeUrl.searchParams.set("uploadId", uploadId);
    await requestWorker(completeUrl.toString(), {
      method: "POST",
      headers: {
        "x-upload-secret": secret,
        "Content-Type": "application/json"
      },
      body: Buffer.from(JSON.stringify({ parts: uploadedParts }), "utf8")
    });
  } finally {
    await fh.close();
  }
}

async function main() {
  const args = process.argv.slice(2);
  const getArg = name => {
    const idx = args.indexOf(name);
    return idx >= 0 && idx + 1 < args.length ? args[idx + 1] : "";
  };
  const manifestOnly = args.includes("--manifest-only");

  const pkg = JSON.parse(await fsp.readFile(path.join(rootDir, "package.json"), "utf8"));
  const version = pkg.version;
  const baseUrl = (process.env.VICKYMIAN_COVERS_BASE_URL || DEFAULT_R2_BASE_URL).replace(/\/+$/, "");

  const notesFile = getArg("--notes-file");
  const notes = notesFile
    ? (await fsp.readFile(notesFile, "utf8")).trim()
    : (getArg("--notes") || `VickymianBox v${version}`);

  const winFilename = `VickymianBox ${version}.exe`;
  const apkFilename = `VickymianBox ${version}.apk`;
  const winPath = path.join(releaseDir, winFilename);
  const apkPath = path.join(releaseDir, apkFilename);

  const winKey = `releases/vickymianbox/VickymianBox-${version}.exe`;
  const apkKey = `releases/vickymianbox/VickymianBox-${version}.apk`;

  const manifest = {
    version,
    releasedAt: new Date().toISOString(),
    notes,
    windows: null,
    android: null
  };

  if (fs.existsSync(winPath)) {
    const stat = await fsp.stat(winPath);
    const sha256 = await sha256File(winPath);
    manifest.windows = {
      url: `${baseUrl}/${winKey}`,
      filename: winFilename,
      sha256,
      size: stat.size
    };
    console.log(`Windows v${version}: ${(stat.size / (1024 * 1024)).toFixed(2)} MB · SHA-256 ${sha256}`);
  }

  if (fs.existsSync(apkPath)) {
    const stat = await fsp.stat(apkPath);
    const sha256 = await sha256File(apkPath);
    manifest.android = {
      url: `${baseUrl}/${apkKey}`,
      filename: apkFilename,
      versionCode: computeVersionCode(version),
      sha256,
      size: stat.size
    };
    console.log(`Android v${version} (code ${manifest.android.versionCode}): ${(stat.size / (1024 * 1024)).toFixed(2)} MB · SHA-256 ${sha256}`);
  }

  await fsp.mkdir(buildDataDir, { recursive: true });
  const manifestPath = path.join(buildDataDir, "latest.json");
  const manifestBuffer = Buffer.from(JSON.stringify(manifest, null, 2), "utf8");
  await fsp.writeFile(manifestPath, manifestBuffer);
  console.log(`Manifiesto generado en ${manifestPath}`);

  if (manifestOnly) return;

  const workerUrl = process.env.R2_RELEASE_WORKER_URL || "";
  const secret = process.env.R2_UPLOAD_SECRET || "";
  if (!workerUrl || !secret) {
    throw new Error("Define R2_RELEASE_WORKER_URL y R2_UPLOAD_SECRET (o ejecuta con --manifest-only).");
  }

  if (manifest.windows) {
    console.log(`Subiendo ${winKey} a Cloudflare R2…`);
    await uploadMultipartViaWorker({
      workerUrl,
      secret,
      key: winKey,
      filePath: winPath,
      contentType: "application/vnd.microsoft.portable-executable",
      cacheControl: "public, max-age=31536000, immutable"
    });
  }

  if (manifest.android) {
    console.log(`Subiendo ${apkKey} a Cloudflare R2…`);
    await uploadMultipartViaWorker({
      workerUrl,
      secret,
      key: apkKey,
      filePath: apkPath,
      contentType: "application/vnd.android.package-archive",
      cacheControl: "public, max-age=31536000, immutable"
    });
  }

  console.log("Publicando releases/vickymianbox/latest.json en Cloudflare R2…");
  await uploadSmallViaWorker({
    workerUrl,
    secret,
    key: "releases/vickymianbox/latest.json",
    body: manifestBuffer,
    contentType: "application/json; charset=utf-8",
    cacheControl: "no-cache, no-store, must-revalidate"
  });
  console.log(`¡Actualización v${version} publicada en ${baseUrl}/releases/vickymianbox/latest.json!`);
}

main().catch(error => {
  console.error(`Error publicando actualización en R2: ${error.message}`);
  process.exitCode = 1;
});

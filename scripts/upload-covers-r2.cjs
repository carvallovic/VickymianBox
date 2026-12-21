const crypto = require("node:crypto");
const fs = require("node:fs");
const fsp = require("node:fs/promises");
const https = require("node:https");
const path = require("node:path");
const zlib = require("node:zlib");

const rootDir = path.join(__dirname, "..");
const defaultZipsDir = "C:\\Users\\Pc\\Documents\\Consolas\\caratulas_zips";
const defaultCheckpointPath = path.join(rootDir, "build-data", "r2-upload-checkpoint.json");

function sha256Hex(data) {
  return crypto.createHash("sha256").update(data).digest("hex");
}

function hmacSha256(key, data) {
  return crypto.createHmac("sha256", key).update(data).digest();
}

function encodeRfc3986Path(objectKey) {
  return objectKey
    .split("/")
    .map(segment => encodeURIComponent(segment).replace(/[!'()*]/g, c => `%${c.charCodeAt(0).toString(16).toUpperCase()}`))
    .join("/");
}

function getContentType(filename) {
  const ext = path.extname(filename).toLowerCase();
  if (ext === ".webp") return "image/webp";
  if (ext === ".png") return "image/png";
  if (ext === ".jpg" || ext === ".jpeg") return "image/jpeg";
  return "application/octet-stream";
}

// Lector liviano de ZIP (EOCD + Central Directory + Local File Header, STORE y DEFLATE) sin extracción a disco
async function readZipEntries(zipPath) {
  const fh = await fsp.open(zipPath, "r");
  const stat = await fh.stat();
  const fileSize = stat.size;
  if (fileSize < 22) {
    await fh.close();
    return { fh: null, entries: [] };
  }

  const searchSize = Math.min(fileSize, 65557);
  const tail = Buffer.allocUnsafe(searchSize);
  await fh.read(tail, 0, searchSize, fileSize - searchSize);

  let eocdOffset = -1;
  for (let i = searchSize - 22; i >= 0; i -= 1) {
    if (tail.readUInt32LE(i) === 0x06054b50) {
      eocdOffset = i;
      break;
    }
  }
  if (eocdOffset < 0) {
    await fh.close();
    throw new Error(`No se encontró el directorio central en ${path.basename(zipPath)}`);
  }

  const cdSize = tail.readUInt32LE(eocdOffset + 12);
  const cdOffset = tail.readUInt32LE(eocdOffset + 16);
  const cdBuf = Buffer.allocUnsafe(cdSize);
  await fh.read(cdBuf, 0, cdSize, cdOffset);

  const entries = [];
  let cursor = 0;
  while (cursor + 46 <= cdBuf.length) {
    if (cdBuf.readUInt32LE(cursor) !== 0x02014b50) break;
    const compressionMethod = cdBuf.readUInt16LE(cursor + 10);
    const compressedSize = cdBuf.readUInt32LE(cursor + 20);
    const uncompressedSize = cdBuf.readUInt32LE(cursor + 24);
    const nameLen = cdBuf.readUInt16LE(cursor + 28);
    const extraLen = cdBuf.readUInt16LE(cursor + 30);
    const commentLen = cdBuf.readUInt16LE(cursor + 32);
    const localHeaderOffset = cdBuf.readUInt32LE(cursor + 42);
    const name = cdBuf.toString("utf8", cursor + 46, cursor + 46 + nameLen);
    cursor += 46 + nameLen + extraLen + commentLen;

    if (/\.(webp|png|jpe?g)$/i.test(name) && !name.endsWith("/")) {
      entries.push({
        name,
        baseName: path.posix.basename(name.replace(/\\/g, "/")),
        compressionMethod,
        compressedSize,
        uncompressedSize,
        localHeaderOffset
      });
    }
  }

  return { fh, entries };
}

async function extractEntryBuffer(fh, entry) {
  const localHeader = Buffer.allocUnsafe(30);
  await fh.read(localHeader, 0, 30, entry.localHeaderOffset);
  if (localHeader.readUInt32LE(0) !== 0x04034b50) {
    throw new Error(`Cabecera local inválida para ${entry.name}`);
  }
  const nameLen = localHeader.readUInt16LE(26);
  const extraLen = localHeader.readUInt16LE(28);
  const dataOffset = entry.localHeaderOffset + 30 + nameLen + extraLen;

  const compressed = Buffer.allocUnsafe(entry.compressedSize);
  let totalRead = 0;
  while (totalRead < entry.compressedSize) {
    const { bytesRead } = await fh.read(compressed, totalRead, entry.compressedSize - totalRead, dataOffset + totalRead);
    if (bytesRead <= 0) break;
    totalRead += bytesRead;
  }

  if (entry.compressionMethod === 0) return compressed;
  if (entry.compressionMethod === 8) return zlib.inflateRawSync(compressed);
  throw new Error(`Método de compresión ZIP no soportado (${entry.compressionMethod}) en ${entry.name}`);
}

function packBatchPayload(items) {
  let totalLen = 0;
  const encoded = items.map(item => {
    const keyBuf = Buffer.from(item.key, "utf8");
    totalLen += 6 + keyBuf.length + item.body.length;
    return { keyBuf, body: item.body };
  });
  const out = Buffer.allocUnsafe(totalLen);
  let offset = 0;
  for (const { keyBuf, body } of encoded) {
    out.writeUInt16BE(keyBuf.length, offset);
    out.writeUInt32BE(body.length, offset + 2);
    offset += 6;
    keyBuf.copy(out, offset);
    offset += keyBuf.length;
    body.copy(out, offset);
    offset += body.length;
  }
  return out;
}

function postWorkerBatch({ agent, workerUrl, uploadSecret, payload }) {
  return new Promise((resolve, reject) => {
    const parsed = new URL(workerUrl);
    const req = https.request({
      agent,
      hostname: parsed.hostname,
      port: parsed.port || 443,
      path: parsed.pathname || "/",
      method: "POST",
      headers: {
        "Content-Type": "application/octet-stream",
        "Content-Length": payload.length,
        "x-upload-secret": uploadSecret
      },
      timeout: 60000
    }, res => {
      const chunks = [];
      res.on("data", chunk => chunks.push(chunk));
      res.on("end", () => {
        const text = Buffer.concat(chunks).toString("utf8");
        if (res.statusCode >= 200 && res.statusCode < 300) {
          resolve(text);
        } else {
          const err = new Error(`Worker batch falló con HTTP ${res.statusCode}: ${text.slice(0, 200)}`);
          err.statusCode = res.statusCode;
          reject(err);
        }
      });
    });
    req.on("timeout", () => req.destroy(new Error("Timeout subiendo lote al Worker R2")));
    req.on("error", reject);
    req.end(payload);
  });
}

function putObjectSigV4({ agent, host, bucket, key, body, contentType, accessKeyId, secretAccessKey, sessionToken }) {
  return new Promise((resolve, reject) => {
    const now = new Date();
    const amzDate = now.toISOString().replace(/[:-]|\.\d{3}/g, "");
    const dateStamp = amzDate.slice(0, 8);
    const region = "auto";
    const service = "s3";
    const payloadHash = sha256Hex(body);
    const canonicalUri = `/${encodeURIComponent(bucket)}/${encodeRfc3986Path(key)}`;

    const headersToSign = {
      "cache-control": "public, max-age=31536000, immutable",
      "content-type": contentType,
      host,
      "x-amz-content-sha256": payloadHash,
      "x-amz-date": amzDate
    };
    if (sessionToken) headersToSign["x-amz-security-token"] = sessionToken;

    const sortedHeaderKeys = Object.keys(headersToSign).sort();
    const canonicalHeaders = sortedHeaderKeys.map(k => `${k}:${headersToSign[k]}\n`).join("");
    const signedHeaders = sortedHeaderKeys.join(";");
    const canonicalRequest = ["PUT", canonicalUri, "", canonicalHeaders, signedHeaders, payloadHash].join("\n");
    const credentialScope = `${dateStamp}/${region}/${service}/aws4_request`;
    const stringToSign = ["AWS4-HMAC-SHA256", amzDate, credentialScope, sha256Hex(canonicalRequest)].join("\n");

    const kDate = hmacSha256(`AWS4${secretAccessKey}`, dateStamp);
    const kRegion = hmacSha256(kDate, region);
    const kService = hmacSha256(kRegion, service);
    const kSigning = hmacSha256(kService, "aws4_request");
    const signature = crypto.createHmac("sha256", kSigning).update(stringToSign).digest("hex");

    const reqHeaders = {
      "Authorization": `AWS4-HMAC-SHA256 Credential=${accessKeyId}/${credentialScope}, SignedHeaders=${signedHeaders}, Signature=${signature}`,
      "Cache-Control": headersToSign["cache-control"],
      "Content-Length": body.length,
      "Content-Type": contentType,
      "Host": host,
      "x-amz-content-sha256": payloadHash,
      "x-amz-date": amzDate
    };
    if (sessionToken) reqHeaders["x-amz-security-token"] = sessionToken;

    const req = https.request({
      agent,
      hostname: host,
      port: 443,
      path: canonicalUri,
      method: "PUT",
      headers: reqHeaders,
      timeout: 30000
    }, res => {
      const chunks = [];
      res.on("data", chunk => chunks.push(chunk));
      res.on("end", () => {
        if (res.statusCode >= 200 && res.statusCode < 300) {
          resolve();
        } else {
          const text = Buffer.concat(chunks).toString("utf8").slice(0, 300);
          const err = new Error(`R2 PUT ${key} falló con HTTP ${res.statusCode}: ${text}`);
          err.statusCode = res.statusCode;
          reject(err);
        }
      });
    });
    req.on("timeout", () => req.destroy(new Error(`Timeout subiendo ${key}`)));
    req.on("error", reject);
    req.end(body);
  });
}

async function withRetry(fn, maxAttempts = 10) {
  let lastErr;
  for (let attempt = 1; attempt <= maxAttempts; attempt += 1) {
    try {
      return await fn();
    } catch (err) {
      lastErr = err;
      if (err.statusCode === 401 || err.statusCode === 403 || err.statusCode === 400) throw err;
      if (attempt < maxAttempts) {
        const base = err.statusCode === 503 ? 1200 : 500;
        const delayMs = Math.min(20000, base * (2 ** Math.min(attempt - 1, 5))) + Math.floor(Math.random() * 600);
        await new Promise(r => setTimeout(r, delayMs));
      }
    }
  }
  throw lastErr;
}

function loadCheckpoint(checkpointPath) {
  try {
    const raw = JSON.parse(fs.readFileSync(checkpointPath, "utf8"));
    return {
      completedZips: new Set(Array.isArray(raw.completedZips) ? raw.completedZips : []),
      uploadedFiles: Number(raw.uploadedFiles) || 0
    };
  } catch {
    return { completedZips: new Set(), uploadedFiles: 0 };
  }
}

async function saveCheckpoint(checkpointPath, checkpoint) {
  await fsp.mkdir(path.dirname(checkpointPath), { recursive: true });
  const payload = JSON.stringify({
    completedZips: [...checkpoint.completedZips].sort(),
    uploadedFiles: checkpoint.uploadedFiles,
    updatedAt: new Date().toISOString()
  }, null, 2);
  const tmp = `${checkpointPath}.tmp`;
  await fsp.writeFile(tmp, payload, "utf8");
  await fsp.rename(tmp, checkpointPath);
}

async function main() {
  const args = process.argv.slice(2);
  const getArg = name => {
    const idx = args.indexOf(name);
    return idx >= 0 && idx + 1 < args.length ? args[idx + 1] : "";
  };

  const zipsDir = getArg("--source") || process.env.VICKYMIAN_COVERS_ZIPS_DIR || defaultZipsDir;
  const onlyConsole = getArg("--only").toLowerCase();
  const batchSize = Math.max(1, Math.min(40, Number(getArg("--batch") || process.env.R2_BATCH_SIZE || 18)));
  const maxBatchBytes = 700 * 1024; // ~700 KB por lote para mantener el Worker muy por debajo del límite de memoria
  const checkpointPath = getArg("--checkpoint") || defaultCheckpointPath;

  const workerUrl = process.env.R2_WORKER_URL || "";
  const uploadSecret = process.env.R2_UPLOAD_SECRET || "";
  const accountId = process.env.R2_ACCOUNT_ID || "";
  const bucket = process.env.R2_BUCKET || "vickymianbox-covers";
  const accessKeyId = process.env.R2_ACCESS_KEY_ID || "";
  const secretAccessKey = process.env.R2_SECRET_ACCESS_KEY || "";
  const sessionToken = process.env.R2_SESSION_TOKEN || "";

  const useWorkerMode = Boolean(workerUrl && uploadSecret);
  if (!useWorkerMode && (!accountId || !accessKeyId || !secretAccessKey)) {
    throw new Error("Configura R2_WORKER_URL + R2_UPLOAD_SECRET, o bien R2_ACCOUNT_ID + R2_ACCESS_KEY_ID + R2_SECRET_ACCESS_KEY.");
  }

  const concurrency = Math.max(1, Math.min(64, Number(getArg("--concurrency") || (useWorkerMode ? 12 : 48))));
  const host = accountId ? `${accountId}.r2.cloudflarestorage.com` : "";
  const agent = new https.Agent({ keepAlive: true, maxSockets: concurrency + 8 });
  const checkpoint = loadCheckpoint(checkpointPath);

  let zipFiles = (await fsp.readdir(zipsDir))
    .filter(f => f.toLowerCase().endsWith(".zip"))
    .sort((a, b) => a.localeCompare(b, "es"));

  if (onlyConsole) {
    zipFiles = zipFiles.filter(f => path.basename(f, ".zip").toLowerCase() === onlyConsole);
  }

  const startedAt = Date.now();
  let sessionUploaded = 0;
  let sessionBytes = 0;
  let totalBatches = 0;

  console.log(
    useWorkerMode
      ? `Subiendo carátulas a R2 vía Worker por lotes (batch=${batchSize}, concurrencia=${concurrency})...`
      : `Subiendo carátulas a R2 S3 (${bucket}, concurrencia=${concurrency})...`
  );

  for (let zIndex = 0; zIndex < zipFiles.length; zIndex += 1) {
    const zipName = zipFiles[zIndex];
    const consoleId = path.basename(zipName, ".zip").toLowerCase().replace(/[^a-z0-9_-]/g, "");
    if (!onlyConsole && checkpoint.completedZips.has(consoleId)) {
      continue;
    }

    const zipPath = path.join(zipsDir, zipName);
    const { fh, entries } = await readZipEntries(zipPath);
    if (!fh) continue;

    try {
      let zipUploaded = 0;
      let firstError = null;

      if (useWorkerMode) {
        // Agrupamos índices en lotes respetando batchSize y maxBatchBytes
        const batches = [];
        let currentBatch = [];
        let currentBytes = 0;
        for (const entry of entries) {
          if (currentBatch.length >= batchSize || (currentBatch.length > 0 && currentBytes + entry.uncompressedSize > maxBatchBytes)) {
            batches.push(currentBatch);
            currentBatch = [];
            currentBytes = 0;
          }
          currentBatch.push(entry);
          currentBytes += entry.uncompressedSize;
        }
        if (currentBatch.length > 0) batches.push(currentBatch);

        let nextBatchIdx = 0;
        const worker = async () => {
          while (!firstError) {
            const bi = nextBatchIdx++;
            if (bi >= batches.length) break;
            const batchEntries = batches[bi];
            const items = [];
            let batchBytes = 0;
            for (const entry of batchEntries) {
              const body = await extractEntryBuffer(fh, entry);
              items.push({ key: `${consoleId}/${entry.baseName}`, body });
              batchBytes += body.length;
            }
            const payload = packBatchPayload(items);
            await withRetry(() => postWorkerBatch({ agent, workerUrl, uploadSecret, payload }));
            zipUploaded += items.length;
            sessionUploaded += items.length;
            sessionBytes += batchBytes;
            totalBatches += 1;
          }
        };

        const workers = Array.from({ length: Math.min(concurrency, Math.max(1, batches.length)) }, () =>
          worker().catch(err => {
            if (!firstError) firstError = err;
          })
        );
        await Promise.all(workers);
      } else {
        let nextIdx = 0;
        const worker = async () => {
          while (!firstError) {
            const i = nextIdx++;
            if (i >= entries.length) break;
            const entry = entries[i];
            const body = await extractEntryBuffer(fh, entry);
            const key = `${consoleId}/${entry.baseName}`;
            await withRetry(() => putObjectSigV4({
              agent,
              host,
              bucket,
              key,
              body,
              contentType: getContentType(entry.baseName),
              accessKeyId,
              secretAccessKey,
              sessionToken
            }));
            zipUploaded += 1;
            sessionUploaded += 1;
            sessionBytes += body.length;
          }
        };
        const workers = Array.from({ length: Math.min(concurrency, Math.max(1, entries.length)) }, () =>
          worker().catch(err => {
            if (!firstError) firstError = err;
          })
        );
        await Promise.all(workers);
      }

      if (firstError) throw firstError;

      if (!onlyConsole) {
        checkpoint.completedZips.add(consoleId);
        checkpoint.uploadedFiles += zipUploaded;
        await saveCheckpoint(checkpointPath, checkpoint);
      }

      const elapsedSec = Math.max(1, (Date.now() - startedAt) / 1000);
      const mbps = ((sessionBytes / (1024 * 1024)) / elapsedSec).toFixed(2);
      const rate = (sessionUploaded / elapsedSec).toFixed(1);
      console.log(
        `[${zIndex + 1}/${zipFiles.length}] ${consoleId}: ${zipUploaded} imgs OK `
        + `(sesión: ${sessionUploaded.toLocaleString("es")} imgs, ${totalBatches} lotes, ${mbps} MB/s, ${rate} img/s)`
      );
    } finally {
      await fh.close();
    }
  }

  agent.destroy();
  const totalSec = ((Date.now() - startedAt) / 1000).toFixed(1);
  console.log(`Carga a R2 completada en ${totalSec} s (${sessionUploaded.toLocaleString("es")} imágenes subidas en esta sesión).`);
}

main().catch(error => {
  console.error(`Error subiendo carátulas a R2: ${error.message}`);
  process.exitCode = 1;
});

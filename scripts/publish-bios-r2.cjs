const crypto = require("node:crypto");
const fs = require("node:fs");
const fsp = require("node:fs/promises");
const https = require("node:https");
const path = require("node:path");
const { execFileSync } = require("node:child_process");
const { DEFAULT_R2_BASE_URL } = require("../src/auto-updater.cjs");

const rootDir = path.join(__dirname, "..");
const buildDataDir = path.join(rootDir, "build-data");
const systemsRuntimePath = path.join(rootDir, "config", "systems-runtime.json");

function hashFile(filePath, algorithm) {
  return new Promise((resolve, reject) => {
    const hash = crypto.createHash(algorithm);
    const stream = fs.createReadStream(filePath);
    stream.on("data", chunk => hash.update(chunk));
    stream.on("end", () => resolve(hash.digest("hex").toLowerCase()));
    stream.on("error", reject);
  });
}

async function walkFiles(dir) {
  const results = [];
  if (!fs.existsSync(dir)) return results;
  const entries = await fsp.readdir(dir, { withFileTypes: true });
  for (const entry of entries) {
    if (entry.name.startsWith(".")) continue;
    const full = path.join(dir, entry.name);
    if (entry.isDirectory()) {
      results.push(...await walkFiles(full));
    } else if (entry.isFile()) {
      results.push(full);
    }
  }
  return results;
}

function isSupportedOnAndroid(spec) {
  const eng = String(spec?.android?.engine || "unsupported").toLowerCase();
  if (eng === "libretro") {
    return Boolean(spec.android.packagedInApk && spec.android.coreLibrary);
  }
  if (eng === "standalone_intent") {
    return Array.isArray(spec.android.packageNames) && spec.android.packageNames.length > 0;
  }
  return false;
}

async function scanBiosDirectory(sourceDir, runtimeManifest, baseUrl, { includeAllPlatforms = false } = {}) {
  const allFiles = await walkFiles(sourceDir);
  const fileIndex = [];
  for (const fullPath of allFiles) {
    const rel = path.relative(sourceDir, fullPath).replace(/\\/g, "/");
    const stat = await fsp.stat(fullPath);
    fileIndex.push({
      fullPath,
      relPath: rel,
      relLower: rel.toLowerCase(),
      baseLower: path.basename(fullPath).toLowerCase(),
      size: stat.size,
      md5: null,
      sha256: null
    });
  }

  async function ensureHashes(entry) {
    if (!entry.md5) entry.md5 = await hashFile(entry.fullPath, "md5");
    if (!entry.sha256) entry.sha256 = await hashFile(entry.fullPath, "sha256");
    return entry;
  }

  const found = [];
  const missing = [];
  const warnings = [];
  const systems = runtimeManifest.systems || {};

  for (const [consoleId, spec] of Object.entries(systems)) {
    const biosList = Array.isArray(spec.bios) ? spec.bios : [];
    if (biosList.length === 0) continue;
    if (!includeAllPlatforms && !isSupportedOnAndroid(spec)) continue;

    const storageFolder = (spec.storageFolder || consoleId).toLowerCase();
    const aliases = new Set([
      consoleId.toLowerCase(),
      storageFolder,
      ...(Array.isArray(spec.aliases) ? spec.aliases.map(a => String(a).toLowerCase()) : [])
    ]);

    for (const req of biosList) {
      const targetFilename = String(req.filename || "").trim();
      if (!targetFilename) continue;
      const targetLower = targetFilename.toLowerCase();
      const expectedMd5 = String(req.md5 || "").trim().toLowerCase();

      // 1. Coincidencia exacta en bios/<carpeta_o_alias>/<filename>
      let matched = fileIndex.find(f => {
        if (f.baseLower !== targetLower) return false;
        const topDir = f.relLower.includes("/") ? f.relLower.split("/")[0] : "";
        return aliases.has(topDir);
      });

      // 2. Coincidencia por nombre en cualquier subcarpeta de bios/
      if (!matched) {
        matched = fileIndex.find(f => f.baseLower === targetLower);
      }

      // 3. Coincidencia por MD5 exacto (si está definido en systems-runtime.json)
      if (!matched && expectedMd5) {
        for (const candidate of fileIndex) {
          if (candidate.size > 32 * 1024 * 1024) continue;
          await ensureHashes(candidate);
          if (candidate.md5 === expectedMd5) {
            matched = candidate;
            break;
          }
        }
      }

      if (!matched) {
        missing.push({
          consoleId,
          consoleName: spec.name || consoleId,
          storageFolder,
          filename: targetFilename,
          required: Boolean(req.required),
          expectedMd5
        });
        continue;
      }

      await ensureHashes(matched);
      const md5Matches = !expectedMd5 || matched.md5 === expectedMd5;
      if (!md5Matches) {
        warnings.push(
          `${consoleId}/${targetFilename}: MD5 local (${matched.md5}) difiere del esperado (${expectedMd5}) [archivo: ${matched.relPath}]`
        );
      }

      const r2Key = `bios/${storageFolder}/${targetFilename}`;
      found.push({
        consoleId,
        storageFolder,
        filename: targetFilename,
        required: Boolean(req.required),
        description: req.description || "",
        md5: matched.md5,
        md5Matches,
        sha256: matched.sha256,
        size: matched.size,
        r2Key,
        url: `${baseUrl}/${r2Key}`,
        localPath: matched.fullPath,
        localRelPath: matched.relPath
      });
    }
  }

  const manifest = {
    schemaVersion: 1,
    generatedAt: new Date().toISOString(),
    baseUrl,
    items: found.map(({ localPath, localRelPath, md5Matches, ...pub }) => pub)
  };

  return { manifest, found, missing, warnings };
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
          resolve(text);
        } else {
          reject(new Error(`Worker respondió HTTP ${res.statusCode}: ${text.slice(0, 300)}`));
        }
      });
    });
    req.on("timeout", () => req.destroy(new Error("Timeout enviando BIOS al Worker R2")));
    req.on("error", reject);
    if (body) req.write(body);
    req.end();
  });
}

async function uploadViaWorker({ workerUrl, secret, key, body, contentType, cacheControl }) {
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

function uploadViaWrangler({ bucket, key, filePath, contentType, cacheControl }) {
  const npxCmd = process.platform === "win32" ? "npx.cmd" : "npx";
  execFileSync(
    npxCmd,
    [
      "wrangler",
      "r2",
      "object",
      "put",
      `${bucket}/${key}`,
      "--file",
      filePath,
      "--content-type",
      contentType,
      "--cache-control",
      cacheControl,
      "--remote"
    ],
    { stdio: "inherit" }
  );
}

async function main() {
  const args = process.argv.slice(2);
  const getArg = name => {
    const idx = args.indexOf(name);
    return idx >= 0 && idx + 1 < args.length ? args[idx + 1] : "";
  };

  const manifestOnly = args.includes("--manifest-only");
  const useWrangler = args.includes("--wrangler");
  const includeAllPlatforms = args.includes("--all-platforms");
  const bucket = getArg("--bucket") || process.env.R2_BIOS_BUCKET || "vickymianbox-covers";
  const baseUrl = (process.env.VICKYMIAN_COVERS_BASE_URL || DEFAULT_R2_BASE_URL).replace(/\/+$/, "");

  const explicitSource = getArg("--source");
  const defaultBiosDir = path.join(rootDir, "bios");
  const fallbackBiosDir = path.join(buildDataDir, "bios");
  const sourceDir = explicitSource
    ? path.resolve(rootDir, explicitSource)
    : (fs.existsSync(defaultBiosDir) ? defaultBiosDir : fallbackBiosDir);

  if (!fs.existsSync(sourceDir)) {
    throw new Error(`No existe la carpeta de BIOS: ${sourceDir}`);
  }

  const runtimeManifest = JSON.parse(await fsp.readFile(systemsRuntimePath, "utf8"));
  const { manifest, found, missing, warnings } = await scanBiosDirectory(
    sourceDir,
    runtimeManifest,
    baseUrl,
    { includeAllPlatforms }
  );

  console.log(`Origen BIOS: ${sourceDir}`);
  console.log(`BIOS encontradas y emparejadas (${found.length}):`);
  for (const item of found) {
    const reqTag = item.required ? "REQUERIDA" : "opcional";
    const md5Tag = item.md5Matches ? "MD5 OK" : "MD5 DISTINTO";
    console.log(
      `  [OK] ${item.storageFolder}/${item.filename} (${(item.size / 1024).toFixed(1)} KB · ${reqTag} · ${md5Tag}) <- ${item.localRelPath}`
    );
  }

  if (warnings.length > 0) {
    console.log(`\nAdvertencias (${warnings.length}):`);
    for (const w of warnings) console.log(`  [!] ${w}`);
  }

  if (missing.length > 0) {
    console.log(`\nBIOS aún faltantes en la carpeta local (${missing.length}):`);
    for (const m of missing) {
      const reqTag = m.required ? "REQUERIDA" : "opcional";
      console.log(`  [FALTA] ${m.storageFolder}/${m.filename} (${m.consoleName} · ${reqTag})`);
    }
  }

  await fsp.mkdir(buildDataDir, { recursive: true });
  const manifestPath = path.join(buildDataDir, "bios-manifest.json");
  const manifestBuffer = Buffer.from(JSON.stringify(manifest, null, 2), "utf8");
  await fsp.writeFile(manifestPath, manifestBuffer);
  console.log(`\nManifiesto generado en ${manifestPath} (${manifest.items.length} archivos).`);

  if (manifestOnly) return;

  if (manifest.items.length === 0) {
    throw new Error("No se encontró ninguna BIOS válida para subir.");
  }

  const workerUrl = process.env.R2_RELEASE_WORKER_URL || "";
  const secret = process.env.R2_UPLOAD_SECRET || "";

  if (!useWrangler && workerUrl && secret) {
    for (const item of found) {
      console.log(`Subiendo ${item.r2Key} a Cloudflare R2 vía Worker…`);
      const buf = await fsp.readFile(item.localPath);
      await uploadViaWorker({
        workerUrl,
        secret,
        key: item.r2Key,
        body: buf,
        contentType: item.filename.endsWith(".zip") ? "application/zip" : "application/octet-stream",
        cacheControl: "public, max-age=31536000, immutable"
      });
    }
    console.log("Publicando bios/manifest.json en Cloudflare R2…");
    await uploadViaWorker({
      workerUrl,
      secret,
      key: "bios/manifest.json",
      body: manifestBuffer,
      contentType: "application/json; charset=utf-8",
      cacheControl: "no-cache, no-store, must-revalidate"
    });
  } else {
    for (const item of found) {
      console.log(`Subiendo ${item.r2Key} a R2 (${bucket}) con Wrangler…`);
      uploadViaWrangler({
        bucket,
        key: item.r2Key,
        filePath: item.localPath,
        contentType: item.filename.endsWith(".zip") ? "application/zip" : "application/octet-stream",
        cacheControl: "public, max-age=31536000, immutable"
      });
    }
    console.log(`Publicando bios/manifest.json en R2 (${bucket}) con Wrangler…`);
    uploadViaWrangler({
      bucket,
      key: "bios/manifest.json",
      filePath: manifestPath,
      contentType: "application/json; charset=utf-8",
      cacheControl: "no-cache, no-store, must-revalidate"
    });
  }

  console.log(`\n¡Manifiesto de BIOS publicado en ${baseUrl}/bios/manifest.json!`);
}

if (require.main === module) {
  main().catch(error => {
    console.error(`Error generando/publicando BIOS: ${error.message}`);
    process.exitCode = 1;
  });
}

module.exports = {
  scanBiosDirectory,
  isSupportedOnAndroid
};

const crypto = require("node:crypto");
const { spawn } = require("node:child_process");
const fs = require("node:fs");
const fsp = require("node:fs/promises");
const os = require("node:os");
const path = require("node:path");

const DEFAULT_R2_BASE_URL = "https://pub-e9749ef4f3cc4f61b25e73a026b3d9b5.r2.dev";
const DEFAULT_UPDATE_MANIFEST_URL = `${DEFAULT_R2_BASE_URL}/releases/latest.json`;
const MAX_UPDATE_BYTES = 1024 * 1024 * 1024; // 1 GB safety cap

function parseSemver(value) {
  const cleaned = String(value || "").trim().replace(/^v/i, "").split("-", 1)[0];
  const parts = cleaned.split(".");
  if (parts.length < 2 || parts.length > 3) return null;
  const nums = parts.map(part => (/^\d+$/.test(part) ? Number(part) : NaN));
  if (nums.some(num => !Number.isInteger(num) || num < 0)) return null;
  return [nums[0] || 0, nums[1] || 0, nums[2] || 0];
}

function compareSemver(a, b) {
  const pa = parseSemver(a);
  const pb = parseSemver(b);
  if (!pa || !pb) return 0;
  for (let i = 0; i < 3; i += 1) {
    if (pa[i] !== pb[i]) return pa[i] > pb[i] ? 1 : -1;
  }
  return 0;
}

function validateTrustedHttpsUrl(rawUrl, expectedHost) {
  if (typeof rawUrl !== "string" || !rawUrl.trim()) {
    throw new TypeError("La URL de actualización está vacía.");
  }
  let parsed;
  try {
    parsed = new URL(rawUrl.trim());
  } catch {
    throw new TypeError("La URL de actualización no es válida.");
  }
  if (parsed.protocol !== "https:" || parsed.username || parsed.password) {
    throw new Error("Solo se permiten actualizaciones mediante HTTPS seguro.");
  }
  if (expectedHost && parsed.hostname.toLowerCase() !== expectedHost.toLowerCase()) {
    throw new Error(`El origen de actualización (${parsed.hostname}) no coincide con el servidor autorizado.`);
  }
  return parsed.toString();
}

function validateUpdateManifest(payload, expectedHost) {
  if (!payload || typeof payload !== "object" || Array.isArray(payload)) {
    throw new Error("El manifiesto de actualización no tiene un formato válido.");
  }
  const version = typeof payload.version === "string" ? payload.version.trim().replace(/^v/i, "") : "";
  if (!parseSemver(version)) {
    throw new Error("La versión indicada en el manifiesto no es válida.");
  }
  const notes = typeof payload.notes === "string" ? payload.notes.trim() : "";
  const releasedAt = typeof payload.releasedAt === "string" ? payload.releasedAt.trim() : "";
  const win = payload.windows && typeof payload.windows === "object" ? payload.windows : null;
  if (!win) {
    return { version, notes, releasedAt, windows: null };
  }
  const url = validateTrustedHttpsUrl(win.url, expectedHost);
  const sha256 = typeof win.sha256 === "string" ? win.sha256.trim().toLowerCase() : "";
  if (!/^[a-f0-9]{64}$/.test(sha256)) {
    throw new Error("El manifiesto no incluye una firma SHA-256 válida para Windows.");
  }
  const size = Number.isSafeInteger(Number(win.size)) && Number(win.size) > 0 ? Number(win.size) : 0;
  const filename = typeof win.filename === "string" && win.filename.trim()
    ? path.basename(win.filename.trim())
    : `VickymianBox ROM Manager ${version}.exe`;

  return {
    version,
    notes,
    releasedAt,
    windows: { url, sha256, size, filename }
  };
}

async function checkForWindowsUpdate({
  currentVersion,
  manifestUrl = process.env.VICKYMIAN_UPDATE_MANIFEST_URL || DEFAULT_UPDATE_MANIFEST_URL,
  fetchImpl = globalThis.fetch
} = {}) {
  const parsedManifestUrl = new URL(manifestUrl);
  const expectedHost = parsedManifestUrl.hostname;
  const cacheBustUrl = new URL(parsedManifestUrl.toString());
  cacheBustUrl.searchParams.set("t", String(Date.now()));

  const response = await fetchImpl(cacheBustUrl.toString(), {
    headers: {
      "Accept": "application/json",
      "Cache-Control": "no-cache",
      "User-Agent": `VickymianBox/${currentVersion || "1.0.0"}`
    },
    signal: AbortSignal.timeout(15000)
  });

  if (response.status === 404) {
    return {
      available: false,
      currentVersion,
      latestVersion: currentVersion,
      notes: "",
      releasedAt: "",
      artifact: null
    };
  }
  if (!response.ok) {
    throw new Error(`No se pudo consultar actualizaciones (HTTP ${response.status}).`);
  }

  let raw;
  try {
    raw = await response.json();
  } catch {
    throw new Error("El servidor devolvió un manifiesto de actualización inválido.");
  }

  const manifest = validateUpdateManifest(raw, expectedHost);
  const available = Boolean(manifest.windows) && compareSemver(manifest.version, currentVersion) > 0;
  return {
    available,
    currentVersion,
    latestVersion: manifest.version,
    notes: manifest.notes,
    releasedAt: manifest.releasedAt,
    artifact: available ? manifest.windows : null
  };
}

async function downloadAndVerifyWindowsUpdate({
  artifact,
  targetDir,
  expectedHost = new URL(DEFAULT_UPDATE_MANIFEST_URL).hostname,
  fetchImpl = globalThis.fetch,
  onProgress,
  signal
} = {}) {
  if (!artifact || !artifact.url || !artifact.sha256) {
    throw new TypeError("Los metadatos del paquete de actualización están incompletos.");
  }
  const safeUrl = validateTrustedHttpsUrl(artifact.url, expectedHost);
  await fsp.mkdir(targetDir, { recursive: true });

  const safeName = path.basename(artifact.filename || "VickymianBox-update.exe").replace(/[<>:"/\\|?*]/g, "_");
  const finalPath = path.join(targetDir, safeName);
  const tempPath = `${finalPath}.${Date.now()}.tmp`;

  const response = await fetchImpl(safeUrl, {
    headers: {
      "Accept": "application/octet-stream,*/*",
      "User-Agent": "VickymianBox-Updater/1.0"
    },
    signal
  });
  if (!response.ok) {
    throw new Error(`No se pudo descargar la actualización (HTTP ${response.status}).`);
  }
  if (!response.body) {
    throw new Error("El servidor devolvió un archivo de actualización vacío.");
  }

  const contentLength = Number(response.headers.get("content-length"));
  const totalBytes = Number.isFinite(contentLength) && contentLength > 0 ? contentLength : (artifact.size || 0);
  if (totalBytes > MAX_UPDATE_BYTES) {
    throw new Error("El paquete de actualización supera el tamaño máximo permitido.");
  }

  const hash = crypto.createHash("sha256");
  const reader = response.body.getReader();
  const writeStream = fs.createWriteStream(tempPath, { flags: "w" });
  let downloadedBytes = 0;

  try {
    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      const chunk = Buffer.from(value);
      downloadedBytes += chunk.length;
      if (downloadedBytes > MAX_UPDATE_BYTES) {
        throw new Error("El paquete de actualización superó el tamaño máximo permitido.");
      }
      hash.update(chunk);
      if (!writeStream.write(chunk)) {
        await new Promise((resolve, reject) => {
          writeStream.once("drain", resolve);
          writeStream.once("error", reject);
        });
      }
      if (typeof onProgress === "function") {
        const percent = totalBytes > 0 ? Math.min(100, Math.floor((downloadedBytes / totalBytes) * 100)) : 0;
        onProgress({ downloadedBytes, totalBytes, percent });
      }
    }

    await new Promise((resolve, reject) => {
      writeStream.once("finish", resolve);
      writeStream.once("error", reject);
      writeStream.end();
    });

    const actualSha256 = hash.digest("hex").toLowerCase();
    if (actualSha256 !== artifact.sha256.toLowerCase()) {
      throw new Error("La verificación de integridad SHA-256 de la actualización falló. Descarga descartada.");
    }

    await fsp.rm(finalPath, { force: true }).catch(() => {});
    await fsp.rename(tempPath, finalPath);
    if (typeof onProgress === "function") {
      onProgress({ downloadedBytes, totalBytes: downloadedBytes, percent: 100 });
    }
    return { filePath: finalPath, sha256: actualSha256, bytes: downloadedBytes };
  } catch (error) {
    try {
      await reader.cancel();
    } catch {
      // ignore cancel errors
    }
    writeStream.destroy();
    await fsp.rm(tempPath, { force: true }).catch(() => {});
    throw error;
  }
}

function escapePowerShellLiteral(value) {
  return `'${String(value).replace(/'/g, "''")}'`;
}

async function launchPortableSwapAndRestart({
  downloadedExePath,
  currentExePath = process.env.PORTABLE_EXECUTABLE_FILE || "",
  pid = process.pid
} = {}) {
  if (process.platform !== "win32") {
    throw new Error("El reemplazo automático portable solo está disponible en Windows.");
  }
  if (!currentExePath || !/\.exe$/i.test(currentExePath)) {
    return { mode: "manual", filePath: downloadedExePath };
  }
  await fsp.access(downloadedExePath);
  await fsp.access(currentExePath);

  const scriptPath = path.join(os.tmpdir(), `vickymianbox-update-${Date.now()}.ps1`);
  const scriptContent = [
    "$ErrorActionPreference = 'Stop'",
    `$targetPid = ${Number(pid)}`,
    `$currentExe = ${escapePowerShellLiteral(currentExePath)}`,
    `$newExe = ${escapePowerShellLiteral(downloadedExePath)}`,
    `$backupExe = "$currentExe.bak"`,
    `$selfScript = ${escapePowerShellLiteral(scriptPath)}`,
    "try {",
    "  Wait-Process -Id $targetPid -Timeout 30 -ErrorAction SilentlyContinue",
    "} catch {}",
    "Start-Sleep -Milliseconds 700",
    "$swapped = $false",
    "for ($i = 0; $i -lt 20; $i++) {",
    "  try {",
    "    if (Test-Path $backupExe) { Remove-Item -LiteralPath $backupExe -Force -ErrorAction SilentlyContinue }",
    "    Move-Item -LiteralPath $currentExe -Destination $backupExe -Force",
    "    try {",
    "      Move-Item -LiteralPath $newExe -Destination $currentExe -Force",
    "      Remove-Item -LiteralPath $backupExe -Force -ErrorAction SilentlyContinue",
    "      $swapped = $true",
    "      break",
    "    } catch {",
    "      if (Test-Path $backupExe) { Move-Item -LiteralPath $backupExe -Destination $currentExe -Force -ErrorAction SilentlyContinue }",
    "      throw",
    "    }",
    "  } catch {",
    "    Start-Sleep -Milliseconds 500",
    "  }",
    "}",
    "if ($swapped) {",
    "  Start-Process -FilePath $currentExe",
    "}",
    "Remove-Item -LiteralPath $selfScript -Force -ErrorAction SilentlyContinue",
    ""
  ].join("\r\n");

  await fsp.writeFile(scriptPath, scriptContent, "utf8");
  const child = spawn(
    "powershell.exe",
    ["-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden", "-ExecutionPolicy", "Bypass", "-File", scriptPath],
    {
      detached: true,
      stdio: "ignore",
      windowsHide: true
    }
  );
  child.unref();
  return { mode: "restarting", filePath: currentExePath };
}

module.exports = {
  DEFAULT_R2_BASE_URL,
  DEFAULT_UPDATE_MANIFEST_URL,
  checkForWindowsUpdate,
  compareSemver,
  downloadAndVerifyWindowsUpdate,
  launchPortableSwapAndRestart,
  parseSemver,
  validateTrustedHttpsUrl,
  validateUpdateManifest
};

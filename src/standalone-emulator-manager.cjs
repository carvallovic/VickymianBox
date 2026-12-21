const crypto = require("node:crypto");
const { spawn, spawnSync } = require("node:child_process");
const fs = require("node:fs/promises");
const path = require("node:path");

const DEFAULT_EMULATOR_MANIFEST_URL = "https://updates.vickymianbox.com/emulators/windows-manifest.json";

const DEFAULT_EMULATOR_SPECS = {
  pcsx2: { name: "PCSX2", executable: "pcsx2-qt.exe", argsTemplate: ["-batch", "-fullscreen", "{rom}"] },
  dolphin: { name: "Dolphin", executable: "Dolphin.exe", argsTemplate: ["-b", "-e", "{rom}"] },
  azahar: { name: "Azahar", executable: "azahar.exe", argsTemplate: ["{rom}"] },
  cemu: { name: "Cemu", executable: "Cemu.exe", argsTemplate: ["-g", "{rom}"] },
  rpcs3: { name: "RPCS3", executable: "rpcs3.exe", argsTemplate: ["--no-gui", "{rom}"] },
  ryujinx: { name: "Ryujinx", executable: "Ryujinx.exe", argsTemplate: ["{rom}"] },
  shadps4: { name: "shadPS4", executable: "shadPS4.exe", argsTemplate: ["{rom}"] },
  vita3k: { name: "Vita3K", executable: "Vita3K.exe", argsTemplate: ["{rom}"] },
  xenia: { name: "Xenia", executable: "xenia_canary.exe", argsTemplate: ["{rom}"] },
  xemu: { name: "xemu", executable: "xemu.exe", argsTemplate: ["-dvd_path", "{rom}"] },
  supermodel: { name: "Supermodel", executable: "Supermodel.exe", argsTemplate: ["{rom}"] },
  model2: { name: "Model 2 Emulator", executable: "emulator_multicpu.exe", argsTemplate: ["{rom}"] }
};

async function computeSha256(filePath) {
  const buf = await fs.readFile(filePath);
  return crypto.createHash("sha256").update(buf).digest("hex");
}

function validateTrustedHttpsUrl(rawUrl, allowedHosts = []) {
  let parsed;
  try {
    parsed = new URL(String(rawUrl || "").trim());
  } catch {
    throw new TypeError("URL de descarga de emulador no válida.");
  }
  if (parsed.protocol !== "https:") {
    throw new Error("Solo se permiten descargas de emuladores por HTTPS.");
  }
  if (allowedHosts.length > 0 && !allowedHosts.includes(parsed.hostname.toLowerCase())) {
    throw new Error(`El host '${parsed.hostname}' no está autorizado para descargas portables.`);
  }
  return parsed.toString();
}

function validateArchivePathSafe(rootDir, relativePath) {
  const clean = String(relativePath || "").replace(/\\/g, "/").trim();
  if (!clean || clean.startsWith("/") || /^[a-zA-Z]:/.test(clean)) {
    throw new Error(`Ruta insegura en archivo comprimido: ${relativePath}`);
  }
  const resolvedRoot = path.resolve(rootDir);
  const resolvedTarget = path.resolve(resolvedRoot, clean);
  if (resolvedTarget !== resolvedRoot && !resolvedTarget.startsWith(resolvedRoot + path.sep)) {
    throw new Error(`Intento de path traversal (Zip Slip) bloqueado: ${relativePath}`);
  }
  return resolvedTarget;
}

class StandaloneEmulatorManager {
  constructor({
    storageLayout,
    manifestUrl = DEFAULT_EMULATOR_MANIFEST_URL,
    allowedHosts = [],
    fetchImpl = globalThis.fetch,
    spawnImpl = spawn,
    sevenZipPath = "7z"
  } = {}) {
    if (!storageLayout) throw new TypeError("storageLayout es obligatorio.");
    this.storageLayout = storageLayout;
    this.manifestUrl = manifestUrl;
    this.allowedHosts = allowedHosts.map(h => h.toLowerCase());
    this.fetchImpl = fetchImpl;
    this.spawnImpl = spawnImpl;
    this.sevenZipPath = sevenZipPath;
  }

  getEmulatorDir(emulatorId) {
    const clean = String(emulatorId || "").trim().toLowerCase().replace(/[^a-z0-9_-]/g, "");
    if (!clean) throw new TypeError("Identificador de emulador inválido.");
    return path.join(this.storageLayout.emulatorsDir, clean);
  }

  getSpec(emulatorId) {
    return DEFAULT_EMULATOR_SPECS[String(emulatorId || "").toLowerCase()] || null;
  }

  async resolveInstalledExecutable(emulatorId, customExecutable = "") {
    const dir = this.getEmulatorDir(emulatorId);
    const spec = this.getSpec(emulatorId);
    const exeName = customExecutable || spec?.executable || `${emulatorId}.exe`;
    const direct = path.join(dir, exeName);
    try {
      const stat = await fs.stat(direct);
      if (stat.isFile()) return direct;
    } catch {
      // Buscar un nivel abajo (por si el archivo comprimido venía con carpeta raíz)
    }

    try {
      const children = await fs.readdir(dir, { withFileTypes: true });
      for (const child of children) {
        if (!child.isDirectory()) continue;
        const nested = path.join(dir, child.name, exeName);
        try {
          const stat = await fs.stat(nested);
          if (stat.isFile()) return nested;
        } catch {
          // continuar
        }
      }
    } catch {
      return null;
    }
    return null;
  }

  async downloadAndVerifyPortable({ emulatorId, url, expectedSha256, archiveType = "zip" }) {
    const safeUrl = validateTrustedHttpsUrl(url, this.allowedHosts);
    const cleanSha = String(expectedSha256 || "").trim().toLowerCase();
    if (!/^[a-f0-9]{64}$/.test(cleanSha)) {
      throw new Error("Se requiere un hash SHA-256 válido de 64 caracteres hexadecimales.");
    }

    const targetDir = this.getEmulatorDir(emulatorId);
    await fs.mkdir(targetDir, { recursive: true });

    const ext = archiveType === "7z" ? ".7z" : ".zip";
    const tempArchive = path.join(targetDir, `_download-${Date.now()}${ext}`);

    try {
      const response = await this.fetchImpl(safeUrl, { redirect: "follow" });
      if (!response.ok) {
        throw new Error(`No se pudo descargar el emulador (HTTP ${response.status}).`);
      }
      const bytes = Buffer.from(await response.arrayBuffer());
      await fs.writeFile(tempArchive, bytes);

      const actualSha = await computeSha256(tempArchive);
      if (actualSha !== cleanSha) {
        await fs.rm(tempArchive, { force: true });
        throw new Error(`SHA-256 inválido para ${emulatorId}: esperado ${cleanSha}, obtenido ${actualSha}.`);
      }

      if (ext === ".7z") {
        const res = spawnSync(this.sevenZipPath, ["x", "-y", `-o${targetDir}`, tempArchive], { stdio: "pipe" });
        if (res.status !== 0) {
          throw new Error(`Error al extraer archivo 7z con ${this.sevenZipPath}: ${res.stderr?.toString("utf8") || res.error?.message || "desconocido"}`);
        }
      } else if (process.platform === "win32") {
        const cmd = `Expand-Archive -LiteralPath '${tempArchive.replace(/'/g, "''")}' -DestinationPath '${targetDir.replace(/'/g, "''")}' -Force`;
        const res = spawnSync("powershell.exe", ["-NoProfile", "-Command", cmd], { stdio: "pipe" });
        if (res.status !== 0) {
          throw new Error(`Error al extraer ZIP: ${res.stderr?.toString("utf8") || res.stdout?.toString("utf8")}`);
        }
      }

      // Modo portable: marcador portable.txt (usado por PCSX2, Dolphin, Cemu, etc.)
      await fs.writeFile(path.join(targetDir, "portable.txt"), "", "utf8");
      return {
        emulatorId,
        targetDir,
        sha256: actualSha,
        verified: true
      };
    } finally {
      await fs.rm(tempArchive, { force: true }).catch(() => {});
    }
  }

  buildLaunchArgs(emulatorId, romPath) {
    const spec = this.getSpec(emulatorId);
    const template = spec?.argsTemplate || ["{rom}"];
    return template.map(arg => (arg === "{rom}" ? path.resolve(romPath) : arg));
  }

  async launch({ emulatorId, romPath }) {
    const exePath = await this.resolveInstalledExecutable(emulatorId);
    if (!exePath) {
      throw new Error(`El emulador portable '${emulatorId}' no está instalado en ${this.getEmulatorDir(emulatorId)}.`);
    }
    try {
      await fs.access(romPath);
    } catch {
      throw new Error(`El ROM no existe en disco: ${romPath}`);
    }

    const args = this.buildLaunchArgs(emulatorId, romPath);
    const child = this.spawnImpl(exePath, args, {
      cwd: path.dirname(exePath),
      detached: true,
      stdio: "ignore"
    });
    child.unref?.();
    return {
      emulatorId,
      executable: exePath,
      args,
      pid: child.pid || null
    };
  }
}

module.exports = {
  DEFAULT_EMULATOR_MANIFEST_URL,
  DEFAULT_EMULATOR_SPECS,
  StandaloneEmulatorManager,
  computeSha256,
  validateArchivePathSafe,
  validateTrustedHttpsUrl
};

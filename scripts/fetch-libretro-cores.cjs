const fs = require("node:fs/promises");
const path = require("node:path");
const { spawnSync } = require("node:child_process");

const rootDir = path.join(__dirname, "..");
const manifestPath = path.join(rootDir, "config", "systems-runtime.json");
const jniLibsBase = path.join(rootDir, "android", "app", "src", "main", "jniLibs");
const assetsDir = path.join(rootDir, "android", "app", "src", "main", "assets");
const DOLPHIN_SYS_URL = "https://buildbot.libretro.com/assets/system/Dolphin.zip";
const DOLPHIN_SYS_DEST = path.join(assetsDir, "dolphin-sys.zip");

function parseArgs(argv) {
  let abi = "arm64-v8a";
  let onlyCores = null;
  let force = false;

  for (const arg of argv) {
    if (arg.startsWith("--abi=")) {
      abi = arg.slice("--abi=".length).trim();
    } else if (arg.startsWith("--cores=")) {
      onlyCores = new Set(
        arg
          .slice("--cores=".length)
          .split(",")
          .map(s => s.trim())
          .filter(Boolean)
      );
    } else if (arg === "--force") {
      force = true;
    }
  }
  return { abi, onlyCores, force };
}

async function exists(target) {
  try {
    await fs.access(target);
    return true;
  } catch {
    return false;
  }
}

async function downloadFile(url, destPath) {
  const response = await fetch(url, {
    headers: { "User-Agent": "VickymianBox-CoreFetcher/1.0" },
    redirect: "follow"
  });
  if (!response.ok) {
    throw new Error(`HTTP ${response.status} al descargar ${url}`);
  }
  const buffer = Buffer.from(await response.arrayBuffer());
  await fs.writeFile(destPath, buffer);
  return buffer.length;
}

function unzipSingleSo(zipPath, outDir) {
  if (process.platform === "win32") {
    const cmd = `Add-Type -AssemblyName System.IO.Compression.FileSystem; [System.IO.Compression.ZipFile]::ExtractToDirectory('${zipPath.replace(/'/g, "''")}', '${outDir.replace(/'/g, "''")}')`;
    const res = spawnSync("powershell.exe", ["-NoProfile", "-Command", cmd], { stdio: "pipe" });
    if (res.status !== 0) {
      throw new Error(`No se pudo descomprimir ${zipPath}: ${res.stderr?.toString("utf8") || res.stdout?.toString("utf8")}`);
    }
  } else {
    const res = spawnSync("unzip", ["-o", zipPath, "-d", outDir], { stdio: "pipe" });
    if (res.status !== 0) {
      throw new Error(`No se pudo descomprimir ${zipPath}: ${res.stderr?.toString("utf8")}`);
    }
  }
}

async function main() {
  const { abi, onlyCores, force } = parseArgs(process.argv.slice(2));
  const allowedAbis = new Set(["arm64-v8a", "x86_64"]);
  if (!allowedAbis.has(abi)) {
    throw new Error(`ABI no soportada: ${abi}. Usa arm64-v8a o x86_64.`);
  }

  const manifest = JSON.parse(await fs.readFile(manifestPath, "utf8"));
  const coresMap = new Map();
  for (const spec of Object.values(manifest.systems || {})) {
    const android = spec.android || {};
    if (android.engine === "libretro" && android.packagedInApk && android.core && android.coreLibrary) {
      if (!onlyCores || onlyCores.has(android.core)) {
        coresMap.set(android.core, android.coreLibrary);
      }
    }
  }

  const outDir = path.join(jniLibsBase, abi);
  await fs.mkdir(outDir, { recursive: true });

  console.log(`Descargando ${coresMap.size} cores Libretro oficiales para ${abi}...`);
  let downloaded = 0;
  let skipped = 0;

  for (const [core, targetLibName] of coresMap.entries()) {
    const targetPath = path.join(outDir, targetLibName);
    if (!force && await exists(targetPath)) {
      const stat = await fs.stat(targetPath);
      if (stat.size > 0) {
        console.log(`  [OK existente] ${targetLibName} (${(stat.size / (1024 * 1024)).toFixed(2)} MB)`);
        skipped += 1;
        continue;
      }
    }

    const zipName = `${core}_libretro_android.so.zip`;
    const url = `https://buildbot.libretro.com/nightly/android/latest/${abi}/${zipName}`;
    const tempDir = path.join(outDir, `.tmp-${core}-${Date.now()}`);
    const zipPath = path.join(tempDir, zipName);

    await fs.mkdir(tempDir, { recursive: true });
    try {
      await downloadFile(url, zipPath);
      unzipSingleSo(zipPath, tempDir);
      const files = await fs.readdir(tempDir);
      const soFile = files.find(f => f.endsWith(".so"));
      if (!soFile) {
        throw new Error(`El ZIP ${zipName} no contenía ningún archivo .so.`);
      }
      const extractedPath = path.join(tempDir, soFile);
      const stat = await fs.stat(extractedPath);
      await fs.copyFile(extractedPath, targetPath);
      downloaded += 1;
      console.log(`  [Descargado] ${targetLibName} (${(stat.size / (1024 * 1024)).toFixed(2)} MB)`);
    } finally {
      await fs.rm(tempDir, { recursive: true, force: true });
    }
  }

  console.log(`Listo (${abi}): ${downloaded} descargados, ${skipped} ya existentes en ${outDir}`);

  // Eliminar .so sobrantes que ya no estén declarados en systems-runtime.json (evita inflar el APK)
  if (!onlyCores) {
    const allowedLibs = new Set(coresMap.values());
    const existingFiles = await fs.readdir(outDir);
    for (const file of existingFiles) {
      if (file.endsWith("_libretro_android.so") && !allowedLibs.has(file)) {
        await fs.rm(path.join(outDir, file), { force: true });
        console.log(`  [Limpiado] ${file} (no declarado en systems-runtime.json)`);
      }
    }
  }

  if (coresMap.has("dolphin") && (!onlyCores || onlyCores.has("dolphin"))) {
    await fs.mkdir(assetsDir, { recursive: true });
    if (!force && await exists(DOLPHIN_SYS_DEST)) {
      const stat = await fs.stat(DOLPHIN_SYS_DEST);
      if (stat.size > 0) {
        console.log(`  [OK existente] assets/dolphin-sys.zip (${(stat.size / (1024 * 1024)).toFixed(2)} MB)`);
        return;
      }
    }
    const bytes = await downloadFile(DOLPHIN_SYS_URL, DOLPHIN_SYS_DEST);
    console.log(`  [Descargado] assets/dolphin-sys.zip (${(bytes / (1024 * 1024)).toFixed(2)} MB)`);
  } else if (!onlyCores && await exists(DOLPHIN_SYS_DEST)) {
    await fs.rm(DOLPHIN_SYS_DEST, { force: true });
    console.log("  [Limpiado] assets/dolphin-sys.zip (Dolphin en modo externo)");
  }
}

main().catch(err => {
  console.error(`Error descargando cores Libretro: ${err.message}`);
  process.exitCode = 1;
});

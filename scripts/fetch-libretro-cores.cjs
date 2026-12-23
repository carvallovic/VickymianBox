const fs = require("node:fs/promises");
const path = require("node:path");
const { spawnSync } = require("node:child_process");
const { createHash } = require("node:crypto");

const rootDir = path.join(__dirname, "..");
const manifestPath = path.join(rootDir, "config", "systems-runtime.json");
const jniLibsBase = path.join(rootDir, "android", "app", "src", "main", "jniLibs");
const assetsDir = path.join(rootDir, "android", "app", "src", "main", "assets");
const DOLPHIN_SYS_URL = "https://buildbot.libretro.com/assets/system/Dolphin.zip";
const DOLPHIN_SYS_DEST = path.join(assetsDir, "dolphin-sys.zip");
const ARMSX2_REVISION = "6a76ea30835cffca5dfb48db3e3da322c29988e5";
const ARMSX2_CORE_SHA256 = "2591bb3d00936145c922716b562d35120815b588db988ab3b23e01d04c2ce80e";
const ARMSX2_SOURCE_SHA256 = "929b839d18571020a876b5d9786fd9f2c27e49bc8c29cbd30d8ba04bf4549127";
const ARMSX2_CORE_URL = "https://git.libretro.com/api/v4/projects/libretro%2Farmsx2/jobs/3127307/artifacts";
const ARMSX2_RESOURCES_DEST = path.join(assetsDir, "armsx2-resources-6a76ea3.zip");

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

async function verifyArmsx2Core(targetPath) {
  const hash = createHash("sha256").update(await fs.readFile(targetPath)).digest("hex");
  if (hash !== ARMSX2_CORE_SHA256) {
    throw new Error(`El core ARMSX2 no corresponde a la revisión ${ARMSX2_REVISION}. Ejecuta fetch:cores con --force.`);
  }
}

async function ensureArmsx2Resources(force) {
  if (!force && await exists(ARMSX2_RESOURCES_DEST)) {
    const stat = await fs.stat(ARMSX2_RESOURCES_DEST);
    if (stat.size > 0) {
      console.log(`  [OK existente] ${path.basename(ARMSX2_RESOURCES_DEST)} (${(stat.size / (1024 * 1024)).toFixed(2)} MB)`);
      return;
    }
  }

  const tempDir = path.join(assetsDir, `.tmp-armsx2-resources-${Date.now()}`);
  const archive = path.join(tempDir, "source.zip");
  const staged = path.join(tempDir, "staged");
  await fs.mkdir(tempDir, { recursive: true });
  try {
    await downloadFile(`https://codeload.github.com/ARMSX2/ARMSX2/zip/${ARMSX2_REVISION}`, archive);
    const sourceHash = createHash("sha256").update(await fs.readFile(archive)).digest("hex");
    if (sourceHash !== ARMSX2_SOURCE_SHA256) {
      throw new Error("El archivo fuente de ARMSX2 no coincide con la revisión esperada.");
    }
    const resourcePath = `ARMSX2-${ARMSX2_REVISION}/bin/resources`;
    const extract = spawnSync("tar", ["-xf", archive, "-C", tempDir, resourcePath], { stdio: "pipe" });
    if (extract.error || extract.status !== 0) {
      throw new Error(`No se pudieron extraer los recursos ARMSX2: ${extract.error?.message || extract.stderr?.toString("utf8")}`);
    }
    const resources = path.join(tempDir, `ARMSX2-${ARMSX2_REVISION}`, "bin", "resources");
    const destination = path.join(staged, "pcsx2", "resources");
    await fs.mkdir(path.dirname(destination), { recursive: true });
    await fs.cp(resources, destination, { recursive: true });
    const result = spawnSync("jar", ["cfM", ARMSX2_RESOURCES_DEST, "-C", staged, "pcsx2"], { stdio: "pipe" });
    if (result.error || result.status !== 0) {
      throw new Error(`No se pudieron empaquetar los recursos ARMSX2 con jar: ${result.error?.message || result.stderr?.toString("utf8")}`);
    }
    console.log(`  [Descargado] ${path.basename(ARMSX2_RESOURCES_DEST)}`);
  } finally {
    await fs.rm(tempDir, { recursive: true, force: true });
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
    const runtimes = [spec.android || {}, ...Object.values(spec.androidAlternatives || {})];
    for (const android of runtimes) {
      if (android.engine === "libretro" && android.packagedInApk && android.core && android.coreLibrary) {
        if ((!onlyCores || onlyCores.has(android.core)) && (android.core !== "armsx2" || abi === "arm64-v8a")) {
          coresMap.set(android.core, android.coreLibrary);
        }
      }
    }
  }
  if (abi !== "arm64-v8a" && onlyCores?.has("armsx2")) {
    throw new Error("ARMSX2 Libretro solo está disponible para arm64-v8a.");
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
        if (core === "armsx2") await verifyArmsx2Core(targetPath);
        console.log(`  [OK existente] ${targetLibName} (${(stat.size / (1024 * 1024)).toFixed(2)} MB)`);
        skipped += 1;
        continue;
      }
    }

    const zipName = `${core}_libretro_android.so.zip`;
    const url = core === "armsx2" ? ARMSX2_CORE_URL : `https://buildbot.libretro.com/nightly/android/latest/${abi}/${zipName}`;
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
      if (core === "armsx2") await verifyArmsx2Core(extractedPath);
      const stat = await fs.stat(extractedPath);
      await fs.copyFile(extractedPath, targetPath);
      downloaded += 1;
      console.log(`  [Descargado] ${targetLibName} (${(stat.size / (1024 * 1024)).toFixed(2)} MB)`);
    } finally {
      await fs.rm(tempDir, { recursive: true, force: true });
    }
  }

  if (coresMap.has("armsx2")) {
    await fs.mkdir(assetsDir, { recursive: true });
    await ensureArmsx2Resources(force);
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

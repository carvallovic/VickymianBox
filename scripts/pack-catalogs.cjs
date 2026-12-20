const fs = require("node:fs/promises");
const path = require("node:path");
const {
  generateAndroidVaultKeyMaterial,
  generateVaultKeyMaterial,
  packCatalogVault
} = require("../src/catalog-vault.cjs");

const rootDir = path.join(__dirname, "..");
const defaultSourceDir = path.join(rootDir, "catalogos");
const buildDataDir = path.join(rootDir, "build-data");
const defaultVaultPath = path.join(buildDataDir, "catalogs.vmb");
const defaultKeyModulePath = path.join(buildDataDir, "vault-key.cjs");
const androidDir = path.join(rootDir, "android");
const androidAssetsDir = path.join(androidDir, "app", "src", "main", "assets");
const androidVaultPath = path.join(androidAssetsDir, "catalogs.vmb");
const androidConsolesDir = path.join(androidAssetsDir, "consolas");
const androidKeyKotlinPath = path.join(
  androidDir, "app", "src", "main", "java", "com", "vickymianbox", "rommanager", "data", "VaultKeyMaterial.kt"
);
const sourceConsolesDir = path.join(rootDir, "consolas");

async function exists(filePath) {
  try {
    await fs.access(filePath);
    return true;
  } catch {
    return false;
  }
}

async function writeAtomic(targetPath, content) {
  await fs.mkdir(path.dirname(targetPath), { recursive: true });
  const tempPath = `${targetPath}.${process.pid}.${Date.now()}.tmp`;
  await fs.writeFile(tempPath, content, "utf8");
  await fs.rename(tempPath, targetPath);
}

async function syncAndroidAssets(secret) {
  if (!(await exists(androidDir))) return;

  await fs.mkdir(androidAssetsDir, { recursive: true });
  const tempVaultPath = `${androidVaultPath}.${process.pid}.${Date.now()}.tmp`;
  await fs.copyFile(defaultVaultPath, tempVaultPath);
  await fs.rename(tempVaultPath, androidVaultPath);

  const kotlinKeySource = generateAndroidVaultKeyMaterial(secret);
  await writeAtomic(androidKeyKotlinPath, kotlinKeySource);

  if (await exists(sourceConsolesDir)) {
    await fs.mkdir(androidConsolesDir, { recursive: true });
    const icons = await fs.readdir(sourceConsolesDir, { withFileTypes: true });
    for (const entry of icons) {
      if (!entry.isFile()) continue;
      const src = path.join(sourceConsolesDir, entry.name);
      const dst = path.join(androidConsolesDir, entry.name);
      const srcStat = await fs.stat(src);
      let needsCopy = true;
      try {
        const dstStat = await fs.stat(dst);
        if (dstStat.size === srcStat.size && dstStat.mtimeMs >= srcStat.mtimeMs) {
          needsCopy = false;
        }
      } catch {
        needsCopy = true;
      }
      if (needsCopy) {
        await fs.copyFile(src, dst);
      }
    }
  }
}

async function main() {
  const args = new Set(process.argv.slice(2));
  const reuseIfSourceMissing = args.has("--reuse-if-missing");
  const sourceDir = process.env.VICKYMIAN_CATALOG_SOURCE
    ? path.resolve(process.env.VICKYMIAN_CATALOG_SOURCE)
    : defaultSourceDir;

  const hasSource = await exists(sourceDir);
  if (!hasSource) {
    if (reuseIfSourceMissing && await exists(defaultVaultPath) && await exists(defaultKeyModulePath)) {
      console.log("Carpeta local de catálogos no presente; reutilizando build-data/catalogs.vmb existente.");
      const keyModule = require(defaultKeyModulePath);
      await syncAndroidAssets(keyModule.getVaultSecret());
      return;
    }
    throw new Error(
      `No se encontró la carpeta local de catálogos en "${sourceDir}". `
      + "Coloca los archivos .txt ahí (o define VICKYMIAN_CATALOG_SOURCE) antes de empaquetar."
    );
  }

  const startedAt = Date.now();
  const existingSecret = process.env.VICKYMIAN_CATALOG_KEY || null;
  const { secret, moduleSource } = generateVaultKeyMaterial(existingSecret);

  console.log(`Compilando y cifrando catálogos desde ${sourceDir}...`);
  const stats = await packCatalogVault(sourceDir, defaultVaultPath, secret, {
    brotliQuality: 6,
    onProgress: ({ index, total, consoleId }) => {
      if (index === total || index % 25 === 0) {
        console.log(`  [${index}/${total}] ${consoleId}`);
      }
    }
  });

  if (stats.consoleCount === 0) {
    throw new Error("No se encontró ningún catálogo válido para empaquetar.");
  }

  await writeAtomic(defaultKeyModulePath, moduleSource);
  await syncAndroidAssets(secret);

  const elapsedSeconds = ((Date.now() - startedAt) / 1000).toFixed(2);
  const inputMB = (stats.inputBytes / (1024 * 1024)).toFixed(2);
  const outputMB = (stats.outputBytes / (1024 * 1024)).toFixed(2);
  const ratio = stats.inputBytes > 0 ? ((1 - stats.outputBytes / stats.inputBytes) * 100).toFixed(1) : "0.0";

  console.log(
    `Listo en ${elapsedSeconds} s: ${stats.consoleCount} consolas, `
    + `${stats.groupedCount.toLocaleString("es")} juegos agrupados (${stats.gameCount.toLocaleString("es")} registros).`
  );
  console.log(`Tamaño: ${inputMB} MB → ${outputMB} MB (${ratio}% reducido) en ${defaultVaultPath}`);
  if (stats.errors.length > 0) {
    console.warn(`Advertencias durante el empaquetado (${stats.errors.length}):`);
    for (const err of stats.errors.slice(0, 10)) console.warn(`  - ${err}`);
  }
}

main().catch(error => {
  console.error(`Error al empaquetar catálogos: ${error.message}`);
  process.exitCode = 1;
});

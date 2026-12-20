const fs = require("node:fs/promises");
const path = require("node:path");
const { generateVaultKeyMaterial, packCatalogVault } = require("../src/catalog-vault.cjs");

const rootDir = path.join(__dirname, "..");
const defaultSourceDir = path.join(rootDir, "catalogos");
const buildDataDir = path.join(rootDir, "build-data");
const defaultVaultPath = path.join(buildDataDir, "catalogs.vmb");
const defaultKeyModulePath = path.join(buildDataDir, "vault-key.cjs");

async function exists(filePath) {
  try {
    await fs.access(filePath);
    return true;
  } catch {
    return false;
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

  await fs.mkdir(buildDataDir, { recursive: true });
  const tempKeyPath = `${defaultKeyModulePath}.${process.pid}.${Date.now()}.tmp`;
  await fs.writeFile(tempKeyPath, moduleSource, "utf8");
  await fs.rename(tempKeyPath, defaultKeyModulePath);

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

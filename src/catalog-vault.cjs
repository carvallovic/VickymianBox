const crypto = require("node:crypto");
const fs = require("node:fs/promises");
const path = require("node:path");
const zlib = require("node:zlib");
const { consoleLabel, normalizeConsoleId, parseCatalogFile } = require("./catalog-loader.cjs");
const { groupCatalogGames } = require("./game-groups.cjs");

const VAULT_MAGIC = Buffer.from("VMB1", "ascii");
const VAULT_FOOTER_MAGIC = Buffer.from("1BMV", "ascii");
const VAULT_VERSION = 1;
const VAULT_FLAGS = 1; // Brotli + AES-256-GCM
const HEADER_SIZE = 24; // 4 magic + 2 version + 2 flags + 16 salt
const FOOTER_SIZE = 44; // 8 offset + 4 length + 12 iv + 16 tag + 4 magic
const KEY_BYTES = 32;
const IV_BYTES = 12;
const TAG_BYTES = 16;
const SALT_BYTES = 16;
const HKDF_INFO = Buffer.from("VickymianBox-CatalogVault-v1", "utf8");

function normalizeSecret(secret) {
  if (Buffer.isBuffer(secret) && secret.length === KEY_BYTES) return secret;
  if (typeof secret === "string" && secret.trim()) {
    const trimmed = secret.trim();
    if (/^[0-9a-f]{64}$/i.test(trimmed)) {
      return Buffer.from(trimmed, "hex");
    }
    return crypto.createHash("sha256").update(trimmed, "utf8").digest();
  }
  throw new TypeError("La clave del almacén de catálogos no es válida.");
}

function deriveEncryptionKey(secret, salt) {
  const master = normalizeSecret(secret);
  return Buffer.from(crypto.hkdfSync("sha256", master, salt, HKDF_INFO, KEY_BYTES));
}

function generateVaultKeyMaterial(existingSecret = null) {
  const secret = existingSecret ? normalizeSecret(existingSecret) : crypto.randomBytes(KEY_BYTES);
  const maskA = crypto.randomBytes(KEY_BYTES);
  const maskB = crypto.randomBytes(KEY_BYTES);
  const payload = Buffer.alloc(KEY_BYTES);
  for (let i = 0; i < KEY_BYTES; i += 1) {
    payload[i] = secret[i] ^ maskA[i] ^ maskB[i] ^ ((i * 37 + 19) & 0xff);
  }
  const moduleSource = [
    "// Archivo generado automáticamente al compilar catálogos. No subir a Git.",
    `const a = Buffer.from(${JSON.stringify([...maskA])});`,
    `const b = Buffer.from(${JSON.stringify([...maskB])});`,
    `const c = Buffer.from(${JSON.stringify([...payload])});`,
    "function getVaultSecret() {",
    "  const out = Buffer.alloc(c.length);",
    "  for (let i = 0; i < c.length; i += 1) {",
    "    out[i] = c[i] ^ a[i] ^ b[i] ^ ((i * 37 + 19) & 0xff);",
    "  }",
    "  return out;",
    "}",
    "module.exports = { getVaultSecret };",
    ""
  ].join("\n");
  return { secret, moduleSource };
}

function generateAndroidVaultKeyMaterial(existingSecret) {
  const secret = normalizeSecret(existingSecret);
  const maskA = crypto.randomBytes(KEY_BYTES);
  const maskB = crypto.randomBytes(KEY_BYTES);
  const payload = Buffer.alloc(KEY_BYTES);
  for (let i = 0; i < KEY_BYTES; i += 1) {
    payload[i] = secret[i] ^ maskA[i] ^ maskB[i] ^ ((i * 53 + 29) & 0xff);
  }
  const toKtIntArray = buf => [...buf].join(", ");
  return [
    "package com.vickymianbox.rommanager.data",
    "",
    "// Archivo generado automáticamente al compilar catálogos. No subir a Git.",
    "internal object VaultKeyMaterial {",
    `    private val a = intArrayOf(${toKtIntArray(maskA)})`,
    `    private val b = intArrayOf(${toKtIntArray(maskB)})`,
    `    private val c = intArrayOf(${toKtIntArray(payload)})`,
    "",
    "    fun getVaultSecret(): ByteArray {",
    "        val out = ByteArray(c.size)",
    "        for (i in c.indices) {",
    "            out[i] = (c[i] xor a[i] xor b[i] xor ((i * 53 + 29) and 0xff)).toByte()",
    "        }",
    "        return out",
    "    }",
    "}",
    ""
  ].join("\n");
}

function encryptChunk(key, aadLabel, plainBuffer, brotliQuality = 6) {
  const compressed = zlib.brotliCompressSync(plainBuffer, {
    params: {
      [zlib.constants.BROTLI_PARAM_QUALITY]: brotliQuality,
      [zlib.constants.BROTLI_PARAM_MODE]: zlib.constants.BROTLI_MODE_TEXT
    }
  });
  const iv = crypto.randomBytes(IV_BYTES);
  const cipher = crypto.createCipheriv("aes-256-gcm", key, iv);
  cipher.setAAD(Buffer.from(`VMB1:${aadLabel}`, "utf8"));
  const ciphertext = Buffer.concat([cipher.update(compressed), cipher.final()]);
  const tag = cipher.getAuthTag();
  return { ciphertext, iv, tag };
}

function decryptChunk(key, aadLabel, ciphertext, iv, tag) {
  const decipher = crypto.createDecipheriv("aes-256-gcm", key, iv);
  decipher.setAAD(Buffer.from(`VMB1:${aadLabel}`, "utf8"));
  decipher.setAuthTag(tag);
  const compressed = Buffer.concat([decipher.update(ciphertext), decipher.final()]);
  return zlib.brotliDecompressSync(compressed);
}

async function packCatalogVault(sourceDirectory, outputPath, secret, { brotliQuality = 6, onProgress } = {}) {
  const entries = await fs.readdir(sourceDirectory, { withFileTypes: true });
  const catalogFiles = entries
    .filter(entry => entry.isFile() && path.extname(entry.name).toLowerCase() === ".txt")
    .map(entry => entry.name)
    .sort((a, b) => a.localeCompare(b, "es"));

  const salt = crypto.randomBytes(SALT_BYTES);
  const key = deriveEncryptionKey(secret, salt);

  await fs.mkdir(path.dirname(outputPath), { recursive: true });
  const tempPath = `${outputPath}.${process.pid}.${Date.now()}.tmp`;
  const fh = await fs.open(tempPath, "w");

  const indexConsoles = [];
  const errors = [];
  let totalGames = 0;
  let totalGroups = 0;
  let inputBytes = 0;
  let cursor = 0;

  try {
    const header = Buffer.alloc(HEADER_SIZE);
    VAULT_MAGIC.copy(header, 0);
    header.writeUInt16BE(VAULT_VERSION, 4);
    header.writeUInt16BE(VAULT_FLAGS, 6);
    salt.copy(header, 8);
    await fh.write(header, 0, header.length, cursor);
    cursor += header.length;

    for (let i = 0; i < catalogFiles.length; i += 1) {
      const filename = catalogFiles[i];
      const consoleId = normalizeConsoleId(filename);
      if (!consoleId) {
        errors.push(`${filename}: nombre de consola no válido.`);
        continue;
      }

      const filePath = path.join(sourceDirectory, filename);
      const stat = await fs.stat(filePath);
      inputBytes += stat.size;

      const parsed = await parseCatalogFile(filePath, consoleId, filename);
      errors.push(...parsed.errors);
      if (parsed.validCount === 0) continue;

      const grouped = groupCatalogGames(parsed.games).map(group => group.map(game => game.id));
      const payload = Buffer.from(JSON.stringify({
        games: parsed.games,
        gameGroups: grouped
      }), "utf8");
      const { ciphertext, iv, tag } = encryptChunk(key, consoleId, payload, brotliQuality);

      const offset = cursor;
      await fh.write(ciphertext, 0, ciphertext.length, cursor);
      cursor += ciphertext.length;

      indexConsoles.push({
        id: consoleId,
        name: consoleLabel(consoleId),
        count: grouped.length,
        rawCount: parsed.validCount,
        offset,
        length: ciphertext.length,
        iv: iv.toString("base64"),
        tag: tag.toString("base64")
      });
      totalGames += parsed.validCount;
      totalGroups += grouped.length;

      if (typeof onProgress === "function") {
        onProgress({ index: i + 1, total: catalogFiles.length, consoleId, count: grouped.length });
      }
    }

    const indexPayload = Buffer.from(JSON.stringify({
      version: VAULT_VERSION,
      createdAt: new Date().toISOString(),
      consoles: indexConsoles
    }), "utf8");
    const encryptedIndex = encryptChunk(key, "index", indexPayload, brotliQuality);

    const indexOffset = cursor;
    await fh.write(encryptedIndex.ciphertext, 0, encryptedIndex.ciphertext.length, cursor);
    cursor += encryptedIndex.ciphertext.length;

    const footer = Buffer.alloc(FOOTER_SIZE);
    footer.writeBigUInt64BE(BigInt(indexOffset), 0);
    footer.writeUInt32BE(encryptedIndex.ciphertext.length, 8);
    encryptedIndex.iv.copy(footer, 12);
    encryptedIndex.tag.copy(footer, 24);
    VAULT_FOOTER_MAGIC.copy(footer, 40);
    await fh.write(footer, 0, footer.length, cursor);
    cursor += footer.length;

    await fh.sync();
    await fh.close();
    await fs.rename(tempPath, outputPath);
  } catch (error) {
    try {
      await fh.close();
    } catch {
      // ignore close errors
    }
    await fs.rm(tempPath, { force: true }).catch(() => {});
    throw error;
  }

  return {
    consoleCount: indexConsoles.length,
    gameCount: totalGames,
    groupedCount: totalGroups,
    inputBytes,
    outputBytes: cursor,
    errors
  };
}

async function readExact(fh, length, position) {
  const buffer = Buffer.allocUnsafe(length);
  let totalRead = 0;
  while (totalRead < length) {
    const { bytesRead } = await fh.read(buffer, totalRead, length - totalRead, position + totalRead);
    if (bytesRead <= 0) {
      throw new Error("El archivo de catálogos está incompleto o dañado.");
    }
    totalRead += bytesRead;
  }
  return buffer;
}

class CatalogVaultReader {
  constructor(vaultPath, secret) {
    this.vaultPath = vaultPath;
    this.secret = normalizeSecret(secret);
    this.derivedKey = null;
    this.indexEntries = null;
    this.indexById = null;
  }

  invalidate() {
    this.derivedKey = null;
    this.indexEntries = null;
    this.indexById = null;
  }

  async readIndex({ force = false } = {}) {
    if (this.indexEntries && !force) {
      return {
        consoles: this.indexEntries.map(({ id, name, count, rawCount }) => ({ id, name, count, rawCount })),
        errors: []
      };
    }

    const fh = await fs.open(this.vaultPath, "r");
    try {
      const stat = await fh.stat();
      if (stat.size < HEADER_SIZE + FOOTER_SIZE) {
        throw new Error("El archivo de catálogos no es válido.");
      }

      const header = await readExact(fh, HEADER_SIZE, 0);
      if (!header.subarray(0, 4).equals(VAULT_MAGIC)) {
        throw new Error("El formato del almacén de catálogos no es compatible.");
      }
      const version = header.readUInt16BE(4);
      if (version !== VAULT_VERSION) {
        throw new Error(`La versión del almacén de catálogos (${version}) no es compatible.`);
      }
      const salt = header.subarray(8, 24);
      const key = deriveEncryptionKey(this.secret, salt);

      const footer = await readExact(fh, FOOTER_SIZE, stat.size - FOOTER_SIZE);
      if (!footer.subarray(40, 44).equals(VAULT_FOOTER_MAGIC)) {
        throw new Error("La firma final del almacén de catálogos no es válida.");
      }
      const indexOffset = Number(footer.readBigUInt64BE(0));
      const indexLength = footer.readUInt32BE(8);
      const indexIv = footer.subarray(12, 24);
      const indexTag = footer.subarray(24, 40);

      if (!Number.isSafeInteger(indexOffset) || indexOffset < HEADER_SIZE || indexOffset + indexLength > stat.size - FOOTER_SIZE) {
        throw new Error("El índice del almacén de catálogos está fuera de rango.");
      }

      const encryptedIndex = await readExact(fh, indexLength, indexOffset);
      let indexData;
      try {
        const plain = decryptChunk(key, "index", encryptedIndex, indexIv, indexTag);
        indexData = JSON.parse(plain.toString("utf8"));
      } catch {
        throw new Error("No se pudo descifrar el índice de catálogos.");
      }

      if (!Array.isArray(indexData.consoles)) {
        throw new Error("El índice de catálogos está dañado.");
      }

      this.derivedKey = key;
      this.indexEntries = indexData.consoles;
      this.indexById = new Map(indexData.consoles.map(entry => [entry.id, entry]));

      return {
        consoles: this.indexEntries.map(({ id, name, count, rawCount }) => ({ id, name, count, rawCount })),
        errors: []
      };
    } finally {
      await fh.close();
    }
  }

  async loadConsole(consoleId) {
    const normalizedId = String(consoleId || "").toLowerCase().replace(/[^a-z0-9_-]/g, "");
    if (!normalizedId) {
      throw new TypeError("El identificador de consola no es válido.");
    }
    if (!this.indexById || !this.derivedKey) {
      await this.readIndex();
    }
    const entry = this.indexById.get(normalizedId);
    if (!entry) {
      throw new Error(`No se encontró el catálogo de la consola "${normalizedId}".`);
    }

    const fh = await fs.open(this.vaultPath, "r");
    try {
      const ciphertext = await readExact(fh, entry.length, entry.offset);
      const iv = Buffer.from(entry.iv, "base64");
      const tag = Buffer.from(entry.tag, "base64");
      let parsed;
      try {
        const plain = decryptChunk(this.derivedKey, entry.id, ciphertext, iv, tag);
        parsed = JSON.parse(plain.toString("utf8"));
      } catch {
        throw new Error(`No se pudo descifrar el catálogo de ${entry.name}.`);
      }

      return {
        console: { id: entry.id, name: entry.name, count: entry.count, rawCount: entry.rawCount },
        games: Array.isArray(parsed.games) ? parsed.games : [],
        gameGroups: Array.isArray(parsed.gameGroups) ? parsed.gameGroups : [],
        errors: []
      };
    } finally {
      await fh.close();
    }
  }
}

module.exports = {
  CatalogVaultReader,
  VAULT_MAGIC,
  VAULT_VERSION,
  generateAndroidVaultKeyMaterial,
  generateVaultKeyMaterial,
  packCatalogVault
};

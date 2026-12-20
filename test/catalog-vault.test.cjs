const assert = require("node:assert/strict");
const fs = require("node:fs/promises");
const os = require("node:os");
const path = require("node:path");
const test = require("node:test");
const vm = require("node:vm");
const {
  CatalogVaultReader,
  generateVaultKeyMaterial,
  packCatalogVault
} = require("../src/catalog-vault.cjs");

test("generates obfuscated key material that reconstructs the original 32-byte secret", () => {
  const { secret, moduleSource } = generateVaultKeyMaterial();
  assert.equal(secret.length, 32);
  assert.ok(!moduleSource.includes(secret.toString("hex")));
  assert.ok(!moduleSource.includes(secret.toString("base64")));

  const sandbox = { Buffer, module: { exports: {} } };
  vm.runInNewContext(moduleSource, sandbox);
  const reconstructed = sandbox.module.exports.getVaultSecret();
  assert.deepEqual(reconstructed, secret);
});

test("packs catalogs into an encrypted compressed vault with precomputed groups and random-access reads", async t => {
  const tempDir = await fs.mkdtemp(path.join(os.tmpdir(), "vickymianbox-vault-"));
  t.after(() => fs.rm(tempDir, { recursive: true, force: true }));

  const sourceDir = path.join(tempDir, "catalogos");
  const vaultPath = path.join(tempDir, "catalogs.vmb");
  await fs.mkdir(sourceDir, { recursive: true });

  await fs.writeFile(path.join(sourceDir, "wii.txt"), [
    JSON.stringify({ n: "Castlevania Judgment", p: "Castlevania Judgment (USA).rvz", region: "us", idioma: "en" }),
    JSON.stringify({ n: "Castlevania Judgement", p: "Castlevania Judgement (Europe).rvz", region: "eu", idioma: "es,en" }),
    JSON.stringify({ n: "Super Mario Galaxy", p: "Super Mario Galaxy (USA).rvz", region: "us", idioma: "en" })
  ].join("\n"), "utf8");

  await fs.writeFile(path.join(sourceDir, "snes.txt"), [
    JSON.stringify({ n: "Chrono Trigger", p: "Chrono Trigger (USA).zip", region: "us", urls: [{ u: "https://archive.org/download/test/ct.zip" }] })
  ].join("\n"), "utf8");

  const { secret } = generateVaultKeyMaterial();
  const stats = await packCatalogVault(sourceDir, vaultPath, secret);

  assert.equal(stats.consoleCount, 2);
  assert.equal(stats.gameCount, 4);
  assert.equal(stats.groupedCount, 3);
  assert.deepEqual(stats.errors, []);

  // Verify the encrypted file does not expose plaintext game titles or URLs
  const rawVault = await fs.readFile(vaultPath);
  assert.equal(rawVault.includes(Buffer.from("Castlevania Judgment")), false);
  assert.equal(rawVault.includes(Buffer.from("Chrono Trigger")), false);
  assert.equal(rawVault.includes(Buffer.from("https://archive.org/download/test/ct.zip")), false);

  const reader = new CatalogVaultReader(vaultPath, secret);
  const index = await reader.readIndex();
  assert.deepEqual(index.consoles, [
    { id: "snes", name: "Super Nintendo", count: 1, rawCount: 1 },
    { id: "wii", name: "Wii", count: 2, rawCount: 3 }
  ]);

  const wii = await reader.loadConsole("wii");
  assert.equal(wii.console.id, "wii");
  assert.equal(wii.games.length, 3);
  assert.equal(wii.gameGroups.length, 2);
  assert.equal(wii.gameGroups[0].length, 2);

  const snes = await reader.loadConsole("snes");
  assert.equal(snes.games.length, 1);
  assert.equal(snes.games[0].url, "https://archive.org/download/test/ct.zip");
});

test("rejects wrong keys and tampered encrypted vault files", async t => {
  const tempDir = await fs.mkdtemp(path.join(os.tmpdir(), "vickymianbox-vault-tamper-"));
  t.after(() => fs.rm(tempDir, { recursive: true, force: true }));

  const sourceDir = path.join(tempDir, "catalogos");
  const vaultPath = path.join(tempDir, "catalogs.vmb");
  await fs.mkdir(sourceDir, { recursive: true });
  await fs.writeFile(path.join(sourceDir, "nes.txt"), JSON.stringify({ n: "Metroid" }), "utf8");

  const { secret } = generateVaultKeyMaterial();
  const { secret: wrongSecret } = generateVaultKeyMaterial();
  await packCatalogVault(sourceDir, vaultPath, secret);

  const wrongReader = new CatalogVaultReader(vaultPath, wrongSecret);
  await assert.rejects(() => wrongReader.readIndex(), /No se pudo descifrar el índice/);

  // Flip a byte inside the first console chunk right after the 24-byte header
  const bytes = await fs.readFile(vaultPath);
  bytes[26] ^= 0xff;
  await fs.writeFile(vaultPath, bytes);

  const tamperedReader = new CatalogVaultReader(vaultPath, secret);
  await tamperedReader.readIndex();
  await assert.rejects(() => tamperedReader.loadConsole("nes"), /No se pudo descifrar el catálogo/);
});

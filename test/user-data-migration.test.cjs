const assert = require("node:assert/strict");
const fs = require("node:fs/promises");
const os = require("node:os");
const path = require("node:path");
const test = require("node:test");
const { getUserDataDirectory, migrateArtworkDirectory } = require("../src/user-data-migration.cjs");

test("reuses the legacy Electron profile when its encryption state exists", async t => {
  const directory = await fs.mkdtemp(path.join(os.tmpdir(), "vickymianbox-migration-"));
  t.after(() => fs.rm(directory, { recursive: true, force: true }));
  const legacyDirectory = path.join(directory, "pixel-vault-snes");
  const brandedDirectory = path.join(directory, "VickymianBox ROM Manager");
  await fs.mkdir(legacyDirectory, { recursive: true });
  await fs.mkdir(brandedDirectory, { recursive: true });
  await fs.writeFile(path.join(legacyDirectory, "Local State"), "{}");

  assert.equal(getUserDataDirectory(directory), legacyDirectory);
});

test("uses the branded profile for fresh installs and merges only missing artwork", async t => {
  const directory = await fs.mkdtemp(path.join(os.tmpdir(), "vickymianbox-migration-"));
  t.after(() => fs.rm(directory, { recursive: true, force: true }));
  const legacyDirectory = path.join(directory, "pixel-vault-snes");
  const brandedDirectory = path.join(directory, "VickymianBox ROM Manager");
  const destinationDirectory = path.join(brandedDirectory, "artwork");
  await fs.mkdir(path.join(legacyDirectory, "artwork", "covers"), { recursive: true });
  await fs.mkdir(path.join(destinationDirectory, "covers"), { recursive: true });
  await fs.writeFile(path.join(legacyDirectory, "artwork", "covers", "old.png"), "old cover");
  await fs.writeFile(path.join(destinationDirectory, "covers", "old.png"), "newer cover");
  await fs.writeFile(path.join(destinationDirectory, "covers", "new.png"), "new cover");

  assert.equal(getUserDataDirectory(directory), brandedDirectory);
  const migrated = await migrateArtworkDirectory(brandedDirectory, legacyDirectory);

  assert.deepEqual(migrated, [
    path.join(legacyDirectory, "artwork", "covers", "new.png")
  ]);
  assert.equal(await fs.readFile(path.join(legacyDirectory, "artwork", "covers", "old.png"), "utf8"), "old cover");
  assert.equal(await fs.readFile(path.join(legacyDirectory, "artwork", "covers", "new.png"), "utf8"), "new cover");
});

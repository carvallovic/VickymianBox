const assert = require("node:assert/strict");
const fs = require("node:fs/promises");
const os = require("node:os");
const path = require("node:path");
const test = require("node:test");
const { listCatalogConsoles, loadCatalogDirectory, loadConsoleCatalog } = require("../src/catalog-loader.cjs");

const projectCatalogDirectory = path.join(__dirname, "..", "catalogos");

test("lists and lazily loads consoles when local catalogos directory is present", async t => {
  try {
    await fs.access(projectCatalogDirectory);
  } catch {
    t.skip("La carpeta local catalogos/ no está presente en este entorno.");
    return;
  }

  const index = await listCatalogConsoles(projectCatalogDirectory);
  assert.ok(index.consoles.length > 1);
  assert.ok(index.consoles.some(consoleItem => consoleItem.id === "snes"));
  assert.deepEqual(index.errors, []);

  const snes = await loadConsoleCatalog(projectCatalogDirectory, "snes");
  assert.equal(snes.console.id, "snes");
  assert.ok(snes.games.length > 0);
  assert.deepEqual(snes.errors, []);
});

test("lists consoles quickly and loads a single console catalog on demand", async t => {
  const directory = await fs.mkdtemp(path.join(os.tmpdir(), "vickymianbox-lazy-catalog-"));
  t.after(() => fs.rm(directory, { recursive: true, force: true }));

  await fs.writeFile(path.join(directory, "snes.txt"), `${JSON.stringify({ n: "Super Mario World" })}\n${JSON.stringify({ n: "Chrono Trigger" })}\n`, "utf8");
  await fs.writeFile(path.join(directory, "nes.txt"), `${JSON.stringify({ n: "Super Mario Bros." })}\n`, "utf8");

  const listed = await listCatalogConsoles(directory);
  assert.deepEqual(listed.consoles.map(item => ({ id: item.id, count: item.count })), [
    { id: "nes", count: 1 },
    { id: "snes", count: 2 }
  ]);
  assert.deepEqual(listed.errors, []);

  const snes = await loadConsoleCatalog(directory, "snes");
  assert.equal(snes.console.id, "snes");
  assert.equal(snes.games.length, 2);
  assert.deepEqual(snes.games.map(game => game.name), ["Super Mario World", "Chrono Trigger"]);
});

test("loads an independent catalog and reports malformed JSONL lines", async t => {
  const directory = await fs.mkdtemp(path.join(os.tmpdir(), "vickymianbox-catalog-"));
  t.after(() => fs.rm(directory, { recursive: true, force: true }));

  const entry = {
    p: "Traducidas/3 Ninjas Kick Back (U) [T+Spa1.0v_Wave].zip",
    n: "sample",
    ext: ".zip",
    urls: [{ u: "https://cdn.example.net/sample.zip" }],
    desc: "Juego de prueba",
    jugadores: "1",
    genero: "Acción / Arcade",
    desarrollador: "Estudio",
    editor: "Independiente",
    region: "us",
    idioma: "es",
    anio: "2025"
  };
  await fs.writeFile(path.join(directory, "nes.txt"), `${JSON.stringify(entry)}\n${JSON.stringify({ n: "minimal" })}\n${JSON.stringify({ ...entry, n: "invalid-year", anio: "no disponible" })}\n{mal formado}\n${JSON.stringify({ ...entry, n: "unsupported-protocol", urls: [{ u: "ftp://example.com/game.zip" }] })}\n`, "utf8");

  const result = await loadCatalogDirectory(directory);

  assert.deepEqual(result.consoles, [{ id: "nes", name: "Nintendo Entertainment System", count: 4 }]);
  assert.equal(result.games.length, 4);
  assert.equal(result.games.find(game => game.consoleId === "nes").consoleShortName, "NES");
  assert.equal(result.games.find(game => game.consoleId === "nes").url, "https://cdn.example.net/sample.zip");
  assert.equal(result.games.find(game => game.consoleId === "nes").category, "Traducidas");
  const minimalGame = result.games.find(game => game.name === "minimal");
  assert.equal(minimalGame.file, "");
  assert.equal(minimalGame.category, "");
  assert.equal(minimalGame.url, "");
  assert.equal(minimalGame.year, "");
  assert.equal(minimalGame.genre, "");
  assert.equal(minimalGame.description, "");
  assert.equal(minimalGame.developer, "");
  assert.equal(result.games.find(game => game.name === "invalid-year").year, "");
  assert.equal(result.games.find(game => game.name === "unsupported-protocol").url, "");
  assert.match(result.errors[0], /^nes\.txt:4:/);
});

test("translates catalog region codes for the version chooser", async t => {
  const directory = await fs.mkdtemp(path.join(os.tmpdir(), "vickymianbox-region-"));
  t.after(() => fs.rm(directory, { recursive: true, force: true }));
  const records = [
    { n: "Game Korea", region: "kr" },
    { n: "Game China", region: "cn" },
    { n: "Game Russia", region: "ru" }
  ];
  await fs.writeFile(path.join(directory, "3ds.txt"), records.map(record => JSON.stringify(record)).join("\n"), "utf8");

  const result = await loadCatalogDirectory(directory);

  assert.deepEqual(result.games.map(game => game.region), ["Corea", "China", "Rusia"]);
});

test("translates all comma-separated language codes", async t => {
  const directory = await fs.mkdtemp(path.join(os.tmpdir(), "vickymianbox-languages-"));
  t.after(() => fs.rm(directory, { recursive: true, force: true }));
  await fs.writeFile(path.join(directory, "gamecube.txt"), JSON.stringify({
    n: "Metal Gear Solid : The Twin Snakes",
    idioma: "de,en,es,fr,it"
  }), "utf8");

  const result = await loadCatalogDirectory(directory);

  assert.equal(result.games[0].language, "Alemán, Inglés, Español, Francés, Italiano");
  assert.deepEqual(result.games[0].languages, ["Alemán", "Inglés", "Español", "Francés", "Italiano"]);
});


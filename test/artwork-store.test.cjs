const assert = require("node:assert/strict");
const fs = require("node:fs/promises");
const os = require("node:os");
const path = require("node:path");
const test = require("node:test");
const {
  ArtworkStore,
  findLibretroModule,
  gameArtworkKey,
  parseLibretroModules,
  pickScreenScraperBoxArt
} = require("../src/artwork-store.cjs");

const game = {
  id: "snes:1",
  consoleId: "snes",
  name: "Example Homebrew",
  file: "Juegos/example.zip"
};
const jpeg = Buffer.from([0xff, 0xd8, 0xff, 0x01, 0x02]);
const apiPayload = {
  remaining_monthly_allowance: 247,
  data: {
    games: [{ id: 53, game_title: "Example Homebrew", platform: 18, release_date: "2024-01-01" }]
  },
  include: {
    boxart: {
      base_url: { medium: "https://cdn.thegamesdb.net/images/medium/" },
      data: { "53": [{ side: "front", type: "boxart", filename: "boxart/front/53.jpg" }] }
    },
    platform: { data: { "18": { name: "Super Nintendo" } } }
  }
};

function createFetch() {
  const calls = [];
  const fetchImpl = async input => {
    const url = new URL(input);
    calls.push(url.href);
    if (url.hostname === "api.thegamesdb.net") {
      return new Response(JSON.stringify(apiPayload), {
        headers: { "content-type": "application/json" }
      });
    }
    return new Response(jpeg, {
      headers: { "content-type": "image/jpeg", "content-length": String(jpeg.length) }
    });
  };
  return { calls, fetchImpl };
}

test("persists search results and reuses them after restarting the store", async t => {
  const directory = await fs.mkdtemp(path.join(os.tmpdir(), "vickymianbox-artwork-"));
  t.after(() => fs.rm(directory, { recursive: true, force: true }));
  const { calls, fetchImpl } = createFetch();
  const firstStore = new ArtworkStore(directory, fetchImpl);
  await firstStore.initialize();

  const first = await firstStore.search(game, game.name, "test-api-key");
  assert.equal(first.cached, false);
  assert.equal(first.results[0].platform, "Super Nintendo");
  assert.equal(first.remainingAllowance, 247);
  assert.equal(calls.length, 1);
  assert.equal(new URL(first.results[0].imageUrl).hostname, "preview");
  const sameTitleInAnotherCatalogRow = { ...game, id: "snes:2", file: "Traducciones/example.zip" };
  assert.equal((await firstStore.search(sameTitleInAnotherCatalogRow, game.name, "test-api-key")).cached, true);
  assert.equal(calls.length, 1);

  const restartedStore = new ArtworkStore(directory, fetchImpl);
  await restartedStore.initialize();
  const reused = await restartedStore.search(game, game.name, "");
  assert.equal(reused.cached, true);
  assert.equal(reused.results[0].id, "53");
  assert.equal(calls.length, 1);
});

test("downloads a selected cover to local storage and restores it after restart", async t => {
  const directory = await fs.mkdtemp(path.join(os.tmpdir(), "vickymianbox-artwork-"));
  t.after(() => fs.rm(directory, { recursive: true, force: true }));
  const { calls, fetchImpl } = createFetch();
  const store = new ArtworkStore(directory, fetchImpl, { cloudflareCoversBaseUrl: "" });
  await store.initialize();
  const search = await store.search(game, game.name, "test-api-key");
  const previewUrl = new URL(search.results[0].imageUrl);
  const [provider, searchKey, resultId] = previewUrl.pathname.split("/").filter(Boolean);
  const preview = await store.readPreview(provider, searchKey, resultId);
  assert.equal(preview.contentType, "image/jpeg");
  assert.deepEqual(preview.bytes, jpeg);

  const coverUrl = await store.saveCover(game, game.name, "53");
  assert.match(coverUrl, /^vickymianbox-cover:\/\/[a-f0-9]{64}\?/);
  assert.equal(calls.length, 2);

  const restartedStore = new ArtworkStore(directory, fetchImpl);
  await restartedStore.initialize();
  assert.equal(restartedStore.coverUrl(game), coverUrl);
  const cover = await restartedStore.readCover(gameArtworkKey(game));
  assert.equal(cover.contentType, "image/jpeg");
  assert.deepEqual(cover.bytes, jpeg);
  const cachedPreview = await restartedStore.readPreview(provider, searchKey, resultId);
  assert.deepEqual(cachedPreview.bytes, jpeg);
  assert.equal(calls.length, 2);
});

test("caches searches with no matching box art", async t => {
  const directory = await fs.mkdtemp(path.join(os.tmpdir(), "vickymianbox-artwork-"));
  t.after(() => fs.rm(directory, { recursive: true, force: true }));
  let calls = 0;
  const fetchImpl = async () => {
    calls += 1;
    return new Response(JSON.stringify({ data: { games: [] }, include: { boxart: { data: {} } } }), {
      headers: { "content-type": "application/json" }
    });
  };
  const store = new ArtworkStore(directory, fetchImpl, { cloudflareCoversBaseUrl: "" });
  await store.initialize();

  assert.equal((await store.search(game, game.name, "test-api-key")).results.length, 0);
  assert.equal((await store.search(game, game.name, "test-api-key")).cached, true);
  assert.equal(calls, 1);
});

test("finds Libretro box art, caches the system index and saves the selected image locally", async t => {
  const directory = await fs.mkdtemp(path.join(os.tmpdir(), "vickymianbox-artwork-"));
  t.after(() => fs.rm(directory, { recursive: true, force: true }));
  const calls = [];
  const png = Buffer.from([137, 80, 78, 71, 13, 10, 26, 10, 0x01]);
  const modulesFile = [
    '[submodule "Nintendo - Super Nintendo Entertainment System"]',
    " path = Nintendo - Super Nintendo Entertainment System",
    " url = https://github.com/libretro-thumbnails/Nintendo_-_Super_Nintendo_Entertainment_System.git",
    " branch = master"
  ].join("\n");
  let failModulesOnce = true;
  const fetchImpl = async input => {
    const url = new URL(input);
    calls.push(url.href);
    if (url.hostname === "api.github.com" && url.pathname.endsWith("/contents/.gitmodules")) {
      if (failModulesOnce) {
        failModulesOnce = false;
        throw new TypeError("fetch failed");
      }
      return new Response(JSON.stringify({
        encoding: "base64",
        content: Buffer.from(modulesFile).toString("base64")
      }), { headers: { "content-type": "application/json" } });
    }
    if (url.hostname === "api.github.com") {
      return new Response(JSON.stringify({
        tree: [
          { type: "blob", path: "Named_Boxarts/Example Homebrew.png" },
          { type: "blob", path: "Named_Boxarts/Example Homebrew (USA).png" },
          { type: "blob", path: "Named_Boxarts/Unrelated Game.png" }
        ]
      }), { headers: { "content-type": "application/json" } });
    }
    return new Response(png, { headers: { "content-type": "image/png", "content-length": String(png.length) } });
  };
  const store = new ArtworkStore(directory, fetchImpl, { cloudflareCoversBaseUrl: "" });
  await store.initialize();

  const firstSearch = await store.searchLibretro(game, game.name);
  assert.equal(firstSearch.cached, false);
  assert.equal(firstSearch.results.length, 2);
  assert.equal(firstSearch.results[0].title, "Example Homebrew (USA)");
  assert.equal(calls.filter(url => url.includes("/contents/.gitmodules")).length, 2);
  assert.ok(calls.some(url => url.includes("api.github.com/repos/libretro-thumbnails/Nintendo_-_Super_Nintendo_Entertainment_System/git/trees/master")));
  const previewUrl = new URL(firstSearch.results[0].imageUrl);
  const [provider, searchKey, resultId] = previewUrl.pathname.split("/").filter(Boolean);
  const preview = await store.readPreview(provider, searchKey, resultId);
  assert.equal(preview.contentType, "image/png");
  assert.deepEqual(preview.bytes, png);
  assert.ok(calls.some(url => url.includes("raw.githubusercontent.com/libretro-thumbnails/Nintendo_-_Super_Nintendo_Entertainment_System/master/Named_Boxarts/")));

  const coverUrl = await store.saveCover(game, game.name, resultId, "libretro");
  assert.match(coverUrl, /^vickymianbox-cover:\/\/[a-f0-9]{64}\?/);
  const callCount = calls.length;
  const restartedStore = new ArtworkStore(directory, fetchImpl);
  await restartedStore.initialize();
  const reused = await restartedStore.searchLibretro(game, game.name);
  assert.equal(reused.cached, true);
  assert.equal(calls.length, callCount);
  assert.equal(restartedStore.coverUrl(game), coverUrl);
  assert.deepEqual((await restartedStore.readCover(gameArtworkKey(game))).bytes, png);
  assert.equal(parseLibretroModules(modulesFile)[0].repo, "Nintendo_-_Super_Nintendo_Entertainment_System");
});

test("chooses the exact console module instead of a similarly named system", () => {
  const modules = [
    { path: "Nintendo - Nintendo 3DS DLC", repo: "Nintendo_-_Nintendo_3DS_DLC", branch: "master" },
    { path: "Nintendo - Nintendo 3DS", repo: "Nintendo_-_Nintendo_3DS", branch: "master" }
  ];
  const system = findLibretroModule({
    consoleId: "3ds",
    consoleName: "Nintendo 3DS",
    consoleShortName: "3DS"
  }, modules);
  assert.equal(system.repo, "Nintendo_-_Nintendo_3DS");
});

test("loads visible-game covers locally, prefers USA art, and accepts valid PNGs with generic MIME types", async t => {
  const directory = await fs.mkdtemp(path.join(os.tmpdir(), "vickymianbox-artwork-"));
  t.after(() => fs.rm(directory, { recursive: true, force: true }));
  const png = Buffer.from([137, 80, 78, 71, 13, 10, 26, 10, 0x01]);
  const modulesFile = [
    '[submodule "Nintendo - Super Nintendo Entertainment System"]',
    " path = Nintendo - Super Nintendo Entertainment System",
    " url = https://github.com/libretro-thumbnails/Nintendo_-_Super_Nintendo_Entertainment_System.git",
    " branch = master"
  ].join("\n");
  const calls = [];
  const fetchImpl = async input => {
    const url = new URL(input);
    calls.push(url.href);
    if (url.hostname === "api.github.com" && url.pathname.endsWith("/contents/.gitmodules")) {
      return new Response(JSON.stringify({
        encoding: "base64",
        content: Buffer.from(modulesFile).toString("base64")
      }), { headers: { "content-type": "application/json" } });
    }
    if (url.hostname === "api.github.com") {
      return new Response(JSON.stringify({
        tree: [
          { type: "blob", path: "Named_Boxarts/Example Homebrew (Europe).png" },
          { type: "blob", path: "Named_Boxarts/Example Homebrew (USA).png" },
          { type: "blob", path: "Named_Boxarts/Another Homebrew (USA).png" }
        ]
      }), { headers: { "content-type": "application/json" } });
    }
    return new Response(png, { headers: { "content-type": "application/octet-stream", "content-length": String(png.length) } });
  };
  const secondGame = { ...game, id: "snes:2", name: "Another Homebrew", file: "Juegos/another.zip" };
  const store = new ArtworkStore(directory, fetchImpl, { cloudflareCoversBaseUrl: "" });
  await store.initialize();

  const [firstCover, secondCover] = await Promise.all([
    store.loadLibretroCover(game),
    store.loadLibretroCover(secondGame)
  ]);
  assert.match(firstCover, /^vickymianbox-cover:\/\/[a-f0-9]{64}\?/);
  assert.match(secondCover, /^vickymianbox-cover:\/\/[a-f0-9]{64}\?/);
  assert.equal(store.state.covers[gameArtworkKey(game)].sourceTitle, "Example Homebrew (USA)");
  assert.equal(calls.filter(url => url.includes("/git/trees/")).length, 1);
  assert.equal(calls.filter(url => url.includes("raw.githubusercontent.com")).length, 2);

  const restartedStore = new ArtworkStore(directory, fetchImpl);
  await restartedStore.initialize();
  assert.equal(await restartedStore.loadLibretroCover(game), firstCover);
  assert.equal(calls.filter(url => url.includes("raw.githubusercontent.com")).length, 2);
});

test("auto cover chain tries Libretro first, falls back to ScreenScraper, and leaves unmatched games without a cover", async t => {
  const directory = await fs.mkdtemp(path.join(os.tmpdir(), "vickymianbox-artwork-"));
  t.after(() => fs.rm(directory, { recursive: true, force: true }));
  const png = Buffer.from([137, 80, 78, 71, 13, 10, 26, 10, 0x02]);
  const modulesFile = [
    '[submodule "Nintendo - Super Nintendo Entertainment System"]',
    " path = Nintendo - Super Nintendo Entertainment System",
    " url = https://github.com/libretro-thumbnails/Nintendo_-_Super_Nintendo_Entertainment_System.git",
    " branch = master"
  ].join("\n");
  const screenScraperCredentials = {
    devId: "dev-user",
    devPassword: "dev-password",
    username: "player",
    password: "secret"
  };
  const calls = [];
  const fetchImpl = async input => {
    const url = new URL(input);
    calls.push(url.href);
    if (url.hostname === "api.github.com" && url.pathname.endsWith("/contents/.gitmodules")) {
      return new Response(JSON.stringify({
        encoding: "base64",
        content: Buffer.from(modulesFile).toString("base64")
      }), { headers: { "content-type": "application/json" } });
    }
    if (url.hostname === "api.github.com") {
      return new Response(JSON.stringify({
        tree: [{ type: "blob", path: "Named_Boxarts/Libretro Hit (USA).png" }]
      }), { headers: { "content-type": "application/json" } });
    }
    if (url.hostname === "raw.githubusercontent.com") {
      return new Response(png, { headers: { "content-type": "image/png", "content-length": String(png.length) } });
    }
    if (url.hostname === "api.screenscraper.fr" && url.pathname.endsWith("/jeuInfos.php")) {
      const romName = url.searchParams.get("romnom");
      if (romName === "screenscraper-hit.zip") {
        return new Response(JSON.stringify({
          response: {
            jeu: {
              id: "9001",
              noms: [{ region: "us", text: "ScreenScraper Hit" }],
              systeme: { text: "Super Nintendo" },
              medias: [
                { type: "box-3D", region: "us", url: "https://medias.screenscraper.fr/box3d.png" },
                { type: "box-2D", region: "jp", url: "https://medias.screenscraper.fr/box2d-jp.png" },
                { type: "box-2D", region: "us", url: "https://www.screenscraper.fr/image.php?jeuid=9001&media=box-2D" }
              ]
            }
          }
        }), { headers: { "content-type": "application/json" } });
      }
      return new Response("Erreur : Jeu non trouvé", { status: 404 });
    }
    if (url.hostname === "api.screenscraper.fr" && url.pathname.endsWith("/jeuRecherche.php")) {
      if (url.searchParams.get("recherche") === "Search Fallback Game") {
        return new Response(JSON.stringify({
          response: {
            jeux: [{
              id: "9002",
              noms: [{ region: "wor", text: "Search Fallback Game" }],
              systeme: { text: "Super Nintendo" },
              medias: [{ type: "box-2D", region: "wor", url: "https://neoclone.screenscraper.fr/box2d-9002.jpg" }]
            }]
          }
        }), { headers: { "content-type": "application/json" } });
      }
      return new Response(JSON.stringify({ response: { jeux: [] } }), { headers: { "content-type": "application/json" } });
    }
    if (url.hostname === "www.screenscraper.fr" && url.pathname === "/image.php") {
      return new Response(null, {
        status: 302,
        headers: { location: "https://neoclone.screenscraper.fr/box2d-9001.png" }
      });
    }
    if (url.hostname === "neoclone.screenscraper.fr") {
      const body = url.pathname.endsWith(".jpg") ? jpeg : png;
      return new Response(body, { headers: { "content-type": "application/octet-stream", "content-length": String(body.length) } });
    }
    throw new Error(`Unexpected request: ${url.href}`);
  };

  const store = new ArtworkStore(directory, fetchImpl, { cloudflareCoversBaseUrl: "" });
  await store.initialize();

  const libretroGame = { id: "snes:10", consoleId: "snes", name: "Libretro Hit", file: "snes/libretro-hit.zip" };
  const ssRomGame = { id: "snes:11", consoleId: "snes", name: "ScreenScraper Hit", file: "snes/screenscraper-hit.zip" };
  const ssSearchGame = { id: "snes:12", consoleId: "snes", name: "Search Fallback Game", file: "snes/unknown-file.zip" };
  const missingGame = { id: "snes:13", consoleId: "snes", name: "Totally Missing Homebrew", file: "snes/missing.zip" };

  // 1. Libretro succeeds -> ScreenScraper is never called
  const libretroCover = await store.loadAutoCover(libretroGame, { screenScraperCredentials });
  assert.match(libretroCover, /^vickymianbox-cover:\/\/[a-f0-9]{64}\?/);
  assert.equal(calls.filter(url => url.includes("screenscraper.fr")).length, 0);

  // 2. Libretro misses -> ScreenScraper jeuInfos.php succeeds and prefers box-2D (us)
  const ssCover = await store.loadAutoCover(ssRomGame, { screenScraperCredentials });
  assert.match(ssCover, /^vickymianbox-cover:\/\/[a-f0-9]{64}\?/);
  assert.equal(store.state.covers[gameArtworkKey(ssRomGame)].source, "screenscraper");
  assert.ok(calls.some(url => url.includes("neoclone.screenscraper.fr/box2d-9001.png")));

  // 3. Libretro + jeuInfos miss -> ScreenScraper jeuRecherche.php succeeds
  const ssSearchCover = await store.loadAutoCover(ssSearchGame, { screenScraperCredentials });
  assert.match(ssSearchCover, /^vickymianbox-cover:\/\/[a-f0-9]{64}\?/);
  assert.equal(store.state.covers[gameArtworkKey(ssSearchGame)].sourceId, "9002");

  // 4. Both Libretro and ScreenScraper miss -> returns empty string for manual TheGamesDB search
  const missingCover = await store.loadAutoCover(missingGame, { screenScraperCredentials });
  assert.equal(missingCover, "");
  assert.equal(calls.some(url => url.includes("thegamesdb.net")), false);

  // 5. Persisted miss cache prevents re-querying ScreenScraper after restart
  const callsBeforeRestart = calls.length;
  const restartedStore = new ArtworkStore(directory, fetchImpl);
  await restartedStore.initialize();
  assert.equal(await restartedStore.loadAutoCover(ssRomGame, { screenScraperCredentials }), ssCover);
  assert.equal(await restartedStore.loadAutoCover(missingGame, { screenScraperCredentials }), "");
  assert.equal(calls.length, callsBeforeRestart);

  // 6. Media selector picks box-2D us over box-3D and jp
  const bestMedia = pickScreenScraperBoxArt({
    medias: [
      { type: "ss", region: "us", url: "https://medias.screenscraper.fr/ss.png" },
      { type: "box-3D", region: "us", url: "https://medias.screenscraper.fr/3d.png" },
      { type: "box-2D", region: "jp", url: "https://medias.screenscraper.fr/2d-jp.png" },
      { type: "box-2D", region: "us", url: "https://medias.screenscraper.fr/2d-us.png" }
    ]
  });
  assert.equal(bestMedia.url, "https://medias.screenscraper.fr/2d-us.png");
});

test("verifies ScreenScraper credentials via ssuserInfos.php and rejects invalid credentials", async t => {
  const directory = await fs.mkdtemp(path.join(os.tmpdir(), "vickymianbox-artwork-"));
  t.after(() => fs.rm(directory, { recursive: true, force: true }));
  const fetchImpl = async input => {
    const url = new URL(input);
    if (url.searchParams.get("devpassword") === "bad") {
      return new Response("Forbidden", { status: 403 });
    }
    return new Response(JSON.stringify({
      response: { ssuser: { id: "player", maxthreads: "4" } }
    }), { headers: { "content-type": "application/json" } });
  };
  const store = new ArtworkStore(directory, fetchImpl, { cloudflareCoversBaseUrl: "" });
  await store.initialize();

  const verified = await store.verifyScreenScraperCredentials({
    devId: "dev",
    devPassword: "good",
    username: "player",
    password: "secret"
  });
  assert.equal(verified.maxThreads, 2);

  await assert.rejects(
    store.verifyScreenScraperCredentials({ devId: "dev", devPassword: "bad", username: "player", password: "secret" }),
    /HTTP 403/
  );
});

test("searches ScreenScraper manually, previews results, falls back across systems, and saves the selected cover", async t => {
  const directory = await fs.mkdtemp(path.join(os.tmpdir(), "vickymianbox-artwork-"));
  t.after(() => fs.rm(directory, { recursive: true, force: true }));
  const png = Buffer.from([137, 80, 78, 71, 13, 10, 26, 10, 0x05]);
  const calls = [];
  const fetchImpl = async input => {
    const url = new URL(input);
    calls.push(url.href);
    if (url.hostname === "api.screenscraper.fr" && url.pathname.endsWith("/jeuRecherche.php")) {
      if (url.searchParams.get("systemeid")) {
        return new Response(JSON.stringify({ response: { jeux: [] } }), {
          headers: { "content-type": "application/json" }
        });
      }
      return new Response(JSON.stringify({
        response: {
          jeux: [
            {
              id: "4001",
              noms: [{ region: "us", text: "1001 Spikes" }],
              systeme: { text: "Nintendo 3DS" },
              dates: [{ region: "us", text: "2014-06-03" }],
              medias: [{ type: "box-2D", region: "us", url: "https://neoclone.screenscraper.fr/1001-spikes-3ds.png" }]
            },
            {
              id: "4002",
              noms: [{ region: "wor", text: "1001 Spikes" }],
              systeme: { text: "PC" },
              dates: [{ region: "wor", text: "2014-06-03" }],
              medias: [{ type: "box-2D", region: "wor", url: "https://neoclone.screenscraper.fr/1001-spikes-pc.png" }]
            }
          ]
        }
      }), { headers: { "content-type": "application/json" } });
    }
    if (url.hostname === "neoclone.screenscraper.fr") {
      return new Response(png, { headers: { "content-type": "image/png", "content-length": String(png.length) } });
    }
    throw new Error(`Unexpected request: ${url.href}`);
  };

  const creds = { devId: "dev", devPassword: "pass" };
  const store = new ArtworkStore(directory, fetchImpl, { cloudflareCoversBaseUrl: "" });
  await store.initialize();

  const search = await store.searchScreenScraper(game, "1001 Spikes", creds);
  assert.equal(search.cached, false);
  assert.equal(search.results.length, 2);
  assert.equal(search.results[0].platform, "Nintendo 3DS");
  assert.equal(search.results[0].year, "2014");
  assert.equal(calls.filter(url => url.includes("jeuRecherche.php")).length, 2);

  const previewUrl = new URL(search.results[1].imageUrl);
  const [provider, searchKey, resultId] = previewUrl.pathname.split("/").filter(Boolean);
  assert.equal(provider, "screenscraper");
  const preview = await store.readPreview(provider, searchKey, resultId);
  assert.equal(preview.contentType, "image/png");
  assert.deepEqual(preview.bytes, png);

  const coverUrl = await store.saveCover(game, "1001 Spikes", resultId, "screenscraper");
  assert.match(coverUrl, /^vickymianbox-cover:\/\/[a-f0-9]{64}\?/);
  assert.equal(store.state.covers[gameArtworkKey(game)].source, "screenscraper");

  const callsAfterSave = calls.length;
  const restartedStore = new ArtworkStore(directory, fetchImpl);
  await restartedStore.initialize();
  const reused = await restartedStore.searchScreenScraper(game, "1001 Spikes", null);
  assert.equal(reused.cached, true);
  assert.equal(reused.results.length, 2);
  assert.equal(calls.length, callsAfterSave);
});

test("uses Cloudflare R2 as first automatic cover option replacing Libretro and caches locally", async t => {
  const directory = await fs.mkdtemp(path.join(os.tmpdir(), "vickymianbox-r2-covers-"));
  t.after(() => fs.rm(directory, { recursive: true, force: true }));

  const sampleWebp = Buffer.from([
    0x52, 0x49, 0x46, 0x46, 0x1a, 0x00, 0x00, 0x00,
    0x57, 0x45, 0x42, 0x50, 0x56, 0x50, 0x38, 0x20
  ]);
  const requestedUrls = [];
  const fetchImpl = async url => {
    const href = String(url);
    requestedUrls.push(href);
    if (href === "https://pub-demo.r2.dev/chihiro/745245320b918288.webp") {
      return new Response(sampleWebp, { status: 200, headers: { "content-type": "image/webp" } });
    }
    return new Response("Not Found", { status: 404 });
  };

  const store = new ArtworkStore(directory, fetchImpl, {
    cloudflareCoversBaseUrl: "https://pub-demo.r2.dev"
  });
  await store.initialize();

  const game = {
    id: "chihiro:1",
    consoleId: "chihiro",
    consoleName: "Chihiro",
    name: "Ghost Squad",
    file: "Ghost Squad.iso",
    img: "745245320b918288"
  };
  const coverUrl = await store.loadAutoCover(game);
  assert.equal(coverUrl, `vickymianbox-cover://${gameArtworkKey(game)}?v=${gameArtworkKey(game)}.webp`);
  assert.deepEqual(requestedUrls, ["https://pub-demo.r2.dev/chihiro/745245320b918288.webp"]);

  const cachedCoverUrl = await store.loadAutoCover(game);
  assert.equal(cachedCoverUrl, coverUrl);
  assert.equal(requestedUrls.length, 1);
});

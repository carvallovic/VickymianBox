const fs = require("node:fs/promises");
const path = require("node:path");
const { createHash, randomUUID } = require("node:crypto");

const apiEndpoint = "https://api.thegamesdb.net/v1.1/Games/ByGameName";
const imageHost = "cdn.thegamesdb.net";
const defaultCloudflareCoversBaseUrl = "https://pub-e9749ef4f3cc4f61b25e73a026b3d9b5.r2.dev";
const libretroModulesUrl = "https://api.github.com/repos/libretro-thumbnails/libretro-thumbnails/contents/.gitmodules?ref=master";
const libretroOwner = "libretro-thumbnails";
const screenScraperApiBase = "https://api.screenscraper.fr/api2";
const screenScraperSoftName = "VickymianBox";
const screenScraperMissTtlMs = 7 * 24 * 60 * 60 * 1000;
const screenScraperPauseMs = 5 * 60 * 1000;
const maxImageBytes = 10 * 1024 * 1024;
const screenScraperSystemIds = {
  megadrive: "1",
  genesis: "1",
  mastersystem: "2",
  nes: "3",
  snes: "4",
  "snes-msu1": "4",
  gb: "9",
  gameboy: "9",
  gbc: "10",
  gameboycolor: "10",
  virtualboy: "11",
  gba: "12",
  gamecube: "13",
  gc: "13",
  n64: "14",
  nds: "15",
  ds: "15",
  wii: "16",
  "3ds": "17",
  wiiu: "18",
  sega32x: "19",
  megacd: "20",
  gamegear: "21",
  saturn: "22",
  dreamcast: "23",
  ngp: "25",
  atari2600: "26",
  jaguar: "27",
  lynx: "28",
  "3do": "29",
  pcengine: "31",
  xbox: "32",
  xbox360: "33",
  atari5200: "40",
  atari7800: "41",
  atarist: "42",
  atari800: "43",
  wswan: "45",
  wswanc: "46",
  colecovision: "48",
  atomiswave: "53",
  model2: "54",
  model3: "55",
  naomi: "56",
  ps1: "57",
  psx: "57",
  ps2: "58",
  ps3: "59",
  psp: "61",
  psvita: "62",
  amiga500: "64",
  amiga1200: "64",
  amstradcpc: "65",
  c64: "66",
  neogeocd: "70",
  arcade: "75",
  mame: "75",
  fbneo: "75",
  zxspectrum: "76",
  zx81: "77",
  ngpc: "82",
  vectrex: "102",
  fds: "106",
  satellaview: "107",
  sufami: "108",
  sg1000: "109",
  msx1: "113",
  pcenginecd: "114",
  intellivision: "115",
  msx2: "116",
  scummvm: "123",
  amigacd32: "130",
  dos: "135",
  neogeo: "142",
  switch: "225",
  pico8: "234"
};
const screenScraperMediaTypes = ["box-2d", "box-2d-front", "box-3d"];
const screenScraperRegionOrder = ["us", "wor", "eu", "ss", "es", "jp", "fr", "uk", "de", "br"];
const libretroAliases = {
  snes: ["Nintendo - Super Nintendo Entertainment System", "Super Nintendo"],
  nes: ["Nintendo - Nintendo Entertainment System", "Nintendo Entertainment System"],
  megadrive: ["Sega - Mega Drive - Genesis", "Mega Drive"],
  genesis: ["Sega - Mega Drive - Genesis", "Genesis"],
  gameboy: ["Nintendo - Game Boy", "Game Boy"],
  gb: ["Nintendo - Game Boy", "Game Boy"],
  gbc: ["Nintendo - Game Boy Color", "Game Boy Color"],
  gameboycolor: ["Nintendo - Game Boy Color", "Game Boy Color"],
  gba: ["Nintendo - Game Boy Advance", "Game Boy Advance"],
  n64: ["Nintendo - Nintendo 64", "Nintendo 64"],
  "3ds": ["Nintendo - Nintendo 3DS", "Nintendo 3DS"],
  nds: ["Nintendo - Nintendo DS", "Nintendo DS"],
  ds: ["Nintendo - Nintendo DS", "Nintendo DS"],
  ps1: ["Sony - PlayStation", "PlayStation"],
  psx: ["Sony - PlayStation", "PlayStation"],
  ps2: ["Sony - PlayStation 2", "PlayStation 2"],
  psp: ["Sony - PlayStation Portable", "PlayStation Portable"],
  gamecube: ["Nintendo - GameCube", "GameCube"],
  gc: ["Nintendo - GameCube", "GameCube"],
  wii: ["Nintendo - Wii", "Wii"],
  dreamcast: ["Sega - Dreamcast", "Dreamcast"],
  saturn: ["Sega - Saturn", "Saturn"],
  mastersystem: ["Sega - Master System - Mark III", "Master System"],
  gamegear: ["Sega - Game Gear", "Game Gear"],
  atari2600: ["Atari - 2600", "Atari 2600"],
  atari7800: ["Atari - 7800", "Atari 7800"],
  neogeo: ["SNK - Neo Geo", "Neo Geo"],
  pcengine: ["NEC - PC Engine - TurboGrafx 16", "PC Engine", "TurboGrafx 16"]
};
const imageTypes = {
  "image/jpeg": { extension: "jpg", signature: bytes => bytes[0] === 0xff && bytes[1] === 0xd8 && bytes[2] === 0xff },
  "image/png": { extension: "png", signature: bytes => bytes.subarray(0, 8).equals(Buffer.from([137, 80, 78, 71, 13, 10, 26, 10])) },
  "image/webp": { extension: "webp", signature: bytes => bytes.toString("ascii", 0, 4) === "RIFF" && bytes.toString("ascii", 8, 12) === "WEBP" }
};

function hash(value) {
  return createHash("sha256").update(value).digest("hex");
}

function gameArtworkKey(game) {
  const identity = [game.consoleId, game.name, game.file]
    .map(value => String(value || "").normalize("NFKC").trim().toLocaleLowerCase("en"))
    .join("\0");
  return hash(identity);
}

function searchCacheKey(consoleId, query) {
  const normalizedConsole = String(consoleId || "").normalize("NFKC").trim().toLocaleLowerCase("en");
  return hash(`${normalizedConsole}\0${query.normalize("NFKC").trim().toLocaleLowerCase("en")}`);
}

function libretroSearchCacheKey(consoleId, query) {
  return hash(`libretro\0${String(consoleId || "").normalize("NFKC").trim().toLocaleLowerCase("en")}\0${query.normalize("NFKC").trim().toLocaleLowerCase("en")}`);
}

function screenScraperSearchCacheKey(consoleId, query) {
  return hash(`screenscraper\0${String(consoleId || "").normalize("NFKC").trim().toLocaleLowerCase("en")}\0${query.normalize("NFKC").trim().toLocaleLowerCase("en")}`);
}

function extractScreenScraperYear(dates) {
  if (!Array.isArray(dates)) return "";
  for (const item of dates) {
    const match = typeof item?.text === "string" ? item.text.match(/\b(19\d{2}|20\d{2})\b/) : null;
    if (match) return match[1];
  }
  return "";
}

function normalizeSystemName(value) {
  return String(value || "").normalize("NFKD").replace(/\p{Diacritic}/gu, "").toLocaleLowerCase("en").replace(/[^a-z0-9]/g, "");
}

function normalizeLibretroTitle(value, game) {
  let title = String(value || "").trim().replace(/\.[^.\\/]+$/, "");
  const suffixes = [game.consoleId, game.consoleName, game.consoleShortName]
    .filter(Boolean)
    .sort((a, b) => b.length - a.length);
  for (const suffix of suffixes) {
    const escaped = suffix.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
    title = title.replace(new RegExp(`\\s*[-–—:]?\\s*${escaped}\\s*$`, "i"), "");
  }
  return title
    .replace(/\[[^\]]*\]|\([^)]*\)/g, " ")
    .normalize("NFKD")
    .replace(/\p{Diacritic}/gu, "")
    .toLocaleLowerCase("en")
    .replace(/[^a-z0-9]+/g, " ")
    .trim()
    .replace(/\s+/g, " ");
}

function scoreLibretroTitle(query, candidate, game) {
  const target = normalizeLibretroTitle(query, game);
  const title = normalizeLibretroTitle(candidate, game);
  if (!target || !title) return 0;
  if (target === title) return 100;
  const targetWords = new Set(target.split(" "));
  const titleWords = new Set(title.split(" "));
  const sharedWords = [...targetWords].filter(word => titleWords.has(word));
  if (sharedWords.length === targetWords.size) return 90 - (titleWords.size - targetWords.size);
  if (sharedWords.length === titleWords.size && titleWords.size > 1) return 82 - (targetWords.size - titleWords.size);
  if (sharedWords.length < 2 || sharedWords.length / targetWords.size < 0.7) return 0;
  return Math.floor(60 + (sharedWords.length / targetWords.size) * 25);
}

function libretroRegionPriority(title) {
  if (/\bUSA\b/i.test(title)) return 0;
  if (/\bWorld\b/i.test(title)) return 1;
  if (/\bEurope\b|\bEUR\b/i.test(title)) return 2;
  if (/\bJapan\b|\bJPN\b/i.test(title)) return 3;
  return 4;
}

function detectImageType(bytes) {
  return Object.entries(imageTypes).find(([, imageType]) => imageType.signature(bytes)) || null;
}

function parseLibretroModules(contents) {
  const modules = [];
  let current = {};
  const saveCurrent = () => {
    if (!current.path || !current.url) return;
    let remote;
    try {
      remote = new URL(current.url);
    } catch {
      return;
    }
    if (remote.hostname !== "github.com" || !remote.pathname.startsWith(`/${libretroOwner}/`)) return;
    const repo = remote.pathname.split("/").filter(Boolean)[1]?.replace(/\.git$/, "");
    if (repo) modules.push({ path: current.path, repo, branch: current.branch || "master" });
  };

  for (const line of contents.split(/\r?\n/)) {
    const section = line.match(/^\[submodule "([^"]+)"\]$/);
    if (section) {
      saveCurrent();
      current = { name: section[1] };
      continue;
    }
    const property = line.match(/^\s*(path|url|branch)\s*=\s*(.+?)\s*$/);
    if (property) current[property[1]] = property[2];
  }
  saveCurrent();
  return modules;
}

function findLibretroModule(game, modules) {
  const aliases = libretroAliases[String(game.consoleId || "").toLowerCase()]
    || [game.consoleName, game.consoleShortName, String(game.consoleId || "").replace(/[-_]/g, " ")];
  for (const alias of aliases.filter(Boolean).sort((a, b) => b.length - a.length)) {
    const normalized = normalizeSystemName(alias);
    const matches = modules.filter(module => normalizeSystemName(module.path).includes(normalized));
    if (matches.length) {
      return matches.find(module => normalizeSystemName(module.path) === normalized)
        || matches.sort((a, b) => normalizeSystemName(a.path).length - normalizeSystemName(b.path).length)[0];
    }
  }
  return null;
}

function buildCloudflareCoverUrl(baseUrl, game) {
  const cleanBase = typeof baseUrl === "string" ? baseUrl.trim().replace(/\/+$/, "") : "";
  if (!cleanBase) return "";
  const consoleId = String(game?.consoleId || "").toLowerCase().replace(/[^a-z0-9_-]/g, "");
  const rawImg = typeof game?.img === "string" ? game.img.trim() : "";
  const cleanImg = rawImg.replace(/[^a-zA-Z0-9._-]/g, "");
  if (!consoleId || !cleanImg) return "";
  const filename = /\.(webp|png|jpe?g)$/i.test(cleanImg) ? cleanImg : `${cleanImg}.webp`;
  try {
    const parsed = new URL(`${cleanBase}/${encodeURIComponent(consoleId)}/${encodeURIComponent(filename)}`);
    if (!["http:", "https:"].includes(parsed.protocol) || parsed.username || parsed.password) return "";
    return parsed.toString();
  } catch {
    return "";
  }
}

function buildLibretroImageUrl(module, imagePath) {
  const encodedPath = imagePath.split("/").map(encodeURIComponent).join("/");
  return `https://raw.githubusercontent.com/${libretroOwner}/${module.repo}/${encodeURIComponent(module.branch)}/${encodedPath}`;
}

function buildImageUrl(baseUrl, filename) {
  if (typeof baseUrl !== "string" || typeof filename !== "string" || !filename) return "";
  let url;
  try {
    url = new URL(filename, baseUrl.endsWith("/") ? baseUrl : `${baseUrl}/`);
  } catch {
    return "";
  }
  return url.protocol === "https:" && url.hostname === imageHost ? url.toString() : "";
}

function isScreenScraperHost(hostname) {
  const normalized = String(hostname || "").toLowerCase();
  return normalized === "screenscraper.fr" || normalized.endsWith(".screenscraper.fr");
}

function normalizeScreenScraperCredentials(credentials) {
  if (!credentials || typeof credentials !== "object") return null;
  const devId = typeof credentials.devId === "string" ? credentials.devId.trim() : "";
  const devPassword = typeof credentials.devPassword === "string" ? credentials.devPassword.trim() : "";
  if (!devId || !devPassword) return null;
  const username = typeof credentials.username === "string" ? credentials.username.trim() : "";
  const password = typeof credentials.password === "string" ? credentials.password : "";
  const parsedThreads = Number(credentials.maxThreads);
  const maxThreads = Number.isInteger(parsedThreads) && parsedThreads > 0 ? Math.min(parsedThreads, 2) : 1;
  return { devId, devPassword, username, password, maxThreads };
}

function buildScreenScraperUrl(endpoint, credentials, params = {}) {
  const url = new URL(`${screenScraperApiBase}/${endpoint}`);
  const searchParams = new URLSearchParams({
    devid: credentials.devId,
    devpassword: credentials.devPassword,
    softname: screenScraperSoftName,
    output: "json"
  });
  if (credentials.username && credentials.password) {
    searchParams.set("ssid", credentials.username);
    searchParams.set("sspassword", credentials.password);
  }
  for (const [key, value] of Object.entries(params)) {
    if (value !== undefined && value !== null && String(value).trim() !== "") {
      searchParams.set(key, String(value));
    }
  }
  url.search = searchParams.toString();
  return url;
}

function getScreenScraperMediaPriority(media) {
  const type = String(media?.type || "").toLowerCase();
  const typeIndex = screenScraperMediaTypes.indexOf(type);
  if (typeIndex < 0) return null;
  const region = String(media?.region || "").toLowerCase();
  const regionIndex = screenScraperRegionOrder.indexOf(region);
  return {
    typeIndex,
    regionIndex: regionIndex >= 0 ? regionIndex : screenScraperRegionOrder.length
  };
}

function pickScreenScraperBoxArt(jeu) {
  const medias = Array.isArray(jeu?.medias) ? jeu.medias : [];
  let best = null;
  for (const media of medias) {
    if (!media || typeof media.url !== "string") continue;
    const priority = getScreenScraperMediaPriority(media);
    if (!priority) continue;
    let imageUrl;
    try {
      imageUrl = validateImageUrl(media.url);
    } catch {
      continue;
    }
    if (!best
      || priority.typeIndex < best.typeIndex
      || (priority.typeIndex === best.typeIndex && priority.regionIndex < best.regionIndex)) {
      best = { ...priority, url: imageUrl, type: media.type, region: media.region || "" };
    }
  }
  return best;
}

function getScreenScraperGameNames(jeu) {
  if (Array.isArray(jeu?.noms)) {
    return jeu.noms.map(item => (typeof item?.text === "string" ? item.text.trim() : "")).filter(Boolean);
  }
  if (jeu?.noms && typeof jeu.noms === "object") {
    return Object.values(jeu.noms).map(value => (typeof value === "string" ? value.trim() : "")).filter(Boolean);
  }
  return [];
}

function findScreenScraperSystem(game, systems) {
  const consoleId = String(game.consoleId || "").toLowerCase();
  const aliases = [
    consoleId,
    ...(libretroAliases[consoleId] || []),
    game.consoleName,
    game.consoleShortName,
    consoleId.replace(/[-_]/g, " ")
  ].filter(Boolean);
  const normalizedAliases = new Set(aliases.map(normalizeSystemName).filter(Boolean));

  for (const system of systems) {
    if (!system || !system.id) continue;
    const names = Array.isArray(system.names) ? system.names : [];
    for (const name of names) {
      if (normalizedAliases.has(normalizeSystemName(name))) {
        return String(system.id);
      }
    }
  }
  return "";
}

function parseScreenScraperSystems(payload) {
  const rawSystems = Array.isArray(payload?.response?.systemes)
    ? payload.response.systemes
    : Array.isArray(payload?.systemes)
      ? payload.systemes
      : [];
  return rawSystems
    .filter(item => item && item.id)
    .map(item => {
      const noms = item.noms && typeof item.noms === "object" ? item.noms : {};
      const names = Object.values(noms)
        .flatMap(value => (typeof value === "string" ? value.split(",") : []))
        .map(value => value.trim())
        .filter(Boolean);
      return { id: String(item.id), names: [...new Set(names)] };
    });
}

function validateImageUrl(value) {
  let url;
  try {
    url = new URL(value);
  } catch {
    throw new Error("La URL de la portada guardada no es válida.");
  }
  if (url.username || url.password) {
    throw new Error("La URL de la portada no puede incluir credenciales.");
  }
  const isTheGamesDBImage = url.protocol === "https:" && url.hostname === imageHost;
  const isLibretroImage = url.protocol === "https:"
    && url.hostname === "raw.githubusercontent.com"
    && new RegExp(`^/${libretroOwner}/[^/]+/[^/]+/Named_Boxarts/.+\\.(png|jpe?g|webp)$`, "i").test(url.pathname);
  const isScreenScraperImage = url.protocol === "https:" && isScreenScraperHost(url.hostname);
  if (!isTheGamesDBImage && !isLibretroImage && !isScreenScraperImage) {
    throw new Error("La portada no pertenece a un servidor de imágenes permitido.");
  }
  return url.toString();
}

function getCandidates(payload) {
  const games = Array.isArray(payload?.data?.games) ? payload.data.games : [];
  const imageData = payload?.include?.boxart?.data || {};
  const platformData = payload?.include?.platform?.data || {};
  const baseUrl = payload?.include?.boxart?.base_url?.medium
    || payload?.include?.boxart?.base_url?.small
    || "";

  return games.flatMap(game => {
    const images = imageData[String(game.id)];
    if (!Array.isArray(images)) return [];
    const image = images.find(item => item && item.side === "front")
      || images.find(item => item && item.type === "boxart");
    const imageUrl = image && buildImageUrl(baseUrl, image.filename);
    if (!imageUrl) return [];

    const platform = platformData[String(game.platform)];
    return [{
      id: String(game.id),
      title: typeof game.game_title === "string" ? game.game_title : "",
      platform: typeof platform?.name === "string" ? platform.name : "",
      year: typeof game.release_date === "string" ? game.release_date.slice(0, 4) : "",
      imageUrl
    }];
  }).slice(0, 15);
}

async function readImageBody(response) {
  const contentLength = Number(response.headers.get("content-length"));
  if (Number.isFinite(contentLength) && contentLength > maxImageBytes) {
    throw new Error("La portada supera el tamaño máximo permitido de 10 MB.");
  }
  if (!response.body) throw new Error("El servidor devolvió una portada vacía.");

  const reader = response.body.getReader();
  const chunks = [];
  let size = 0;
  while (true) {
    const { done, value } = await reader.read();
    if (done) break;
    size += value.byteLength;
    if (size > maxImageBytes) {
      await reader.cancel();
      throw new Error("La portada supera el tamaño máximo permitido de 10 MB.");
    }
    chunks.push(Buffer.from(value));
  }
  return Buffer.concat(chunks, size);
}

class ArtworkStore {
  constructor(directory, fetchImpl = globalThis.fetch, { cloudflareCoversBaseUrl = process.env.VICKYMIAN_COVERS_BASE_URL || defaultCloudflareCoversBaseUrl } = {}) {
    this.directory = directory;
    this.coversDirectory = path.join(directory, "covers");
    this.indexPath = path.join(directory, "cache.json");
    this.fetch = fetchImpl;
    this.cloudflareCoversBaseUrl = typeof cloudflareCoversBaseUrl === "string"
      ? cloudflareCoversBaseUrl.trim().replace(/\/+$/, "")
      : "";
    this.state = {
      covers: {},
      searches: {},
      previews: {},
      libretroSystems: null,
      libretroIndexes: {},
      libretroSearches: {},
      screenScraperSystems: null,
      screenScraperSearches: {},
      screenScraperMisses: {}
    };
    this.writeQueue = Promise.resolve();
    this.cloudflareCoverLoads = new Map();
    this.cloudflareMisses = new Set();
    this.libretroModulesRequest = null;
    this.libretroIndexRequests = new Map();
    this.libretroTitleIndexes = new Map();
    this.libretroCoverLoads = new Map();
    this.libretroMisses = new Set();
    this.screenScraperSystemsRequest = null;
    this.screenScraperCoverLoads = new Map();
    this.screenScraperQueue = Promise.resolve();
    this.screenScraperPausedUntil = 0;
  }

  async initialize() {
    await fs.mkdir(this.coversDirectory, { recursive: true });
    try {
      const contents = await fs.readFile(this.indexPath, "utf8");
      const cached = JSON.parse(contents);
      if (!cached || cached.version !== 1 || !cached.covers || !cached.searches) {
        throw new Error("El índice de portadas tiene un formato no compatible.");
      }
      this.state = {
        ...cached,
        previews: cached.previews || {},
        libretroSystems: cached.libretroSystems || null,
        libretroIndexes: cached.libretroIndexes || {},
        libretroSearches: cached.libretroSearches || {},
        screenScraperSystems: cached.screenScraperSystems || null,
        screenScraperSearches: cached.screenScraperSearches || {},
        screenScraperMisses: cached.screenScraperMisses && typeof cached.screenScraperMisses === "object"
          ? cached.screenScraperMisses
          : {}
      };
      delete this.state.libretroPrefetch;
    } catch (error) {
      if (error.code !== "ENOENT") {
        throw new Error(`No se pudo leer la caché local de portadas: ${error.message}`);
      }
    }
  }

  async request(url, options, failureMessage) {
    for (let attempt = 0; attempt < 2; attempt += 1) {
      try {
        return await this.fetch(url, options);
      } catch (error) {
        if (attempt === 0 && error instanceof TypeError) {
          await new Promise(resolve => setTimeout(resolve, 300));
          continue;
        }
        const cause = error.cause?.message || error.message;
        throw new Error(`${failureMessage}${cause ? ` (${cause})` : ""}`);
      }
    }
    throw new Error(failureMessage);
  }

  coverUrl(game) {
    const key = gameArtworkKey(game);
    const cover = this.state.covers[key];
    return cover ? `vickymianbox-cover://${key}?v=${encodeURIComponent(cover.filename)}` : "";
  }

  async enrichGames(games) {
    return games.map(game => ({ ...game, coverUrl: this.coverUrl(game) }));
  }

  async search(game, query, apiKey, { refresh = false } = {}) {
    const cleanedQuery = typeof query === "string" ? query.trim().slice(0, 160) : "";
    if (!cleanedQuery) throw new TypeError("Escribe un nombre para buscar la portada.");
    const key = searchCacheKey(game.consoleId, cleanedQuery);
    const cached = this.state.searches[key];
    if (cached && !refresh) return { results: this.previewResults("thegamesdb", key, cached.results), cached: true };
    if (typeof apiKey !== "string" || !apiKey.trim()) {
      throw new Error("Configura tu API key de TheGamesDB antes de buscar portadas nuevas.");
    }

    const url = new URL(apiEndpoint);
    url.search = new URLSearchParams({
      apikey: apiKey.trim(),
      name: cleanedQuery,
      include: "boxart,platform",
      fields: "platform"
    }).toString();
    const response = await this.fetch(url, { signal: AbortSignal.timeout(15000), redirect: "error" });
    if (!response.ok) {
      if (response.status === 403) throw new Error("TheGamesDB rechazó la API key o se alcanzó el límite de uso.");
      throw new Error(`TheGamesDB respondió con HTTP ${response.status}.`);
    }

    let payload;
    try {
      payload = await response.json();
    } catch (error) {
      throw new Error(`TheGamesDB devolvió una respuesta JSON inválida: ${error.message}`);
    }
    const results = getCandidates(payload);
    this.state.searches[key] = {
      consoleId: game.consoleId,
      query: cleanedQuery,
      results,
      searchedAt: new Date().toISOString()
    };
    await this.persist();
    return {
      results: this.previewResults("thegamesdb", key, results),
      cached: false,
      remainingAllowance: Number.isFinite(payload.remaining_monthly_allowance)
        ? payload.remaining_monthly_allowance
        : null
    };
  }

  async getLibretroModules(refresh = false) {
    if (this.state.libretroSystems && !refresh) return this.state.libretroSystems;
    if (this.libretroModulesRequest) return this.libretroModulesRequest;
    this.libretroModulesRequest = (async () => {
      const response = await this.request(libretroModulesUrl, {
        headers: { Accept: "application/vnd.github+json", "User-Agent": "Pixel-Vault" },
        signal: AbortSignal.timeout(15000),
        redirect: "error"
      }, "No se pudo conectar con GitHub para consultar los sistemas Libretro.");
      if (!response.ok) throw new Error(`No se pudo consultar la lista de sistemas Libretro (HTTP ${response.status}).`);
      let payload;
      try {
        payload = await response.json();
      } catch (error) {
        throw new Error(`GitHub devolvió una lista de sistemas inválida: ${error.message}`);
      }
      if (payload.encoding !== "base64" || typeof payload.content !== "string") {
        throw new Error("GitHub no devolvió el archivo de sistemas en un formato compatible.");
      }
      const modules = parseLibretroModules(Buffer.from(payload.content, "base64").toString("utf8"));
      if (!modules.length) throw new Error("No se encontró la lista de sistemas de miniaturas de Libretro.");
      this.state.libretroSystems = modules;
      await this.persist();
      return modules;
    })();
    try {
      return await this.libretroModulesRequest;
    } finally {
      this.libretroModulesRequest = null;
    }
  }

  async getLibretroIndex(game, refresh = false) {
    const modules = await this.getLibretroModules(refresh);
    const module = findLibretroModule(game, modules);
    if (!module) return null;
    const cached = this.state.libretroIndexes[module.repo];
    if (cached && !refresh) return { module, paths: cached.paths };
    if (this.libretroIndexRequests.has(module.repo)) return this.libretroIndexRequests.get(module.repo);
    const request = (async () => {
      const url = `https://api.github.com/repos/${libretroOwner}/${module.repo}/git/trees/${encodeURIComponent(module.branch)}?recursive=1`;
      const response = await this.request(url, {
        headers: { Accept: "application/vnd.github+json", "User-Agent": "Pixel-Vault" },
        signal: AbortSignal.timeout(20000),
        redirect: "error"
      }, "No se pudo conectar con GitHub para consultar las portadas.");
      if (response.status === 403 || response.status === 429) {
        throw new Error("GitHub limitó temporalmente la consulta del índice de portadas.");
      }
      if (!response.ok) throw new Error(`No se pudo consultar el índice de portadas de Libretro (HTTP ${response.status}).`);
      let payload;
      try {
        payload = await response.json();
      } catch (error) {
        throw new Error(`GitHub devolvió un índice JSON inválido: ${error.message}`);
      }
      if (payload.truncated) {
        throw new Error("El índice de esta consola es demasiado grande para consultarlo completo.");
      }
      const paths = Array.isArray(payload.tree)
        ? payload.tree
          .filter(item => item && item.type === "blob" && /^Named_Boxarts\/.+\.(png|jpe?g|webp)$/i.test(item.path))
          .map(item => item.path)
        : [];
      this.state.libretroIndexes[module.repo] = {
        system: module.path,
        branch: module.branch,
        paths,
        fetchedAt: new Date().toISOString()
      };
      this.libretroTitleIndexes.delete(module.repo);
      await this.persist();
      return { module, paths };
    })();
    this.libretroIndexRequests.set(module.repo, request);
    try {
      return await request;
    } finally {
      if (this.libretroIndexRequests.get(module.repo) === request) {
        this.libretroIndexRequests.delete(module.repo);
      }
    }
  }

  getLibretroTitleIndex(index, game) {
    const cached = this.libretroTitleIndexes.get(index.module.repo);
    if (cached) return cached;
    const titles = new Map();
    for (const imagePath of index.paths) {
      const title = path.posix.basename(imagePath).replace(/\.(png|jpe?g|webp)$/i, "");
      const normalized = normalizeLibretroTitle(title, game);
      if (!normalized) continue;
      if (!titles.has(normalized)) titles.set(normalized, []);
      titles.get(normalized).push({ imagePath, title });
    }
    for (const candidates of titles.values()) {
      candidates.sort((a, b) => libretroRegionPriority(a.title) - libretroRegionPriority(b.title)
        || a.title.localeCompare(b.title, "en"));
    }
    this.libretroTitleIndexes.set(index.module.repo, titles);
    return titles;
  }

  async loadLibretroCover(game) {
    const gameKey = gameArtworkKey(game);
    const existing = this.coverUrl(game);
    if (existing) return existing;
    if (this.libretroMisses.has(gameKey)) return "";
    if (this.libretroCoverLoads.has(gameKey)) return this.libretroCoverLoads.get(gameKey);

    const operation = (async () => {
      const index = await this.getLibretroIndex(game);
      if (!index) {
        this.libretroMisses.add(gameKey);
        return "";
      }
      const titleKey = normalizeLibretroTitle(game.name, game);
      const match = this.getLibretroTitleIndex(index, game).get(titleKey)?.[0];
      if (!match) {
        this.libretroMisses.add(gameKey);
        return "";
      }

      const imageUrl = buildLibretroImageUrl(index.module, match.imagePath);
      const previewKey = hash(`libretro-grid\0${imageUrl}`);
      const image = await this.loadOrDownloadImage(previewKey, imageUrl, true);
      const currentCover = this.coverUrl(game);
      if (currentCover) return currentCover;
      this.state.covers[gameKey] = {
        filename: image.filename,
        sourceId: hash(match.imagePath),
        sourceTitle: match.title,
        platform: index.module.path,
        savedAt: new Date().toISOString()
      };
      await this.persist();
      return this.coverUrl(game);
    })();
    this.libretroCoverLoads.set(gameKey, operation);
    try {
      return await operation;
    } finally {
      this.libretroCoverLoads.delete(gameKey);
    }
  }

  async clearScreenScraperMisses() {
    this.screenScraperPausedUntil = 0;
    this.state.screenScraperMisses = {};
    await this.persist();
  }

  hasFreshScreenScraperMiss(gameKey) {
    const missedAt = this.state.screenScraperMisses?.[gameKey];
    if (!missedAt) return false;
    const timestamp = Date.parse(missedAt);
    if (!Number.isFinite(timestamp)) return false;
    return Date.now() - timestamp < screenScraperMissTtlMs;
  }

  async recordScreenScraperMiss(gameKey) {
    this.state.screenScraperMisses[gameKey] = new Date().toISOString();
    await this.persist();
  }

  runScreenScraperTask(task) {
    const operation = this.screenScraperQueue.then(() => task());
    this.screenScraperQueue = operation.catch(() => {});
    return operation;
  }

  async requestScreenScraperJson(endpoint, credentials, params = {}, { allowNotFound = false } = {}) {
    const url = buildScreenScraperUrl(endpoint, credentials, params);
    const response = await this.request(url, {
      headers: { Accept: "application/json", "User-Agent": `${screenScraperSoftName}/1.0` },
      signal: AbortSignal.timeout(20000),
      redirect: "error"
    }, "No se pudo conectar con ScreenScraper.");

    if (allowNotFound && response.status === 404) return null;
    if (response.status === 403) {
      this.screenScraperPausedUntil = Date.now() + screenScraperPauseMs;
      throw new Error("ScreenScraper rechazó las credenciales o bloqueó el acceso (HTTP 403).");
    }
    if ([423, 426, 429, 430, 431, 503].includes(response.status)) {
      this.screenScraperPausedUntil = Date.now() + screenScraperPauseMs;
      throw new Error(`ScreenScraper limitó temporalmente las consultas o no está disponible (HTTP ${response.status}).`);
    }
    if (!response.ok) {
      throw new Error(`ScreenScraper respondió con HTTP ${response.status}.`);
    }

    const bodyText = await response.text();
    if (!bodyText.trim()) return null;
    try {
      return JSON.parse(bodyText);
    } catch {
      if (allowNotFound) return null;
      throw new Error("ScreenScraper devolvió una respuesta no válida.");
    }
  }

  async verifyScreenScraperCredentials(rawCredentials) {
    const credentials = normalizeScreenScraperCredentials(rawCredentials);
    if (!credentials) {
      throw new TypeError("Introduce Dev ID y Dev Password válidos de ScreenScraper.");
    }
    if ((credentials.username && !credentials.password) || (!credentials.username && credentials.password)) {
      throw new TypeError("Si indicas usuario de ScreenScraper, debes completar también su contraseña.");
    }
    const endpoint = credentials.username ? "ssuserInfos.php" : "systemesListe.php";
    const payload = await this.requestScreenScraperJson(endpoint, credentials);
    if (credentials.username) {
      const user = payload?.response?.ssuser;
      if (!user || !user.id) {
        throw new Error("ScreenScraper no validó las credenciales de usuario.");
      }
      const parsedThreads = Number(user.maxthreads);
      return {
        ...credentials,
        maxThreads: Number.isInteger(parsedThreads) && parsedThreads > 0 ? Math.min(parsedThreads, 2) : 1
      };
    }
    const systems = parseScreenScraperSystems(payload);
    if (!systems.length) {
      throw new Error("ScreenScraper no validó las credenciales de desarrollador.");
    }
    this.state.screenScraperSystems = systems;
    await this.persist();
    return credentials;
  }

  async getScreenScraperSystemId(game, credentials) {
    const consoleId = String(game.consoleId || "").toLowerCase();
    if (screenScraperSystemIds[consoleId]) return screenScraperSystemIds[consoleId];

    if (!this.state.screenScraperSystems) {
      if (!this.screenScraperSystemsRequest) {
        this.screenScraperSystemsRequest = (async () => {
          const payload = await this.requestScreenScraperJson("systemesListe.php", credentials);
          const systems = parseScreenScraperSystems(payload);
          if (systems.length) {
            this.state.screenScraperSystems = systems;
            await this.persist();
          }
          return systems;
        })();
      }
      try {
        await this.screenScraperSystemsRequest;
      } finally {
        this.screenScraperSystemsRequest = null;
      }
    }
    return this.state.screenScraperSystems ? findScreenScraperSystem(game, this.state.screenScraperSystems) : "";
  }

  async findScreenScraperCover(game, credentials) {
    const systemId = await this.getScreenScraperSystemId(game, credentials);
    const romName = String(game.file || "").split(/[\\/]+/).filter(Boolean).pop() || "";

    if (romName) {
      const infoPayload = await this.requestScreenScraperJson("jeuInfos.php", credentials, {
        systemeid: systemId,
        romtype: "rom",
        romnom: romName
      }, { allowNotFound: true });
      const infoGame = infoPayload?.response?.jeu;
      const media = pickScreenScraperBoxArt(infoGame);
      if (media) {
        const names = getScreenScraperGameNames(infoGame);
        return {
          imageUrl: media.url,
          sourceId: String(infoGame?.id || hash(media.url)),
          sourceTitle: names[0] || game.name,
          platform: infoGame?.systeme?.text || game.consoleName || ""
        };
      }
    }

    const searchQuery = String(game.name || "").trim().slice(0, 160);
    if (!searchQuery) return null;
    const searchPayload = await this.requestScreenScraperJson("jeuRecherche.php", credentials, {
      systemeid: systemId,
      recherche: searchQuery
    }, { allowNotFound: true });
    const gamesList = Array.isArray(searchPayload?.response?.jeux) ? searchPayload.response.jeux : [];
    let bestMatch = null;
    for (const candidate of gamesList) {
      const media = pickScreenScraperBoxArt(candidate);
      if (!media) continue;
      const names = getScreenScraperGameNames(candidate);
      const score = names.reduce((max, title) => Math.max(max, scoreLibretroTitle(searchQuery, title, game)), 0);
      if (score < 80) continue;
      if (!bestMatch || score > bestMatch.score) {
        bestMatch = {
          score,
          imageUrl: media.url,
          sourceId: String(candidate?.id || hash(media.url)),
          sourceTitle: names[0] || game.name,
          platform: candidate?.systeme?.text || game.consoleName || ""
        };
      }
    }
    return bestMatch;
  }

  async loadScreenScraperCover(game, rawCredentials) {
    const credentials = normalizeScreenScraperCredentials(rawCredentials);
    if (!credentials) return "";
    const gameKey = gameArtworkKey(game);
    const existing = this.coverUrl(game);
    if (existing) return existing;
    if (this.hasFreshScreenScraperMiss(gameKey)) return "";
    if (Date.now() < this.screenScraperPausedUntil) return "";
    if (this.screenScraperCoverLoads.has(gameKey)) return this.screenScraperCoverLoads.get(gameKey);

    const operation = this.runScreenScraperTask(async () => {
      const currentBefore = this.coverUrl(game);
      if (currentBefore) return currentBefore;
      if (this.hasFreshScreenScraperMiss(gameKey) || Date.now() < this.screenScraperPausedUntil) return "";

      const match = await this.findScreenScraperCover(game, credentials);
      if (!match) {
        await this.recordScreenScraperMiss(gameKey);
        return "";
      }

      const previewKey = hash(`screenscraper-grid\0${match.imageUrl}`);
      const image = await this.loadOrDownloadImage(previewKey, match.imageUrl, true);
      const currentAfter = this.coverUrl(game);
      if (currentAfter) return currentAfter;
      this.state.covers[gameKey] = {
        filename: image.filename,
        source: "screenscraper",
        sourceId: match.sourceId,
        sourceTitle: match.sourceTitle,
        platform: match.platform,
        savedAt: new Date().toISOString()
      };
      delete this.state.screenScraperMisses[gameKey];
      await this.persist();
      return this.coverUrl(game);
    });
    this.screenScraperCoverLoads.set(gameKey, operation);
    try {
      return await operation;
    } finally {
      this.screenScraperCoverLoads.delete(gameKey);
    }
  }

  async loadCloudflareCover(game) {
    const gameKey = gameArtworkKey(game);
    const existing = this.coverUrl(game);
    if (existing) return existing;
    if (!this.cloudflareCoversBaseUrl || !game?.img) return "";
    if (this.cloudflareMisses.has(gameKey)) return "";
    if (this.cloudflareCoverLoads.has(gameKey)) return this.cloudflareCoverLoads.get(gameKey);

    const imageUrl = buildCloudflareCoverUrl(this.cloudflareCoversBaseUrl, game);
    if (!imageUrl) return "";

    const operation = (async () => {
      const response = await this.request(imageUrl, {
        headers: { Accept: "image/webp,image/*,*/*", "User-Agent": `${screenScraperSoftName}/1.0` },
        signal: AbortSignal.timeout(15000),
        redirect: "follow"
      }, "No se pudo descargar la portada desde Cloudflare R2.");

      if (response.status === 404) {
        this.cloudflareMisses.add(gameKey);
        return "";
      }
      if (!response.ok) {
        throw new Error(`Cloudflare R2 respondió con HTTP ${response.status} al descargar la portada.`);
      }
      const bytes = await readImageBody(response);
      const detectedType = detectImageType(bytes);
      if (!detectedType) {
        this.cloudflareMisses.add(gameKey);
        return "";
      }
      const [, imageType] = detectedType;
      const currentCover = this.coverUrl(game);
      if (currentCover) return currentCover;

      const filename = `${gameKey}.${imageType.extension}`;
      const destination = path.join(this.coversDirectory, filename);
      const temporaryPath = `${destination}.${randomUUID()}.tmp`;
      try {
        await fs.writeFile(temporaryPath, bytes, { flag: "wx" });
        await fs.rename(temporaryPath, destination);
      } catch (error) {
        await fs.rm(temporaryPath, { force: true });
        throw error;
      }

      this.state.covers[gameKey] = {
        filename,
        source: "cloudflare-r2",
        sourceId: game.img,
        sourceTitle: game.name || game.img,
        platform: game.consoleName || game.consoleId || "",
        savedAt: new Date().toISOString()
      };
      await this.persist();
      return this.coverUrl(game);
    })();
    this.cloudflareCoverLoads.set(gameKey, operation);
    try {
      return await operation;
    } finally {
      this.cloudflareCoverLoads.delete(gameKey);
    }
  }

  async loadAutoCover(game, { screenScraperCredentials = null } = {}) {
    const existing = this.coverUrl(game);
    if (existing) return existing;

    let primaryError = null;
    if (this.cloudflareCoversBaseUrl) {
      try {
        const cloudflareCover = await this.loadCloudflareCover(game);
        if (cloudflareCover) return cloudflareCover;
      } catch (error) {
        primaryError = error;
        console.warn("No se pudo descargar la portada desde Cloudflare R2.", error);
      }
    } else {
      try {
        const libretroCover = await this.loadLibretroCover(game);
        if (libretroCover) return libretroCover;
      } catch (error) {
        primaryError = error;
      }
    }

    if (normalizeScreenScraperCredentials(screenScraperCredentials)) {
      try {
        const screenScraperCover = await this.loadScreenScraperCover(game, screenScraperCredentials);
        if (screenScraperCover) return screenScraperCover;
        return "";
      } catch (error) {
        if (primaryError) throw error;
        console.warn("No se pudo consultar ScreenScraper como segunda opción automática.", error);
        return "";
      }
    }

    if (primaryError) throw primaryError;
    return "";
  }

  async searchLibretro(game, query, { refresh = false } = {}) {
    const cleanedQuery = typeof query === "string" ? query.trim().slice(0, 160) : "";
    if (!cleanedQuery) throw new TypeError("Escribe un nombre para buscar la portada.");
    const key = libretroSearchCacheKey(game.consoleId, cleanedQuery);
    const cached = this.state.libretroSearches[key];
    if (cached && !refresh) return {
      results: this.previewResults("libretro", key, cached.results),
      cached: true,
      system: cached.system
    };

    const index = await this.getLibretroIndex(game, refresh);
    const results = index
      ? index.paths
        .map(imagePath => {
          const title = path.posix.basename(imagePath).replace(/\.(png|jpe?g|webp)$/i, "");
          return {
            id: hash(imagePath),
            title,
            platform: index.module.path,
            year: "",
            imageUrl: buildLibretroImageUrl(index.module, imagePath),
            score: scoreLibretroTitle(cleanedQuery, title, game)
          };
        })
        .filter(result => result.score > 0)
        .sort((a, b) => b.score - a.score
          || libretroRegionPriority(a.title) - libretroRegionPriority(b.title)
          || a.title.localeCompare(b.title, "en"))
        .slice(0, 15)
      : [];
    this.state.libretroSearches[key] = {
      consoleId: game.consoleId,
      query: cleanedQuery,
      system: index ? index.module.path : "",
      results,
      searchedAt: new Date().toISOString()
    };
    await this.persist();
    return { results: this.previewResults("libretro", key, results), cached: false, system: index?.module.path || "" };
  }

  async searchScreenScraper(game, query, rawCredentials, { refresh = false } = {}) {
    const cleanedQuery = typeof query === "string" ? query.trim().slice(0, 160) : "";
    if (!cleanedQuery) throw new TypeError("Escribe un nombre para buscar la portada.");
    const key = screenScraperSearchCacheKey(game.consoleId, cleanedQuery);
    const cached = this.state.screenScraperSearches[key];
    if (cached && !refresh) {
      return {
        results: this.previewResults("screenscraper", key, cached.results),
        cached: true
      };
    }

    const credentials = normalizeScreenScraperCredentials(rawCredentials);
    if (!credentials) {
      throw new Error("Configura tus credenciales de ScreenScraper antes de buscar portadas nuevas.");
    }

    const systemId = await this.getScreenScraperSystemId(game, credentials);
    let payload = await this.runScreenScraperTask(() => this.requestScreenScraperJson("jeuRecherche.php", credentials, {
      systemeid: systemId,
      recherche: cleanedQuery
    }, { allowNotFound: true }));
    let gamesList = Array.isArray(payload?.response?.jeux) ? payload.response.jeux : [];

    if (!gamesList.length && systemId) {
      payload = await this.runScreenScraperTask(() => this.requestScreenScraperJson("jeuRecherche.php", credentials, {
        recherche: cleanedQuery
      }, { allowNotFound: true }));
      gamesList = Array.isArray(payload?.response?.jeux) ? payload.response.jeux : [];
    }

    const seenIds = new Set();
    const results = [];
    for (const candidate of gamesList) {
      const media = pickScreenScraperBoxArt(candidate);
      if (!media) continue;
      const id = String(candidate?.id || hash(media.url));
      if (seenIds.has(id)) continue;
      seenIds.add(id);
      const names = getScreenScraperGameNames(candidate);
      results.push({
        id,
        title: names[0] || cleanedQuery,
        platform: typeof candidate?.systeme?.text === "string" ? candidate.systeme.text : "",
        year: extractScreenScraperYear(candidate?.dates),
        imageUrl: media.url
      });
      if (results.length >= 15) break;
    }

    this.state.screenScraperSearches[key] = {
      consoleId: game.consoleId,
      query: cleanedQuery,
      results,
      searchedAt: new Date().toISOString()
    };
    await this.persist();
    return {
      results: this.previewResults("screenscraper", key, results),
      cached: false
    };
  }

  async saveCover(game, query, resultId, provider = "thegamesdb") {
    if (!["libretro", "screenscraper", "thegamesdb"].includes(provider)) throw new TypeError("El origen de la portada no es válido.");
    const gameKey = gameArtworkKey(game);
    const cleanedQuery = String(query || "").trim();
    const key = provider === "libretro"
      ? libretroSearchCacheKey(game.consoleId, cleanedQuery)
      : provider === "screenscraper"
        ? screenScraperSearchCacheKey(game.consoleId, cleanedQuery)
        : searchCacheKey(game.consoleId, cleanedQuery);
    const searchCache = provider === "libretro"
      ? this.state.libretroSearches
      : provider === "screenscraper"
        ? this.state.screenScraperSearches
        : this.state.searches;
    const search = searchCache[key];
    const result = search?.results.find(item => item.id === String(resultId));
    if (!result) throw new Error("La portada seleccionada ya no está disponible en los resultados guardados.");

    const previewKey = provider === "thegamesdb"
      ? hash(`${key}\0${result.id}`)
      : hash(`${provider}\0${key}\0${result.id}`);
    const image = await this.loadOrDownloadImage(previewKey, result.imageUrl, true);
    const filename = image.filename;

    this.state.covers[gameKey] = {
      filename,
      source: provider,
      sourceId: result.id,
      sourceTitle: result.title,
      platform: result.platform,
      savedAt: new Date().toISOString()
    };
    delete this.state.screenScraperMisses[gameKey];
    await this.persist();
    return `vickymianbox-cover://${gameKey}?v=${encodeURIComponent(filename)}`;
  }

  previewResults(provider, key, results) {
    return results.map(result => ({
      ...result,
      imageUrl: `vickymianbox-cover://preview/${provider}/${key}/${encodeURIComponent(result.id)}`
    }));
  }

  async readPreview(provider, searchKey, resultId) {
    const validResultId = provider === "libretro"
      ? /^[a-f0-9]{64}$/.test(resultId)
      : provider === "screenscraper"
        ? /^(?:\d+|[a-f0-9]{64})$/.test(resultId)
        : /^\d+$/.test(resultId);
    if (!["libretro", "screenscraper", "thegamesdb"].includes(provider) || !/^[a-f0-9]{64}$/.test(searchKey) || !validResultId) return null;
    const searchCache = provider === "libretro"
      ? this.state.libretroSearches
      : provider === "screenscraper"
        ? this.state.screenScraperSearches
        : this.state.searches;
    const search = searchCache[searchKey];
    const result = search?.results.find(item => item.id === resultId);
    if (!result) return null;
    const previewKey = provider === "thegamesdb"
      ? hash(`${searchKey}\0${result.id}`)
      : hash(`${provider}\0${searchKey}\0${result.id}`);
    const image = await this.loadOrDownloadImage(previewKey, result.imageUrl, true);
    return { bytes: image.bytes, contentType: image.contentType };
  }

  async loadOrDownloadImage(previewKey, sourceUrl, savePreview) {
    const cached = this.state.previews[previewKey];
    if (cached && /^[a-f0-9]{64}\.(jpg|png|webp)$/.test(cached.filename)) {
      try {
        return {
          bytes: await fs.readFile(path.join(this.coversDirectory, cached.filename)),
          filename: cached.filename,
          contentType: cached.contentType
        };
      } catch (error) {
        if (error.code !== "ENOENT") throw error;
      }
    }

    let imageUrl = validateImageUrl(sourceUrl);
    let response;
    for (let redirects = 0; redirects <= 3; redirects += 1) {
      response = await this.request(imageUrl, {
        signal: AbortSignal.timeout(20000),
        redirect: "manual"
      }, "No se pudo conectar para descargar la portada.");
      const location = response.headers.get("location");
      if (![301, 302, 303, 307, 308].includes(response.status) || !location) break;
      if (redirects === 3) {
        await response.body?.cancel();
        throw new Error("El servidor realizó demasiadas redirecciones al descargar la portada.");
      }
      const nextUrl = new URL(location, imageUrl).toString();
      await response.body?.cancel();
      imageUrl = validateImageUrl(nextUrl);
    }
    if (!response.ok) {
      const error = new Error(`No se pudo descargar la portada (HTTP ${response.status}).`);
      error.statusCode = response.status;
      throw error;
    }
    const bytes = await readImageBody(response);
    const detectedType = detectImageType(bytes);
    if (!detectedType) throw new Error("El servidor devolvió una imagen en un formato no compatible.");
    const [contentType, imageType] = detectedType;

    const filename = `${hash(bytes)}.${imageType.extension}`;
    const imagePath = path.join(this.coversDirectory, filename);
    try {
      await fs.writeFile(imagePath, bytes, { flag: "wx" });
    } catch (error) {
      if (error.code !== "EEXIST") throw error;
    }
    if (savePreview) {
      this.state.previews[previewKey] = { filename, contentType };
      await this.persist();
    }
    return { bytes, filename, contentType };
  }

  async readCover(gameKey) {
    if (!/^[a-f0-9]{64}$/.test(gameKey)) return null;
    const cover = this.state.covers[gameKey];
    if (!cover || !/^[a-f0-9]{64}\.(jpg|png|webp)$/.test(cover.filename)) return null;
    const contentType = Object.entries(imageTypes).find(([, type]) => type.extension === path.extname(cover.filename).slice(1))?.[0];
    if (!contentType) return null;
    return { bytes: await fs.readFile(path.join(this.coversDirectory, cover.filename)), contentType };
  }

  persist() {
    const operation = this.writeQueue.then(async () => {
      const temporaryPath = path.join(this.directory, `cache-${randomUUID()}.tmp`);
      try {
        await fs.writeFile(temporaryPath, JSON.stringify({ version: 1, ...this.state }), "utf8");
        await fs.rename(temporaryPath, this.indexPath);
      } catch (error) {
        await fs.rm(temporaryPath, { force: true });
        throw error;
      }
    });
    this.writeQueue = operation.catch(() => {});
    return operation;
  }
}

module.exports = {
  ArtworkStore,
  buildCloudflareCoverUrl,
  findLibretroModule,
  findScreenScraperSystem,
  gameArtworkKey,
  parseLibretroModules,
  parseScreenScraperSystems,
  pickScreenScraperBoxArt
};

const fs = require("node:fs/promises");
const path = require("node:path");

const knownConsoles = {
  snes: ["Super Nintendo", "SNES"],
  nes: ["Nintendo Entertainment System", "NES"],
  megadrive: ["Sega Mega Drive", "Mega Drive"],
  genesis: ["Sega Genesis", "Genesis"],
  gameboy: ["Game Boy", "Game Boy"],
  gb: ["Game Boy", "GB"],
  gba: ["Game Boy Advance", "GBA"],
  n64: ["Nintendo 64", "N64"],
  ps1: ["PlayStation", "PS1"]
};

const genreStyles = [
  { pattern: /acción|beat ['’]em up/i, theme: "action", icon: "⚔" },
  { pattern: /puzle|puzzle/i, theme: "puzzle", icon: "▧" },
  { pattern: /shooter|matamarcianos/i, theme: "shooter", icon: "✦" },
  { pattern: /plataformas|corre y salta/i, theme: "platform", icon: "◈" },
  { pattern: /rpg|aventura/i, theme: "adventure", icon: "♜" },
  { pattern: /carreras/i, theme: "racing", icon: "➤" },
  { pattern: /deportes/i, theme: "sports", icon: "◉" },
  { pattern: /estrategia/i, theme: "strategy", icon: "▦" }
];

const languageLabels = {
  br: "Portugués (Brasil)",
  cn: "Chino",
  de: "Alemán",
  en: "Inglés",
  es: "Español",
  fi: "Finés",
  fr: "Francés",
  id: "Indonesio",
  in: "Indonesio",
  it: "Italiano",
  ja: "Japonés",
  jp: "Japonés",
  ko: "Coreano",
  kr: "Coreano",
  nl: "Neerlandés",
  no: "Noruego",
  pt: "Portugués",
  ru: "Ruso",
  sv: "Sueco",
  sw: "Sueco"
};

function normalizeLanguages(value) {
  if (typeof value !== "string") return [];
  return [...new Set(value.split(",")
    .map(language => language.trim())
    .filter(Boolean)
    .map(language => languageLabels[language.toLowerCase()] || language))];
}

function consoleLabel(id) {
  if (knownConsoles[id]) return knownConsoles[id][0];
  return id.split(/[-_]/).filter(Boolean).map(part => part[0].toUpperCase() + part.slice(1)).join(" ");
}

function consoleShortLabel(id) {
  return knownConsoles[id] ? knownConsoles[id][1] : consoleLabel(id);
}

function parseSafeHttpUrl(value) {
  if (typeof value !== "string" || !value.trim()) return "";
  try {
    const parsedUrl = new URL(value.trim());
    if (["http:", "https:"].includes(parsedUrl.protocol) && !parsedUrl.username && !parsedUrl.password) {
      return parsedUrl.toString();
    }
  } catch {
    return "";
  }
  return "";
}

function getSuggestedDownloadFilename(file, torrentFilePath, isTorrent, ext) {
  if (isTorrent && torrentFilePath) {
    const torrentBase = torrentFilePath.split(/[\\/]+/).filter(Boolean).pop();
    if (torrentBase) return torrentBase;
  }
  const base = file.split(/[\\/]+/).filter(Boolean).pop() || "";
  if (isTorrent && /\.torrent$/i.test(base)) {
    const stripped = base.replace(/\.torrent$/i, "");
    if (stripped) return stripped;
  }
  if (base) return base;
  return ext ? `descarga${ext}` : "";
}

function normalizeGame(raw, consoleId, lineNumber) {
  if (!raw || typeof raw !== "object" || Array.isArray(raw)) {
    throw new TypeError("Se esperaba un objeto JSON.");
  }

  const name = typeof raw.n === "string" ? raw.n.trim() : "";
  const file = typeof raw.p === "string" ? raw.p.trim() : "";
  const fileParts = file.split(/[\\/]+/).filter(Boolean);
  const category = fileParts.length > 1 ? fileParts[0] : "";
  const downloadUrl = Array.isArray(raw.urls) ? raw.urls.find(item => item && typeof item.u === "string")?.u : "";
  const url = parseSafeHttpUrl(downloadUrl);
  const isTorrent = Boolean(raw.torrent);
  const torrentFilePath = typeof raw.t === "string" ? raw.t.trim() : "";
  const torrentUrl = parseSafeHttpUrl(raw.tu) || (isTorrent ? url : "");
  const rawSize = Number(raw.size_bytes ?? (Array.isArray(raw.urls) ? raw.urls[0]?.size_bytes : 0));
  const sizeBytes = Number.isSafeInteger(rawSize) && rawSize > 0 ? rawSize : 0;
  const ext = typeof raw.ext === "string" ? raw.ext.trim() : "";
  const img = typeof raw.img === "string" ? raw.img.trim().replace(/[^a-zA-Z0-9._-]/g, "") : "";
  const downloadFilename = getSuggestedDownloadFilename(file, torrentFilePath, isTorrent, ext);

  const rawYear = raw.anio === undefined || raw.anio === null ? "" : String(raw.anio).trim();
  const parsedYear = Number(rawYear);
  const year = Number.isInteger(parsedYear) && parsedYear >= 1970 && parsedYear <= 2100 ? parsedYear : "";

  const genre = typeof raw.genero === "string" ? raw.genero.trim() : "";
  const style = genreStyles.find(item => item.pattern.test(genre)) || { theme: "default", icon: "▦" };
  const languages = normalizeLanguages(raw.idioma);
  const regionCode = typeof raw.region === "string" ? raw.region.toLowerCase() : "";

  return {
    id: `${consoleId}:${lineNumber}`,
    name,
    file,
    downloadFilename,
    category,
    url,
    isTorrent,
    torrentUrl,
    torrentFilePath,
    sizeBytes,
    img,
    description: typeof raw.desc === "string" ? raw.desc : "",
    players: typeof raw.jugadores === "string" || typeof raw.jugadores === "number" ? String(raw.jugadores) : "",
    genre,
    developer: typeof raw.desarrollador === "string" ? raw.desarrollador : "",
    publisher: typeof raw.editor === "string" ? raw.editor : "",
    region: { wr: "World", us: "USA", jp: "Japón", eu: "Europa", kr: "Corea", cn: "China", ru: "Rusia" }[regionCode]
      || (typeof raw.region === "string" ? raw.region : ""),
    language: languages.join(", "),
    languages,
    year,
    consoleId,
    consoleName: consoleLabel(consoleId),
    consoleShortName: consoleShortLabel(consoleId),
    icon: style.icon,
    theme: style.theme
  };
}

function normalizeConsoleId(filename) {
  return path.basename(filename, path.extname(filename)).toLowerCase().replace(/[^a-z0-9_-]/g, "");
}

function countNonEmptyLines(buffer) {
  let count = 0;
  let hasContent = false;
  let start = 0;
  if (buffer.length >= 3 && buffer[0] === 0xef && buffer[1] === 0xbb && buffer[2] === 0xbf) {
    start = 3;
  }
  for (let i = start; i < buffer.length; i += 1) {
    const byte = buffer[i];
    if (byte === 0x0a) {
      if (hasContent) {
        count += 1;
        hasContent = false;
      }
    } else if (byte !== 0x0d && byte !== 0x20 && byte !== 0x09) {
      hasContent = true;
    }
  }
  if (hasContent) count += 1;
  return count;
}

async function listCatalogFiles(directory) {
  const entries = await fs.readdir(directory, { withFileTypes: true });
  return entries
    .filter(entry => entry.isFile() && path.extname(entry.name).toLowerCase() === ".txt")
    .map(entry => entry.name)
    .sort((a, b) => a.localeCompare(b, "es"));
}

async function parseCatalogFile(filePath, consoleId, filename) {
  const games = [];
  const errors = [];
  let content;
  try {
    content = (await fs.readFile(filePath, "utf8")).replace(/^\uFEFF/, "");
  } catch (error) {
    errors.push(`${filename}: no se pudo leer (${error.message}).`);
    return { games, errors, validCount: 0 };
  }

  let validCount = 0;
  const lines = content.split(/\r?\n/);
  for (let index = 0; index < lines.length; index += 1) {
    const line = lines[index].trim();
    if (!line) continue;

    try {
      const game = normalizeGame(JSON.parse(line), consoleId, index + 1);
      games.push(game);
      validCount += 1;
    } catch (error) {
      errors.push(`${filename}:${index + 1}: ${error.message}`);
    }
  }

  if (validCount === 0) {
    errors.push(`${filename}: no contiene juegos válidos.`);
  }
  return { games, errors, validCount };
}

async function listCatalogConsoles(directory) {
  const catalogFiles = await listCatalogFiles(directory);
  const consoles = [];
  const errors = [];

  for (const filename of catalogFiles) {
    const consoleId = normalizeConsoleId(filename);
    if (!consoleId) {
      errors.push(`${filename}: nombre de consola no válido.`);
      continue;
    }
    try {
      const buffer = await fs.readFile(path.join(directory, filename));
      const count = countNonEmptyLines(buffer);
      if (count > 0) {
        consoles.push({ id: consoleId, name: consoleLabel(consoleId), count, filename });
      } else {
        errors.push(`${filename}: no contiene juegos válidos.`);
      }
    } catch (error) {
      errors.push(`${filename}: no se pudo leer (${error.message}).`);
    }
  }

  return { consoles, errors };
}

async function loadConsoleCatalog(directory, targetConsoleId) {
  const normalizedTarget = String(targetConsoleId || "").toLowerCase().replace(/[^a-z0-9_-]/g, "");
  if (!normalizedTarget) {
    throw new TypeError("El identificador de consola no es válido.");
  }
  const catalogFiles = await listCatalogFiles(directory);
  const filename = catalogFiles.find(file => normalizeConsoleId(file) === normalizedTarget);
  if (!filename) {
    throw new Error(`No se encontró el catálogo de la consola "${normalizedTarget}".`);
  }
  const { games, errors, validCount } = await parseCatalogFile(
    path.join(directory, filename),
    normalizedTarget,
    filename
  );
  return {
    console: { id: normalizedTarget, name: consoleLabel(normalizedTarget), count: validCount },
    games,
    errors
  };
}

async function loadCatalogDirectory(directory) {
  const catalogFiles = await listCatalogFiles(directory);
  const games = [];
  const consoles = [];
  const errors = [];

  for (const filename of catalogFiles) {
    const consoleId = normalizeConsoleId(filename);
    if (!consoleId) {
      errors.push(`${filename}: nombre de consola no válido.`);
      continue;
    }

    const result = await parseCatalogFile(path.join(directory, filename), consoleId, filename);
    games.push(...result.games);
    errors.push(...result.errors);
    if (result.validCount > 0) {
      consoles.push({ id: consoleId, name: consoleLabel(consoleId), count: result.validCount });
    }
  }

  return { games, consoles, errors };
}

module.exports = {
  consoleLabel,
  listCatalogConsoles,
  loadCatalogDirectory,
  loadConsoleCatalog,
  normalizeConsoleId,
  parseCatalogFile
};

const crypto = require("node:crypto");
const fs = require("node:fs/promises");
const path = require("node:path");

const DEFAULT_MANIFEST_PATH = path.join(__dirname, "..", "config", "systems-runtime.json");

function normalizeKey(value) {
  return String(value || "").trim().toLowerCase().replace(/[^a-z0-9_-]/g, "");
}

function sanitizeSegment(segment) {
  return normalizeKey(segment) || "otros";
}

function normalizeExt(ext) {
  const cleaned = String(ext || "").trim().toLowerCase();
  if (!cleaned) return "";
  return cleaned.startsWith(".") ? cleaned : `.${cleaned}`;
}

function extractExtension(filename) {
  const base = String(filename || "").split(/[\\/]+/).pop() || "";
  const dot = base.lastIndexOf(".");
  if (dot <= 0 || dot === base.length - 1) return "";
  return base.slice(dot).toLowerCase();
}

function normalizeFilename(name) {
  const base = String(name || "").split(/[\\/]+/).pop() || "";
  return base.normalize("NFKC").trim().toLowerCase();
}

function normalizeStem(name) {
  const file = normalizeFilename(name);
  const dot = file.lastIndexOf(".");
  return dot > 0 ? file.slice(0, dot).trim() : file;
}

async function computeFileHash(filePath, algorithm = "md5") {
  const data = await fs.readFile(filePath);
  return crypto.createHash(algorithm).update(data).digest("hex");
}

class SystemRuntimeRegistry {
  constructor(manifest) {
    this.manifest = manifest || { schemaVersion: 1, storage: {}, systems: {} };
    this.storageConfig = {
      romsDir: "roms",
      biosDir: "bios",
      savesDir: "saves",
      statesDir: "states",
      logsDir: "logs",
      ...(this.manifest.storage || {})
    };
    this.canonicalSystems = new Map();
    this.lookupByIdOrAlias = new Map();

    for (const [rawId, spec] of Object.entries(this.manifest.systems || {})) {
      const id = normalizeKey(rawId);
      if (!id) continue;
      const resolved = {
        canonicalId: id,
        name: spec.name || id,
        storageFolder: spec.storageFolder || id,
        extensions: (spec.extensions || []).map(normalizeExt).filter(Boolean),
        extractArchives: spec.extractArchives !== false,
        archiveExtensions: (spec.archiveExtensions || [".zip", ".7z"]).map(normalizeExt).filter(Boolean),
        android: spec.android || { engine: "unsupported" },
        windows: spec.windows || { engine: "unsupported" },
        bios: Array.isArray(spec.bios) ? spec.bios : [],
        aliases: Array.isArray(spec.aliases) ? spec.aliases : []
      };
      this.canonicalSystems.set(id, resolved);
      this.lookupByIdOrAlias.set(id, resolved);
      const folderKey = normalizeKey(resolved.storageFolder);
      if (folderKey && !this.lookupByIdOrAlias.has(folderKey)) {
        this.lookupByIdOrAlias.set(folderKey, resolved);
      }
      for (const alias of resolved.aliases) {
        const aliasKey = normalizeKey(alias);
        if (aliasKey && !this.lookupByIdOrAlias.has(aliasKey)) {
          this.lookupByIdOrAlias.set(aliasKey, resolved);
        }
      }
    }
  }

  static async fromFile(manifestPath = DEFAULT_MANIFEST_PATH) {
    const raw = await fs.readFile(manifestPath, "utf8");
    return new SystemRuntimeRegistry(JSON.parse(raw));
  }

  allSystems() {
    return [...this.canonicalSystems.values()];
  }

  resolve(consoleId) {
    const key = normalizeKey(consoleId);
    if (!key) return null;
    return this.lookupByIdOrAlias.get(key) || null;
  }

  canonicalConsoleId(consoleId) {
    const resolved = this.resolve(consoleId);
    if (resolved) return resolved.canonicalId;
    return sanitizeSegment(consoleId);
  }

  storageFolderFor(consoleId) {
    const resolved = this.resolve(consoleId);
    return resolved ? resolved.storageFolder : sanitizeSegment(consoleId);
  }

  isRecognizedFile(runtime, filename) {
    const ext = extractExtension(filename);
    if (!ext) return false;
    if (!runtime) return true;
    return runtime.extensions.includes(ext) || runtime.archiveExtensions.includes(ext);
  }
}

class VickymianStorageLayout {
  constructor(baseDataDir, storageConfig = {}) {
    this.baseDataDir = path.resolve(baseDataDir);
    this.config = {
      romsDir: "roms",
      biosDir: "bios",
      savesDir: "saves",
      statesDir: "states",
      logsDir: "logs",
      ...storageConfig
    };
  }

  get romsRootDir() { return path.join(this.baseDataDir, this.config.romsDir); }
  get biosRootDir() { return path.join(this.baseDataDir, this.config.biosDir); }
  get savesRootDir() { return path.join(this.baseDataDir, this.config.savesDir); }
  get statesRootDir() { return path.join(this.baseDataDir, this.config.statesDir); }
  get logsDir() { return path.join(this.baseDataDir, this.config.logsDir); }
  get coresDir() { return path.join(this.baseDataDir, "cores"); }
  get emulatorsDir() { return path.join(this.baseDataDir, "emulators"); }
  get extractCacheDir() { return path.join(this.baseDataDir, "cache", "rom-extract"); }

  romsDir(consoleFolder) { return path.join(this.romsRootDir, sanitizeSegment(consoleFolder)); }
  biosDir(consoleFolder) { return path.join(this.biosRootDir, sanitizeSegment(consoleFolder)); }
  savesDir(consoleFolder) { return path.join(this.savesRootDir, sanitizeSegment(consoleFolder)); }
  statesDir(consoleFolder) { return path.join(this.statesRootDir, sanitizeSegment(consoleFolder)); }

  async ensureBaseDirectories() {
    await Promise.all([
      fs.mkdir(this.romsRootDir, { recursive: true }),
      fs.mkdir(this.biosRootDir, { recursive: true }),
      fs.mkdir(this.savesRootDir, { recursive: true }),
      fs.mkdir(this.statesRootDir, { recursive: true }),
      fs.mkdir(this.logsDir, { recursive: true }),
      fs.mkdir(this.coresDir, { recursive: true }),
      fs.mkdir(this.emulatorsDir, { recursive: true }),
      fs.mkdir(this.extractCacheDir, { recursive: true })
    ]);
  }

  async ensureConsoleDirectories(consoleFolder) {
    await this.ensureBaseDirectories();
    await Promise.all([
      fs.mkdir(this.romsDir(consoleFolder), { recursive: true }),
      fs.mkdir(this.biosDir(consoleFolder), { recursive: true }),
      fs.mkdir(this.savesDir(consoleFolder), { recursive: true }),
      fs.mkdir(this.statesDir(consoleFolder), { recursive: true })
    ]);
  }

  async checkBiosStatus(runtime) {
    if (!runtime || !Array.isArray(runtime.bios)) return [];
    const dir = this.biosDir(runtime.storageFolder);
    const results = [];
    for (const req of runtime.bios) {
      const target = path.join(dir, req.filename);
      try {
        const stat = await fs.stat(target);
        if (!stat.isFile()) throw new Error("not-file");
        const md5Actual = req.md5 ? await computeFileHash(target, "md5") : null;
        const md5Matches = !req.md5 || md5Actual.toLowerCase() === req.md5.toLowerCase();
        results.push({
          requirement: req,
          filePath: target,
          exists: true,
          md5Actual,
          md5Matches,
          isReady: md5Matches
        });
      } catch {
        results.push({
          requirement: req,
          filePath: target,
          exists: false,
          md5Actual: null,
          md5Matches: false,
          isReady: false
        });
      }
    }
    return results;
  }
}

const IGNORED_EXTENSIONS = new Set([
  ".txt", ".nfo", ".md", ".jpg", ".jpeg", ".png", ".webp", ".xml", ".json", ".srm", ".sav", ".state", ".tmp", ".partial"
]);

class LocalLibraryStore {
  constructor(storageLayout, registry) {
    this.storageLayout = storageLayout;
    this.registry = registry;
    this.indexPath = path.join(storageLayout.baseDataDir, "local-library.json");
    this.entries = [];
  }

  async load() {
    try {
      const raw = await fs.readFile(this.indexPath, "utf8");
      const parsed = JSON.parse(raw);
      this.entries = Array.isArray(parsed.entries) ? parsed.entries : [];
    } catch {
      this.entries = [];
    }
    return this.entries;
  }

  async persist() {
    await fs.mkdir(path.dirname(this.indexPath), { recursive: true });
    const tmp = `${this.indexPath}.${process.pid}.tmp`;
    await fs.writeFile(tmp, JSON.stringify({ version: 1, entries: this.entries }, null, 2), "utf8");
    await fs.rename(tmp, this.indexPath);
  }

  async registerLocalRom({ gameId = "", consoleId, title, filePath, sourceKind = "downloaded" }) {
    const absPath = path.resolve(filePath);
    const stat = await fs.stat(absPath);
    const filename = path.basename(absPath);
    const canonical = this.registry.canonicalConsoleId(consoleId);
    const id = `${canonical}:${normalizeFilename(filename)}`;
    const entry = {
      id,
      gameId,
      consoleId: canonical,
      title: title || filename.replace(/\.[^.]+$/, ""),
      filename,
      filePath: absPath,
      sizeBytes: stat.size,
      addedAt: Date.now(),
      sourceKind
    };
    this.entries = [
      entry,
      ...this.entries.filter(item => item.filePath !== absPath && (!gameId || item.gameId !== gameId))
    ];
    await this.persist();
    return entry;
  }

  async scanLocalFolders(extraRoots = []) {
    await this.storageLayout.ensureBaseDirectories();
    const roots = [this.storageLayout.romsRootDir, ...extraRoots.filter(Boolean)];
    const discovered = new Map();

    for (const root of roots) {
      let dirEntries;
      try {
        dirEntries = await fs.readdir(root, { withFileTypes: true });
      } catch {
        continue;
      }
      for (const child of dirEntries) {
        if (!child.isDirectory() || child.name.startsWith(".")) continue;
        const runtime = this.registry.resolve(child.name);
        const consoleId = runtime ? runtime.canonicalId : sanitizeSegment(child.name);
        const consoleDir = path.join(root, child.name);
        let files;
        try {
          files = await fs.readdir(consoleDir, { withFileTypes: true });
        } catch {
          continue;
        }
        for (const f of files) {
          if (!f.isFile() || f.name.startsWith(".")) continue;
          const ext = extractExtension(f.name);
          if (!ext || IGNORED_EXTENSIONS.has(ext)) continue;
          if (runtime && !this.registry.isRecognizedFile(runtime, f.name)) continue;
          const absPath = path.join(consoleDir, f.name);
          const stat = await fs.stat(absPath);
          if (stat.size <= 0) continue;
          discovered.set(absPath, {
            id: `${consoleId}:${normalizeFilename(f.name)}`,
            gameId: "",
            consoleId,
            title: f.name.replace(/\.[^.]+$/, "").replace(/_/g, " "),
            filename: f.name,
            filePath: absPath,
            sizeBytes: stat.size,
            addedAt: stat.mtimeMs || Date.now(),
            sourceKind: "scanned"
          });
        }
      }
    }

    const existingByPath = new Map(this.entries.map(e => [e.filePath, e]));
    const merged = new Map();
    for (const prev of this.entries) {
      if (prev.sourceKind === "downloaded") {
        try {
          const stat = await fs.stat(prev.filePath);
          if (stat.isFile()) merged.set(prev.filePath, prev);
        } catch {
          // archivo eliminado del disco
        }
      }
    }
    let addedCount = 0;
    for (const [absPath, item] of discovered.entries()) {
      const prev = existingByPath.get(absPath);
      if (prev) {
        merged.set(absPath, { ...prev, sizeBytes: item.sizeBytes });
      } else {
        merged.set(absPath, item);
        addedCount += 1;
      }
    }

    this.entries = [...merged.values()].sort((a, b) => (b.addedAt || 0) - (a.addedAt || 0));
    await this.persist();
    return { totalCount: this.entries.length, addedCount };
  }

  findForGame(game) {
    if (!game) return null;
    if (game.id) {
      const byId = this.entries.find(e => e.gameId === game.id);
      if (byId) return byId;
    }
    const consoleId = this.registry.canonicalConsoleId(game.consoleId);
    const candidates = [game.downloadFilename, game.file].filter(Boolean);
    for (const candidate of candidates) {
      const normFile = normalizeFilename(candidate);
      const normStem = normalizeStem(candidate);
      const exact = this.entries.find(e => e.consoleId === consoleId && normalizeFilename(e.filename) === normFile);
      if (exact) return exact;
      const byStem = this.entries.find(e => e.consoleId === consoleId && normalizeStem(e.filename) === normStem);
      if (byStem) return byStem;
    }
    return null;
  }
}

module.exports = {
  DEFAULT_MANIFEST_PATH,
  LocalLibraryStore,
  SystemRuntimeRegistry,
  VickymianStorageLayout,
  computeFileHash,
  extractExtension,
  normalizeFilename,
  normalizeKey,
  normalizeStem,
  sanitizeSegment
};

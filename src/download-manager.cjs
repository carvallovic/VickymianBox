const fs = require("node:fs/promises");
const path = require("node:path");
const { randomUUID } = require("node:crypto");
const { downloadToFile, getSafeFilename, validateDownloadUrl } = require("./download.cjs");
const { downloadTorrentFileToDestination } = require("./torrent-download.cjs");

const activeStatuses = new Set(["downloading", "pausing", "finalizing", "cancelling"]);
const incompleteStatuses = new Set([...activeStatuses, "paused"]);
const persistedStatuses = new Set(["paused", "downloading", "pausing", "finalizing", "cancelling", "completed", "cancelled"]);
const legacyPartialSuffix = ".pixel-vault.partial";

const SPEED_WINDOW_MS = 10000;
const STALL_DISPLAY_MS = 5000;

function createProgressEstimator(initialBytes = 0, nowFn = Date.now) {
  const startTime = nowFn();
  let samples = [{ time: startTime, bytes: initialBytes }];
  let lastBytes = initialBytes;
  let lastByteTime = startTime;

  return progress => {
    const now = nowFn();
    const downloadedBytes = Number.isFinite(progress.downloadedBytes) ? progress.downloadedBytes : lastBytes;
    const totalBytes = Number.isFinite(progress.totalBytes) ? progress.totalBytes : 0;

    if (downloadedBytes < lastBytes) {
      samples = [{ time: now, bytes: downloadedBytes }];
      lastBytes = downloadedBytes;
      lastByteTime = now;
    } else if (downloadedBytes > lastBytes) {
      lastBytes = downloadedBytes;
      lastByteTime = now;
      const tail = samples[samples.length - 1];
      if (samples.length > 1 && now - tail.time < 200) {
        tail.time = now;
        tail.bytes = downloadedBytes;
      } else {
        samples.push({ time: now, bytes: downloadedBytes });
      }
    }

    const cutoff = now - SPEED_WINDOW_MS;
    while (samples.length > 2 && samples[1].time <= cutoff) {
      samples.shift();
    }

    const silentMs = now - lastByteTime;
    const stalled = silentMs >= STALL_DISPLAY_MS && (totalBytes === 0 || downloadedBytes < totalBytes);
    let speed = 0;

    if (!stalled) {
      const oldest = samples[0];
      const spanSec = (now - oldest.time) / 1000;
      const deltaBytes = Math.max(0, downloadedBytes - oldest.bytes);
      if (spanSec >= 0.5 && deltaBytes > 0) {
        speed = deltaBytes / spanSec;
      } else if (Number.isFinite(progress.downloadSpeed) && progress.downloadSpeed > 0) {
        speed = progress.downloadSpeed;
      }
    }

    const remainingBytes = Math.max(0, totalBytes - downloadedBytes);
    const etaSeconds = totalBytes > 0 && remainingBytes === 0
      ? 0
      : totalBytes > 0 && speed > 0
        ? Math.ceil(remainingBytes / speed)
        : null;

    return {
      downloadSpeed: Math.round(speed),
      etaSeconds,
      stalled
    };
  };
}

class DownloadManager {
  constructor(statePath, safeStorage, { torrentCacheDir = "" } = {}) {
    this.statePath = statePath;
    this.safeStorage = safeStorage;
    this.torrentCacheDir = torrentCacheDir || path.join(path.dirname(statePath), "torrents");
    this.records = new Map();
    this.tasks = new Map();
    this.persistTail = Promise.resolve();
  }

  partialPath(record) {
    return `${record.destination}.vickymianbox.partial`;
  }

  torrentStagingPath(record) {
    return `${record.destination}.vickymianbox.torrent.partial`;
  }

  legacyPartialPath(record) {
    return `${record.destination}${legacyPartialSuffix}`;
  }

  async migrateLegacyPartial(record) {
    const partialPath = this.partialPath(record);
    try {
      await fs.access(partialPath);
      return;
    } catch (error) {
      if (error.code !== "ENOENT") throw error;
    }

    try {
      await fs.rename(this.legacyPartialPath(record), partialPath);
    } catch (error) {
      if (error.code !== "ENOENT") throw error;
    }
  }

  publicRecord(record) {
    return {
      id: record.id,
      name: record.name,
      filename: record.filename,
      downloadType: record.downloadType || "http",
      status: record.status,
      downloadedBytes: record.downloadedBytes,
      totalBytes: record.totalBytes,
      error: record.error || "",
      createdAt: record.createdAt
    };
  }

  get(id) {
    const record = this.records.get(id);
    return record ? this.publicRecord(record) : null;
  }

  getPrivate(id) {
    return this.records.get(id) || null;
  }

  list() {
    return [...this.records.values()]
      .sort((left, right) => right.createdAt - left.createdAt)
      .map(record => this.publicRecord(record));
  }

  async initialize() {
    let encrypted;
    try {
      encrypted = await fs.readFile(this.statePath);
    } catch (error) {
      if (error.code === "ENOENT") return;
      throw error;
    }
    if (!this.safeStorage.isEncryptionAvailable()) {
      throw new Error("El almacenamiento cifrado no está disponible para recuperar las descargas.");
    }

    let saved;
    try {
      saved = JSON.parse(this.safeStorage.decryptString(encrypted));
    } catch (error) {
      throw new Error(`No se pudo descifrar la cola de descargas guardada: ${error.message}`);
    }
    if (!Array.isArray(saved)) throw new Error("La cola de descargas guardada tiene un formato no válido.");

    let changed = false;
    for (const item of saved) {
      if (!item || typeof item !== "object"
        || typeof item.id !== "string"
        || typeof item.destination !== "string"
        || !path.isAbsolute(item.destination)
        || typeof item.name !== "string"
        || typeof item.filename !== "string"
        || !persistedStatuses.has(item.status)
        || !Number.isFinite(item.createdAt)) {
        throw new Error("La cola de descargas guardada contiene un registro no válido.");
      }

      const record = {
        id: item.id,
        url: validateDownloadUrl(item.url),
        destination: path.resolve(item.destination),
        name: item.name,
        filename: getSafeFilename(item.filename),
        downloadType: item.downloadType === "torrent" ? "torrent" : "http",
        torrentFilePath: typeof item.torrentFilePath === "string" ? item.torrentFilePath : "",
        status: item.status,
        downloadedBytes: Number.isSafeInteger(item.downloadedBytes) && item.downloadedBytes >= 0 ? item.downloadedBytes : 0,
        totalBytes: Number.isSafeInteger(item.totalBytes) && item.totalBytes >= 0 ? item.totalBytes : 0,
        error: typeof item.error === "string" ? item.error : "",
        etag: typeof item.etag === "string" ? item.etag : "",
        lastModified: typeof item.lastModified === "string" ? item.lastModified : "",
        destinationSnapshot: item.destinationSnapshot && typeof item.destinationSnapshot === "object"
          ? item.destinationSnapshot
          : null,
        createdAt: item.createdAt
      };

      if (record.status === "cancelled" || record.status === "completed") {
        await fs.rm(this.partialPath(record), { force: true });
        await fs.rm(this.legacyPartialPath(record), { force: true });
        await fs.rm(this.torrentStagingPath(record), { recursive: true, force: true });
        if (record.status === "cancelled") record.downloadedBytes = 0;
      } else if (record.downloadType !== "torrent") {
        await this.migrateLegacyPartial(record);
      }

      if (record.status === "finalizing") {
        try {
          const target = await fs.stat(record.destination);
          const previous = record.destinationSnapshot;
          const targetChanged = !previous
            || target.size !== previous.size
            || target.mtimeMs !== previous.mtimeMs
            || String(target.ino) !== previous.ino;
          if (targetChanged && record.totalBytes > 0 && target.size === record.totalBytes) {
            record.status = "completed";
            record.downloadedBytes = target.size;
            await fs.rm(this.partialPath(record), { force: true });
            await fs.rm(this.torrentStagingPath(record), { recursive: true, force: true });
          } else {
            record.status = "paused";
          }
        } catch (error) {
          if (error.code !== "ENOENT") throw error;
          record.status = "paused";
        }
        changed = true;
      } else if (activeStatuses.has(record.status)) {
        record.status = "paused";
        changed = true;
      }

      if (record.status !== "cancelled") {
        if (record.downloadType === "torrent") {
          if (record.status !== "completed") {
            try {
              const stagingStat = await fs.stat(this.torrentStagingPath(record));
              if (!stagingStat.isDirectory()) record.downloadedBytes = 0;
            } catch (error) {
              if (error.code !== "ENOENT") throw error;
              record.downloadedBytes = 0;
            }
          }
        } else {
          try {
            record.downloadedBytes = (await fs.stat(this.partialPath(record))).size;
          } catch (error) {
            if (error.code !== "ENOENT") throw error;
            if (record.status !== "completed") record.downloadedBytes = 0;
          }
        }
      }
      this.records.set(record.id, record);
    }
    if (changed) await this.persist();
  }

  async create({ id, url, destination, name, filename, downloadType = "http", torrentFilePath = "", totalBytes = 0 }) {
    if (typeof id !== "string" || !id || this.records.has(id)) {
      throw new TypeError("El identificador de descarga no es válido o ya está en uso.");
    }
    const normalizedUrl = validateDownloadUrl(url);
    if (typeof destination !== "string" || !path.isAbsolute(destination)) {
      throw new TypeError("La ubicación de descarga no es válida.");
    }
    const resolvedDestination = path.resolve(destination);
    const activeDestination = [...this.records.values()].some(record =>
      path.resolve(record.destination).toLowerCase() === resolvedDestination.toLowerCase()
      && incompleteStatuses.has(record.status));
    if (activeDestination) throw new Error("Ya hay una descarga en curso o pausada para ese archivo.");

    let destinationSnapshot = null;
    try {
      const existing = await fs.stat(resolvedDestination);
      destinationSnapshot = {
        size: existing.size,
        mtimeMs: existing.mtimeMs,
        ino: String(existing.ino)
      };
    } catch (error) {
      if (error.code !== "ENOENT") throw error;
    }

    const record = {
      id,
      url: normalizedUrl,
      destination: resolvedDestination,
      name: typeof name === "string" && name.trim() ? name.trim() : getSafeFilename(filename),
      filename: getSafeFilename(filename),
      downloadType: downloadType === "torrent" ? "torrent" : "http",
      torrentFilePath: typeof torrentFilePath === "string" ? torrentFilePath.trim() : "",
      status: "paused",
      downloadedBytes: 0,
      totalBytes: Number.isSafeInteger(totalBytes) && totalBytes > 0 ? totalBytes : 0,
      error: "",
      etag: "",
      lastModified: "",
      destinationSnapshot,
      createdAt: Date.now()
    };
    this.records.set(id, record);
    try {
      await this.persist();
    } catch (error) {
      this.records.delete(id);
      throw error;
    }
    return this.publicRecord(record);
  }

  persist() {
    const operation = this.persistTail.then(async () => {
      if (!this.safeStorage.isEncryptionAvailable()) {
        throw new Error("El almacenamiento cifrado no está disponible para guardar la cola de descargas.");
      }
      const serializable = [...this.records.values()].map(record => ({
        id: record.id,
        url: record.url,
        destination: record.destination,
        name: record.name,
        filename: record.filename,
        downloadType: record.downloadType || "http",
        torrentFilePath: record.torrentFilePath || "",
        status: record.status,
        downloadedBytes: record.downloadedBytes,
        totalBytes: record.totalBytes,
        error: record.error,
        etag: record.etag,
        lastModified: record.lastModified,
        destinationSnapshot: record.destinationSnapshot,
        createdAt: record.createdAt
      }));
      const encrypted = this.safeStorage.encryptString(JSON.stringify(serializable));
      await fs.mkdir(path.dirname(this.statePath), { recursive: true });
      const temporaryPath = `${this.statePath}.${randomUUID()}.tmp`;
      try {
        await fs.writeFile(temporaryPath, encrypted, { flag: "wx" });
        await fs.rename(temporaryPath, this.statePath);
      } catch (error) {
        await fs.rm(temporaryPath, { force: true });
        throw error;
      }
    });
    this.persistTail = operation.catch(() => {});
    return operation;
  }

  notify(callback, record) {
    if (!callback) return;
    try {
      callback(this.publicRecord(record));
    } catch (error) {
      console.error("No se pudo actualizar la interfaz de descargas.", error);
    }
  }

  async start(id, { archiveCookie = "", ensureArchiveCookie, refreshArchiveCookie, onUpdate, onProgress, torrentOptions } = {}) {
    const record = this.records.get(id);
    if (!record) throw new Error("No se encontró la descarga guardada.");
    const runningTask = this.tasks.get(id);
    if (runningTask) return runningTask.promise;
    if (record.status === "completed") return this.publicRecord(record);

    const task = {
      controller: new AbortController(),
      pauseRequested: false,
      cancelRequested: false,
      promise: null
    };
    this.tasks.set(id, task);
    record.status = "downloading";
    record.error = "";
    task.promise = this.run(record, task, { archiveCookie, ensureArchiveCookie, refreshArchiveCookie, onUpdate, onProgress, torrentOptions });
    return task.promise;
  }

  async run(record, task, callbacks) {
    const { onUpdate, onProgress } = callbacks;
    const estimateProgress = createProgressEstimator(record.downloadedBytes);
    let lastPeers = undefined;
    const emitProgress = progress => {
      record.downloadedBytes = progress.downloadedBytes;
      record.totalBytes = progress.totalBytes;
      if (Number.isFinite(progress.peers)) lastPeers = progress.peers;
      const metrics = estimateProgress(progress);
      onProgress?.({
        ...this.publicRecord(record),
        ...progress,
        ...(Number.isFinite(lastPeers) ? { peers: lastPeers } : {}),
        ...metrics
      });
    };
    const heartbeatTimer = onProgress
      ? setInterval(() => {
        if (record.status !== "downloading") return;
        emitProgress({
          downloadedBytes: record.downloadedBytes,
          totalBytes: record.totalBytes
        });
      }, 1000)
      : null;
    if (heartbeatTimer && typeof heartbeatTimer.unref === "function") heartbeatTimer.unref();
    try {
      await this.persist();
      this.notify(onUpdate, record);

      let result;
      if (record.downloadType === "torrent") {
        result = await downloadTorrentFileToDestination(
          record.url,
          record.torrentFilePath,
          record.destination,
          emitProgress,
          {
            stagingDir: this.torrentStagingPath(record),
            torrentCacheDir: this.torrentCacheDir,
            expectedSizeBytes: record.totalBytes,
            signal: task.controller.signal,
            keepPartial: true,
            onResponse: async metadata => {
              record.totalBytes = metadata.totalBytes;
              if (Number.isSafeInteger(metadata.downloadedBytes) && metadata.downloadedBytes >= 0) {
                record.downloadedBytes = metadata.downloadedBytes;
              }
              await this.persist();
              this.notify(onUpdate, record);
            },
            onCheckpoint: async progress => {
              record.downloadedBytes = progress.downloadedBytes;
              record.totalBytes = progress.totalBytes;
              await this.persist();
            },
            onBeforeCommit: async progress => {
              record.downloadedBytes = progress.downloadedBytes;
              record.totalBytes = progress.totalBytes;
              record.status = "finalizing";
              await this.persist();
              this.notify(onUpdate, record);
            },
            ...(callbacks.torrentOptions || {})
          }
        );
      } else {
        const transfer = archiveCookie => downloadToFile(record.url, record.destination, emitProgress, {
          archiveCookie,
          signal: task.controller.signal,
          resume: true,
          partialPath: this.partialPath(record),
          keepPartial: true,
          etag: record.etag,
          lastModified: record.lastModified,
          retryDelaysMs: [1200, 3000, 6000],
          onResponse: async metadata => {
            record.etag = metadata.etag;
            record.lastModified = metadata.lastModified;
            record.totalBytes = metadata.totalBytes;
            if (metadata.restartedFromZero) record.downloadedBytes = 0;
            await this.persist();
            this.notify(onUpdate, record);
          },
          onCheckpoint: async progress => {
            record.downloadedBytes = progress.downloadedBytes;
            record.totalBytes = progress.totalBytes;
            await this.persist();
          },
          onBeforeCommit: async progress => {
            record.downloadedBytes = progress.downloadedBytes;
            record.totalBytes = progress.totalBytes;
            record.status = "finalizing";
            await this.persist();
            this.notify(onUpdate, record);
          }
        });

        let activeArchiveCookie = callbacks.archiveCookie || "";
        if (!activeArchiveCookie && callbacks.ensureArchiveCookie && !task.controller.signal.aborted) {
          try {
            activeArchiveCookie = await callbacks.ensureArchiveCookie();
          } catch (error) {
            console.warn("No se pudo iniciar sesión previamente en Archive.org; se intentará la descarga directa.", error);
          }
        }

        try {
          result = await transfer(activeArchiveCookie);
        } catch (error) {
          const shouldRefreshSession = [401, 403, 500].includes(error.statusCode);
          if (!shouldRefreshSession || !callbacks.refreshArchiveCookie || task.controller.signal.aborted) throw error;
          const refreshedCookie = await callbacks.refreshArchiveCookie();
          result = await transfer(refreshedCookie);
        }
      }

      record.status = "completed";
      record.downloadedBytes = result.bytes;
      record.totalBytes = result.totalBytes || result.bytes;
      record.error = "";
      await this.persist();
      this.notify(onUpdate, record);
      return this.publicRecord(record);
    } catch (error) {
      if (task.cancelRequested) {
        record.status = "cancelled";
        record.downloadedBytes = 0;
        record.error = "";
      } else {
        record.status = "paused";
        record.error = task.pauseRequested ? "" : (error.message || "No se pudo completar la descarga.");
      }
      await this.persist();
      this.notify(onUpdate, record);
      return this.publicRecord(record);
    } finally {
      if (heartbeatTimer) clearInterval(heartbeatTimer);
      this.tasks.delete(record.id);
    }
  }

  async pause(id, callbacks = {}) {
    const record = this.records.get(id);
    if (!record) throw new Error("No se encontró la descarga guardada.");
    const task = this.tasks.get(id);
    if (!task) return this.publicRecord(record);
    task.pauseRequested = true;
    record.status = "pausing";
    await this.persist();
    this.notify(callbacks.onUpdate, record);
    task.controller.abort(new DOMException("Descarga pausada por el usuario.", "AbortError"));
    await task.promise;
    return this.publicRecord(record);
  }

  async cancel(id, callbacks = {}) {
    const record = this.records.get(id);
    if (!record) throw new Error("No se encontró la descarga guardada.");
    if (record.status === "completed") throw new Error("La descarga ya está completada.");
    const task = this.tasks.get(id);
    if (task) {
      task.cancelRequested = true;
      record.status = "cancelling";
      await this.persist();
      this.notify(callbacks.onUpdate, record);
      task.controller.abort(new DOMException("Descarga cancelada por el usuario.", "AbortError"));
      await task.promise;
      if (record.status === "completed") return this.publicRecord(record);
    }
    await fs.rm(this.partialPath(record), { force: true });
    await fs.rm(this.legacyPartialPath(record), { force: true });
    await fs.rm(this.torrentStagingPath(record), { recursive: true, force: true });
    record.status = "cancelled";
    record.downloadedBytes = 0;
    record.error = "";
    await this.persist();
    this.notify(callbacks.onUpdate, record);
    return this.publicRecord(record);
  }

  async remove(id) {
    const record = this.records.get(id);
    if (!record) return false;
    if (this.tasks.has(id) || !["completed", "paused", "cancelled"].includes(record.status)) {
      throw new Error("Solo se pueden quitar descargas finalizadas, pausadas o canceladas.");
    }
    this.records.delete(id);
    await this.persist();
    return true;
  }
}

module.exports = { DownloadManager, createProgressEstimator };

const fs = require("node:fs/promises");
const path = require("node:path");
const { randomUUID } = require("node:crypto");
const { fetchWithArchiveCookie } = require("./archive-auth.cjs");

const checkpointSize = 4 * 1024 * 1024;
const TRANSIENT_HTTP_STATUSES = new Set([429, 500, 502, 503, 504]);
const DEFAULT_RETRY_DELAYS_MS = [300, 900, 2000];
const DEFAULT_STALL_TIMEOUT_MS = 30000;
const DEFAULT_MAX_RECONNECTS = 5;

function waitWithSignal(ms, signal) {
  if (ms <= 0) return Promise.resolve();
  return new Promise((resolve, reject) => {
    if (signal?.aborted) {
      reject(signal.reason || new DOMException("La descarga fue interrumpida.", "AbortError"));
      return;
    }
    const onAbort = () => {
      clearTimeout(timer);
      reject(signal.reason || new DOMException("La descarga fue interrumpida.", "AbortError"));
    };
    const timer = setTimeout(() => {
      signal?.removeEventListener("abort", onAbort);
      resolve();
    }, ms);
    signal?.addEventListener("abort", onAbort, { once: true });
  });
}

function readWithStallTimeout(reader, stallTimeoutMs, signal) {
  if (!Number.isFinite(stallTimeoutMs) || stallTimeoutMs <= 0) {
    return reader.read();
  }
  return new Promise((resolve, reject) => {
    let settled = false;
    const onAbort = () => {
      if (settled) return;
      settled = true;
      clearTimeout(timer);
      reject(signal.reason || new DOMException("La descarga fue interrumpida.", "AbortError"));
    };
    const timer = setTimeout(() => {
      if (settled) return;
      settled = true;
      signal?.removeEventListener("abort", onAbort);
      const err = new Error("La descarga se detuvo por inactividad del servidor.");
      err.code = "DOWNLOAD_STALLED";
      reject(err);
    }, stallTimeoutMs);

    signal?.addEventListener("abort", onAbort, { once: true });
    reader.read().then(
      result => {
        if (settled) return;
        settled = true;
        clearTimeout(timer);
        signal?.removeEventListener("abort", onAbort);
        resolve(result);
      },
      error => {
        if (settled) return;
        settled = true;
        clearTimeout(timer);
        signal?.removeEventListener("abort", onAbort);
        reject(error);
      }
    );
  });
}

function getRetryDelayMs(response, fallbackMs) {
  const retryAfter = response?.headers?.get?.("retry-after");
  if (!retryAfter) return fallbackMs;
  const seconds = Number(retryAfter);
  if (Number.isFinite(seconds) && seconds > 0) {
    return Math.min(seconds * 1000, 15000);
  }
  const timestamp = Date.parse(retryAfter);
  if (Number.isFinite(timestamp)) {
    const delta = timestamp - Date.now();
    if (delta > 0) return Math.min(delta, 15000);
  }
  return fallbackMs;
}

function validateDownloadUrl(target) {
  if (typeof target !== "string") {
    throw new TypeError("El enlace de descarga no es válido.");
  }

  let url;
  try {
    url = new URL(target);
  } catch {
    throw new TypeError("El enlace de descarga no es una URL válida.");
  }
  if (!["http:", "https:"].includes(url.protocol) || url.username || url.password) {
    throw new TypeError("La URL debe usar HTTP o HTTPS y no incluir credenciales.");
  }
  return url.toString();
}

function getSafeFilename(value) {
  const filename = typeof value === "string" ? value.replace(/[\\/]+/g, path.sep) : "";
  const basename = path.basename(filename).replace(/[<>:"|?*\x00-\x1f]/g, "_").trim();
  return basename && basename !== "." ? basename : "descarga";
}

function getContentRange(value) {
  const match = /^bytes\s+(\d+)-(\d+)\/(\d+|\*)$/i.exec(value || "");
  if (!match) return null;
  return {
    start: Number(match[1]),
    end: Number(match[2]),
    total: match[3] === "*" ? 0 : Number(match[3])
  };
}

function getUnsatisfiedRangeTotal(value) {
  const match = /^bytes\s+\*\/(\d+)$/i.exec(value || "");
  return match ? Number(match[1]) : 0;
}

async function writeBuffer(handle, buffer) {
  let offset = 0;
  while (offset < buffer.length) {
    const { bytesWritten } = await handle.write(buffer, offset, buffer.length - offset, null);
    if (!bytesWritten) throw new Error("No se pudieron escribir los datos descargados.");
    offset += bytesWritten;
  }
}

async function downloadToFile(target, destination, onProgress, options = {}) {
  const {
    archiveCookie = "",
    signal,
    resume = false,
    partialPath = `${destination}.${randomUUID()}.partial`,
    keepPartial = false,
    etag = "",
    lastModified = "",
    onResponse,
    onCheckpoint,
    onBeforeCommit,
    retryDelaysMs = DEFAULT_RETRY_DELAYS_MS,
    stallTimeoutMs = DEFAULT_STALL_TIMEOUT_MS,
    maxReconnects = DEFAULT_MAX_RECONNECTS,
    fetchImpl = fetch
  } = options;
  const url = validateDownloadUrl(target);
  let downloadedBytes = 0;
  let totalBytes = 0;
  let currentEtag = etag;
  let currentLastModified = lastModified;
  let resumedOverall = false;
  let restartedFromZeroOverall = false;
  let fileHandle = null;
  let reader = null;
  let attemptController = null;

  const closeCurrentTransfer = async () => {
    const abortedByReconnect = Boolean(attemptController);
    if (attemptController) {
      try {
        attemptController.abort(new DOMException("Reconectando descarga.", "AbortError"));
      } catch {
        // Ignore abort errors during cleanup
      }
      attemptController = null;
    }
    if (reader) {
      try {
        await reader.cancel();
      } catch (cleanupError) {
        if (!signal?.aborted && !abortedByReconnect) console.warn("No se pudo detener el flujo de descarga.", cleanupError);
      }
      reader = null;
    }
    if (fileHandle) {
      try {
        await fileHandle.sync();
      } catch (syncError) {
        console.warn("No se pudo sincronizar el archivo parcial.", syncError);
      }
      try {
        await fileHandle.close();
      } catch (closeError) {
        console.warn("No se pudo cerrar el archivo parcial.", closeError);
      }
      fileHandle = null;
    }
  };

  try {
    if (resume) {
      try {
        downloadedBytes = (await fs.stat(partialPath)).size;
      } catch (error) {
        if (error.code !== "ENOENT") throw error;
      }
    }

    const delays = Array.isArray(retryDelaysMs) ? retryDelaysMs : [];
    const reconnectLimit = Number.isInteger(maxReconnects) && maxReconnects >= 0 ? maxReconnects : 0;

    for (let reconnects = 0; ; reconnects += 1) {
      if (signal?.aborted) throw signal.reason || new DOMException("La descarga fue interrumpida.", "AbortError");

      const headers = { "Accept-Encoding": "identity" };
      if (downloadedBytes > 0) {
        headers.Range = `bytes=${downloadedBytes}-`;
        if (currentEtag && !/^W\//i.test(currentEtag)) headers["If-Range"] = currentEtag;
        else if (currentLastModified) headers["If-Range"] = currentLastModified;
      }

      attemptController = new AbortController();
      const transferSignal = signal ? AbortSignal.any([signal, attemptController.signal]) : attemptController.signal;

      let response;
      for (let attempt = 0; attempt <= delays.length; attempt += 1) {
        try {
          response = await fetchWithArchiveCookie(url, archiveCookie, fetchImpl, {
            headers,
            signal: transferSignal,
            timeoutMs: 24 * 60 * 60 * 1000
          });
        } catch (error) {
          if (signal?.aborted || attempt === delays.length) {
            const reason = error.cause?.message || error.message;
            throw new Error(`No se pudo conectar con el servidor: ${reason}`, { cause: error });
          }
          await waitWithSignal(delays[attempt], signal);
          continue;
        }

        if (!TRANSIENT_HTTP_STATUSES.has(response.status) || attempt === delays.length) {
          break;
        }
        const delayMs = getRetryDelayMs(response, delays[attempt]);
        if (response.body) {
          try {
            await response.body.cancel();
          } catch {
            // Ignore body cancel failure before retry
          }
        }
        await waitWithSignal(delayMs, signal);
      }

      if (response.status === 416 && downloadedBytes > 0) {
        const remoteSize = getUnsatisfiedRangeTotal(response.headers.get("content-range"));
        const responseEtag = response.headers.get("etag") || "";
        const validatorMatches = !currentEtag || !responseEtag || responseEtag === currentEtag;
        if (remoteSize === downloadedBytes && validatorMatches) {
          await response.body?.cancel();
          totalBytes = remoteSize;
          await onBeforeCommit?.({ downloadedBytes, totalBytes });
          await fs.rename(partialPath, destination);
          return { filePath: destination, bytes: downloadedBytes, totalBytes, resumed: true, restartedFromZero: restartedFromZeroOverall };
        }
      }

      if (!response.ok) {
        const error = new Error(
          `El servidor respondió con HTTP ${response.status}${response.statusText ? ` (${response.statusText})` : ""}.`
        );
        error.statusCode = response.status;
        if (response.body) {
          try {
            await response.body.cancel();
          } catch (cleanupError) {
            console.warn("No se pudo cerrar el cuerpo de la respuesta HTTP fallida.", cleanupError);
          }
        }
        throw error;
      }
      if (!response.body) throw new Error("El servidor no entregó contenido para descargar.");

      const startingBytes = downloadedBytes;
      const contentRange = response.status === 206
        ? getContentRange(response.headers.get("content-range"))
        : null;
      let restartedFromZero = false;
      if (response.status === 206) {
        if (!contentRange || contentRange.start !== startingBytes) {
          throw new Error("El servidor devolvió un rango de bytes no válido; el archivo parcial se conservó.");
        }
        totalBytes = contentRange.total;
        if (!totalBytes) {
          const segmentLength = Number(response.headers.get("content-length"));
          if (Number.isSafeInteger(segmentLength) && segmentLength > 0) {
            totalBytes = startingBytes + segmentLength;
          }
        }
      } else {
        if (startingBytes > 0) {
          downloadedBytes = 0;
          restartedFromZero = true;
          restartedFromZeroOverall = true;
        }
        const contentLength = Number(response.headers.get("content-length"));
        totalBytes = Number.isSafeInteger(contentLength) && contentLength > 0 ? contentLength : 0;
      }

      currentEtag = response.headers.get("etag") || currentEtag;
      currentLastModified = response.headers.get("last-modified") || currentLastModified;
      if (response.status === 206 && startingBytes > 0) resumedOverall = true;

      const metadata = {
        etag: currentEtag,
        lastModified: currentLastModified,
        totalBytes,
        resumed: response.status === 206 && startingBytes > 0,
        restartedFromZero
      };
      await onResponse?.(metadata);
      onProgress?.({ downloadedBytes, totalBytes });

      fileHandle = await fs.open(partialPath, downloadedBytes > 0 ? "a" : "w");
      reader = response.body.getReader();
      let lastCheckpointBytes = downloadedBytes;
      let streamError = null;
      let bytesReceivedInAttempt = 0;

      try {
        while (true) {
          if (signal?.aborted) throw signal.reason || new DOMException("La descarga fue interrumpida.", "AbortError");
          const { done, value } = await readWithStallTimeout(reader, stallTimeoutMs, signal);
          if (done) break;
          const chunk = Buffer.from(value);
          await writeBuffer(fileHandle, chunk);
          downloadedBytes += chunk.length;
          bytesReceivedInAttempt += chunk.length;
          onProgress?.({ downloadedBytes, totalBytes });
          if (downloadedBytes - lastCheckpointBytes >= checkpointSize) {
            await fileHandle.sync();
            await onCheckpoint?.({ downloadedBytes, totalBytes });
            lastCheckpointBytes = downloadedBytes;
          }
        }
      } catch (error) {
        streamError = error;
      }

      if (streamError) {
        if (signal?.aborted) throw streamError;
        await closeCurrentTransfer();
        if (downloadedBytes > 0) {
          await onCheckpoint?.({ downloadedBytes, totalBytes });
        }
        const canReconnect = reconnects < reconnectLimit && (downloadedBytes > 0 || streamError.code === "DOWNLOAD_STALLED");
        if (!canReconnect) {
          if (streamError.code === "DOWNLOAD_STALLED") {
            throw new Error("El servidor dejó de enviar datos durante demasiado tiempo. Puedes reanudar la descarga.", { cause: streamError });
          }
          throw streamError;
        }
        const backoffMs = delays[Math.min(reconnects, Math.max(0, delays.length - 1))] ?? 1500;
        await waitWithSignal(backoffMs, signal);
        continue;
      }

      await fileHandle.sync();
      await fileHandle.close();
      fileHandle = null;
      reader = null;
      attemptController = null;

      if (totalBytes > 0 && downloadedBytes < totalBytes) {
        if (reconnects < reconnectLimit && bytesReceivedInAttempt > 0) {
          await onCheckpoint?.({ downloadedBytes, totalBytes });
          const backoffMs = delays[Math.min(reconnects, Math.max(0, delays.length - 1))] ?? 1500;
          await waitWithSignal(backoffMs, signal);
          continue;
        }
        throw new Error("La conexión se interrumpió antes de completar el archivo. Puedes reanudar la descarga.");
      }
      if (totalBytes > 0 && downloadedBytes !== totalBytes) {
        throw new Error("La conexión se interrumpió antes de completar el archivo. Puedes reanudar la descarga.");
      }

      if (!totalBytes) totalBytes = downloadedBytes;
      await onCheckpoint?.({ downloadedBytes, totalBytes });
      await onBeforeCommit?.({ downloadedBytes, totalBytes });
      await fs.rename(partialPath, destination);
      return {
        filePath: destination,
        bytes: downloadedBytes,
        totalBytes,
        resumed: resumedOverall,
        restartedFromZero: restartedFromZeroOverall
      };
    }
  } catch (error) {
    await closeCurrentTransfer();
    if (keepPartial) {
      try {
        const size = (await fs.stat(partialPath)).size;
        await onCheckpoint?.({ downloadedBytes: size, totalBytes });
      } catch (checkpointError) {
        if (checkpointError.code !== "ENOENT") {
          console.warn("No se pudo guardar el punto de reanudación.", checkpointError);
        }
      }
    } else {
      try {
        await fs.rm(partialPath, { force: true });
      } catch (cleanupError) {
        throw new Error(`${error.message} No se pudo eliminar el archivo temporal ${partialPath}: ${cleanupError.message}`);
      }
    }
    throw error;
  }
}

module.exports = { downloadToFile, getSafeFilename, validateDownloadUrl };

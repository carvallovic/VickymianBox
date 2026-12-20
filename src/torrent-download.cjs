const fs = require("node:fs/promises");
const path = require("node:path");
const { createHash, randomUUID } = require("node:crypto");
const { validateDownloadUrl } = require("./download.cjs");

const MAX_TORRENT_META_BYTES = 64 * 1024 * 1024;
const VERIFY_READ_CHUNK_BYTES = 1024 * 1024;
const CHECKPOINT_BYTES = 4 * 1024 * 1024;
const PROGRESS_INTERVAL_MS = 500;
const DOWNLOAD_USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

let parseTorrentPromise = null;
let webTorrentPromise = null;

function loadParseTorrent() {
  if (!parseTorrentPromise) {
    parseTorrentPromise = import("parse-torrent").then(mod => mod.default);
  }
  return parseTorrentPromise;
}

function loadWebTorrent() {
  if (!webTorrentPromise) {
    webTorrentPromise = import("webtorrent").then(mod => mod.default);
  }
  return webTorrentPromise;
}

function hashSha256(value) {
  return createHash("sha256").update(value).digest("hex");
}

function isMediaFireHost(hostname) {
  const host = String(hostname || "").toLowerCase();
  return host === "mediafire.com" || host.endsWith(".mediafire.com");
}

function decodeHtmlEntities(value) {
  return String(value || "")
    .replace(/&amp;/gi, "&")
    .replace(/&quot;/gi, '"')
    .replace(/&#39;|&apos;/gi, "'")
    .replace(/&lt;/gi, "<")
    .replace(/&gt;/gi, ">");
}

function extractMediaFireDownloadUrl(html, pageUrl = "https://www.mediafire.com/") {
  if (typeof html !== "string" || !html) return "";
  const candidates = [];

  const buttonTag = html.match(/<a\b[^>]*\bid=["']downloadButton["'][^>]*>/i)?.[0] || "";
  if (buttonTag) {
    const hrefMatch = buttonTag.match(/\bhref=["']([^"']+)["']/i);
    if (hrefMatch) candidates.push(decodeHtmlEntities(hrefMatch[1]));
    const scrambledMatch = buttonTag.match(/\bdata-scrambled-url=["']([^"']+)["']/i);
    if (scrambledMatch) {
      try {
        candidates.push(Buffer.from(scrambledMatch[1], "base64").toString("utf8"));
      } catch {
        // Ignore malformed scrambled attribute
      }
    }
  }

  const directRegex = /https:\/\/download\d*\.mediafire\.com\/[^\s"'<>]+/gi;
  let match;
  while ((match = directRegex.exec(html)) !== null) {
    candidates.push(decodeHtmlEntities(match[0]));
  }

  for (const candidate of candidates) {
    try {
      const parsed = new URL(candidate.trim(), pageUrl);
      if (parsed.protocol === "https:" && isMediaFireHost(parsed.hostname) && !parsed.username && !parsed.password) {
        return parsed.toString();
      }
    } catch {
      // Try next candidate
    }
  }
  return "";
}

async function readBoundedBytes(response, maxBytes, signal) {
  const contentLength = Number(response.headers.get("content-length"));
  if (Number.isFinite(contentLength) && contentLength > maxBytes) {
    throw new Error("El archivo .torrent supera el tamaño máximo permitido.");
  }
  if (!response.body) {
    const buf = Buffer.from(await response.arrayBuffer());
    if (buf.length > maxBytes) throw new Error("El archivo .torrent supera el tamaño máximo permitido.");
    return buf;
  }

  const reader = response.body.getReader();
  const chunks = [];
  let total = 0;
  try {
    while (true) {
      if (signal?.aborted) {
        await reader.cancel();
        throw signal.reason || new DOMException("Operación cancelada.", "AbortError");
      }
      const { done, value } = await reader.read();
      if (done) break;
      total += value.byteLength;
      if (total > maxBytes) {
        await reader.cancel();
        throw new Error("El archivo .torrent supera el tamaño máximo permitido.");
      }
      chunks.push(Buffer.from(value));
    }
  } finally {
    reader.releaseLock();
  }
  return Buffer.concat(chunks, total);
}

async function fetchWithSafeRedirects(targetUrl, fetchImpl, signal, headers = {}) {
  let url = new URL(validateDownloadUrl(targetUrl));
  const timeoutSignal = AbortSignal.timeout(60000);
  const combinedSignal = signal ? AbortSignal.any([signal, timeoutSignal]) : timeoutSignal;

  for (let redirects = 0; redirects <= 10; redirects += 1) {
    const response = await fetchImpl(url, {
      headers: { "User-Agent": DOWNLOAD_USER_AGENT, ...headers },
      redirect: "manual",
      signal: combinedSignal
    });
    const location = response.headers.get("location");
    if (![301, 302, 303, 307, 308].includes(response.status) || !location) {
      return { response, finalUrl: url.toString() };
    }
    if (redirects === 10) {
      await response.body?.cancel();
      throw new Error("El servidor realizó demasiadas redirecciones al obtener el archivo .torrent.");
    }
    const nextUrl = new URL(location, url);
    validateDownloadUrl(nextUrl.toString());
    await response.body?.cancel();
    url = nextUrl;
  }
  throw new Error("No se pudo seguir la redirección del archivo .torrent.");
}

async function parseTorrentBuffer(buffer) {
  const parseTorrent = await loadParseTorrent();
  const parsed = await parseTorrent(buffer);
  if (!parsed || !parsed.infoHash || !Array.isArray(parsed.files) || !parsed.files.length) {
    throw new Error("El archivo .torrent no contiene metadatos válidos.");
  }
  return parsed;
}

async function fetchTorrentMetadata(torrentUrl, { cacheDir = "", signal, fetchImpl = fetch } = {}) {
  const normalizedUrl = validateDownloadUrl(torrentUrl);
  const cachePath = cacheDir ? path.join(cacheDir, `${hashSha256(normalizedUrl)}.torrent`) : "";

  if (cachePath) {
    try {
      const cachedBuffer = await fs.readFile(cachePath);
      const parsed = await parseTorrentBuffer(cachedBuffer);
      return { buffer: cachedBuffer, parsed, fromCache: true };
    } catch (error) {
      if (error.code !== "ENOENT") {
        await fs.rm(cachePath, { force: true }).catch(() => {});
      }
    }
  }

  let fetched;
  try {
    fetched = await fetchWithSafeRedirects(normalizedUrl, fetchImpl, signal);
  } catch (error) {
    if (signal?.aborted) throw signal.reason || new DOMException("Operación cancelada.", "AbortError");
    throw new Error(`No se pudo descargar el archivo .torrent: ${error.cause?.message || error.message}`, { cause: error });
  }

  if (!fetched.response.ok) {
    throw new Error(`No se pudo descargar el archivo .torrent (HTTP ${fetched.response.status}).`);
  }

  let rawBuffer = await readBoundedBytes(fetched.response, MAX_TORRENT_META_BYTES, signal);
  const contentType = String(fetched.response.headers.get("content-type") || "").toLowerCase();
  const looksLikeHtml = contentType.includes("text/html")
    || (isMediaFireHost(new URL(fetched.finalUrl).hostname) && rawBuffer[0] !== 0x64);

  if (looksLikeHtml) {
    const html = rawBuffer.toString("utf8");
    const directUrl = extractMediaFireDownloadUrl(html, fetched.finalUrl);
    if (!directUrl) {
      throw new Error("No se pudo extraer el enlace directo del archivo .torrent desde MediaFire.");
    }
    let directFetched;
    try {
      directFetched = await fetchWithSafeRedirects(directUrl, fetchImpl, signal, { Referer: fetched.finalUrl });
    } catch (error) {
      if (signal?.aborted) throw signal.reason || new DOMException("Operación cancelada.", "AbortError");
      throw new Error(`No se pudo descargar el archivo .torrent desde MediaFire: ${error.cause?.message || error.message}`, { cause: error });
    }
    if (!directFetched.response.ok) {
      throw new Error(`MediaFire respondió con HTTP ${directFetched.response.status} al descargar el archivo .torrent.`);
    }
    rawBuffer = await readBoundedBytes(directFetched.response, MAX_TORRENT_META_BYTES, signal);
  }

  const parsed = await parseTorrentBuffer(rawBuffer);

  if (cachePath) {
    await fs.mkdir(cacheDir, { recursive: true });
    const tmpPath = `${cachePath}.${randomUUID()}.tmp`;
    try {
      await fs.writeFile(tmpPath, rawBuffer, { flag: "wx" });
      await fs.rename(tmpPath, cachePath);
    } catch (error) {
      await fs.rm(tmpPath, { force: true }).catch(() => {});
      throw error;
    }
  }

  return { buffer: rawBuffer, parsed, fromCache: false };
}

function normalizeTorrentRelPath(value) {
  return String(value || "")
    .replace(/\\+/g, "/")
    .replace(/\/+/g, "/")
    .replace(/^\/+|\/+$/g, "");
}

function stripTorrentRootFolder(normalizedPath, rootName) {
  const normalizedRoot = normalizeTorrentRelPath(rootName);
  if (!normalizedRoot) return normalizedPath;
  const prefix = `${normalizedRoot}/`;
  if (normalizedPath.toLowerCase().startsWith(prefix.toLowerCase())) {
    return normalizedPath.slice(prefix.length);
  }
  return normalizedPath;
}

function findTargetTorrentFile(parsedTorrent, torrentFilePath = "", expectedSizeBytes = 0) {
  const files = Array.isArray(parsedTorrent?.files) ? parsedTorrent.files : [];
  if (!files.length) throw new Error("El torrent no contiene archivos descargables.");

  const target = normalizeTorrentRelPath(torrentFilePath);
  const rootName = parsedTorrent.name || "";

  let matchedIndex = -1;
  if (!target && files.length === 1) {
    matchedIndex = 0;
  } else if (target) {
    const targetLower = target.toLowerCase();
    const prepared = files.map((file, index) => {
      const full = normalizeTorrentRelPath(file.path);
      const stripped = stripTorrentRootFolder(full, rootName);
      const base = full.split("/").pop() || "";
      return {
        index,
        file,
        full,
        stripped,
        fullLower: full.toLowerCase(),
        strippedLower: stripped.toLowerCase(),
        baseLower: base.toLowerCase()
      };
    });

    const exact = prepared.find(item => item.full === target || item.stripped === target);
    const exactCi = exact || prepared.find(item => item.fullLower === targetLower || item.strippedLower === targetLower);
    const suffixCi = exactCi || prepared.find(item =>
      item.fullLower.endsWith(`/${targetLower}`) || item.strippedLower.endsWith(`/${targetLower}`));

    if (suffixCi) {
      matchedIndex = suffixCi.index;
    } else {
      const targetBaseLower = targetLower.split("/").pop() || "";
      const baseMatches = prepared.filter(item => item.baseLower === targetBaseLower);
      if (baseMatches.length === 1) {
        matchedIndex = baseMatches[0].index;
      } else if (baseMatches.length > 1 && expectedSizeBytes > 0) {
        const sizeMatch = baseMatches.find(item => item.file.length === expectedSizeBytes);
        matchedIndex = sizeMatch ? sizeMatch.index : baseMatches[0].index;
      } else if (baseMatches.length > 1) {
        matchedIndex = baseMatches[0].index;
      }
    }
  }

  if (matchedIndex < 0) {
    throw new Error(`No se encontró el archivo del juego dentro del torrent${target ? `: ${target}` : "."}`);
  }

  const file = files[matchedIndex];
  const pieceLength = parsedTorrent.pieceLength;
  const startPiece = file.length > 0 ? Math.floor(file.offset / pieceLength) : 0;
  const endPiece = file.length > 0 ? Math.floor((file.offset + file.length - 1) / pieceLength) : -1;
  return { file, index: matchedIndex, startPiece, endPiece };
}

function getPieceByteRange(parsedTorrent, pieceIndex) {
  const totalPieces = parsedTorrent.pieces.length;
  const length = pieceIndex === totalPieces - 1 ? parsedTorrent.lastPieceLength : parsedTorrent.pieceLength;
  const start = pieceIndex * parsedTorrent.pieceLength;
  return { start, end: start + length, length };
}

function setBit(bitfield, bitIndex) {
  bitfield[bitIndex >> 3] |= 0b1000_0000 >> (bitIndex % 8);
}

function getBit(bitfield, bitIndex) {
  const byteIndex = bitIndex >> 3;
  return byteIndex < bitfield.length && Boolean(bitfield[byteIndex] & (0b1000_0000 >> (bitIndex % 8)));
}

function getSafeStagedFilePath(stagingDir, torrentRelativePath) {
  const resolvedRoot = path.resolve(stagingDir);
  const parts = normalizeTorrentRelPath(torrentRelativePath).split("/").filter(Boolean);
  if (!parts.length || parts.some(part => part === "." || part === "..")) {
    throw new Error("La ruta del archivo dentro del torrent no es segura.");
  }
  const resolvedFile = path.resolve(resolvedRoot, ...parts);
  if (resolvedFile !== resolvedRoot && !resolvedFile.startsWith(`${resolvedRoot}${path.sep}`)) {
    throw new Error("La ruta del archivo dentro del torrent intenta salir de la carpeta temporal.");
  }
  return resolvedFile;
}

async function verifyTargetPiecesOnDisk(parsedTorrent, targetMeta, stagingDir, signal) {
  const totalPieces = parsedTorrent.pieces.length;
  const bitfield = new Uint8Array(Math.ceil(totalPieces / 8));
  const { file: targetFile, startPiece, endPiece } = targetMeta;
  if (targetFile.length === 0 || endPiece < startPiece) {
    return { bitfield, verifiedBytes: 0, allVerified: targetFile.length === 0 };
  }

  const rangeStart = startPiece * parsedTorrent.pieceLength;
  const lastRange = getPieceByteRange(parsedTorrent, endPiece);
  const rangeEnd = lastRange.end;

  const overlappingFiles = parsedTorrent.files
    .filter(item => item.length > 0 && item.offset < rangeEnd && (item.offset + item.length) > rangeStart)
    .map(item => ({
      offset: item.offset,
      end: item.offset + item.length,
      length: item.length,
      diskPath: getSafeStagedFilePath(stagingDir, item.path),
      size: -1,
      handle: null
    }));

  const targetDiskPath = getSafeStagedFilePath(stagingDir, targetFile.path);
  try {
    const targetStat = await fs.stat(targetDiskPath);
    if (!targetStat.isFile() || targetStat.size === 0) {
      return { bitfield, verifiedBytes: 0, allVerified: false };
    }
  } catch (error) {
    if (error.code === "ENOENT") return { bitfield, verifiedBytes: 0, allVerified: false };
    throw error;
  }

  for (const item of overlappingFiles) {
    try {
      const stat = await fs.stat(item.diskPath);
      item.size = stat.isFile() ? stat.size : -1;
    } catch (error) {
      if (error.code !== "ENOENT") throw error;
      item.size = -1;
    }
  }

  const readBuffer = Buffer.allocUnsafe(Math.min(VERIFY_READ_CHUNK_BYTES, parsedTorrent.pieceLength));
  let verifiedBytes = 0;
  let allVerified = true;

  try {
    for (let pieceIndex = startPiece; pieceIndex <= endPiece; pieceIndex += 1) {
      if (signal?.aborted) {
        throw signal.reason || new DOMException("Operación cancelada.", "AbortError");
      }

      const piece = getPieceByteRange(parsedTorrent, pieceIndex);
      const segments = [];
      let canReadCompletePiece = true;
      for (const item of overlappingFiles) {
        if (item.end <= piece.start || item.offset >= piece.end) continue;
        const segStart = Math.max(piece.start, item.offset);
        const segEnd = Math.min(piece.end, item.end);
        const fileOffset = segStart - item.offset;
        const segLength = segEnd - segStart;
        if (item.size < fileOffset + segLength) {
          canReadCompletePiece = false;
          break;
        }
        segments.push({ item, fileOffset, segLength });
      }

      if (!canReadCompletePiece || !segments.length) {
        allVerified = false;
        continue;
      }

      const sha1 = createHash("sha1");
      let readOk = true;
      for (const segment of segments) {
        if (!segment.item.handle) {
          segment.item.handle = await fs.open(segment.item.diskPath, "r");
        }
        let remaining = segment.segLength;
        let position = segment.fileOffset;
        while (remaining > 0) {
          const toRead = Math.min(remaining, readBuffer.length);
          const { bytesRead } = await segment.item.handle.read(readBuffer, 0, toRead, position);
          if (bytesRead <= 0) {
            readOk = false;
            break;
          }
          sha1.update(readBuffer.subarray(0, bytesRead));
          remaining -= bytesRead;
          position += bytesRead;
        }
        if (!readOk) break;
      }

      if (readOk && sha1.digest("hex") === parsedTorrent.pieces[pieceIndex]) {
        setBit(bitfield, pieceIndex);
        const overlapStart = Math.max(targetFile.offset, piece.start);
        const overlapEnd = Math.min(targetFile.offset + targetFile.length, piece.end);
        verifiedBytes += Math.max(0, overlapEnd - overlapStart);
      } else {
        allVerified = false;
      }
    }
  } finally {
    await Promise.all(overlappingFiles.map(item => item.handle?.close().catch(() => {})));
  }

  return {
    bitfield,
    verifiedBytes: Math.min(targetFile.length, verifiedBytes),
    allVerified
  };
}

function computeTargetFileBytes(torrent, targetMeta) {
  if (!torrent?.bitfield) return { downloadedBytes: 0, verifiedBytes: 0, complete: false };
  const { file: targetFile, startPiece, endPiece } = targetMeta;
  if (targetFile.length === 0 || endPiece < startPiece) {
    return { downloadedBytes: 0, verifiedBytes: 0, complete: true };
  }

  const startOffset = targetFile.offset;
  const endOffset = startOffset + targetFile.length;
  const pieceLength = torrent.pieceLength;
  const totalPieces = torrent.pieces.length;

  let downloadedBytes = 0;
  let verifiedBytes = 0;
  let complete = true;

  for (let i = startPiece; i <= endPiece; i += 1) {
    const pLen = i === totalPieces - 1 ? torrent.lastPieceLength : pieceLength;
    const pStart = i * pieceLength;
    const pEnd = pStart + pLen;
    const overlapStart = Math.max(startOffset, pStart);
    const overlapEnd = Math.min(endOffset, pEnd);
    const overlapLen = Math.max(0, overlapEnd - overlapStart);

    if (torrent.bitfield.get(i)) {
      downloadedBytes += overlapLen;
      verifiedBytes += overlapLen;
    } else {
      complete = false;
      const piece = torrent.pieces[i];
      if (piece) {
        const pieceReceived = Math.max(0, pLen - piece.missing);
        const leading = overlapStart - pStart;
        downloadedBytes += Math.min(overlapLen, Math.max(0, pieceReceived - leading));
      }
    }
  }

  return {
    downloadedBytes: Math.min(targetFile.length, downloadedBytes),
    verifiedBytes: Math.min(targetFile.length, verifiedBytes),
    complete
  };
}

function destroyWebTorrentClient(client) {
  return new Promise(resolve => {
    if (!client || client.destroyed) {
      resolve();
      return;
    }
    try {
      client.destroy(() => resolve());
    } catch {
      resolve();
    }
  });
}

async function moveStagedFileToDestination(sourcePath, destination) {
  await fs.mkdir(path.dirname(destination), { recursive: true });
  try {
    await fs.rename(sourcePath, destination);
    return;
  } catch (error) {
    if (error.code !== "EXDEV") throw error;
  }

  const temporaryPath = `${destination}.${randomUUID()}.commit.tmp`;
  try {
    await fs.copyFile(sourcePath, temporaryPath);
    const handle = await fs.open(temporaryPath, "r+");
    try {
      await handle.sync();
    } finally {
      await handle.close();
    }
    await fs.rename(temporaryPath, destination);
  } catch (error) {
    await fs.rm(temporaryPath, { force: true }).catch(() => {});
    throw error;
  }
}

async function downloadTorrentFileToDestination(torrentUrl, torrentFilePath, destination, onProgress, options = {}) {
  const {
    stagingDir = `${destination}.vickymianbox.torrent.partial`,
    torrentCacheDir = "",
    expectedSizeBytes = 0,
    signal,
    keepPartial = true,
    onResponse,
    onCheckpoint,
    onBeforeCommit,
    fetchImpl = fetch,
    createClient,
    clientOptions = {},
    torrentOptions = {}
  } = options;

  if (signal?.aborted) {
    throw signal.reason || new DOMException("Descarga cancelada.", "AbortError");
  }

  const { buffer: torrentBuffer, parsed } = await fetchTorrentMetadata(torrentUrl, {
    cacheDir: torrentCacheDir,
    signal,
    fetchImpl
  });
  const targetMeta = findTargetTorrentFile(parsed, torrentFilePath, expectedSizeBytes);
  const totalBytes = targetMeta.file.length;
  const stagedTargetPath = getSafeStagedFilePath(stagingDir, targetMeta.file.path);

  await fs.mkdir(stagingDir, { recursive: true });
  const initialVerification = await verifyTargetPiecesOnDisk(parsed, targetMeta, stagingDir, signal);

  if (onResponse) {
    await onResponse({
      etag: "",
      lastModified: "",
      totalBytes,
      restartedFromZero: false,
      downloadedBytes: initialVerification.verifiedBytes
    });
  }
  onProgress?.({
    downloadedBytes: initialVerification.verifiedBytes,
    totalBytes,
    downloadSpeed: 0,
    peers: 0
  });

  if (!initialVerification.allVerified) {
    const WebTorrent = createClient ? null : await loadWebTorrent();
    const client = createClient
      ? await createClient()
      : new WebTorrent({ utp: false, ...clientOptions });

    let torrent = null;
    let progressTimer = null;
    let onAbortHandler = null;
    let lastCheckpointBytes = initialVerification.verifiedBytes;
    let checkpointChain = Promise.resolve();
    let settled = false;

    const cleanup = async () => {
      if (signal && onAbortHandler) {
        signal.removeEventListener("abort", onAbortHandler);
        onAbortHandler = null;
      }
      if (progressTimer) {
        clearInterval(progressTimer);
        progressTimer = null;
      }
      if (torrent && !torrent.destroyed) {
        await new Promise(resolve => {
          try {
            torrent.destroy({ destroyStoreOnDestroy: false }, () => resolve());
          } catch {
            resolve();
          }
        });
      }
      await destroyWebTorrentClient(client);
      await checkpointChain;
    };

    try {
      await new Promise((resolve, reject) => {
        const fail = error => {
          if (settled) return;
          settled = true;
          reject(error);
        };
        const succeed = () => {
          if (settled) return;
          settled = true;
          resolve();
        };

        onAbortHandler = () => {
          fail(signal.reason || new DOMException("Descarga detenida.", "AbortError"));
        };
        if (signal) {
          if (signal.aborted) {
            onAbortHandler();
            return;
          }
          signal.addEventListener("abort", onAbortHandler, { once: true });
        }

        client.on("error", error => {
          fail(new Error(`Error en el cliente BitTorrent: ${error.message}`, { cause: error }));
        });

        const { peers: initialPeers = [], ...wtAddOptions } = torrentOptions;
        const addOptions = {
          path: stagingDir,
          deselect: true,
          bitfield: initialVerification.bitfield,
          storeCacheSlots: 0,
          destroyStoreOnDestroy: false,
          ...wtAddOptions
        };

        torrent = client.add(torrentBuffer, addOptions);
        torrent.on("error", error => {
          fail(new Error(`Error en la descarga torrent: ${error.message}`, { cause: error }));
        });

        const emitProgress = () => {
          if (settled || !torrent || torrent.destroyed) return;
          const stats = computeTargetFileBytes(torrent, targetMeta);
          onProgress?.({
            downloadedBytes: stats.downloadedBytes,
            totalBytes,
            downloadSpeed: torrent.downloadSpeed || 0,
            peers: torrent.numPeers || 0
          });
          if (onCheckpoint && stats.verifiedBytes - lastCheckpointBytes >= CHECKPOINT_BYTES) {
            lastCheckpointBytes = stats.verifiedBytes;
            checkpointChain = checkpointChain.then(() =>
              onCheckpoint({ downloadedBytes: stats.verifiedBytes, totalBytes })).catch(() => {});
          }
          if (stats.complete) {
            succeed();
          }
        };

        const onReady = () => {
          if (settled || !torrent || torrent.destroyed) return;
          torrent.files.forEach(file => file.deselect());
          const wtFile = torrent.files[targetMeta.index];
          if (!wtFile) {
            fail(new Error("No se encontró el archivo objetivo al inicializar el torrent."));
            return;
          }

          if (computeTargetFileBytes(torrent, targetMeta).complete) {
            succeed();
            return;
          }

          wtFile.select(1);
          if (Array.isArray(initialPeers) && initialPeers.length) {
            for (const peer of initialPeers) {
              torrent.addPeer(peer);
            }
          }
          wtFile.once("done", () => {
            emitProgress();
            succeed();
          });
          torrent.on("download", emitProgress);
          progressTimer = setInterval(emitProgress, PROGRESS_INTERVAL_MS);
          emitProgress();
        };

        if (torrent.ready) onReady();
        else torrent.once("ready", onReady);
      });
    } catch (error) {
      await cleanup();
      if (!keepPartial) {
        await fs.rm(stagingDir, { recursive: true, force: true }).catch(() => {});
      }
      throw error;
    }

    await cleanup();
  }

  if (signal?.aborted) {
    throw signal.reason || new DOMException("Descarga detenida.", "AbortError");
  }

  const finalCheck = await verifyTargetPiecesOnDisk(parsed, targetMeta, stagingDir, signal);
  if (!finalCheck.allVerified) {
    throw new Error("La verificación final de integridad del archivo torrent falló; reanuda para reparar las piezas dañadas.");
  }

  const stagedStat = await fs.stat(stagedTargetPath);
  if (stagedStat.size !== totalBytes) {
    throw new Error("El tamaño del archivo descargado no coincide con el indicado en el torrent.");
  }

  if (onBeforeCommit) {
    await onBeforeCommit({ downloadedBytes: totalBytes, totalBytes });
  }
  await moveStagedFileToDestination(stagedTargetPath, destination);
  await fs.rm(stagingDir, { recursive: true, force: true }).catch(() => {});
  onProgress?.({ downloadedBytes: totalBytes, totalBytes, downloadSpeed: 0, peers: 0 });

  return { destination, bytes: totalBytes, totalBytes };
}

module.exports = {
  computeTargetFileBytes,
  downloadTorrentFileToDestination,
  extractMediaFireDownloadUrl,
  fetchTorrentMetadata,
  findTargetTorrentFile,
  getBit,
  setBit,
  verifyTargetPiecesOnDisk
};

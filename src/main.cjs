const { app, BrowserWindow, dialog, ipcMain, protocol, safeStorage, shell } = require("electron");
const fs = require("node:fs/promises");
const path = require("node:path");
const { listCatalogConsoles, loadConsoleCatalog } = require("./catalog-loader.cjs");
const { CatalogVaultReader } = require("./catalog-vault.cjs");
const { getSafeFilename, validateDownloadUrl } = require("./download.cjs");
const { DownloadManager } = require("./download-manager.cjs");
const { isArchiveOrgHost, loginArchiveOrg } = require("./archive-auth.cjs");
const { ArtworkStore } = require("./artwork-store.cjs");
const { groupCatalogGames } = require("./game-groups.cjs");
const { getUserDataDirectory, migrateArtworkDirectory } = require("./user-data-migration.cjs");
const {
  checkForWindowsUpdate,
  downloadAndVerifyWindowsUpdate,
  launchPortableSwapAndRestart
} = require("./auto-updater.cjs");
const {
  LocalLibraryStore,
  SystemRuntimeRegistry,
  VickymianStorageLayout
} = require("./emulator-runtime.cjs");
const { LibretroRunner } = require("./libretro-runner.cjs");
const { StandaloneEmulatorManager } = require("./standalone-emulator-manager.cjs");
const { AccountsClient, isConsoleLocked } = require("./accounts.cjs");
const accountsConfig = require("../config/accounts-public.json");

const appDataDirectory = app.getPath("appData");
const legacyUserDataDirectory = path.join(appDataDirectory, "pixel-vault-snes");
const brandedUserDataDirectory = path.join(appDataDirectory, "VickymianBox ROM Manager");
const userDataDirectory = getUserDataDirectory(appDataDirectory);
app.setName("VickymianBox ROM Manager");
app.setPath("userData", userDataDirectory);

if (process.platform === "win32") {
  app.commandLine.appendSwitch("disable-direct-composition");
}

protocol.registerSchemesAsPrivileged([{
  scheme: "vickymianbox-cover",
  privileges: { standard: true, secure: true, supportFetchAPI: true, corsEnabled: false }
}]);

const catalogDirectory = path.join(__dirname, "..", "catalogos");
const catalogVaultPath = app.isPackaged
  ? path.join(process.resourcesPath, "catalogs.vmb")
  : path.join(__dirname, "..", "build-data", "catalogs.vmb");
const catalogVaultKeyModulePath = path.join(__dirname, "..", "build-data", "vault-key.cjs");
const artworkDirectory = path.join(userDataDirectory, "artwork");
const apiKeyPath = path.join(userDataDirectory, "thegamesdb-api-key.bin");
const archiveCredentialsPath = path.join(userDataDirectory, "archive-org-credentials.bin");
const screenScraperCredentialsPath = path.join(userDataDirectory, "screenscraper-credentials.bin");
const downloadStatePath = path.join(userDataDirectory, "downloads.bin");
const torrentCacheDirectory = path.join(userDataDirectory, "torrents");
const updatesDirectory = path.join(userDataDirectory, "updates");
let downloadManager;
let downloadStorageError = "";
let artworkStore;
let theGamesDBApiKey = "";
let archiveCredentials = null;
let archiveCookie = "";
let archiveLoginPromise = null;
let screenScraperCredentials = null;
let catalogGames = new Map();
let catalogVaultReader = null;
const consoleCatalogCache = new Map();
let latestUpdateCheck = null;
let downloadedUpdatePath = "";
let updateDownloadController = null;
let systemRuntimeRegistry = null;
let emulatorStorageLayout = null;
let localLibraryStore = null;
let libretroRunner = null;
let standaloneEmulatorManager = null;
const startupWarnings = [];
const accountsClient = new AccountsClient({ directory: userDataDirectory, safeStorage, config: accountsConfig });

async function fileExists(targetPath) {
  try {
    await fs.access(targetPath);
    return true;
  } catch {
    return false;
  }
}

function loadVaultSecret({ force = false } = {}) {
  if (process.env.VICKYMIAN_CATALOG_KEY) {
    return process.env.VICKYMIAN_CATALOG_KEY;
  }
  try {
    const resolved = require.resolve(catalogVaultKeyModulePath);
    if (force) delete require.cache[resolved];
    const keyModule = require(resolved);
    if (typeof keyModule?.getVaultSecret === "function") {
      return keyModule.getVaultSecret();
    }
  } catch {
    return null;
  }
  return null;
}

async function getCatalogVaultReader({ force = false } = {}) {
  if (catalogVaultReader && !force) return catalogVaultReader;
  if (force) catalogVaultReader = null;
  if (!(await fileExists(catalogVaultPath))) return null;
  const secret = loadVaultSecret({ force });
  if (!secret) {
    throw new Error("Falta la clave interna para abrir el almacén de catálogos.");
  }
  catalogVaultReader = new CatalogVaultReader(catalogVaultPath, secret);
  return catalogVaultReader;
}

async function listAvailableConsoles({ force = false } = {}) {
  if (force) {
    consoleCatalogCache.clear();
    catalogGames.clear();
  }
  const reader = await getCatalogVaultReader({ force });
  if (reader) {
    const result = await reader.readIndex({ force });
    return { ...result, source: "vault" };
  }
  if (app.isPackaged) {
    return {
      consoles: [],
      errors: ["No se encontró el almacén cifrado de catálogos incluido en la aplicación."],
      source: "missing"
    };
  }
  if (!(await fileExists(catalogDirectory))) {
    return {
      consoles: [],
      errors: ["No se encontraron catálogos compilados ni la carpeta local de catálogos."],
      source: "missing"
    };
  }
  const result = await listCatalogConsoles(catalogDirectory);
  return { ...result, source: "directory" };
}

async function loadSingleConsoleCatalog(consoleId, { force = false } = {}) {
  const normalizedId = String(consoleId || "").toLowerCase().replace(/[^a-z0-9_-]/g, "");
  if (!normalizedId) {
    throw new TypeError("El identificador de consola no es válido.");
  }

  let cached = !force ? consoleCatalogCache.get(normalizedId) : null;
  if (!cached) {
    const reader = await getCatalogVaultReader({ force: false });
    if (reader) {
      cached = await reader.loadConsole(normalizedId);
    } else if (!app.isPackaged) {
      const loaded = await loadConsoleCatalog(catalogDirectory, normalizedId);
      const gameGroups = groupCatalogGames(loaded.games).map(group => group.map(game => game.id));
      cached = {
        console: { ...loaded.console, count: gameGroups.length, rawCount: loaded.console.count },
        games: loaded.games,
        gameGroups,
        errors: loaded.errors
      };
    } else {
      throw new Error("No se encontró el almacén cifrado de catálogos.");
    }
    consoleCatalogCache.set(normalizedId, cached);
    for (const game of cached.games) {
      catalogGames.set(game.id, game);
    }
  }

  const enrichedGames = await artworkStore.enrichGames(cached.games);
  return {
    console: cached.console,
    games: enrichedGames,
    gameGroups: cached.gameGroups,
    errors: cached.errors || []
  };
}

async function loadTheGamesDBApiKey() {
  let encryptedKey;
  try {
    encryptedKey = await fs.readFile(apiKeyPath);
  } catch (error) {
    if (error.code === "ENOENT") return "";
    throw error;
  }
  if (!safeStorage.isEncryptionAvailable()) {
    throw new Error("Windows no permite descifrar la API key guardada de TheGamesDB.");
  }
  return safeStorage.decryptString(encryptedKey);
}

async function saveTheGamesDBApiKey(value) {
  const apiKey = typeof value === "string" ? value.trim() : "";
  if (!apiKey || apiKey.length > 512) throw new TypeError("La API key no es válida.");
  if (!safeStorage.isEncryptionAvailable()) {
    throw new Error("El almacenamiento cifrado no está disponible en este equipo.");
  }

  const encryptedKey = safeStorage.encryptString(apiKey);
  await fs.mkdir(path.dirname(apiKeyPath), { recursive: true });
  const temporaryPath = `${apiKeyPath}.${Date.now()}.tmp`;
  try {
    await fs.writeFile(temporaryPath, encryptedKey, { flag: "wx" });
    await fs.rename(temporaryPath, apiKeyPath);
  } catch (error) {
    await fs.rm(temporaryPath, { force: true });
    throw error;
  }
  theGamesDBApiKey = apiKey;
}

async function loadArchiveCredentials() {
  let encryptedCredentials;
  try {
    encryptedCredentials = await fs.readFile(archiveCredentialsPath);
  } catch (error) {
    if (error.code === "ENOENT") return;
    throw error;
  }
  if (!safeStorage.isEncryptionAvailable()) {
    throw new Error("Windows no permite descifrar las credenciales guardadas de Archive.org.");
  }
  const credentials = JSON.parse(safeStorage.decryptString(encryptedCredentials));
  if (typeof credentials.email !== "string" || typeof credentials.password !== "string") {
    throw new Error("Las credenciales guardadas de Archive.org no tienen un formato válido.");
  }
  archiveCredentials = credentials;
}

async function saveArchiveCredentials(email, password) {
  if (!safeStorage.isEncryptionAvailable()) {
    throw new Error("El almacenamiento cifrado no está disponible en este equipo.");
  }
  const normalizedEmail = typeof email === "string" ? email.trim() : "";
  const cookie = await loginArchiveOrg(normalizedEmail, password);
  const credentials = { email: normalizedEmail, password };
  const encryptedCredentials = safeStorage.encryptString(JSON.stringify(credentials));
  await fs.mkdir(path.dirname(archiveCredentialsPath), { recursive: true });
  const temporaryPath = `${archiveCredentialsPath}.${Date.now()}.tmp`;
  try {
    await fs.writeFile(temporaryPath, encryptedCredentials, { flag: "wx" });
    await fs.rename(temporaryPath, archiveCredentialsPath);
  } catch (error) {
    await fs.rm(temporaryPath, { force: true });
    throw error;
  }
  archiveCredentials = credentials;
  archiveCookie = cookie;
}

async function getArchiveCookie(forceRefresh = false) {
  if (!archiveCredentials) {
    throw new Error("Este enlace requiere una cuenta de Archive.org. Configura tu cuenta en la aplicación.");
  }
  if (archiveCookie && !forceRefresh) return archiveCookie;
  if (archiveLoginPromise) return archiveLoginPromise;
  const { email, password } = archiveCredentials;
  archiveLoginPromise = loginArchiveOrg(email, password)
    .then(cookie => {
      if (archiveCredentials && archiveCredentials.email === email) {
        archiveCookie = cookie;
      }
      return cookie;
    })
    .finally(() => {
      archiveLoginPromise = null;
    });
  return archiveLoginPromise;
}

async function clearArchiveCredentials() {
  await fs.rm(archiveCredentialsPath, { force: true });
  archiveCredentials = null;
  archiveCookie = "";
}

async function loadScreenScraperCredentials() {
  let encryptedCredentials;
  try {
    encryptedCredentials = await fs.readFile(screenScraperCredentialsPath);
  } catch (error) {
    if (error.code === "ENOENT") return;
    throw error;
  }
  if (!safeStorage.isEncryptionAvailable()) {
    throw new Error("Windows no permite descifrar las credenciales guardadas de ScreenScraper.");
  }
  const credentials = JSON.parse(safeStorage.decryptString(encryptedCredentials));
  if (typeof credentials.devId !== "string" || typeof credentials.devPassword !== "string") {
    throw new Error("Las credenciales guardadas de ScreenScraper no tienen un formato válido.");
  }
  screenScraperCredentials = {
    devId: credentials.devId,
    devPassword: credentials.devPassword,
    username: typeof credentials.username === "string" ? credentials.username : "",
    password: typeof credentials.password === "string" ? credentials.password : "",
    maxThreads: Number.isInteger(credentials.maxThreads) ? credentials.maxThreads : 1
  };
}

async function saveScreenScraperCredentials(rawCredentials) {
  if (!safeStorage.isEncryptionAvailable()) {
    throw new Error("El almacenamiento cifrado no está disponible en este equipo.");
  }
  const verified = await artworkStore.verifyScreenScraperCredentials(rawCredentials);
  const encryptedCredentials = safeStorage.encryptString(JSON.stringify(verified));
  await fs.mkdir(path.dirname(screenScraperCredentialsPath), { recursive: true });
  const temporaryPath = `${screenScraperCredentialsPath}.${Date.now()}.tmp`;
  try {
    await fs.writeFile(temporaryPath, encryptedCredentials, { flag: "wx" });
    await fs.rename(temporaryPath, screenScraperCredentialsPath);
  } catch (error) {
    await fs.rm(temporaryPath, { force: true });
    throw error;
  }
  screenScraperCredentials = verified;
  await artworkStore.clearScreenScraperMisses();
}

async function clearScreenScraperCredentials() {
  await fs.rm(screenScraperCredentialsPath, { force: true });
  screenScraperCredentials = null;
  if (artworkStore) await artworkStore.clearScreenScraperMisses();
}

function getCatalogGame(gameId) {
  if (typeof gameId !== "string" || !catalogGames.has(gameId)) {
    throw new Error("No se encontró el juego para buscar su portada.");
  }
  return catalogGames.get(gameId);
}

function getDownloadManager() {
  if (!downloadManager) {
    throw new Error(downloadStorageError || "La cola de descargas no está disponible.");
  }
  return downloadManager;
}

function getDownloadCallbacks(event, record) {
  const requiresArchiveAuth = record.downloadType !== "torrent" && isArchiveOrgHost(record.url);
  let lastProgressSentAt = 0;
  const send = (channel, payload) => {
    if (!event.sender.isDestroyed()) event.sender.send(channel, payload);
  };
  return {
    archiveCookie: requiresArchiveAuth ? archiveCookie : "",
    ensureArchiveCookie: requiresArchiveAuth && archiveCredentials ? () => getArchiveCookie(false) : undefined,
    refreshArchiveCookie: requiresArchiveAuth ? () => getArchiveCookie(true) : undefined,
    onUpdate: update => send("catalog:download-update", update),
    onProgress: progress => {
      const now = Date.now();
      const isComplete = progress.totalBytes > 0 && progress.downloadedBytes >= progress.totalBytes;
      if (!isComplete && now - lastProgressSentAt < 150) return;
      lastProgressSentAt = now;
      send("catalog:download-progress", progress);
    }
  };
}

async function downloadFile(event, downloadId, target, suggestedName, displayName, downloadOptions = {}) {
  const manager = getDownloadManager();
  if (typeof downloadId !== "string" || !downloadId) {
    throw new TypeError("El identificador de descarga no es válido.");
  }
  const url = validateDownloadUrl(target);
  const filename = getSafeFilename(suggestedName);
  const options = {
    title: "Guardar juego",
    defaultPath: path.join(app.getPath("downloads"), filename),
    buttonLabel: "Guardar"
  };
  const parent = BrowserWindow.getFocusedWindow();
  const saveResult = parent
    ? await dialog.showSaveDialog(parent, options)
    : await dialog.showSaveDialog(options);
  if (saveResult.canceled || !saveResult.filePath) return { status: "cancelled" };

  const isTorrent = Boolean(downloadOptions?.isTorrent);
  const torrentFilePath = isTorrent && typeof downloadOptions?.torrentFilePath === "string"
    ? downloadOptions.torrentFilePath.trim()
    : "";
  const totalBytes = Number.isSafeInteger(downloadOptions?.sizeBytes) && downloadOptions.sizeBytes > 0
    ? downloadOptions.sizeBytes
    : 0;

  await manager.create({
    id: downloadId,
    url,
    destination: saveResult.filePath,
    name: displayName,
    filename,
    downloadType: isTorrent ? "torrent" : "http",
    torrentFilePath,
    totalBytes
  });
  const record = manager.getPrivate(downloadId);
  return manager.start(downloadId, getDownloadCallbacks(event, record));
}

function createWindow() {
  const window = new BrowserWindow({
    width: 1440,
    height: 940,
    minWidth: 760,
    minHeight: 640,
    backgroundColor: "#080b1b",
    icon: path.join(__dirname, "..", "assets", "VickymianBox.ico"),
    title: "VickymianBox ROM Manager",
    autoHideMenuBar: true,
    webPreferences: {
      preload: path.join(__dirname, "preload.cjs"),
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: true
    }
  });

  let recentRenderCrashTimes = [];
  window.webContents.on("render-process-gone", (_event, details) => {
    if (details.reason === "clean-exit") return;
    console.error("El proceso de renderizado se detuvo inesperadamente.", details);
    const now = Date.now();
    recentRenderCrashTimes = recentRenderCrashTimes.filter(time => now - time < 30000);
    recentRenderCrashTimes.push(now);
    if (!window.isDestroyed() && recentRenderCrashTimes.length <= 2) {
      window.loadFile(path.join(__dirname, "..", "index.html"));
      return;
    }
    dialog.showErrorBox(
      "VickymianBox ROM Manager",
      `La interfaz gráfica se cerró de forma inesperada (${details.reason}). Vuelve a abrir la aplicación.`
    );
  });

  window.loadFile(path.join(__dirname, "..", "index.html"));
}

app.on("child-process-gone", (_event, details) => {
  if (details.reason !== "clean-exit") {
    console.error("Un proceso auxiliar de Electron se detuvo inesperadamente.", details);
  }
});

function assertConsoleUnlocked(consoleId) {
  if (isConsoleLocked(accountsClient.access, consoleId)) {
    throw new Error("Esta consola está bloqueada en la prueba gratuita. Crea una cuenta para desbloquearla.");
  }
}

function registerAppHandler(channel, handler) {
  ipcMain.handle(channel, async (...args) => {
    if (!channel.startsWith("update:")) await accountsClient.assertAccess();
    return handler(...args);
  });
}

ipcMain.handle("app:take-startup-warnings", () => startupWarnings.splice(0));
ipcMain.handle("accounts:restore", () => accountsClient.restore());
ipcMain.handle("accounts:prepare", () => accountsClient.prepareSession());
ipcMain.handle("accounts:continue", () => accountsClient.continueRemembered());
ipcMain.handle("accounts:trial", () => accountsClient.startTrial());
ipcMain.handle("accounts:sign-in", (_event, email, password, remember) => accountsClient.signIn(email, password, remember));
ipcMain.handle("accounts:register", (_event, email, password) => accountsClient.register(email, password));
ipcMain.handle("accounts:complete-registration", (_event, name) => accountsClient.completeRegistration(name));
ipcMain.handle("accounts:verify-email", (_event, remember) => accountsClient.activateAndRemember(remember));
ipcMain.handle("accounts:send-verification", () => accountsClient.sendVerification());
ipcMain.handle("accounts:reset-password", (_event, email) => accountsClient.resetPassword(email));
ipcMain.handle("accounts:access", () => accountsClient.assertAccess());
ipcMain.handle("accounts:sign-out", () => accountsClient.signOut());

registerAppHandler("catalog:download", (event, downloadId, target, filename, name, options) =>
  downloadFile(event, downloadId, target, filename, name, options));
registerAppHandler("catalog:list-downloads", () => getDownloadManager().list());
registerAppHandler("catalog:pause-download", async (event, downloadId) => {
  const manager = getDownloadManager();
  const record = manager.getPrivate(downloadId);
  if (!record) throw new Error("No se encontró la descarga guardada.");
  return manager.pause(downloadId, getDownloadCallbacks(event, record));
});
registerAppHandler("catalog:resume-download", (event, downloadId) => {
  const manager = getDownloadManager();
  const record = manager.getPrivate(downloadId);
  if (!record) throw new Error("No se encontró la descarga guardada.");
  const operation = manager.start(downloadId, getDownloadCallbacks(event, record));
  operation.catch(async error => {
    console.error("No se pudo reanudar la descarga.", error);
    const current = manager.getPrivate(downloadId);
    if (!current) return;
    current.status = "paused";
    current.error = error.message || "No se pudo reanudar la descarga.";
    try {
      await manager.persist();
    } catch (persistError) {
      console.error("No se pudo guardar el error de la descarga.", persistError);
    }
    if (!event.sender.isDestroyed()) {
      event.sender.send("catalog:download-update", manager.get(downloadId));
    }
  });
  return manager.get(downloadId);
});
registerAppHandler("catalog:cancel-download", async (event, downloadId) => {
  const manager = getDownloadManager();
  const record = manager.getPrivate(downloadId);
  if (!record) throw new Error("No se encontró la descarga guardada.");
  return manager.cancel(downloadId, getDownloadCallbacks(event, record));
});
registerAppHandler("catalog:remove-download", (_event, downloadId) => getDownloadManager().remove(downloadId));
registerAppHandler("catalog:list-consoles", (_event, options) => listAvailableConsoles({
  force: options?.force === true
}));
registerAppHandler("catalog:load-console", (_event, consoleId, options) => {
  assertConsoleUnlocked(consoleId);
  return loadSingleConsoleCatalog(consoleId, { force: options?.force === true });
});
registerAppHandler("artwork:api-status", () => ({
  configured: Boolean(theGamesDBApiKey),
  secureStorageAvailable: safeStorage.isEncryptionAvailable()
}));
registerAppHandler("archive-org:status", () => ({
  configured: Boolean(archiveCredentials),
  email: archiveCredentials?.email || "",
  secureStorageAvailable: safeStorage.isEncryptionAvailable()
}));
registerAppHandler("archive-org:save-credentials", async (_event, email, password) => {
  await saveArchiveCredentials(email, password);
  return { configured: true };
});
registerAppHandler("archive-org:clear-credentials", async () => {
  await clearArchiveCredentials();
  return { configured: false };
});
registerAppHandler("screenscraper:status", () => ({
  configured: Boolean(screenScraperCredentials),
  devId: screenScraperCredentials?.devId || "",
  username: screenScraperCredentials?.username || "",
  secureStorageAvailable: safeStorage.isEncryptionAvailable()
}));
registerAppHandler("screenscraper:save-credentials", async (_event, credentials) => {
  await saveScreenScraperCredentials(credentials);
  return { configured: true };
});
registerAppHandler("screenscraper:clear-credentials", async () => {
  await clearScreenScraperCredentials();
  return { configured: false };
});
registerAppHandler("artwork:save-api-key", async (_event, apiKey) => {
  await saveTheGamesDBApiKey(apiKey);
  return { configured: true };
});
registerAppHandler("artwork:search", async (_event, gameId, query, provider, refresh) => {
  const game = getCatalogGame(gameId);
  if (provider === "libretro") return artworkStore.searchLibretro(game, query, { refresh: refresh === true });
  if (provider === "screenscraper") {
    return artworkStore.searchScreenScraper(game, query, screenScraperCredentials, { refresh: refresh === true });
  }
  if (provider === "thegamesdb") return artworkStore.search(game, query, theGamesDBApiKey, { refresh: refresh === true });
  throw new TypeError("El origen de búsqueda no es válido.");
});
registerAppHandler("artwork:save-cover", async (_event, gameId, query, resultId, provider) => {
  return artworkStore.saveCover(getCatalogGame(gameId), query, resultId, provider);
});
registerAppHandler("artwork:load-for-game", (_event, gameId) => artworkStore.loadAutoCover(getCatalogGame(gameId), {
  screenScraperCredentials
}));
registerAppHandler("catalog:open-download-folder", async (_event, downloadId) => {
  const record = getDownloadManager().getPrivate(downloadId);
  if (!record || record.status !== "completed") throw new Error("No se encontró la descarga para abrir su carpeta.");

  const directory = path.dirname(record.destination);
  const error = await shell.openPath(directory);
  if (error) throw new Error(`No se pudo abrir la carpeta de descarga: ${error}`);
  return directory;
});
ipcMain.handle("update:check", async () => {
  const result = await checkForWindowsUpdate({ currentVersion: app.getVersion() });
  latestUpdateCheck = result;
  return {
    ...result,
    isPortablePackaged: Boolean(app.isPackaged && process.env.PORTABLE_EXECUTABLE_FILE)
  };
});
ipcMain.handle("update:download", async event => {
  if (!latestUpdateCheck?.available || !latestUpdateCheck.artifact) {
    throw new Error("No hay ninguna actualización pendiente para descargar.");
  }
  if (updateDownloadController) {
    throw new Error("Ya hay una descarga de actualización en curso.");
  }
  const controller = new AbortController();
  updateDownloadController = controller;
  let lastSentAt = 0;
  try {
    const portableExe = process.env.PORTABLE_EXECUTABLE_FILE || "";
    const targetDir = portableExe ? path.dirname(portableExe) : updatesDirectory;
    const result = await downloadAndVerifyWindowsUpdate({
      artifact: latestUpdateCheck.artifact,
      targetDir,
      signal: controller.signal,
      onProgress: progress => {
        const now = Date.now();
        if (progress.percent < 100 && now - lastSentAt < 120) return;
        lastSentAt = now;
        if (!event.sender.isDestroyed()) {
          event.sender.send("update:progress", progress);
        }
      }
    });
    downloadedUpdatePath = result.filePath;
    return {
      ready: true,
      filePath: result.filePath,
      canAutoRestart: Boolean(app.isPackaged && portableExe)
    };
  } finally {
    updateDownloadController = null;
  }
});
ipcMain.handle("update:apply", async () => {
  if (!downloadedUpdatePath) {
    throw new Error("Primero debes descargar la actualización.");
  }
  const result = await launchPortableSwapAndRestart({
    downloadedExePath: downloadedUpdatePath,
    currentExePath: process.env.PORTABLE_EXECUTABLE_FILE || "",
    pid: process.pid
  });
  if (result.mode === "restarting") {
    setTimeout(() => app.quit(), 150);
    return { restarting: true };
  }
  await shell.showItemInFolder(result.filePath);
  return { restarting: false, filePath: result.filePath };
});

registerAppHandler("emulator:list-local", async () => {
  if (!localLibraryStore) return [];
  return localLibraryStore.entries;
});

registerAppHandler("emulator:scan-local", async (_event, extraRoots = []) => {
  if (!localLibraryStore) throw new Error("Biblioteca local no inicializada.");
  return localLibraryStore.scanLocalFolders(Array.isArray(extraRoots) ? extraRoots : []);
});

registerAppHandler("emulator:check-bios", async (_event, consoleId) => {
  if (!systemRuntimeRegistry || !emulatorStorageLayout) return [];
  if (consoleId) {
    const runtime = systemRuntimeRegistry.resolve(consoleId);
    return runtime ? emulatorStorageLayout.checkBiosStatus(runtime) : [];
  }
  const all = [];
  for (const runtime of systemRuntimeRegistry.allSystems()) {
    if (runtime.bios.length > 0) {
      all.push({
        consoleId: runtime.canonicalId,
        consoleName: runtime.name,
        items: await emulatorStorageLayout.checkBiosStatus(runtime)
      });
    }
  }
  return all;
});

registerAppHandler("emulator:launch", async (_event, { consoleId, romPath, fullscreen = false } = {}) => {
  if (!systemRuntimeRegistry || !libretroRunner || !standaloneEmulatorManager) {
    throw new Error("Sistema de emulación no inicializado.");
  }
  const runtime = systemRuntimeRegistry.resolve(consoleId);
  if (!runtime) throw new Error(`Consola no reconocida en systems-runtime.json: ${consoleId}`);
  assertConsoleUnlocked(consoleId);
  assertConsoleUnlocked(runtime.canonicalId);
  const winSpec = runtime.windows || {};
  if (winSpec.engine === "libretro") {
    return libretroRunner.launch({ runtime, romPath, fullscreen });
  }
  if (winSpec.engine === "standalone_exe" && winSpec.emulatorId) {
    return standaloneEmulatorManager.launch({ emulatorId: winSpec.emulatorId, romPath });
  }
  throw new Error(`La consola ${runtime.name} no tiene motor Windows configurado.`);
});

app.whenReady().then(async () => {
  try {
    await migrateArtworkDirectory(legacyUserDataDirectory, userDataDirectory);
    await migrateArtworkDirectory(brandedUserDataDirectory, userDataDirectory);
    systemRuntimeRegistry = await SystemRuntimeRegistry.fromFile();
    emulatorStorageLayout = new VickymianStorageLayout(userDataDirectory, systemRuntimeRegistry.storageConfig);
    await emulatorStorageLayout.ensureBaseDirectories();
    localLibraryStore = new LocalLibraryStore(emulatorStorageLayout, systemRuntimeRegistry);
    await localLibraryStore.load();
    libretroRunner = new LibretroRunner({ storageLayout: emulatorStorageLayout });
    standaloneEmulatorManager = new StandaloneEmulatorManager({ storageLayout: emulatorStorageLayout });
    artworkStore = new ArtworkStore(artworkDirectory);
    await artworkStore.initialize();
    try {
      theGamesDBApiKey = await loadTheGamesDBApiKey();
    } catch (error) {
      startupWarnings.push({ title: "TheGamesDB", message: `No se pudo leer la API key cifrada. Puedes volver a configurarla desde la app.\n\n${error.message}` });
    }
    try {
      await loadArchiveCredentials();
    } catch (error) {
      startupWarnings.push({ title: "Archive.org", message: `No se pudieron leer las credenciales cifradas. Configura de nuevo tu cuenta desde la app.\n\n${error.message}` });
    }
    try {
      await loadScreenScraperCredentials();
    } catch (error) {
      startupWarnings.push({ title: "ScreenScraper", message: `No se pudieron leer las credenciales cifradas. Configura de nuevo ScreenScraper desde la app.\n\n${error.message}` });
    }
    try {
      const manager = new DownloadManager(downloadStatePath, safeStorage, { torrentCacheDir: torrentCacheDirectory });
      await manager.initialize();
      downloadManager = manager;
    } catch (error) {
      downloadStorageError = `No se pudieron recuperar las descargas guardadas. No se iniciarán descargas para evitar sobrescribir esa cola.\n\n${error.message}`;
      startupWarnings.push({ title: "Descargas guardadas", message: downloadStorageError });
    }
    protocol.handle("vickymianbox-cover", async request => {
      try {
        const url = new URL(request.url);
        const cover = url.hostname === "preview"
          ? await artworkStore.readPreview(...url.pathname.split("/").filter(Boolean))
          : await artworkStore.readCover(url.hostname);
        if (!cover) return new Response("Portada no encontrada.", { status: 404 });
        return new Response(cover.bytes, {
          headers: {
            "Content-Type": cover.contentType,
            "Cache-Control": "no-store",
            "X-Content-Type-Options": "nosniff"
          }
        });
      } catch (error) {
        console.error("No se pudo leer la portada local.", error);
        return new Response("No se pudo leer la portada local.", { status: 500 });
      }
    });
    createWindow();
    app.on("activate", () => {
      if (BrowserWindow.getAllWindows().length === 0) createWindow();
    });
  } catch (error) {
    dialog.showErrorBox("VickymianBox ROM Manager", `No se pudo iniciar la aplicación.\n\n${error.message}`);
    app.quit();
  }
});

app.on("window-all-closed", () => {
  if (process.platform !== "darwin") app.quit();
});

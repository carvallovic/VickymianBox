const { contextBridge, ipcRenderer } = require("electron");

contextBridge.exposeInMainWorld("pixelVault", {
  takeStartupWarnings: () => ipcRenderer.invoke("app:take-startup-warnings"),
  accountsRestore: () => ipcRenderer.invoke("accounts:restore"),
  accountsPrepare: () => ipcRenderer.invoke("accounts:prepare"),
  accountsContinue: () => ipcRenderer.invoke("accounts:continue"),
  accountsTrial: () => ipcRenderer.invoke("accounts:trial"),
  accountsSignIn: (email, password, remember) => ipcRenderer.invoke("accounts:sign-in", email, password, remember),
  accountsRegister: (email, password) => ipcRenderer.invoke("accounts:register", email, password),
  accountsCompleteRegistration: name => ipcRenderer.invoke("accounts:complete-registration", name),
  accountsVerifyEmail: remember => ipcRenderer.invoke("accounts:verify-email", remember),
  accountsSendVerification: () => ipcRenderer.invoke("accounts:send-verification"),
  accountsResetPassword: email => ipcRenderer.invoke("accounts:reset-password", email),
  accountsAccess: () => ipcRenderer.invoke("accounts:access"),
  accountsSignOut: () => ipcRenderer.invoke("accounts:sign-out"),
  download: (downloadId, url, filename, name, options) => ipcRenderer.invoke("catalog:download", downloadId, url, filename, name, options),
  listDownloads: () => ipcRenderer.invoke("catalog:list-downloads"),
  pauseDownload: downloadId => ipcRenderer.invoke("catalog:pause-download", downloadId),
  resumeDownload: downloadId => ipcRenderer.invoke("catalog:resume-download", downloadId),
  cancelDownload: downloadId => ipcRenderer.invoke("catalog:cancel-download", downloadId),
  removeDownload: downloadId => ipcRenderer.invoke("catalog:remove-download", downloadId),
  openDownloadFolder: downloadId => ipcRenderer.invoke("catalog:open-download-folder", downloadId),
  listConsoles: options => ipcRenderer.invoke("catalog:list-consoles", options),
  loadConsoleCatalog: (consoleId, options) => ipcRenderer.invoke("catalog:load-console", consoleId, options),
  getArtworkApiStatus: () => ipcRenderer.invoke("artwork:api-status"),
  saveArtworkApiKey: apiKey => ipcRenderer.invoke("artwork:save-api-key", apiKey),
  getArchiveAuthStatus: () => ipcRenderer.invoke("archive-org:status"),
  saveArchiveCredentials: (email, password) => ipcRenderer.invoke("archive-org:save-credentials", email, password),
  clearArchiveCredentials: () => ipcRenderer.invoke("archive-org:clear-credentials"),
  getScreenScraperStatus: () => ipcRenderer.invoke("screenscraper:status"),
  saveScreenScraperCredentials: credentials => ipcRenderer.invoke("screenscraper:save-credentials", credentials),
  clearScreenScraperCredentials: () => ipcRenderer.invoke("screenscraper:clear-credentials"),
  searchArtwork: (gameId, query, provider, refresh) => ipcRenderer.invoke("artwork:search", gameId, query, provider, refresh),
  saveArtworkCover: (gameId, query, resultId, provider) => ipcRenderer.invoke("artwork:save-cover", gameId, query, resultId, provider),
  loadArtworkForGame: gameId => ipcRenderer.invoke("artwork:load-for-game", gameId),
  onDownloadProgress: callback => {
    const listener = (_event, progress) => callback(progress);
    ipcRenderer.on("catalog:download-progress", listener);
    return () => ipcRenderer.removeListener("catalog:download-progress", listener);
  },
  onDownloadUpdate: callback => {
    const listener = (_event, update) => callback(update);
    ipcRenderer.on("catalog:download-update", listener);
    return () => ipcRenderer.removeListener("catalog:download-update", listener);
  },
  checkForUpdate: () => ipcRenderer.invoke("update:check"),
  downloadUpdate: () => ipcRenderer.invoke("update:download"),
  applyUpdate: () => ipcRenderer.invoke("update:apply"),
  listLocalRoms: () => ipcRenderer.invoke("emulator:list-local"),
  scanLocalRoms: extraRoots => ipcRenderer.invoke("emulator:scan-local", extraRoots),
  checkBiosStatus: consoleId => ipcRenderer.invoke("emulator:check-bios", consoleId),
  launchEmulator: payload => ipcRenderer.invoke("emulator:launch", payload),
  onUpdateProgress: callback => {
    const listener = (_event, progress) => callback(progress);
    ipcRenderer.on("update:progress", listener);
    return () => ipcRenderer.removeListener("update:progress", listener);
  }
});

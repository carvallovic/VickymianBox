const grid = document.querySelector("#game-grid");
const searchInput = document.querySelector("#search-input");
const searchForm = document.querySelector("#search-form");
const filters = document.querySelector("#filters");
const sortSelect = document.querySelector("#sort-select");
const dialog = document.querySelector("#game-dialog");
const versionsDialog = document.querySelector("#versions-dialog");
const artworkDialog = document.querySelector("#artwork-dialog");
const artworkSettingsDialog = document.querySelector("#artwork-settings-dialog");
const artworkSearchForm = document.querySelector("#artwork-search-form");
const artworkQueryInput = document.querySelector("#artwork-query");
const artworkSearchStatus = document.querySelector("#artwork-search-status");
const artworkResults = document.querySelector("#artwork-results");
const artworkSettingsForm = document.querySelector("#artwork-settings-form");
const artworkApiKeyInput = document.querySelector("#artwork-api-key");
const artworkSettingsStatus = document.querySelector("#artwork-settings-status");
const archiveSettingsDialog = document.querySelector("#archive-settings-dialog");
const archiveSettingsForm = document.querySelector("#archive-settings-form");
const archiveEmailInput = document.querySelector("#archive-email");
const archivePasswordInput = document.querySelector("#archive-password");
const archiveSettingsStatus = document.querySelector("#archive-settings-status");
const archiveSettingsButton = document.querySelector("#archive-settings-button");
const clearArchiveCredentialsButton = document.querySelector("#clear-archive-credentials");
const screenScraperSettingsDialog = document.querySelector("#screenscraper-settings-dialog");
const screenScraperSettingsForm = document.querySelector("#screenscraper-settings-form");
const screenScraperDevIdInput = document.querySelector("#screenscraper-dev-id");
const screenScraperDevPasswordInput = document.querySelector("#screenscraper-dev-password");
const screenScraperUsernameInput = document.querySelector("#screenscraper-username");
const screenScraperPasswordInput = document.querySelector("#screenscraper-password");
const screenScraperSettingsStatus = document.querySelector("#screenscraper-settings-status");
const screenScraperSettingsButton = document.querySelector("#screenscraper-settings-button");
const clearScreenScraperCredentialsButton = document.querySelector("#clear-screenscraper-credentials");
const artworkRefreshButton = document.querySelector("#refresh-artwork-search");
const artworkSettingsButton = document.querySelector("#artwork-settings-button");
const consoleMenu = document.querySelector("#console-menu");
const consoleMenuGrid = document.querySelector("#console-menu-grid");
const consoleMenuEmpty = document.querySelector("#console-menu-empty");
const consoleSearch = document.querySelector("#console-search");
const consoleSearchField = document.querySelector("#console-search-field");
const libraryView = document.querySelector("#library-view");
const consoleMenuButton = document.querySelector("#console-menu-button");
const allConsolesNavButton = document.querySelector("#all-consoles-nav");
const consolesNavCount = document.querySelector("#consoles-nav-count");
const activeConsoleNavButton = document.querySelector("#active-console-nav");
const activeConsoleNavLabel = document.querySelector("#active-console-nav-label");
const downloadsView = document.querySelector("#downloads-view");
const downloadQueue = document.querySelector("#download-queue");
const downloadsEmpty = document.querySelector("#downloads-empty");
const downloadNavButton = document.querySelector("#download-nav");
const clearFinishedDownloadsButton = document.querySelector("#clear-finished-downloads");
const reloadButton = document.querySelector("#reload-catalogs");
const updateCheckButton = document.querySelector("#update-check-button");
const updateDialog = document.querySelector("#update-dialog");
const updateDialogTitle = document.querySelector("#update-dialog-title");
const updateVersionSummary = document.querySelector("#update-version-summary");
const updateNotesEl = document.querySelector("#update-notes");
const updateProgressWrap = document.querySelector("#update-progress-wrap");
const updateProgressBar = document.querySelector("#update-progress-bar");
const updateProgressText = document.querySelector("#update-progress-text");
const updateProgressPercent = document.querySelector("#update-progress-percent");
const updateStatusEl = document.querySelector("#update-status");
const updateActionButton = document.querySelector("#update-action-button");
const loadMoreButton = document.querySelector("#load-more");
let updateInfo = null;
let updateDownloaded = false;
let updateDownloading = false;
const pageSize = 60;
let games = [];
let gamesById = new Map();
let gameGroups = [];
let gameGroupById = new Map();
let consoles = [];
let loadedConsoleId = "";
let consoleLoadToken = 0;
let activeConsole = "";
let activeView = "all";
let query = "";
let visibleLimit = pageSize;
let appliedFilters = { category: "", genre: "", language: "", year: "", players: "" };
let toastTimer;
let favorites = new Set();
let savedFavorites = [];
let downloads = [];
let artworkGameId = "";
let artworkSearchRunning = false;
let artworkResultProvider = "libretro";
let artworkObserver = null;
let activeArtworkLoads = 0;
let artworkLoadErrorShown = false;
const artworkLoadLimit = 4;
const favoritesStorageKey = "vickymianbox-favorites";
const legacyFavoritesStorageKey = "pixel-vault-favorites";
const attemptedArtworkIds = new Set();
const queuedArtworkIds = new Set();
const artworkLoadQueue = [];

try {
  const legacyFavorites = localStorage.getItem(legacyFavoritesStorageKey);
  const savedFavoritesValue = localStorage.getItem(favoritesStorageKey) || legacyFavorites || "[]";
  const saved = JSON.parse(savedFavoritesValue);
  if (Array.isArray(saved)) savedFavorites = saved.filter(item => typeof item === "string");
  favorites = new Set(savedFavorites);
  if (!localStorage.getItem(favoritesStorageKey) && legacyFavorites) {
    localStorage.setItem(favoritesStorageKey, legacyFavorites);
  }
} catch (error) {
  console.warn("No se pudieron cargar los favoritos guardados.", error);
}

function escapeHtml(value) {
  return String(value).replace(/[&<>"']/g, char => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[char]));
}

function playerLabel(players) {
  if (!players) return "";
  return players === "1" ? "1 jugador" : `${players} jugadores`;
}

function gamesForConsole() {
  return games.filter(game => game.consoleId === activeConsole);
}

function groupsForConsole() {
  return gameGroups.filter(group => group.consoleId === activeConsole);
}

function hydrateGameGroups(groupIds) {
  gamesById = new Map(games.map(game => [game.id, game]));
  gameGroupById = new Map();
  gameGroups = (Array.isArray(groupIds) ? groupIds : games.map(game => [game.id]))
    .map(ids => {
      const variants = Array.isArray(ids) ? ids.map(id => gamesById.get(id)).filter(Boolean) : [];
      if (!variants.length) return null;
      const displayGame = variants.find(game => game.coverUrl) || variants.find(game => game.img) || variants[0];
      const group = { ...displayGame, id: variants[0].id, variants };
      variants.forEach(game => gameGroupById.set(game.id, group));
      return group;
    })
    .filter(Boolean);
}

function migrateConsoleFavorites(consoleGames) {
  let changed = false;
  for (const game of consoleGames) {
    const previousId = `${game.consoleId}:${game.name.toLocaleLowerCase("es")}:${game.id.split(":").pop()}`;
    if (favorites.has(previousId)) {
      favorites.add(game.id);
      favorites.delete(previousId);
      changed = true;
    } else if (game.name && favorites.has(game.name)) {
      favorites.add(game.id);
      changed = true;
    }
  }
  if (changed) {
    savedFavorites = [...favorites];
    try {
      localStorage.setItem(favoritesStorageKey, JSON.stringify(savedFavorites));
      localStorage.removeItem(legacyFavoritesStorageKey);
    } catch (error) {
      console.warn("No se pudieron actualizar los favoritos migrados.", error);
    }
  }
}

function findGameGroup(id) {
  return gameGroupById.get(id) || null;
}

function displayGameForGroup(group) {
  const displayGame = group.variants.find(game => game.coverUrl) || group.variants.find(game => game.img) || group.variants[0];
  const languages = [...new Set(group.variants.flatMap(game => game.languages || (game.language ? game.language.split(/,\s*/) : [])))]
    .sort((a, b) => a.localeCompare(b, "es"));
  return { ...displayGame, language: languages.join(", "), languages };
}

function groupIsFavorite(group) {
  return group.variants.some(game => favorites.has(game.id));
}

function renderConsoleMenu() {
  const iconAliases = { gameboy: "gb", genesis: "megadrive", ps1: "psx" };
  const searchTerm = consoleSearch.value.trim().toLocaleLowerCase("es");
  const matchingConsoles = consoles.filter(item => `${item.name} ${item.id}`.toLocaleLowerCase("es").includes(searchTerm));
  consoleMenuGrid.innerHTML = matchingConsoles.map(item => {
    const iconName = iconAliases[item.id] || item.id;
    const locked = isConsoleLocked(item.id);
    return `<button class="console-card${locked ? " locked" : ""}" type="button" data-console="${escapeHtml(item.id)}">
      ${locked ? '<span class="console-card-lock" role="img" aria-label="Bloqueada">🔒</span>' : ""}
      <span class="console-card-icon"><img data-console-icon src="consolas/${encodeURIComponent(iconName)}.webp" alt=""><span class="console-icon-fallback" hidden>▦</span></span>
      <span class="console-card-info"><strong>${escapeHtml(item.name)}</strong><small>${item.count.toLocaleString("es")} juegos</small></span>
      <span class="console-card-arrow" aria-hidden="true">›</span>
    </button>`;
  }).join("");
  consoleMenuEmpty.hidden = matchingConsoles.length > 0;
  consoleMenuEmpty.querySelector("strong").textContent = consoles.length
    ? "No se encontraron consolas"
    : "No hay catálogos incluidos disponibles";
  consoleMenuEmpty.querySelector("span").textContent = consoles.length
    ? "Prueba con otro nombre o identificador."
    : "Comprueba que la instalación incluya los catálogos.";
  consoleSearchField.hidden = consoles.length === 0;
  document.querySelector("#console-count").textContent = searchTerm
    ? `${matchingConsoles.length} de ${consoles.length} consolas`
    : `${consoles.length} ${consoles.length === 1 ? "consola disponible" : "consolas disponibles"}`;
  consolesNavCount.textContent = consoles.length ? consoles.length.toLocaleString("es") : "";

  consoleMenuGrid.querySelectorAll("[data-console-icon]").forEach(image => {
    image.addEventListener("error", () => {
      image.hidden = true;
      image.nextElementSibling.hidden = false;
    }, { once: true });
  });
}

function showConsoleMenu() {
  consoleLoadToken += 1;
  disconnectArtworkObserver();
  artworkLoadQueue.length = 0;
  queuedArtworkIds.clear();
  activeConsole = "";
  activeView = "all";
  consoleMenu.hidden = false;
  libraryView.hidden = true;
  consoleMenuButton.hidden = true;
  downloadsView.hidden = true;
  downloadNavButton.classList.remove("active");
  document.querySelectorAll(".nav button").forEach(button => button.classList.toggle("active", button === allConsolesNavButton));
  document.querySelector(".app").classList.remove("catalog-selected");
  document.querySelector("#crumb").textContent = "Inicio";
  document.title = "VickymianBox ROM Manager";
  renderConsoleMenu();
}

async function openConsole(consoleId, { force = false } = {}) {
  const selectedConsole = consoles.find(item => item.id === consoleId);
  if (!selectedConsole) return;
  if (isConsoleLocked(consoleId)) {
    showPremiumDialog(selectedConsole.name);
    return;
  }
  const requestToken = ++consoleLoadToken;
  disconnectArtworkObserver();
  artworkLoadQueue.length = 0;
  queuedArtworkIds.clear();
  activeConsole = consoleId;
  activeView = "all";
  query = "";
  searchInput.value = "";
  appliedFilters = { category: "", genre: "", language: "", year: "", players: "" };
  sortSelect.value = "featured";
  visibleLimit = pageSize;
  downloadNavButton.classList.remove("active");
  document.querySelectorAll(".nav button").forEach(button => button.classList.toggle("active", button.dataset.view === "all"));
  consoleMenu.hidden = true;
  libraryView.hidden = false;
  downloadsView.hidden = true;
  consoleMenuButton.hidden = false;
  document.querySelector(".app").classList.add("catalog-selected");
  activeConsoleNavLabel.textContent = selectedConsole.name;
  document.querySelector("#crumb").textContent = `${selectedConsole.name} · Todos los juegos`;
  document.title = `VickymianBox ROM Manager — ${selectedConsole.name}`;
  document.querySelector(".collection-note p").textContent = `Catálogo integrado de ${selectedConsole.name}.`;
  window.scrollTo(0, 0);

  const needsLoad = force || loadedConsoleId !== consoleId;
  if (needsLoad) {
    games = [];
    gamesById = new Map();
    gameGroups = [];
    gameGroupById = new Map();
    attemptedArtworkIds.clear();
    document.querySelector("#hero-count").textContent = selectedConsole.count.toLocaleString("es");
    document.querySelector("#all-count").textContent = selectedConsole.count.toLocaleString("es");
    document.querySelector("#fav-count").textContent = "0";
    document.querySelector("#results-label").textContent = `Cargando catálogo de ${selectedConsole.name}…`;
    document.querySelector("#shown-count").textContent = "";
    loadMoreButton.hidden = true;
    grid.innerHTML = `<div class="empty"><strong>Cargando ${escapeHtml(selectedConsole.name)}…</strong>Preparando juegos del catálogo.</div>`;
    try {
      const result = await window.pixelVault.loadConsoleCatalog(consoleId, { force });
      if (requestToken !== consoleLoadToken || activeConsole !== consoleId) return;
      games = Array.isArray(result.games) ? result.games : [];
      hydrateGameGroups(result.gameGroups);
      loadedConsoleId = consoleId;
      selectedConsole.count = gameGroups.length;
      migrateConsoleFavorites(games);
      showCatalogErrors(result.errors || []);
    } catch (error) {
      if (requestToken !== consoleLoadToken || activeConsole !== consoleId) return;
      console.error(`No se pudo cargar el catálogo de ${selectedConsole.name}.`, error);
      grid.innerHTML = `<div class="empty"><strong>No se pudo cargar ${escapeHtml(selectedConsole.name)}</strong>${escapeHtml(error.message || "Error inesperado al leer el catálogo.")}</div>`;
      showToast(error.message || `No se pudo cargar ${selectedConsole.name}.`);
      return;
    }
  }

  if (requestToken !== consoleLoadToken || activeConsole !== consoleId) return;
  renderFilterOptions();
  render();
}

function renderFilterOptions() {
  const selectedGames = gamesForConsole();
  const valuesByFilter = {
    category: selectedGames.map(game => game.category),
    genre: selectedGames.map(game => game.genre.split(" / ")[0]),
    language: selectedGames.flatMap(game => game.languages || []),
    year: selectedGames.map(game => game.year ? String(game.year) : ""),
    players: selectedGames.map(game => game.players)
  };

  filters.querySelectorAll("select[data-filter]").forEach(select => {
    const filter = select.dataset.filter;
    const values = [...new Set(valuesByFilter[filter].filter(Boolean))];
    values.sort(filter === "year"
      ? (a, b) => Number(b) - Number(a)
      : (a, b) => a.localeCompare(b, "es"));

    const selected = appliedFilters[filter];
    select.replaceChildren(select.options[0]);
    values.forEach(value => {
      const option = document.createElement("option");
      option.value = value;
      option.textContent = value;
      select.append(option);
    });
    select.value = values.includes(selected) ? selected : "";
    appliedFilters[filter] = select.value;
  });
}

function visibleGames() {
  const selectedGroups = groupsForConsole();
  const searchTerm = query.toLocaleLowerCase("es");
  const matches = selectedGroups.filter(group => {
    return (activeView !== "favorites" || groupIsFavorite(group))
      && (activeView !== "recent" || group.variants.some(game => game.year && game.year >= 2021))
      && group.variants.some(game => {
        return (!appliedFilters.category || game.category === appliedFilters.category)
          && (!appliedFilters.genre || game.genre.startsWith(appliedFilters.genre))
          && (!appliedFilters.language || (game.languages || []).includes(appliedFilters.language))
          && (!appliedFilters.year || String(game.year) === appliedFilters.year)
          && (!appliedFilters.players || game.players === appliedFilters.players)
          && game.name.toLocaleLowerCase("es").includes(searchTerm);
      });
  });
  const sortYear = (group, newest) => {
    const years = group.variants.filter(game => game.year).map(game => Number(game.year)).filter(Number.isFinite);
    if (!years.length) return 0;
    return newest ? Math.max(...years) : Math.min(...years);
  };
  if (sortSelect.value === "newest") matches.sort((a, b) => sortYear(b, true) - sortYear(a, true));
  if (sortSelect.value === "oldest") matches.sort((a, b) => sortYear(a, false) - sortYear(b, false));
  if (sortSelect.value === "az") matches.sort((a, b) => a.name.localeCompare(b.name, "es"));
  return matches;
}

function cardTemplate(group) {
  const game = displayGameForGroup(group);
  const saved = groupIsFavorite(group);
  const hasDownload = group.variants.some(variant => variant.url);
  const versionCount = group.variants.length;
  return `<article class="game-card">
    <div class="cover theme-${escapeHtml(game.theme)}" data-game-id="${escapeHtml(game.id)}"${game.coverUrl ? "" : ` data-auto-artwork="${escapeHtml(game.id)}"`}>
      <span class="cover-tag">${escapeHtml(game.consoleShortName)}${game.year ? ` · ${game.year}` : ""}</span>
      <button class="favorite${saved ? " saved" : ""}" data-favorite="${escapeHtml(group.id)}" aria-label="${saved ? "Quitar de" : "Agregar a"} favoritos" aria-pressed="${saved}">${saved ? "♥" : "♡"}</button>
      <span class="cover-glow"></span><span class="cover-icon" aria-hidden="true"${game.coverUrl ? " hidden" : ""}>${escapeHtml(game.icon)}</span>
      ${game.coverUrl ? `<img class="cover-art" data-cover-image src="${escapeHtml(game.coverUrl)}" alt="Portada de ${escapeHtml(game.name)}">` : ""}
      <button class="cover-art-button" type="button" data-artwork="${escapeHtml(game.id)}">${game.coverUrl ? "Cambiar portada" : "Buscar portada"}</button>
    </div>
    <div class="card-body">
      <div class="card-title-row"><h3>${escapeHtml(game.name)}</h3><span>${game.year}</span></div>
      <div class="genre">${escapeHtml(game.genre)}</div>
      <p class="description">${escapeHtml(game.description.replace(/\n/g, " "))}</p>
      <div class="meta">${game.players ? `<span>♙ ${escapeHtml(playerLabel(game.players))}</span>` : ""}${game.language ? `<span>◉ ${escapeHtml(game.language)}</span>` : ""}${versionCount > 1 ? `<span class="version-count">${versionCount} versiones</span>` : ""}</div>
      <div class="card-actions"><button class="details-btn" data-details="${escapeHtml(group.id)}">Ver ficha</button><button class="download-btn" data-download="${escapeHtml(group.id)}" ${hasDownload ? "" : "disabled"}>↓ Descargar</button></div>
    </div>
  </article>`;
}

function disconnectArtworkObserver() {
  if (!artworkObserver) return;
  artworkObserver.disconnect();
  artworkObserver = null;
}

function handleCoverImageFailure(image) {
  const cover = image.closest(".cover");
  const gameId = cover?.dataset.gameId;
  const game = gameId ? findGame(gameId) : null;
  image.remove();
  if (game) {
    game.coverUrl = "";
    const group = findGameGroup(gameId);
    const variant = group?.variants.find(item => item.id === gameId);
    if (variant) variant.coverUrl = "";
  }
  const icon = cover?.querySelector(".cover-icon");
  if (icon) icon.hidden = false;
  if (!artworkLoadErrorShown) {
    artworkLoadErrorShown = true;
    showToast("No se pudo leer una portada guardada. Puedes buscarla manualmente.");
  }
}

function updateGridArtwork(gameId, coverUrl) {
  const game = findGame(gameId);
  if (!game || (game.coverUrl && game.coverUrl !== coverUrl)) return;
  game.coverUrl = coverUrl;
  const group = findGameGroup(gameId);
  if (group) {
    const variant = group.variants.find(item => item.id === gameId);
    if (variant) variant.coverUrl = coverUrl;
  }
  grid.querySelectorAll(".cover[data-auto-artwork]").forEach(cover => {
    if (cover.dataset.autoArtwork !== gameId) return;
    cover.removeAttribute("data-auto-artwork");
    const icon = cover.querySelector(".cover-icon");
    if (icon) icon.hidden = true;
    const image = document.createElement("img");
    image.className = "cover-art";
    image.src = coverUrl;
    image.alt = `Portada de ${game.name}`;
    image.addEventListener("error", () => handleCoverImageFailure(image), { once: true });
    cover.insertBefore(image, cover.querySelector(".cover-art-button"));
    const artworkButton = cover.querySelector(".cover-art-button");
    if (artworkButton) artworkButton.textContent = "Cambiar portada";
  });
  if (dialog.open && dialog.dataset.gameId === gameId) {
    const detailCover = dialog.querySelector(".dialog-cover");
    if (detailCover) detailCover.innerHTML = `<img src="${escapeHtml(coverUrl)}" alt="Portada de ${escapeHtml(game.name)}">`;
  }
}

function artworkPlaceholderIsRendered(gameId) {
  if (libraryView.hidden || !activeConsole) return false;
  return [...grid.querySelectorAll(".cover[data-auto-artwork]")]
    .some(cover => cover.dataset.autoArtwork === gameId);
}

function processArtworkLoadQueue() {
  while (activeArtworkLoads < artworkLoadLimit && artworkLoadQueue.length) {
    const gameId = artworkLoadQueue.shift();
    queuedArtworkIds.delete(gameId);
    const game = findGame(gameId);
    if (!game || game.coverUrl || !artworkPlaceholderIsRendered(gameId)) {
      attemptedArtworkIds.delete(gameId);
      continue;
    }
    activeArtworkLoads += 1;
    window.pixelVault.loadArtworkForGame(gameId)
      .then(coverUrl => {
        if (coverUrl) {
          artworkLoadErrorShown = false;
          updateGridArtwork(gameId, coverUrl);
        }
      })
      .catch(error => {
        attemptedArtworkIds.delete(gameId);
        console.error(`No se pudo cargar automáticamente la portada de ${game.name}.`, error);
        if (!artworkLoadErrorShown) {
          artworkLoadErrorShown = true;
          showToast("No se pudieron cargar algunas portadas. Comprueba la conexión o búscalas manualmente.");
        }
      })
      .finally(() => {
        activeArtworkLoads -= 1;
        processArtworkLoadQueue();
      });
  }
}

function queueArtworkLoad(gameId) {
  const game = findGame(gameId);
  if (!game || game.coverUrl || attemptedArtworkIds.has(gameId) || queuedArtworkIds.has(gameId)) return;
  attemptedArtworkIds.add(gameId);
  queuedArtworkIds.add(gameId);
  artworkLoadQueue.push(gameId);
  processArtworkLoadQueue();
}

function observeGridArtwork() {
  const placeholders = grid.querySelectorAll(".cover[data-auto-artwork]");
  if (!placeholders.length) return;
  if (typeof IntersectionObserver !== "function") {
    placeholders.forEach(cover => queueArtworkLoad(cover.dataset.autoArtwork));
    return;
  }
  const observer = new IntersectionObserver(entries => {
    entries.forEach(entry => {
      if (!entry.isIntersecting) return;
      observer.unobserve(entry.target);
      queueArtworkLoad(entry.target.dataset.autoArtwork);
    });
  }, { rootMargin: "220px 0px", threshold: 0.01 });
  artworkObserver = observer;
  placeholders.forEach(cover => artworkObserver.observe(cover));
}

function render() {
  disconnectArtworkObserver();
  updateDownloadBadge();
  if (activeView === "downloads") {
    consoleMenu.hidden = true;
    libraryView.hidden = true;
    downloadsView.hidden = false;
    consoleMenuButton.hidden = !activeConsole;
    document.querySelector("#crumb").textContent = "Descargas";
    renderDownloadQueue();
    return;
  }

  downloadsView.hidden = true;
  if (activeConsole) {
    consoleMenu.hidden = true;
    libraryView.hidden = false;
    consoleMenuButton.hidden = false;
  } else {
    consoleMenu.hidden = false;
    libraryView.hidden = true;
    consoleMenuButton.hidden = true;
  }

  const result = visibleGames();
  const selectedGames = groupsForConsole();
  const currentConsole = consoles.find(item => item.id === activeConsole);
  const viewTitles = { all: "Todos los juegos", favorites: "Favoritos", recent: "Más recientes" };
  const visible = result.slice(0, visibleLimit);
  grid.innerHTML = visible.length ? visible.map(cardTemplate).join("") : `<div class="empty"><strong>No encontramos juegos</strong>Prueba otra búsqueda o cambia los filtros.</div>`;
  const noun = result.length === 1 ? "juego" : "juegos";
  document.querySelector("#results-label").textContent = `${result.length.toLocaleString("es")} ${noun} en esta vista.`;
  document.querySelector("#shown-count").textContent = result.length > pageSize
    ? `Mostrando ${visible.length.toLocaleString("es")} de ${result.length.toLocaleString("es")}`
    : "";
  loadMoreButton.hidden = visible.length >= result.length;
  document.querySelector("#hero-count").textContent = selectedGames.length.toLocaleString("es");
  activeConsoleNavLabel.textContent = currentConsole ? currentConsole.name : "Consola";
  activeConsoleNavButton.title = currentConsole
    ? `${currentConsole.name} (${selectedGames.length.toLocaleString("es")} ${selectedGames.length === 1 ? "juego" : "juegos"})`
    : "";
  document.querySelector("#all-count").textContent = selectedGames.length.toLocaleString("es");
  document.querySelector("#fav-count").textContent = selectedGames.filter(groupIsFavorite).length.toLocaleString("es");
  document.querySelector("#crumb").textContent = currentConsole ? `${currentConsole.name} · ${viewTitles[activeView]}` : "Inicio";
  if (currentConsole) document.title = `VickymianBox ROM Manager — ${currentConsole.name}`;
  document.querySelector(".collection-note p").textContent = currentConsole
    ? `Catálogo integrado de ${currentConsole.name}.`
    : "No se encontraron catálogos incluidos en la aplicación.";

  grid.querySelectorAll("[data-favorite]").forEach(button => button.addEventListener("click", () => toggleFavorite(button.dataset.favorite)));
  grid.querySelectorAll("[data-details]").forEach(button => button.addEventListener("click", () => showDetails(button.dataset.details)));
  grid.querySelectorAll("[data-download]").forEach(button => button.addEventListener("click", event => openDownload(button.dataset.download, event.currentTarget)));
  grid.querySelectorAll("[data-artwork]").forEach(button => button.addEventListener("click", () => openArtworkSearch(button.dataset.artwork)));
  grid.querySelectorAll("[data-cover-image]").forEach(image => image.addEventListener("error", () => handleCoverImageFailure(image), { once: true }));
  observeGridArtwork();
}

function formatBytes(bytes) {
  if (!bytes) return "0 B";
  const units = ["B", "KB", "MB", "GB"];
  const unitIndex = Math.min(Math.floor(Math.log(bytes) / Math.log(1024)), units.length - 1);
  const value = bytes / (1024 ** unitIndex);
  return `${value.toLocaleString("es", { maximumFractionDigits: unitIndex === 0 ? 0 : 1 })} ${units[unitIndex]}`;
}

function formatDuration(totalSeconds) {
  if (!Number.isFinite(totalSeconds) || totalSeconds < 0) return "";
  const seconds = Math.max(1, Math.round(totalSeconds));
  if (seconds < 60) return `${seconds} s`;
  const minutes = Math.floor(seconds / 60);
  const remSeconds = seconds % 60;
  if (minutes < 60) return remSeconds > 0 ? `${minutes} min ${remSeconds} s` : `${minutes} min`;
  const hours = Math.floor(minutes / 60);
  const remMinutes = minutes % 60;
  if (hours < 24) return remMinutes > 0 ? `${hours} h ${remMinutes} min` : `${hours} h`;
  const days = Math.floor(hours / 24);
  const remHours = hours % 24;
  return remHours > 0 ? `${days} d ${remHours} h` : `${days} d`;
}

function updateDownloadBadge() {
  const activeCount = downloads.filter(item => ["choosing", "downloading", "pausing", "finalizing", "cancelling"].includes(item.status)).length;
  document.querySelector("#download-count").textContent = activeCount ? String(activeCount) : "";
  downloadNavButton.setAttribute("aria-label", activeCount
    ? `Ver ${activeCount} descargas en curso`
    : "Ver descargas");
}

function renderDownloadQueue() {
  downloadsEmpty.hidden = downloads.length > 0;
  clearFinishedDownloadsButton.hidden = !downloads.some(item => ["completed", "cancelled", "failed"].includes(item.status));
  downloadQueue.innerHTML = downloads.map(item => {
    const active = ["choosing", "downloading", "pausing", "finalizing", "cancelling"].includes(item.status);
    const complete = item.status === "completed";
    const resumable = item.status === "paused";
    const retryable = item.status === "cancelled";
    const cancellable = ["downloading", "paused"].includes(item.status);
    const statusLabels = {
      choosing: "Esperando ubicación",
      downloading: "Descargando",
      pausing: "Pausando",
      paused: "Pausada",
      finalizing: "Finalizando",
      cancelling: "Cancelando",
      completed: "Completada",
      cancelled: "Cancelada",
      failed: "Error"
    };
    const percent = complete ? 100 : item.totalBytes > 0
      ? Math.min(100, Math.floor((item.downloadedBytes / item.totalBytes) * 100))
      : 0;
    const progressBarMarkup = active && !item.totalBytes
      ? `<div class="download-progress-bar indeterminate" role="progressbar" aria-label="Progreso de descarga"></div>`
      : `<svg class="download-progress-bar determinate" viewBox="0 0 100 100" preserveAspectRatio="none" role="progressbar" aria-label="Progreso de descarga" aria-valuemin="0" aria-valuemax="100" aria-valuenow="${percent}"><rect class="download-progress-value" x="0" y="0" width="${percent}" height="100"></rect></svg>`;
    const hasProgress = item.status === "downloading" || item.status === "paused" || complete;
    const liveMetrics = item.status === "downloading"
      ? [
          item.downloadSpeed > 0 ? `${formatBytes(item.downloadSpeed)}/s` : "",
          item.downloadType === "torrent" && Number.isFinite(item.peers)
            ? `${item.peers} ${item.peers === 1 ? "peer" : "peers"}`
            : "",
          item.stalled
            ? "Esperando datos del servidor…"
            : item.totalBytes > 0
              ? (Number.isFinite(item.etaSeconds) && item.etaSeconds > 0
                ? `~${formatDuration(item.etaSeconds)} restantes`
                : (item.etaSeconds === 0 ? "Finalizando…" : "Calculando tiempo…"))
              : ""
        ].filter(Boolean).join(" · ")
      : "";
    const detailLine = item.downloadType === "torrent" ? `${item.filename} · Torrent` : item.filename;
    const progressMarkup = hasProgress
      ? `<div class="download-progress-track">${progressBarMarkup}</div>
        <div class="download-progress-label"><span>${formatBytes(item.downloadedBytes)}${item.totalBytes ? ` / ${formatBytes(item.totalBytes)}` : " descargados"}${liveMetrics ? ` · ${liveMetrics}` : ""}</span><span>${item.totalBytes || complete ? `${percent}%` : "Calculando..."}</span></div>`
      : "";
    return `<article class="download-item ${escapeHtml(item.status)}">
      <div class="download-item-header"><strong class="download-item-name">${escapeHtml(item.name)}</strong><span class="download-item-status ${item.status}">${statusLabels[item.status]}</span></div>
      <div class="download-item-detail">${escapeHtml(detailLine)}</div>
      ${progressMarkup}
      ${item.error ? `<div class="download-error">${escapeHtml(item.error)}</div>` : ""}
      ${complete && !item.folderOpened ? `<button class="download-open-folder" type="button" data-open-download-folder="${escapeHtml(item.id)}"${item.openingFolder ? " disabled" : ""}>${item.openingFolder ? "Abriendo carpeta..." : "Abrir carpeta"}</button>` : ""}
      ${resumable ? `<button class="download-control" type="button" data-download-action="resume" data-download-id="${escapeHtml(item.id)}"${item.actionPending ? " disabled" : ""}>${item.actionPending ? "Reanudando..." : "Reanudar"}</button>` : ""}
      ${retryable ? `<button class="download-control" type="button" data-download-action="resume" data-download-id="${escapeHtml(item.id)}"${item.actionPending ? " disabled" : ""}>${item.actionPending ? "Iniciando..." : "Descargar nuevamente"}</button>` : ""}
      ${active && item.status !== "choosing" && item.status !== "finalizing" && item.status !== "cancelling"
        ? `<button class="download-control" type="button" data-download-action="pause" data-download-id="${escapeHtml(item.id)}"${item.actionPending || item.status === "pausing" ? " disabled" : ""}>Pausar</button>`
        : ""}
      ${cancellable ? `<button class="download-control secondary" type="button" data-download-action="cancel" data-download-id="${escapeHtml(item.id)}"${item.actionPending ? " disabled" : ""}>Cancelar</button>` : ""}
    </article>`;
  }).join("");
  downloadQueue.querySelectorAll("[data-open-download-folder]").forEach(button => {
    button.addEventListener("click", () => openDownloadedFolder(button.dataset.openDownloadFolder));
  });
  downloadQueue.querySelectorAll("[data-download-action]").forEach(button => {
    button.addEventListener("click", () => manageDownload(button.dataset.downloadId, button.dataset.downloadAction));
  });
}

function showCatalogErrors(errors) {
  if (!errors.length) return;
  console.error("Hay errores en los archivos de catálogo:", errors);
  const remaining = errors.length > 1 ? ` (y ${errors.length - 1} más)` : "";
  showToast(`Se encontraron errores en los catálogos: ${errors[0]}${remaining}`);
}

async function loadCatalogs(notify = false) {
  reloadButton.disabled = true;
  try {
    const result = await window.pixelVault.listConsoles({ force: notify });
    consoles = Array.isArray(result.consoles) ? result.consoles : [];
    if (notify) {
      loadedConsoleId = "";
      games = [];
      gamesById = new Map();
      gameGroups = [];
      gameGroupById = new Map();
      attemptedArtworkIds.clear();
    }
    if (!consoles.some(item => item.id === activeConsole)) activeConsole = "";
    visibleLimit = pageSize;
    renderConsoleMenu();
    if (activeView === "downloads") {
      render();
    } else if (activeConsole) {
      await openConsole(activeConsole, { force: notify });
    } else {
      showConsoleMenu();
    }
    showCatalogErrors(result.errors || []);
    if (notify && (!result.errors || result.errors.length === 0)) showToast("Catálogos actualizados.");
  } catch (error) {
    console.error("No se pudieron cargar los catálogos.", error);
    showToast(error.message || "No se pudieron cargar los catálogos.");
  } finally {
    reloadButton.disabled = false;
  }
}

function toggleFavorite(id) {
  const group = findGameGroup(id);
  const variants = group ? group.variants : [findGame(id)].filter(Boolean);
  const ids = variants.length ? variants.map(game => game.id) : [id];
  const alreadySaved = ids.some(gameId => favorites.has(gameId));
  ids.forEach(gameId => alreadySaved ? favorites.delete(gameId) : favorites.add(gameId));
  if (alreadySaved) {
    variants.forEach(game => {
      if (game.name) favorites.delete(game.name);
    });
  }
  savedFavorites = [...favorites];
  try {
    localStorage.setItem(favoritesStorageKey, JSON.stringify(savedFavorites));
    localStorage.removeItem(legacyFavoritesStorageKey);
  } catch (error) {
    console.warn("No se pudieron guardar los favoritos.", error);
    showToast("No se pudieron guardar tus favoritos.");
  }
  render();
}

function findGame(id) {
  return gamesById.get(id) || games.find(item => item.id === id);
}

function openModalDialog(modal, focusTarget = null) {
  if (!modal) return;
  if (!modal.open) modal.showModal();
  if (focusTarget) {
    requestAnimationFrame(() => {
      if (modal.open) focusTarget.focus();
    });
  }
}

function showDetails(id) {
  const group = findGameGroup(id);
  const game = group ? displayGameForGroup(group) : findGame(id);
  if (!game) return;
  dialog.dataset.gameId = game.id;
  const hasDownload = group ? group.variants.some(variant => variant.url) : Boolean(game.url);
  const versionCount = group ? group.variants.length : 1;
  dialog.innerHTML = `<div class="game-detail-layout">
      <div class="dialog-cover theme-${escapeHtml(game.theme)}">${game.coverUrl ? `<img src="${escapeHtml(game.coverUrl)}" alt="Portada de ${escapeHtml(game.name)}">` : `<span class="cover-icon">${escapeHtml(game.icon)}</span>`}</div>
      <div class="dialog-content">
        <div class="dialog-head"><div><div class="genre">${escapeHtml(game.consoleName)} · ${escapeHtml(game.genre)}</div><h3 id="dialog-title">${escapeHtml(game.name)}</h3></div><button class="close-btn" aria-label="Cerrar">×</button></div>
        <p class="dialog-description">${escapeHtml(game.description)}</p>
        <div class="dialog-info">
          <div class="info-box"><div class="info-label">Desarrollador</div><div class="info-value">${escapeHtml(game.developer)}</div></div>
          <div class="info-box"><div class="info-label">Publicado por</div><div class="info-value">${escapeHtml(game.publisher)}</div></div>
          <div class="info-box"><div class="info-label">Año</div><div class="info-value">${escapeHtml(game.year)}</div></div>
          <div class="info-box"><div class="info-label">Jugadores · Idioma</div><div class="info-value">${escapeHtml(playerLabel(game.players))}${game.players && game.language ? " · " : ""}${escapeHtml(game.language)}</div></div>
          <div class="info-box"><div class="info-label">Versiones disponibles</div><div class="info-value">${versionCount}</div></div>
          ${versionCount === 1 ? `<div class="info-box full"><div class="info-label">Archivo</div><div class="info-value">${escapeHtml(game.file)}</div></div>
          <div class="info-box"><div class="info-label">Región</div><div class="info-value">${escapeHtml(game.region)}</div></div>` : ""}
        </div>
        <div class="dialog-actions">
          <button class="catalog-button" data-artwork="${escapeHtml(game.id)}" type="button">${game.coverUrl ? "Cambiar portada" : "Buscar portada"}</button>
          <button class="dialog-download" data-download="${escapeHtml(group ? group.id : game.id)}" ${hasDownload ? "" : "disabled"}>${versionCount > 1 ? `↓ Elegir versión (${versionCount})` : `↓ Descargar ${escapeHtml(game.name)}`}</button>
        </div>
      </div>
    </div>`;
  dialog.querySelector(".close-btn").addEventListener("click", () => dialog.close());
  dialog.querySelector("[data-download]").addEventListener("click", event => openDownload(event.currentTarget.dataset.download, event.currentTarget));
  dialog.querySelector("[data-artwork]").addEventListener("click", event => openArtworkSearch(event.currentTarget.dataset.artwork));
  openModalDialog(dialog);
}

function setArtworkSearchStatus(message, isError = false) {
  artworkSearchStatus.textContent = message;
  artworkSearchStatus.classList.toggle("error", isError);
}

function openArtworkSearch(gameId) {
  const game = findGame(gameId);
  if (!game) return;
  artworkGameId = gameId;
  artworkQueryInput.value = game.name;
  document.querySelector("#artwork-game-name").textContent = `${game.name} · ${game.consoleName}`;
  artworkResults.replaceChildren();
  artworkRefreshButton.hidden = true;
  document.querySelector("#search-screenscraper-artwork").hidden = false;
  document.querySelector("#search-thegamesdb-artwork").hidden = false;
  setArtworkSearchStatus("Pulsa Buscar para intentar Libretro → ScreenScraper → TheGamesDB, o elige un origen directo.");
  openModalDialog(artworkDialog, artworkQueryInput);
}

async function runArtworkSearch(provider = "libretro", refresh = false) {
  const game = findGame(artworkGameId);
  if (!game || artworkSearchRunning) return;
  const query = artworkQueryInput.value.trim();
  if (!query) {
    setArtworkSearchStatus("Escribe un nombre para buscar.", true);
    return;
  }

  artworkSearchRunning = true;
  const submitButton = artworkSearchForm.querySelector('button[type="submit"]');
  const screenScraperButton = document.querySelector("#search-screenscraper-artwork");
  const theGamesDbButton = document.querySelector("#search-thegamesdb-artwork");
  submitButton.disabled = true;
  artworkRefreshButton.disabled = true;
  screenScraperButton.disabled = true;
  theGamesDbButton.disabled = true;
  const loadingLabels = {
    libretro: refresh ? "Buscando otra vez en Libretro..." : "Buscando en Libretro...",
    screenscraper: refresh ? "Consultando ScreenScraper otra vez..." : "Buscando en ScreenScraper...",
    thegamesdb: refresh ? "Consultando TheGamesDB otra vez..." : "Buscando en TheGamesDB..."
  };
  setArtworkSearchStatus(loadingLabels[provider] || "Buscando portadas...");
  artworkResults.replaceChildren();

  let libretroFailure = "";
  let screenScraperFailure = "";
  let triedScreenScraper = false;
  try {
    let response;
    let resultProvider = provider;
    if (provider === "libretro") {
      try {
        response = await window.pixelVault.searchArtwork(game.id, query, "libretro", refresh);
      } catch (error) {
        libretroFailure = error.message || "No se pudo consultar Libretro.";
        console.warn("No se pudo consultar Libretro; se probarán alternativas.", error);
      }

      if (!response || !response.results.length) {
        let screenScraperConfigured = false;
        try {
          const ssStatus = await window.pixelVault.getScreenScraperStatus();
          screenScraperConfigured = Boolean(ssStatus?.configured);
        } catch {
          screenScraperConfigured = false;
        }
        if (screenScraperConfigured) {
          triedScreenScraper = true;
          const noMatchMessage = response
            ? "No se encontró una portada en Libretro."
            : `Libretro no está disponible (${libretroFailure})`;
          setArtworkSearchStatus(`${noMatchMessage} Probando ScreenScraper...`);
          try {
            response = await window.pixelVault.searchArtwork(game.id, query, "screenscraper");
            resultProvider = "screenscraper";
          } catch (error) {
            screenScraperFailure = error.message || "No se pudo consultar ScreenScraper.";
            console.warn("No se pudo consultar ScreenScraper; se probará TheGamesDB.", error);
            response = null;
          }
        }
      }

      if (!response || !response.results.length) {
        const previousSource = triedScreenScraper ? "ScreenScraper" : "Libretro";
        const previousError = triedScreenScraper ? screenScraperFailure : libretroFailure;
        const noMatchMessage = response
          ? `No se encontró una portada en ${previousSource}.`
          : `${previousSource} no está disponible (${previousError})`;
        setArtworkSearchStatus(`${noMatchMessage} Probando TheGamesDB...`);
        response = await window.pixelVault.searchArtwork(game.id, query, "thegamesdb");
        resultProvider = "thegamesdb";
      }
    } else if (provider === "screenscraper") {
      response = await window.pixelVault.searchArtwork(game.id, query, "screenscraper", refresh);
    } else {
      response = await window.pixelVault.searchArtwork(game.id, query, "thegamesdb", refresh);
    }

    artworkResultProvider = resultProvider;
    artworkRefreshButton.hidden = false;
    artworkRefreshButton.textContent = resultProvider === "libretro"
      ? "Volver a buscar en Libretro"
      : resultProvider === "screenscraper"
        ? "Volver a consultar ScreenScraper"
        : "Volver a consultar TheGamesDB";
    screenScraperButton.hidden = resultProvider === "screenscraper";
    theGamesDbButton.hidden = resultProvider === "thegamesdb";

    response.results.forEach(result => {
      const button = document.createElement("button");
      button.className = "artwork-result";
      button.type = "button";
      button.dataset.artworkResult = result.id;
      button.innerHTML = `<img src="${escapeHtml(result.imageUrl)}" alt=""><span><strong>${escapeHtml(result.title || "Juego sin título")}</strong><small>${escapeHtml([result.platform, result.year].filter(Boolean).join(" · ") || "Plataforma no indicada")}</small></span>`;
      button.addEventListener("click", () => selectArtwork(result.id, resultProvider));
      artworkResults.append(button);
    });

    const sourceNames = { libretro: "Libretro", screenscraper: "ScreenScraper", thegamesdb: "TheGamesDB" };
    const sourceName = sourceNames[resultProvider] || resultProvider;
    if (!response.results.length) {
      const cacheMessage = response.cached
        ? "No se realizó otra llamada; el resultado estaba guardado localmente."
        : "La búsqueda quedó guardada localmente.";
      const fallbackNote = provider === "libretro"
        ? ` ${libretroFailure ? `Libretro no disponible: ${libretroFailure}. ` : "Libretro no encontró coincidencias. "}${triedScreenScraper ? (screenScraperFailure ? `ScreenScraper no disponible: ${screenScraperFailure}. ` : "ScreenScraper no encontró coincidencias. ") : ""}Tampoco hubo resultados en ${sourceName}.`
        : ` No hubo resultados en ${sourceName}.`;
      setArtworkSearchStatus(`${cacheMessage}${fallbackNote}`);
    } else {
      const cacheMessage = response.cached
        ? "Resultados cargados desde la caché local."
        : "Resultados guardados localmente.";
      const allowanceMessage = response.remainingAllowance == null || response.cached
        ? ""
        : ` Saldo mensual informado: ${response.remainingAllowance}.`;
      const fallbackNote = provider === "libretro" && resultProvider !== "libretro"
        ? libretroFailure
          ? ` Libretro no disponible (${libretroFailure}); se usó ${sourceName}.`
          : ` Libretro no encontró resultados; se usó ${sourceName}.`
        : "";
      setArtworkSearchStatus(`${response.results.length} portadas de ${sourceName}. ${cacheMessage}${fallbackNote}${allowanceMessage}`);
    }
  } catch (error) {
    console.error("No se pudieron buscar portadas.", error);
    setArtworkSearchStatus(error.message || "No se pudieron buscar portadas.", true);
    if (error.message && error.message.includes("Configura tus credenciales de ScreenScraper")) {
      showScreenScraperSettings();
    } else if (error.message && error.message.includes("Configura tu API key")) {
      showArtworkSettings();
    }
  } finally {
    artworkSearchRunning = false;
    submitButton.disabled = false;
    artworkRefreshButton.disabled = false;
    screenScraperButton.disabled = false;
    theGamesDbButton.disabled = false;
  }
}

async function selectArtwork(resultId, provider) {
  const game = findGame(artworkGameId);
  if (!game) return;
  artworkResults.querySelectorAll("button").forEach(result => { result.disabled = true; });
  setArtworkSearchStatus("Descargando y guardando la portada en este equipo...");
  try {
    game.coverUrl = await window.pixelVault.saveArtworkCover(game.id, artworkQueryInput.value.trim(), resultId, provider);
    artworkDialog.close();
    render();
    if (dialog.open) {
      const cover = dialog.querySelector(".dialog-cover");
      if (cover) cover.innerHTML = `<img src="${escapeHtml(game.coverUrl)}" alt="Portada de ${escapeHtml(game.name)}">`;
    }
    showToast(`Portada guardada localmente: ${game.name}`);
  } catch (error) {
    console.error("No se pudo guardar la portada.", error);
    setArtworkSearchStatus(error.message || "No se pudo guardar la portada.", true);
    artworkResults.querySelectorAll("button").forEach(result => { result.disabled = false; });
  }
}

async function showArtworkSettings() {
  artworkApiKeyInput.value = "";
  artworkSettingsStatus.classList.remove("error");
  try {
    const status = await window.pixelVault.getArtworkApiStatus();
    if (!status.secureStorageAvailable) {
      artworkSettingsStatus.textContent = "El cifrado local no está disponible en este equipo.";
      artworkSettingsStatus.classList.add("error");
    } else {
      artworkSettingsStatus.textContent = status.configured
        ? "Ya hay una clave guardada y cifrada en este equipo. Déjala vacía para no cambiarla."
        : "Pega aquí tu API key gratuita de TheGamesDB.";
    }
  } catch (error) {
    console.error("No se pudo consultar la configuración de TheGamesDB.", error);
    artworkSettingsStatus.textContent = error.message || "No se pudo consultar la configuración.";
    artworkSettingsStatus.classList.add("error");
  }
  artworkSettingsForm.querySelector('button[type="submit"]').disabled = artworkSettingsStatus.classList.contains("error");
  openModalDialog(artworkSettingsDialog, artworkApiKeyInput);
}

async function showArchiveSettings() {
  archivePasswordInput.value = "";
  archiveSettingsStatus.classList.remove("error");
  let focusPassword = false;
  try {
    const status = await window.pixelVault.getArchiveAuthStatus();
    if (!status.secureStorageAvailable) {
      archiveSettingsStatus.textContent = "El cifrado local no está disponible en este equipo.";
      archiveSettingsStatus.classList.add("error");
    } else if (status.configured) {
      archiveEmailInput.value = status.email;
      focusPassword = true;
      archiveSettingsStatus.textContent = "Cuenta configurada y contraseña cifrada en este perfil de Windows. Vuelve a conectar para actualizarla.";
      clearArchiveCredentialsButton.hidden = false;
    } else {
      archiveEmailInput.value = "";
      archiveSettingsStatus.textContent = "Introduce tu cuenta para verificarla y guardarla cifrada en este equipo.";
      clearArchiveCredentialsButton.hidden = true;
    }
  } catch (error) {
    console.error("No se pudo consultar la configuración de Archive.org.", error);
    archiveSettingsStatus.textContent = error.message || "No se pudo consultar la configuración.";
    archiveSettingsStatus.classList.add("error");
  }
  archiveSettingsForm.querySelector('button[type="submit"]').disabled = archiveSettingsStatus.classList.contains("error");
  openModalDialog(archiveSettingsDialog, focusPassword ? archivePasswordInput : archiveEmailInput);
}

async function showScreenScraperSettings() {
  screenScraperDevPasswordInput.value = "";
  screenScraperPasswordInput.value = "";
  screenScraperSettingsStatus.classList.remove("error");
  let focusTarget = screenScraperDevIdInput;
  try {
    const status = await window.pixelVault.getScreenScraperStatus();
    if (!status.secureStorageAvailable) {
      screenScraperSettingsStatus.textContent = "El cifrado local no está disponible en este equipo.";
      screenScraperSettingsStatus.classList.add("error");
    } else if (status.configured) {
      screenScraperDevIdInput.value = status.devId;
      screenScraperUsernameInput.value = status.username;
      focusTarget = screenScraperDevPasswordInput;
      screenScraperSettingsStatus.textContent = "ScreenScraper configurado y cifrado en este equipo. Vuelve a guardar para actualizar las credenciales.";
      clearScreenScraperCredentialsButton.hidden = false;
    } else {
      screenScraperDevIdInput.value = "";
      screenScraperUsernameInput.value = "";
      screenScraperSettingsStatus.textContent = "Introduce tu Dev ID y Dev Password de ScreenScraper (usuario y contraseña son opcionales).";
      clearScreenScraperCredentialsButton.hidden = true;
    }
  } catch (error) {
    console.error("No se pudo consultar la configuración de ScreenScraper.", error);
    screenScraperSettingsStatus.textContent = error.message || "No se pudo consultar la configuración.";
    screenScraperSettingsStatus.classList.add("error");
  }
  screenScraperSettingsForm.querySelector('button[type="submit"]').disabled = screenScraperSettingsStatus.classList.contains("error");
  openModalDialog(screenScraperSettingsDialog, focusTarget);
}

function retryVisibleGridArtwork() {
  attemptedArtworkIds.clear();
  if (!libraryView.hidden && activeConsole) {
    disconnectArtworkObserver();
    observeGridArtwork();
  }
}

async function openDownload(id, button) {
  const group = findGameGroup(id);
  const variants = group ? group.variants : [findGame(id)].filter(Boolean);
  if (!variants.length) return;
  if (variants.length > 1) {
    if (dialog.open) dialog.close();
    const versionList = document.querySelector("#version-list");
    const gameName = group ? group.name : variants[0].name;
    document.querySelector("#versions-dialog-title").textContent = `Elegir versión de ${gameName}`;
    document.querySelector("#versions-dialog-copy").textContent = `${variants.length} versiones disponibles. Selecciona el nombre y la región para iniciar la descarga.`;
    versionList.replaceChildren();
    variants.forEach(variant => {
      const option = document.createElement("button");
      option.className = "version-option";
      option.type = "button";
      option.disabled = !variant.url;
      const versionLabel = variant.isTorrent
        ? `${variant.region || "Torrent"}${variant.region ? " · Torrent" : ""}`
        : (variant.region || "Región no indicada");
      option.innerHTML = `<span class="version-option-main"><strong>${escapeHtml(variant.name)}</strong><small>${escapeHtml(variant.downloadFilename || variant.file || "Archivo no indicado")}</small></span><span class="version-region">${escapeHtml(versionLabel)}</span>`;
      option.addEventListener("click", () => {
        versionsDialog.close();
        startDownload(variant, null);
      });
      versionList.append(option);
    });
    openModalDialog(versionsDialog);
    return;
  }
  await startDownload(variants[0], button);
}

async function startDownload(game, button) {
  if (!game.url) {
    showToast("Este registro no tiene una URL de descarga.");
    return;
  }
  if (button) button.disabled = true;
  const downloadId = window.crypto.randomUUID();
  const suggestedFilename = game.downloadFilename || game.file.split(/[\\/]+/).filter(Boolean).pop() || game.name;
  const queueItem = {
    id: downloadId,
    name: game.name,
    filename: suggestedFilename,
    downloadType: game.isTorrent ? "torrent" : "http",
    status: "choosing",
    downloadedBytes: 0,
    totalBytes: game.sizeBytes || 0,
    downloadSpeed: 0,
    etaSeconds: null,
    peers: 0,
    error: ""
  };
  downloads.unshift(queueItem);
  updateDownloadBadge();
  if (activeView === "downloads") renderDownloadQueue();
  showToast(`Descargando ${game.name}${game.region ? ` · ${game.region}` : ""}...`, 0);
  try {
    const result = await window.pixelVault.download(downloadId, game.url, suggestedFilename, game.name, {
      isTorrent: Boolean(game.isTorrent),
      torrentFilePath: game.torrentFilePath || "",
      sizeBytes: game.sizeBytes || 0
    });
    if (result.status === "cancelled") {
      Object.assign(queueItem, result);
      showToast("Descarga cancelada. Quedó guardada en el historial.");
    } else if (result.status === "completed") {
      Object.assign(queueItem, result);
      showToast(`Descarga completada: ${game.name}`, 12000, () => openDownloadedFolder(downloadId));
    } else {
      Object.assign(queueItem, result);
      showToast(result.error || "Descarga pausada. Puedes reanudarla desde la cola.");
    }
    updateDownloadBadge();
    if (activeView === "downloads") renderDownloadQueue();
  } catch (error) {
    queueItem.status = "failed";
    queueItem.error = error.message || "No se pudo completar la descarga.";
    updateDownloadBadge();
    if (activeView === "downloads") renderDownloadQueue();
    console.error("No se pudo completar la descarga.", error);
    showToast(error.message || "No se pudo completar la descarga.");
  } finally {
    if (button) button.disabled = false;
  }
}

function showToast(message, duration = 4500, action = null) {
  const toast = document.querySelector("#toast");
  const toastMessage = document.querySelector("#toast-message");
  const toastAction = document.querySelector("#toast-action");
  toastMessage.textContent = message;
  toastAction.hidden = typeof action !== "function";
  toastAction.onclick = typeof action === "function" ? action : null;
  toast.classList.add("visible");
  clearTimeout(toastTimer);
  if (duration > 0) toastTimer = setTimeout(() => toast.classList.remove("visible"), duration);
}

async function manageDownload(downloadId, action) {
  const item = downloads.find(download => download.id === downloadId);
  if (!item || item.actionPending) return;
  item.actionPending = true;
  if (activeView === "downloads") renderDownloadQueue();
  try {
    if (action === "pause") {
      const result = await window.pixelVault.pauseDownload(downloadId);
      Object.assign(item, result);
      showToast(result.status === "completed" ? "La descarga ya se había completado." : "Descarga pausada. Puedes reanudarla cuando quieras.");
    } else if (action === "resume") {
      Object.assign(item, await window.pixelVault.resumeDownload(downloadId));
    } else if (action === "cancel") {
      const result = await window.pixelVault.cancelDownload(downloadId);
      if (result.status === "completed") {
        Object.assign(item, result);
        showToast("La descarga ya se había completado.");
      } else {
        Object.assign(item, result);
        showToast("Descarga cancelada; puedes volver a iniciarla desde el historial.");
      }
    }
  } catch (error) {
    item.error = error.message || "No se pudo actualizar la descarga.";
    console.error("No se pudo actualizar la descarga.", error);
    showToast(item.error);
  } finally {
    item.actionPending = false;
    updateDownloadBadge();
    if (activeView === "downloads") renderDownloadQueue();
  }
}

async function openDownloadedFolder(downloadId) {
  const item = downloads.find(download => download.id === downloadId);
  if (item && item.openingFolder) return;
  if (item) {
    item.openingFolder = true;
    if (activeView === "downloads") renderDownloadQueue();
  }
  try {
    const directory = await window.pixelVault.openDownloadFolder(downloadId);
    if (item) item.folderOpened = true;
    showToast(`Carpeta abierta: ${directory}`);
  } catch (error) {
    console.error("No se pudo abrir la carpeta de descarga.", error);
    showToast(error.message || "No se pudo abrir la carpeta de descarga.");
  } finally {
    if (item) item.openingFolder = false;
    if (activeView === "downloads") renderDownloadQueue();
  }
}

searchForm.addEventListener("submit", event => {
  event.preventDefault();
  query = searchInput.value.trim();
  visibleLimit = pageSize;
  render();
});

filters.addEventListener("change", event => {
  const select = event.target.closest("select[data-filter]");
  if (!select) return;
  appliedFilters[select.dataset.filter] = select.value;
  visibleLimit = pageSize;
  render();
});

document.querySelector("#clear-filters").addEventListener("click", () => {
  searchInput.value = "";
  query = "";
  appliedFilters = { category: "", genre: "", language: "", year: "", players: "" };
  filters.querySelectorAll("select[data-filter]").forEach(select => { select.value = ""; });
  sortSelect.value = "featured";
  visibleLimit = pageSize;
  render();
});

document.querySelector(".nav").addEventListener("click", event => {
  const consolesButton = event.target.closest('[data-action="consoles"]');
  if (consolesButton) {
    showConsoleMenu();
    return;
  }
  const button = event.target.closest("[data-view]");
  if (!button) return;
  activeView = button.dataset.view;
  downloadNavButton.classList.remove("active");
  document.querySelectorAll(".nav button").forEach(item => item.classList.toggle("active", item === button));
  const titles = { all: "Todos los juegos", favorites: "Favoritos", recent: "Más recientes" };
  document.querySelector("#crumb").textContent = titles[activeView];
  document.querySelector("#list-title").textContent = activeView === "all" ? "Explora la colección" : titles[activeView];
  visibleLimit = pageSize;
  render();
});

downloadNavButton.addEventListener("click", () => {
  activeView = "downloads";
  document.querySelectorAll(".nav button").forEach(button => button.classList.remove("active"));
  downloadNavButton.classList.add("active");
  render();
});

clearFinishedDownloadsButton.addEventListener("click", async () => {
  const removable = downloads.filter(item => ["completed", "cancelled"].includes(item.status));
  try {
    await Promise.all(removable.map(item => window.pixelVault.removeDownload(item.id)));
    downloads = downloads.filter(item => !["completed", "cancelled", "failed"].includes(item.status));
    updateDownloadBadge();
    renderDownloadQueue();
  } catch (error) {
    console.error("No se pudieron quitar las descargas finalizadas.", error);
    showToast(error.message || "No se pudieron quitar las descargas finalizadas.");
  }
});

window.pixelVault.onDownloadProgress(progress => {
  const item = downloads.find(download => download.id === progress.id);
  if (!item) return;
  item.status = "downloading";
  item.downloadedBytes = progress.downloadedBytes;
  item.totalBytes = progress.totalBytes;
  item.downloadSpeed = progress.downloadSpeed || 0;
  item.etaSeconds = Number.isFinite(progress.etaSeconds) ? progress.etaSeconds : null;
  item.stalled = Boolean(progress.stalled);
  item.peers = Number.isFinite(progress.peers) ? progress.peers : item.peers;
  updateDownloadBadge();
  if (activeView === "downloads") renderDownloadQueue();
});

window.pixelVault.onDownloadUpdate(update => {
  if (update.removed) {
    downloads = downloads.filter(item => item.id !== update.id);
  } else {
    const item = downloads.find(download => download.id === update.id);
    if (item) {
      Object.assign(item, update);
      if (update.status !== "downloading") {
        item.downloadSpeed = 0;
        item.etaSeconds = null;
        item.stalled = false;
        item.peers = 0;
      }
    } else {
      downloads.unshift({ ...update });
    }
  }
  updateDownloadBadge();
  if (activeView === "downloads") renderDownloadQueue();
});

async function restoreDownloadQueue() {
  try {
    downloads = await window.pixelVault.listDownloads();
    updateDownloadBadge();
    if (activeView === "downloads") renderDownloadQueue();
  } catch (error) {
    console.error("No se pudo recuperar la cola de descargas.", error);
    showToast(error.message || "No se pudo recuperar la cola de descargas.");
  }
}

consoleMenuGrid.addEventListener("click", event => {
  const button = event.target.closest("[data-console]");
  if (button) openConsole(button.dataset.console);
});
consoleSearch.addEventListener("input", renderConsoleMenu);
document.addEventListener("vickymianbox-access-changed", () => {
  if (!consoles.length) return;
  if (isConsoleLocked(activeConsole)) showConsoleMenu();
  else renderConsoleMenu();
});
consoleMenuButton.addEventListener("click", showConsoleMenu);
document.querySelector(".brand").addEventListener("click", event => {
  event.preventDefault();
  showConsoleMenu();
});

artworkSettingsButton.addEventListener("click", showArtworkSettings);
archiveSettingsButton.addEventListener("click", showArchiveSettings);
screenScraperSettingsButton.addEventListener("click", showScreenScraperSettings);
document.querySelector("#configure-screenscraper").addEventListener("click", showScreenScraperSettings);
document.querySelector("#configure-artwork-key").addEventListener("click", showArtworkSettings);
document.querySelector("#close-artwork-dialog").addEventListener("click", () => artworkDialog.close());
document.querySelector("#close-artwork-settings").addEventListener("click", () => artworkSettingsDialog.close());
document.querySelector("#close-archive-settings").addEventListener("click", () => archiveSettingsDialog.close());
document.querySelector("#close-screenscraper-settings").addEventListener("click", () => screenScraperSettingsDialog.close());
artworkSearchForm.addEventListener("submit", event => {
  event.preventDefault();
  runArtworkSearch();
});
artworkRefreshButton.addEventListener("click", () => runArtworkSearch(artworkResultProvider, true));
document.querySelector("#search-screenscraper-artwork").addEventListener("click", () => runArtworkSearch("screenscraper"));
document.querySelector("#search-thegamesdb-artwork").addEventListener("click", () => runArtworkSearch("thegamesdb"));
artworkSettingsForm.addEventListener("submit", async event => {
  event.preventDefault();
  const apiKey = artworkApiKeyInput.value.trim();
  if (!apiKey) {
    artworkSettingsStatus.textContent = "Pega una API key para guardarla.";
    artworkSettingsStatus.classList.add("error");
    return;
  }
  const submitButton = artworkSettingsForm.querySelector('button[type="submit"]');
  submitButton.disabled = true;
  try {
    await window.pixelVault.saveArtworkApiKey(apiKey);
    artworkApiKeyInput.value = "";
    artworkSettingsStatus.textContent = "API key guardada cifrada en este equipo.";
    artworkSettingsStatus.classList.remove("error");
    artworkSettingsDialog.close();
    showToast("API key de TheGamesDB guardada.");
    if (artworkDialog.open) runArtworkSearch();
  } catch (error) {
    console.error("No se pudo guardar la API key de TheGamesDB.", error);
    artworkSettingsStatus.textContent = error.message || "No se pudo guardar la API key.";
    artworkSettingsStatus.classList.add("error");
  } finally {
    submitButton.disabled = false;
  }
});
archiveSettingsForm.addEventListener("submit", async event => {
  event.preventDefault();
  const email = archiveEmailInput.value.trim();
  const password = archivePasswordInput.value;
  const submitButton = archiveSettingsForm.querySelector('button[type="submit"]');
  submitButton.disabled = true;
  archiveSettingsStatus.classList.remove("error");
  archiveSettingsStatus.textContent = "Verificando cuenta y guardando las credenciales cifradas…";
  try {
    await window.pixelVault.saveArchiveCredentials(email, password);
    archivePasswordInput.value = "";
    archiveSettingsStatus.textContent = "Cuenta conectada. Las credenciales quedaron cifradas en este perfil de Windows.";
    clearArchiveCredentialsButton.hidden = false;
    archiveSettingsDialog.close();
    showToast("Cuenta de Archive.org conectada.");
  } catch (error) {
    console.error("No se pudo conectar la cuenta de Archive.org.", error);
    archiveSettingsStatus.textContent = error.message || "No se pudo conectar la cuenta.";
    archiveSettingsStatus.classList.add("error");
  } finally {
    archivePasswordInput.value = "";
    submitButton.disabled = false;
  }
});
clearArchiveCredentialsButton.addEventListener("click", async () => {
  clearArchiveCredentialsButton.disabled = true;
  try {
    await window.pixelVault.clearArchiveCredentials();
    archiveEmailInput.value = "";
    archivePasswordInput.value = "";
    archiveSettingsStatus.textContent = "Cuenta desvinculada y credenciales eliminadas.";
    clearArchiveCredentialsButton.hidden = true;
  } catch (error) {
    console.error("No se pudieron eliminar las credenciales de Archive.org.", error);
    archiveSettingsStatus.textContent = error.message || "No se pudieron eliminar las credenciales.";
    archiveSettingsStatus.classList.add("error");
  } finally {
    clearArchiveCredentialsButton.disabled = false;
  }
});
screenScraperSettingsForm.addEventListener("submit", async event => {
  event.preventDefault();
  const devId = screenScraperDevIdInput.value.trim();
  const devPassword = screenScraperDevPasswordInput.value.trim();
  const username = screenScraperUsernameInput.value.trim();
  const password = screenScraperPasswordInput.value;
  if ((username && !password) || (!username && password)) {
    screenScraperSettingsStatus.textContent = "Si indicas usuario de ScreenScraper, completa también su contraseña.";
    screenScraperSettingsStatus.classList.add("error");
    return;
  }
  const submitButton = screenScraperSettingsForm.querySelector('button[type="submit"]');
  submitButton.disabled = true;
  screenScraperSettingsStatus.classList.remove("error");
  screenScraperSettingsStatus.textContent = "Verificando credenciales de ScreenScraper y guardando cifrado…";
  try {
    await window.pixelVault.saveScreenScraperCredentials({ devId, devPassword, username, password });
    screenScraperDevPasswordInput.value = "";
    screenScraperPasswordInput.value = "";
    screenScraperSettingsStatus.textContent = "ScreenScraper conectado y cifrado en este equipo.";
    clearScreenScraperCredentialsButton.hidden = false;
    screenScraperSettingsDialog.close();
    showToast("ScreenScraper configurado.");
    retryVisibleGridArtwork();
    if (artworkDialog.open) runArtworkSearch("screenscraper");
  } catch (error) {
    console.error("No se pudo conectar ScreenScraper.", error);
    screenScraperSettingsStatus.textContent = error.message || "No se pudo conectar ScreenScraper.";
    screenScraperSettingsStatus.classList.add("error");
  } finally {
    screenScraperDevPasswordInput.value = "";
    screenScraperPasswordInput.value = "";
    submitButton.disabled = false;
  }
});
clearScreenScraperCredentialsButton.addEventListener("click", async () => {
  clearScreenScraperCredentialsButton.disabled = true;
  try {
    await window.pixelVault.clearScreenScraperCredentials();
    screenScraperDevIdInput.value = "";
    screenScraperDevPasswordInput.value = "";
    screenScraperUsernameInput.value = "";
    screenScraperPasswordInput.value = "";
    screenScraperSettingsStatus.textContent = "Credenciales de ScreenScraper eliminadas.";
    clearScreenScraperCredentialsButton.hidden = true;
  } catch (error) {
    console.error("No se pudieron eliminar las credenciales de ScreenScraper.", error);
    screenScraperSettingsStatus.textContent = error.message || "No se pudieron eliminar las credenciales.";
    screenScraperSettingsStatus.classList.add("error");
  } finally {
    clearScreenScraperCredentialsButton.disabled = false;
  }
});

reloadButton.addEventListener("click", () => loadCatalogs(true));

async function checkForAppUpdate(silent = false) {
  updateCheckButton.disabled = true;
  if (!silent) {
    updateDialogTitle.textContent = "Buscar actualizaciones";
    updateVersionSummary.textContent = "Consultando la última versión disponible en Cloudflare R2…";
    updateNotesEl.hidden = true;
    updateProgressWrap.hidden = true;
    updateActionButton.hidden = true;
    updateStatusEl.textContent = "";
    updateStatusEl.classList.remove("error");
    openModalDialog(updateDialog);
  }
  try {
    const result = await window.pixelVault.checkForUpdate();
    updateInfo = result;
    if (result.available) {
      updateCheckButton.classList.add("update-available");
      updateCheckButton.title = `Nueva versión v${result.latestVersion} disponible`;
      updateDialogTitle.textContent = `Nueva versión v${result.latestVersion} disponible`;
      updateVersionSummary.textContent = `Versión actual: v${result.currentVersion} → Nueva versión: v${result.latestVersion}${result.artifact?.size ? ` (${formatBytes(result.artifact.size)})` : ""}`;
      if (result.notes) {
        updateNotesEl.textContent = result.notes;
        updateNotesEl.hidden = false;
      } else {
        updateNotesEl.hidden = true;
      }
      updateActionButton.hidden = false;
      updateActionButton.disabled = false;
      updateActionButton.textContent = updateDownloaded ? "Reiniciar y actualizar" : "Descargar actualización";
      updateStatusEl.textContent = updateDownloaded
        ? "Actualización verificada (SHA-256) y lista para aplicar."
        : "Al descargar se validará la integridad SHA-256 antes de reemplazar el ejecutable.";
      updateStatusEl.classList.remove("error");
      if (silent) {
        showToast(`Nueva versión v${result.latestVersion} disponible`, 10000, () => openModalDialog(updateDialog));
      }
    } else {
      updateCheckButton.classList.remove("update-available");
      if (!silent) {
        updateDialogTitle.textContent = "Estás al día";
        updateVersionSummary.textContent = `Tienes instalada la versión más reciente (v${result.currentVersion}).`;
        updateNotesEl.hidden = true;
        updateActionButton.hidden = true;
        updateStatusEl.textContent = "No hay actualizaciones pendientes.";
      }
    }
  } catch (error) {
    if (!silent) {
      updateStatusEl.textContent = error.message || "No se pudo consultar actualizaciones.";
      updateStatusEl.classList.add("error");
    }
  } finally {
    updateCheckButton.disabled = false;
  }
}

updateCheckButton.addEventListener("click", () => {
  if (updateInfo?.available) {
    openModalDialog(updateDialog);
  } else {
    checkForAppUpdate(false);
  }
});
document.querySelector("#close-update-dialog").addEventListener("click", () => updateDialog.close());
document.querySelector("#update-later-button").addEventListener("click", () => updateDialog.close());
updateDialog.addEventListener("click", event => { if (event.target === updateDialog) updateDialog.close(); });

window.pixelVault.onUpdateProgress(progress => {
  updateProgressWrap.hidden = false;
  updateProgressBar.setAttribute("width", String(progress.percent || 0));
  updateProgressText.textContent = progress.totalBytes
    ? `${formatBytes(progress.downloadedBytes)} / ${formatBytes(progress.totalBytes)}`
    : formatBytes(progress.downloadedBytes);
  updateProgressPercent.textContent = `${progress.percent || 0}%`;
});

updateActionButton.addEventListener("click", async () => {
  if (updateDownloading) return;
  if (updateDownloaded) {
    updateActionButton.disabled = true;
    updateStatusEl.textContent = "Aplicando actualización y reiniciando VickymianBox…";
    updateStatusEl.classList.remove("error");
    try {
      const res = await window.pixelVault.applyUpdate();
      if (!res.restarting) {
        updateStatusEl.textContent = `Actualización verificada y guardada en: ${res.filePath}`;
        updateActionButton.disabled = false;
      }
    } catch (error) {
      updateStatusEl.textContent = error.message || "No se pudo aplicar la actualización.";
      updateStatusEl.classList.add("error");
      updateActionButton.disabled = false;
    }
    return;
  }

  updateDownloading = true;
  updateActionButton.disabled = true;
  updateProgressWrap.hidden = false;
  updateProgressBar.setAttribute("width", "0");
  updateProgressText.textContent = "Iniciando descarga…";
  updateProgressPercent.textContent = "0%";
  updateStatusEl.textContent = "Descargando y validando firma SHA-256…";
  updateStatusEl.classList.remove("error");
  try {
    const res = await window.pixelVault.downloadUpdate();
    updateDownloaded = true;
    updateActionButton.textContent = res.canAutoRestart ? "Reiniciar y actualizar" : "Abrir archivo descargado";
    updateActionButton.disabled = false;
    updateStatusEl.textContent = res.canAutoRestart
      ? "Descarga verificada (SHA-256 OK). Pulsa Reiniciar y actualizar para reemplazar el portable automáticamente."
      : "Descarga verificada (SHA-256 OK). En modo desarrollo puedes abrir el ejecutable descargado.";
  } catch (error) {
    updateStatusEl.textContent = error.message || "No se pudo descargar la actualización.";
    updateStatusEl.classList.add("error");
    updateActionButton.disabled = false;
  } finally {
    updateDownloading = false;
  }
});

setTimeout(() => { checkForAppUpdate(true); }, 3000);
loadMoreButton.addEventListener("click", () => {
  visibleLimit += pageSize;
  render();
});
sortSelect.addEventListener("change", () => {
  visibleLimit = pageSize;
  render();
});
dialog.addEventListener("click", event => { if (event.target === dialog) dialog.close(); });
document.querySelector("#close-versions-dialog").addEventListener("click", () => versionsDialog.close());
versionsDialog.addEventListener("click", event => { if (event.target === versionsDialog) versionsDialog.close(); });
artworkDialog.addEventListener("click", event => { if (event.target === artworkDialog) artworkDialog.close(); });
artworkSettingsDialog.addEventListener("click", event => { if (event.target === artworkSettingsDialog) artworkSettingsDialog.close(); });
archiveSettingsDialog.addEventListener("click", event => { if (event.target === archiveSettingsDialog) archiveSettingsDialog.close(); });
screenScraperSettingsDialog.addEventListener("click", event => { if (event.target === screenScraperSettingsDialog) screenScraperSettingsDialog.close(); });
document.addEventListener("keydown", event => {
  if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === "k") {
    event.preventDefault();
    searchInput.focus();
  }
});

document.addEventListener("vickymianbox-auth-ready", () => {
  restoreDownloadQueue();
  loadCatalogs();
});

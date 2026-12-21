# VickymianBox

Aplicación multiplataforma (**Windows portable** y **Android APK nativo en Kotlin/Jetpack Compose**) diseñada para explorar, descargar, organizar y **ejecutar juegos retro y modernos mediante emuladores nativos integrados**.

> [!NOTE]
> **Estado del proyecto:** fase inicial en desarrollo activo (sin *release* publicado aún). Este repositorio nace a partir de la base probada de catálogo, descargas y portadas de VickymianBox para evolucionar hacia una experiencia completa de **gestión + emulación nativa** tanto en Windows como en Android.

---

## Visión del proyecto

**VickymianBox** combina en una sola interfaz para **Windows** y **Android**:

1. **Biblioteca y catálogos instantáneos:** almacén binario comprimido (Brotli) y cifrado (AES-256-GCM) con acceso aleatorio por consola, búsqueda instantánea, filtros por categoría/género/idioma/año/jugadores y agrupación inteligente de versiones/regiones.
2. **Gestor de descargas HTTP y BitTorrent selectivo:** soporte para descargas directas y archivos individuales dentro de torrents multiparte, con pausa/reanudación, cálculo de velocidad real y tiempo estimado (ETA), tolerancia a cortes de luz y selección de carpeta (incluida microSD vía SAF en Android).
3. **Portadas rápidas bajo demanda:** resolución directa en **Cloudflare R2** (`.webp` en O(1)), respaldo automático en **ScreenScraper** y búsqueda manual alternativa en **ScreenScraper**, **TheGamesDB** y **Libretro**.
4. **Actualizaciones sin pérdida de datos:** verificación desde Cloudflare R2 conservando configuraciones, credenciales cifradas, favoritos, carátulas en caché y ROMs descargadas.
5. **Integración de emuladores nativos *(en desarrollo)*:**
   - Asociación de emuladores/núcleos nativos por consola en **Windows** y **Android**.
   - Lanzamiento directo de ROMs descargados desde la biblioteca con un solo toque/clic (**Jugar**).
   - Detección automática de juegos ya descargados y organización de bibliotecas locales, BIOS y partidas guardadas (*saves* / *save states*).
   - Experiencia optimizada para teclado, mouse, pantalla táctil y mandos (*gamepads*).

---

## Plataformas soportadas

- **Windows (Electron portable x64):** ejecutable sin instalador, credenciales cifradas con `safeStorage` / DPAPI de Windows y datos locales en `%APPDATA%\VickymianBox`.
- **Android (Kotlin + Jetpack Compose, Android 8.0+):** aplicación 100% nativa con Android Keystore, `OkHttp`, `libtorrent4j`, `ForegroundService` y almacenamiento en memoria interna o tarjeta microSD mediante *Storage Access Framework* (SAF).

---

## Catálogos cifrados y desarrollo local

> [!IMPORTANT]
> Este repositorio **no contiene archivos de catálogo, ROMs, BIOS ni claves de cifrado**. Los catálogos se mantienen únicamente en el entorno local del mantenedor y se compilan en un almacén binario comprimido y cifrado (`catalogs.vmb`) al construir la aplicación.

### Formato de catálogos locales (JSONL)
Para compilar **VickymianBox** con catálogos locales, coloca los archivos `.txt` (uno por consola, por ejemplo `snes.txt`, `3ds.txt`, `switch.txt`) dentro de una carpeta local `catalogos/` (ignorada por Git). Cada línea corresponde a un objeto JSON:

```text
{"p":"Traducidas/juego.zip","n":"Nombre del juego","ext":".zip","urls":[{"u":"https://example.net/juego.zip"}],"desc":"Descripción","jugadores":"1-2","genero":"Acción","desarrollador":"Estudio","editor":"Independiente","region":"us","idioma":"es","anio":"2024"}
```

Para entradas BitTorrent, el registro incluye `"torrent": 1`, la URL del `.torrent` y `"t"` con la ruta del archivo específico dentro del torrent.

### Compilar catálogos y ejecutar en desarrollo

Requisitos: Windows 10 o superior, Node.js LTS y npm (y JDK 17/21 + Android SDK para compilar Android).

```powershell
npm.cmd install
npm.cmd run build:catalogs
npm.cmd start
```

`npm.cmd run build:catalogs` agrupa los títulos y genera `build-data/catalogs.vmb` (comprimido con Brotli y cifrado con AES-256-GCM por consola) junto con las claves ofuscadas para Windows y Android (todo ignorado por Git).

### Validación y pruebas

```powershell
# Sintaxis y pruebas unitarias/integración (Windows / Node)
npm.cmd run check
npm.cmd test
```

```powershell
# Pruebas unitarias de Android (Kotlin / JUnit)
Set-Location android
.\gradlew.bat testDebugUnitTest --no-daemon
```

### Empaquetado (cuando se preparen versiones)

```powershell
# Windows portable (.exe)
npm.cmd run dist:portable

# Android APK firmado (.apk)
npm.cmd run dist:android

# Ambas plataformas (.exe + .apk en release\)
npm.cmd run dist:all
```

---

## Cuentas opcionales (cifradas localmente)

Todas las credenciales se almacenan cifradas en el equipo/dispositivo (`safeStorage`/DPAPI en Windows y Android Keystore en Android) y nunca se incluyen en el repositorio ni en los ejecutables:

- **Archive.org:** opcional, solo para enlaces restringidos que requieran sesión.
- **ScreenScraper:** 2.ª opción automática de portadas cuando un título no está en Cloudflare R2.
- **TheGamesDB:** fuente adicional para búsqueda manual de portadas.

---

## Estructura del proyecto

- `src/`: aplicación de escritorio Electron (**Windows**).
  - `src/main.cjs`, `src/preload.cjs`, `src/renderer.js`, `src/styles.css`
  - `src/catalog-vault.cjs` y `src/catalog-loader.cjs`: almacén binario cifrado AES-256-GCM + Brotli y carga bajo demanda.
  - `src/game-groups.cjs`: agrupación inteligente de versiones/regiones protegiendo secuelas.
  - `src/download.cjs`, `src/torrent-download.cjs`, `src/download-manager.cjs`: descargas HTTP y BitTorrent selectivas a prueba de fallos.
  - `src/archive-auth.cjs`, `src/artwork-store.cjs`, `src/auto-updater.cjs`, `src/user-data-migration.cjs`
- `android/`: aplicación nativa de **Android** en **Kotlin + Jetpack Compose** (lectura aleatoria del mismo `catalogs.vmb`, Android Keystore, `OkHttp`, `libtorrent4j` selectivo, `ForegroundService`, verificación de actualizaciones y selector de carpeta SAF/microSD).
- `scripts/`: compilación cifrada compartida (`pack-catalogs.cjs`), empaquetado firmado de Android (`build-android.cjs`) y publicación en Cloudflare R2 (`publish-update-r2.cjs`).
- `consolas/` y `assets/`: iconos de consolas e identidad visual de **VickymianBox**.
- `test/`: pruebas unitarias y de integración (`node --test`).

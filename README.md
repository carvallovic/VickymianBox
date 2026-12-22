# VickymianBox

Aplicación multiplataforma (**Windows portable** y **Android APK nativo en Kotlin/Jetpack Compose**) diseñada para explorar, descargar, organizar y **ejecutar juegos retro y modernos mediante emuladores nativos integrados**.

> [!NOTE]
> **Estado del proyecto:** pre-lanzamiento **`v0.2.14`** con **16 cores Libretro integrados en Android (`arm64-v8a`, `com.vickymianbox.app`)** configurados en **español por defecto** y ejecutados en proceso aislado `:player` (incluyendo **3DS `citra`** con descarga automática de claves y `shared_font.bin` desde R2, **Dreamcast `flycast`** con renderizado sincrónico para `LibretroDroid`, **Saturn `yabasanshiro`**, **Sega 32X `picodrive`**, **PSP**, **N64**, **NDS**, **PS1** y **Arcade** sin instalar emuladores aparte), consolas pesadas (**PS2**, **GameCube**, **Wii**, **Switch**, **PS Vita**) opcionales en Ajustes vía emulador nativo con Vulkan, extractor ZIP64 (>4 GB), descarga automática de BIOS desde R2, vistas horizontales compactas, remapeo de mandos físicos, telemetría anónima opcional y base/backend en **Windows x64**.

---

## Visión del proyecto

**VickymianBox** combina en una sola interfaz para **Windows** y **Android**:

1. **Biblioteca y catálogos instantáneos:** almacén binario comprimido (Brotli) y cifrado (AES-256-GCM) con acceso aleatorio por consola, búsqueda instantánea, filtros por categoría/género/idioma/año/jugadores y agrupación inteligente de versiones/regiones.
2. **Gestor de descargas HTTP y BitTorrent selectivo:** soporte para descargas directas y archivos individuales dentro de torrents multiparte, con pausa/reanudación, cálculo de velocidad real y tiempo estimado (ETA), tolerancia a cortes de luz y selección de carpeta (incluida microSD vía SAF en Android).
3. **Portadas rápidas bajo demanda:** resolución directa en **Cloudflare R2** (`.webp` en O(1)), respaldo automático en **ScreenScraper** y búsqueda manual alternativa en **ScreenScraper**, **TheGamesDB** y **Libretro**.
4. **Actualizaciones sin pérdida de datos:** verificación desde Cloudflare R2 conservando configuraciones, credenciales cifradas, favoritos, carátulas en caché y ROMs descargadas.
5. **Integración de emuladores nativos:**
   - **Tabla declarativa compartida (`config/systems-runtime.json`):** asocia cada consola a su motor (`libretro` o `standalone_intent`/`standalone_exe`), core/paquete, extensiones soportadas, política de descompresión y BIOS con hash MD5.
   - **Biblioteca local y vista *Mis juegos*:** seguimiento automático de ROMs descargados (en `roms/<consola>/`), escaneo de carpetas locales/microSD (SAF), cambio automático de **`↓ Descargar` → `▶ Jugar`**, vista horizontal compacta (mínimo 4 juegos por fila en *Mis juegos*, *Consolas* y *Catálogo*) y descompresión automática `.zip`/`.7z` con caché temporal LRU.
   - **Motor Libretro integrado en Android (`LibretroDroid` + 16 cores `arm64-v8a`):** `PlayerActivity` nativa aislada en proceso `:player` (OpenGL ES + Oboe), incluyendo **Nintendo 3DS (`citra`, con pantalla táctil y layouts)**, **Sega Saturn (`yabasanshiro`)**, **Sega 32X (`picodrive`)**, **Nintendo DS (`melonds`, con pantalla táctil y layouts)**, **Dreamcast**, **PSP**, **N64**, **PS1** y **Arcade**, gamepad táctil adaptado por consola (ocultación automática al conectar mando Bluetooth/USB), **mapeo de mandos físicos por posición original** con **remapeo interactivo global y por consola**, **análogos como cruceta** en consolas de solo cruceta, pausa real con acciones principales arriba, velocidades **`1x` · `2x` · `3x` · `4x` · `8x`**, cambio rápido de core alternativo (FBNeo ↔ MAME 2003+), *saves* `.srm` y 4 slots de *save states* con miniatura.
   - **Gestor de BIOS automático y emuladores externos opcionales en Android:** descarga automática de BIOS desde tu manifiesto en Cloudflare R2 (`bios/manifest.json`) con verificación **SHA-256/MD5** al tocar **`▶ Jugar`** o desde *Ajustes → Gestor de BIOS*; las consolas pesadas que requieren emulador dedicado con Vulkan (**PS2**, **GameCube**, **Wii**, **Switch**, **PS Vita**) quedan ocultas por defecto con interruptor opcional en *Ajustes*.
   - **Analítica anónima enfocada en privacidad (Cloudflare Workers + D1):** telemetría ligera por HTTPS (`OkHttp`), sin SDKs de terceros, sin permisos nuevos y sin PII (compatible con Google Play Protect), con interruptor de desactivación en *Ajustes* y panel web privado protegido por token.
   - **Backend de emuladores en Windows:** `emulator-runtime.cjs`, `LibretroRunner` (`*_libretro.dll`) y gestor portable `.exe` con verificación **SHA-256** (`standalone-emulator-manager.cjs`).

---

## Plataformas soportadas

- **Windows (Electron portable x64):** ejecutable sin instalador, credenciales cifradas con `safeStorage` / DPAPI de Windows y datos locales en `%APPDATA%\VickymianBox`.
- **Android (Kotlin + Jetpack Compose, Android 8.0+, `arm64-v8a`, `com.vickymianbox.app`):** aplicación 100% nativa con Android Keystore, `OkHttp`, `libtorrent4j`, `LibretroDroid`, 16 cores Libretro `arm64-v8a` en proceso aislado `:player`, extractor `.zip`/`.7z`, `ForegroundService` y almacenamiento en memoria interna o tarjeta microSD mediante *Storage Access Framework* (SAF). Convive instalada junto a `VickymianBox ROM Manager`.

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
# Descargar cores oficiales Libretro arm64-v8a (opcional: dist:android lo ejecuta automáticamente)
npm.cmd run fetch:cores

# Windows portable (.exe)
npm.cmd run dist:portable

# Android APK firmado arm64-v8a (.apk)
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

- `config/systems-runtime.json`: tabla declarativa compartida (Android y Windows) de sistemas, cores Libretro, emuladores standalone, extensiones y BIOS con MD5.
- `src/`: aplicación de escritorio Electron (**Windows**).
  - `src/main.cjs`, `src/preload.cjs`, `src/renderer.js`, `src/styles.css`
  - `src/catalog-vault.cjs` y `src/catalog-loader.cjs`: almacén binario cifrado AES-256-GCM + Brotli y carga bajo demanda.
  - `src/game-groups.cjs`: agrupación inteligente de versiones/regiones protegiendo secuelas.
  - `src/download.cjs`, `src/torrent-download.cjs`, `src/download-manager.cjs`: descargas HTTP y BitTorrent selectivas a prueba de fallos.
  - `src/emulator-runtime.cjs`, `src/libretro-runner.cjs`, `src/standalone-emulator-manager.cjs`: registro de sistemas, biblioteca local, validador BIOS, `LibretroRunner` y gestor portable `.exe` con verificación SHA-256.
  - `src/archive-auth.cjs`, `src/artwork-store.cjs`, `src/auto-updater.cjs`, `src/user-data-migration.cjs`
- `android/`: aplicación nativa de **Android (`arm64-v8a`, `com.vickymianbox.app`)** en **Kotlin + Jetpack Compose** (lectura aleatoria de `catalogs.vmb`, Android Keystore, `OkHttp`, `libtorrent4j`, `LibretroDroid`, `PlayerActivity`, `RomExtractor` `.zip`/`.7z`, `LocalLibraryRepository`, `BiosManager`, `StandaloneEmulatorLauncher`, `ForegroundService`, actualizaciones R2 y selector SAF/microSD).
- `workers/analytics/`: Worker de Cloudflare + esquema D1 (`schema.sql`) para analítica 100% anónima (sin IP ni identificadores de dispositivo) con panel web protegido por token.
- `scripts/`: compilación cifrada compartida (`pack-catalogs.cjs`), descarga de cores oficiales (`fetch-libretro-cores.cjs`), empaquetado firmado de Android (`build-android.cjs`), publicación de actualizaciones en Cloudflare R2 (`publish-update-r2.cjs`) y generador/publicador de manifiesto de BIOS (`publish-bios-r2.cjs`).
- `docs/`: documentación técnica en español ([ARQUITECTURA_EMULADORES.md](docs/ARQUITECTURA_EMULADORES.md) y [ANALITICA_ANONIMA.md](docs/ANALITICA_ANONIMA.md)).
- `consolas/` y `assets/`: iconos de consolas e identidad visual de **VickymianBox**.
- `test/`: pruebas unitarias y de integración (`node --test`).

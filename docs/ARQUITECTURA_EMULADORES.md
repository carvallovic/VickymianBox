# Arquitectura de Emuladores — VickymianBox

Documento técnico de referencia en español para la integración de emuladores nativos en **VickymianBox** (prioridad inicial: **Android `arm64-v8a`**, seguido de **Windows x64**).

> **Estado actual:** pre-lanzamiento **`v0.2.8`** (Android `arm64-v8a` con **18 cores Libretro integrados** —incluyendo **PS2**, **3DS**, **GameCube**, **Saturn** y **Sega 32X** sin apps externas—, consolas externas Switch/Wii/PS Vita ocultas por defecto con interruptor en Ajustes, extractor ZIP64 >4 GB, descarga automática de BIOS desde R2, pantallas táctiles NDS/3DS, vistas horizontales compactas, remapeo de mandos físicos y analítica anónima opcional).

---

## 1. Decisiones clave confirmadas

- **Orden de implementación:** **Android primero** → **Windows después** (compartiendo el mismo esquema declarativo de sistemas, carpetas de partidas `.srm` y metadatos).
- **ABI Android:** exclusivamente **`arm64-v8a`** (dispositivos Android modernos de 64 bits) para mantener el APK optimizado incluyendo los 13 cores nativos y `libtorrent4j`.
- **Identidad independiente:** **VickymianBox** usa el `applicationId` **`com.vickymianbox.app`**, keystore independiente (`build-data/vickymianbox-app-release.jks`) y canal de actualizaciones propio en Cloudflare R2 (`releases/vickymianbox/latest.json`) para coexistir instalado junto a `VickymianBox ROM Manager`.
- **Almacenamiento modular compatible entre PC y Android:**
  - `roms/<consola>/`: biblioteca local de ROMs descargados o escaneados.
  - `bios/<consola>/`: archivos BIOS verificados por hash MD5 antes de lanzar.
  - `saves/<consola>/`: partidas nativas (`.srm`, memory cards) compatibles entre ambos sistemas.
  - `states/<consola>/`: *save states* con miniatura.
  - `logs/`: registro por sesión de emulación para diagnóstico rápido.

---

## 2. Arquitectura en Android

### A. Biblioteca local y preparación de ROMs
- Seguimiento automático de juegos ya descargados (y escaneo de carpetas locales o microSD vía SAF) para cambiar el botón de **`↓ Descargar`** a **`▶ Jugar`** y ofrecer la vista **Mis juegos**.
- Tabla declarativa compartida **`config/systems-runtime.json`** que mapea cada consola a:
  - Motor (`libretro` o `standalone_intent`).
  - Core principal, cores alternativos (por ejemplo Arcade: `fbneo` y `mame2003_plus`) o paquete Android recomendado.
  - Extensiones soportadas y política de descompresión automática (`.zip` / `.7z`).
  - BIOS requeridas u opcionales con verificación MD5.
- Extractor automático `.zip`/`.7z` (`RomExtractor`) con protección contra *Zip Slip* y caché temporal LRU para ROMs alojados en microSD (SAF), entregando una ruta local directa a `LibretroDroid`.

### B. Motor Libretro nativo dentro del APK (`LibretroDroid 0.14.0`)
- Integración de **`LibretroDroid 0.14.0`** en una `PlayerActivity` nativa (OpenGL ES + audio Oboe de baja latencia).
- Debido a las restricciones `W^X` / SELinux de Android 10–16 (`targetSdk 34`), los **18 cores principales** `*_libretro_android.so` (`arm64-v8a`) se descargan con `scripts/fetch-libretro-cores.cjs` y se empaquetan en `jniLibs/` dentro del APK:
  - **Nintendo:** NES (`fceumm`), SNES (`snes9x`), GB/GBC/GBA (`mgba`), N64 (`mupen64plus_next_gles3`), NDS (`melonds` con `melonds_touch_mode = "Touch"` y selector de pantallas), **3DS (`citra` con `citra_touch_touchscreen = "enabled"` y selector de pantallas)**, **GameCube (`dolphin`)**.
  - **Sega:** Master System / Game Gear / Mega Drive / Sega CD (`genesis_plus_gx`), **Sega 32X (`picodrive`)**, **Sega Saturn (`yabasanshiro` con HLE)**, Dreamcast / NAOMI / Atomiswave (`flycast`).
  - **Sony:** PS1 (`pcsx_rearmed`), **PS2 (`play` con HLE integrado, sin BIOS obligatoria)**, PSP (`ppsspp`).
  - **Arcade / Otros:** Neo Geo + CPS1/2/3 + Arcade (`fbneo` y core alternativo **`mame2003_plus`** con omisión automática de avisos legales/disclaimer), PC Engine (`mednafen_pce_fast`), Atari 2600 (`stella`).
- **Controles táctiles, mandos físicos y diseño responsivo (`v0.2.0`–`v0.2.3`):**
  - Controles táctiles visibles por defecto sin mando físico, y **ocultación automática** al detectar un mando Bluetooth/USB conectado (reaparecen al desconectarlo y se pueden alternar manualmente con `Táctil ON / OFF`).
  - **Mapeo posicional original (`ControllerMapping.kt`):** los mandos físicos (Xbox, PlayStation, Android HID) se mapean según la **posición física original de la consola** (Sur→Sur, Este→Este, Oeste→Oeste, Norte→Norte), no por el nombre impreso del botón, con soporte para gatillos analógicos `L2`/`R2`.
  - **Sticks analógicos como cruceta:** en consolas de solo cruceta (SNES, NES, GBA, GB/GBC, NDS, Mega Drive, Master System, Game Gear, PC Engine, Atari 2600, Arcade/Neo Geo), ambos sticks analógicos actúan automáticamente como cruceta (con diagonales y zona muerta de `0.38`) combinados con el HAT; en consolas analógicas (PS1, PSP, N64, Dreamcast) se mantiene el análogo nativo con interruptor opcional en el menú rápido.
  - **Remapeo interactivo global y por consola:** disponible tanto en *Ajustes → Mandos físicos y remapeo* como dentro del menú rápido en partida, con captura en vivo de botones/cruceta/gatillos, intercambio automático en conflictos, presets (*Posicional Xbox/PS* e *Invertir A↔B / X↔Y*) y atajos asignables para Menú y Avance rápido.
  - Adaptados dinámicamente según consola (incluyendo stick analógico sin solapamiento con `L`/`L2`/`R`/`R2`, etiquetas fieles en N64/Dreamcast y botones `L`/`R` reubicados para no tapar marcadores en vertical).
  - En **vertical**, la barra superior trunca nombres largos con puntos suspensivos (`...`) para mantener siempre accesibles los botones de velocidad (`⏩`) y menú (`☰`), y al ocultarse los controles táctiles el video se expande a casi toda la pantalla.
  - En **horizontal**, la barra de título se oculta por completo y `⏩`/`☰` se ubican en los márgenes laterales (debajo de `L`/`R`) para dejar libre todo el área de video del juego.
  - Vibración háptica configurable desde el menú rápido.
- **Menú rápido en partida con pausa real y avance rápido (`v0.2.2`):**
  - Al abrir el menú `☰`, la emulación y el audio se pausan de inmediato (`frameSpeed = 0`, `audioEnabled = false`) manteniendo activo el hilo OpenGL para guardar estados, capturar miniaturas y reiniciar sin bloqueos; al cerrar el menú la partida se reanuda al instante.
  - Selector de velocidad rápida **`1x` · `2x` · `3x` · `4x` · `8x`** en el menú rápido y ciclando desde el botón flotante `⏩`.
  - Cambio rápido de core en partida (por ejemplo `FBNeo` ↔ `MAME 2003+` para juegos arcade con diferencias gráficas), relanzando el nuevo core tras completar `LibretroDroid.destroy()`.
  - Guardado automático `.srm` en `saves/<consola>/` y 4 slots de *save states* con miniatura en `states/<consola>/`.

### C. Emuladores externos opcionales en Android (`Intent` launcher)
- Para consolas sin core Libretro viable en Android (**Wii** → Dolphin, **PS Vita** → Vita3K, **Switch** → Eden/Citron):
  - Ocultas por defecto en Android para que el usuario común nunca reciba avisos de instalar apps externas; activables desde *Ajustes → Consolas con emulador externo*.
  - Si se activan y la app está instalada, lanzamiento directo vía `Intent` (`FileProvider` + `grantUriPermission`) pasando el ROM.

---

## 3. Arquitectura en Windows (Fase posterior)

- Reutiliza `config/systems-runtime.json`, biblioteca local, validador de BIOS y estructura `saves/` / `states/`.
- **Consolas Libretro:** proceso nativo hijo (abstracción `LibretroRunner`, compatible con RetroArch portable gestionado o reproductor C++/SDL2 propio) cargando `*_libretro.dll` bajo demanda.
- **Consolas pesadas (`.exe` standalone):** manifiesto en Cloudflare R2 con descarga bajo demanda + verificación **SHA-256** en modo portable (`PCSX2`, `Dolphin`, `Azahar`, `Cemu`, `RPCS3`, `Ryujinx`, `shadPS4`, `Vita3K`, `Xenia`, `xemu`, `Supermodel`, `Model 2`, etc.) + extractor `7z`.

---

## 4. Hitos e historial de pre-lanzamientos (Estado `v0.2.18`)

1. **Hito 1 (Android — Base de ejecución) ✅ Completado (`v0.1.0` → `v0.2.18`):** `config/systems-runtime.json`, almacenamiento modular (`roms/`, `bios/`, `saves/`, `states/`, `logs/`), biblioteca local (`▶ Jugar` + pestaña **Mis juegos** + vistas horizontales compactas de 4+ columnas + filtrado por defecto a consolas 100% integradas), filtro `arm64-v8a` y extractor automático `.zip` (ZIP64 >4 GB + lectura directa `SeekableByteChannel` en SAF + detección de formato por *magic bytes*) / `.7z`.
2. **Hito 2 (Android — Motor Libretro nativo) ✅ Completado (`v0.1.0` → `v0.2.18`):** integración de `LibretroDroid 0.14.0` compilado localmente con aislamiento OpenGL ES 3.0, soporte real de `RETRO_ENVIRONMENT_SET_HW_SHARED_CONTEXT` (`EGLContext` compartido + FBO dedicado), recorte dinámico de coordenadas UV de FBO + refresco automático de *aspect ratio* y soporte `RETRO_DEVICE_ID_JOYPAD_MASK` + `RETRO_DEVICE_INDEX_ANALOG_BUTTON` (`scripts/prepare-libretrodroid.cjs`), `PlayerActivity` aislada en proceso `:player`, **18 cores `arm64-v8a` integrados configurados en español por defecto** (**PS2 `pcsx2`/LRPS2**, **GameCube y Wii `dolphin`** con selector de control Wii en pausa, **3DS `citra`**, **Dreamcast `flycast`**, **NDS `melonds`**, **PSP `ppsspp`**, **Saturn `yabasanshiro`**, **32X `picodrive`**, **MAME 2003+**, **Mupen64Plus**, etc.), pantallas táctiles NDS/3DS, mapeo posicional exacto por consola y remapeo de mandos físicos, sticks como cruceta, auto-ocultamiento táctil, pausa real, velocidades `1x`–`8x`, `.srm` y 4 slots de *save states* con miniatura.
3. **Hito 3 (Android — BIOS + Standalone + Analítica) ✅ Completado (`v0.1.0` → `v0.2.18`):** gestor y validador SHA-256/MD5 de BIOS con descarga automática desde manifiesto R2 (`bios/manifest.json` + `scripts/publish-bios-r2.cjs`), interruptor opcional de emuladores externos (**Switch**, **PS Vita**), accesos directos *"Crear cuenta gratis"* en Ajustes y analítica anónima opcional en Cloudflare Workers + D1 ([ANALITICA_ANONIMA.md](ANALITICA_ANONIMA.md)).
4. **Hito 4 (Windows — Emuladores) 🚧 Backend completado (UI pendiente):** portados el registro compartido `systems-runtime.json`, biblioteca local, validador BIOS, `LibretroRunner` (`*_libretro.dll`) y gestor portable `.exe` con verificación **SHA-256** (`src/emulator-runtime.cjs`, `src/libretro-runner.cjs`, `src/standalone-emulator-manager.cjs` + IPC). Pendiente conectar las vistas **Mis juegos**, **`▶ Jugar`** y el gestor de BIOS en `src/renderer.js` / `index.html`.

### Resumen de versiones Android publicadas
- **`v0.1.0`:** primera versión Android `arm64-v8a` con 12 cores Libretro, biblioteca local, gestor de BIOS y lanzador standalone.
- **`v0.2.0`:** inclusión del core `mame2003_plus` (13 cores en total), cambio rápido de core en partida y reubicación de botones `L`/`R` en vertical.
- **`v0.2.1`:** corrección de solapamiento de controles en consolas con stick analógico (N64/PS1/PSP/DC) y cierre seguro al cambiar de core a MAME 2003+ con omisión de avisos.
- **`v0.2.2`:** controles táctiles visibles por defecto, truncado de títulos largos en vertical, vista horizontal despejada, pausa real al abrir el menú, selector de velocidad rápida **`1x` · `2x` · `3x` · `4x` · `8x`** y telemetría anónima Cloudflare Workers + D1 con interruptor en Ajustes.
- **`v0.2.3`:** mapeo de mandos físicos por posición original de la consola (con soporte de gatillos analógicos), pantalla de remapeo interactivo global y por consola en Ajustes y en partida, auto-ocultamiento de controles táctiles al conectar mando físico y uso automático de sticks analógicos como cruceta en juegos de solo cruceta.
- **`v0.2.4`:** pantalla táctil de Nintendo DS (`melonDS`) habilitada por defecto + selector de disposición de pantallas DS en el menú rápido, y rediseño horizontal compacto en todas las vistas (*Mis juegos*, *Catálogo* y *Consolas* con mínimo 4 columnas, *Descargas* en 2 columnas y *Ajustes* compacto).
- **`v0.2.5`:** filtrado automático en Android para ocultar consolas no soportadas en la plataforma (mostrando únicamente los sistemas ejecutables con emulador integrado o standalone Android en *Consolas*, *Mis juegos* y *Gestor de BIOS*).
- **`v0.2.6`:** descarga automática de BIOS desde manifiesto en Cloudflare R2 (`bios/manifest.json`) con verificación SHA-256/MD5 al lanzar juegos o sincronizando desde *Ajustes → Gestor de BIOS*, más script local `scripts/publish-bios-r2.cjs`.
- **`v0.2.7`:** corrección de `error in opening zip file` en archivos grandes de PS2/Wii mediante Apache Commons Compress ZIP64 (>4 GB), extracción directa desde SAF sin copia intermedia, detección real de formato por cabecera (`CHD`/`ISO`/`7z`/`ZIP`), permisos URI para NetherSX2/Dolphin, menú de pausa con *Continuar · Reiniciar · Guardar y salir* juntos arriba y botones *Crear cuenta gratis* en Ajustes para Archive.org, ScreenScraper y TheGamesDB.
- **`v0.2.8`:** 5 nuevos cores Libretro integrados directo en el APK sin pedir emuladores aparte (**PS2 `play`**, **Nintendo 3DS `citra`** con táctil y layouts, **GameCube `dolphin`**, **Sega Saturn `yabasanshiro`** y **Sega 32X `picodrive`** — 18 cores en total) y ocultamiento por defecto de consolas externas (Switch/Wii/Vita) con interruptor opcional en Ajustes.
- **`v0.2.9`:** corrección de cierres inmediatos al abrir juegos de **PlayStation 2 (`play`)** y **GameCube (`dolphin`)** en Android 10+: redirección de `EXTERNAL_STORAGE` a almacenamiento interno escribible para Play! (`Play Data Files`), corrección de valores numéricos de opciones en Dolphin (`dolphin_efb_scale=1`, `dolphin_cpu_core=4` JITARM64, desactivación de `fastmem`/`fastmem_arena`/dual-core/async-shaders incompatibles con LibretroDroid), empaquetado y extracción automática de `dolphin-emu/Sys` (open-source) y `android:largeHeap="true"`.
- **`v0.2.10`:** aislamiento de `PlayerActivity` en su propio proceso Android (`:player`) sin cargar catálogos ni `libtorrent4j` (más memoria libre para cores 3D y evita que un fallo nativo cierre VickymianBox), más visor automático de diagnóstico nativo (`ApplicationExitInfo` / traza del core + botón *Copiar diagnóstico*) cuando un core se cierra inesperadamente.
- **`v0.2.11`:** limpieza del set integrado a los **16 cores Libretro 100 % compatibles con `LibretroDroid`** (manteniendo **3DS `citra`**, **Saturn `yabasanshiro`** y **Sega 32X `picodrive`** integrados), moviendo **PS2 (`NetherSX2`)** y **GameCube (`Dolphin`)** al grupo opcional de emuladores externos con Vulkan nativo (ocultos por defecto junto a Wii, Switch y PS Vita, activables en *Ajustes → Consolas con emulador externo*) y reduciendo el peso del APK (~11 MB menos).
- **`v0.2.12`:** soporte automático de ROMs cifrados de **Nintendo 3DS** en **Citra** (`aes_keys.txt`, `boot9.bin` y `otp.bin` con sincronización automática hacia `saves/3ds/Citra/sysdata/`) e incorporación de las 7 BIOS regionales de **PlayStation 2** (`bios/Ps2/`) al manifiesto R2 (`bios/manifest.json`) y a `systems-runtime.json`.
- **`v0.2.13`:** idioma de consola emulada configurado en **español por defecto** en todos los cores con firmware multi-idioma: **Nintendo 3DS** (`citra_language=Spanish`, `citra_region_value=Auto`), **Nintendo DS** (`melonds_language=Spanish`, `melonds_use_fw_settings=disabled`), **PSP** (`ppsspp_language=Spanish`), **Sega Dreamcast** (`reicast_language=Spanish`) y **Sega Saturn** (`yabasanshiro_system_language=spanish`).
- **`v0.2.14`:** ajustes iniciales de **Dreamcast (`Flycast`)** (`reicast_threaded_rendering=disabled` + sincronización de BIOS a `dc/`) e incorporación en R2 de `seeddb.bin`, `shared_font.bin` y la fuente oficial NAND `0004009b/00014002/content/00000000.app.romfs` para **Nintendo 3DS (`Citra`)**.
- **`v0.2.15`:** compilación local parcheada de **`LibretroDroid 0.14.0`** (`scripts/prepare-libretrodroid.cjs` + módulo Gradle `:libretrodroid`) que aísla y restaura el estado OpenGL ES 3.0 (`VAO`, `VBO`, `EBO`, *samplers*, *scissor*, *cull*, *stencil*, *blend* y *colorMask*) en `Video::renderFrame()` y rechaza contextos no-GLES en `RETRO_ENVIRONMENT_SET_HW_RENDER`, corrigiendo definitivamente la pantalla negra con audio en **Sega Dreamcast (`Flycast`)**; además se incrementa `versionCode` a `215` (garantizando la actualización desde la app) y se sincroniza la fuente oficial NAND de **Nintendo 3DS (`Citra`)** en todas las rutas (`00014002`, variante New 3DS `20014002` y respaldo en `bios/3ds/Citra/`) para mostrar correctamente tildes (`á é í ó ú`), `ñ`, `¡` y `¿`.
- **`v0.2.16`:** soporte real de **`RETRO_ENVIRONMENT_SET_HW_SHARED_CONTEXT`** en nuestro `LibretroDroid` local (`EGLContext` compartido dedicado para el core + FBO propio adjuntado a la textura/depth compartida del frontend) e integración directa sin apps externas de **PlayStation 2 (`LRPS2 / pcsx2_libretro_android.so`)** con sincronización automática de BIOS PS2 desde R2 hacia `pcsx2/bios/` y **Nintendo GameCube (`Dolphin / dolphin_libretro_android.so`)** con `dolphin-sys.zip` oficial e idioma español (`dolphin_language=4`), completando **18 cores Libretro integrados** en el APK `arm64-v8a`.
- **`v0.2.17`:** corrección completa de controles y mapeo de botones en **PlayStation 2 (`LRPS2`)** y **Nintendo GameCube (`Dolphin`)**: añadido soporte de `RETRO_DEVICE_ID_JOYPAD_MASK` (bitmask de 16 botones), `RETRO_DEVICE_INDEX_ANALOG_BUTTON` (botones sensibles a presión de PS2 y gatillos analógicos L/R de GameCube) y `RETRO_ENVIRONMENT_GET_INPUT_BITMASKS` en `LibretroDroid`; conexión automática del puerto 0 (`RETRO_DEVICE_JOYPAD`) al iniciar Dolphin/LRPS2; mapeo posicional físico y táctil exacto para GameCube (`Sur=A`, `Oeste=B`, `Este=X`, `Norte=Y`, `L2=L`, `R2=R`, `R1=Z`, `L1=L suave`) y soporte `AXIS_RX/AXIS_RY` para stick derecho.
- **`v0.2.18`:** corrección del *aspect ratio* y recorte lateral en **PlayStation 2 (`LRPS2`)** mediante recorte dinámico de coordenadas UV del FBO en `LibretroDroid` (`video.cpp`: muestreo exacto de `lastFrameSize / allocatedFboSize` para juegos PS2 de 512 px dentro de FBO de 640 px), reserva del FBO a `max(base, max)` y refresco inmediato de *aspect ratio* en `onSurfaceCreated` y `SET_SYSTEM_AV_INFO`/`SET_GEOMETRY`; además se integra **Nintendo Wii** directamente en el core `Dolphin` ya incluido (0 MB extra) con idioma español, puntero IR en el stick derecho (`dolphin_ir_mode=1`) y selector rápido **Control Nintendo Wii** en el menú de pausa (*Nunchuk*, *Horizontal*, *Classic*, *GameCube*).
- **`v0.2.19`:** **Mis juegos** ahora muestra siempre la **carátula real de cada juego** en lugar del ícono de la consola: se añade resolución automática de portadas en segundo plano (`LocalRomCatalogMatcher` + `MainViewModel.requestAutoCoverForLocalRom`) que empareja cada ROM local o descargado con su entrada/grupo en `catalogs.vmb` (incluyendo alias como `fbneo`→`arcade`) para obtener el hash exacto de **Cloudflare R2** o reutilizar la caché existente; se corrige `ArtworkRepository.loadAutoCover` para caer automáticamente a **Libretro Thumbnails** y **ScreenScraper** cuando R2 no tiene portada (`STATE_VERSION = 4`), se propaga la carátula desde la descarga al registro local, se elimina el fallback del ícono de consola en `MyGamesScreen` y se habilita el botón rápido de búsqueda manual de carátulas desde cualquier tarjeta de **Mis juegos**.
- **`v0.2.20`:** descompresión **una sola vez** para juegos en **`.zip`, `.7z` y `.rar` (RAR4/RAR5)**: los archivos comprimidos ahora se extraen en almacenamiento persistente (`extracted-roms/<consola>/`, fuera de `cacheDir` y sin evicción LRU de 2 GB), guardando `extractedRomPath`/`extractedDirPath` directamente en `LocalRomEntry` (`local-library/index.json`) para que desde la segunda ejecución el juego arranque al instante sin volver a leer SAF ni descomprimir; se añade soporte nativo **RAR4/RAR5** vía `me.zhanghai.android.libarchive:library:1.1.6` (con lectura zero-copy `readOpenFd` para SAF), badge `Listo (descomprimido)` en **Mis juegos** y limpieza automática de la carpeta extraída al quitar un juego.

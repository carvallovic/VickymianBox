# Arquitectura de Emuladores — VickymianBox

Documento base de decisiones técnicas para la integración de emuladores nativos en **VickymianBox** (prioridad inicial: **Android `arm64-v8a`**, seguido de **Windows x64**).

---

## 1. Decisiones clave confirmadas

- **Orden de implementación:** **Android primero** → **Windows después** (compartiendo el mismo esquema de sistemas, carpetas de partidas `.srm` y metadatos).
- **ABI Android:** exclusivamente **`arm64-v8a`** (dispositivos Android modernos de 64 bits) para mantener el APK liviano incluyendo los cores nativos principales y `libtorrent4j`.
- **Identidad independiente:** **VickymianBox** usa el `applicationId` **`com.vickymianbox.app`**, keystore independiente (`build-data/vickymianbox-app-release.jks`) y canal de actualizaciones propio en R2 (`releases/vickymianbox/latest.json`) para coexistir instalado junto a `VickymianBox ROM Manager`.
- **Almacenamiento modular compatible entre PC y Android:**
  - `roms/<consola>/`: biblioteca local de ROMs descargados o escaneados.
  - `bios/<consola>/`: archivos BIOS verificados por hash antes de lanzar.
  - `saves/<consola>/`: partidas nativas (`.srm`, memory cards) compatibles entre ambos sistemas.
  - `states/<consola>/`: *save states* con miniatura.
  - `logs/`: registro por sesión de emulación para diagnóstico rápido.

---

## 2. Arquitectura en Android (Fase inicial)

### A. Biblioteca local y preparación de ROMs
- Seguimiento de juegos ya descargados (y carpeta local opcional) para cambiar el botón de **↓ Descargar** a **`▶ Jugar`** y ofrecer vista **Mis juegos**.
- Tabla declarativa **`systems-runtime.json`** que mapea cada consola a:
  - Motor (`libretro` o `standalone_intent`).
  - Core o paquete Android recomendado.
  - Extensiones soportadas y necesidad de descompresión automática (`.zip` / `.7z`).
  - BIOS requeridas u opcionales.
- Extractor automático `.zip`/`.7z` + caché temporal para ROMs alojados en microSD (SAF), entregando una ruta directa de archivo a `LibretroDroid`.

### B. Motor Libretro nativo dentro del APK (`LibretroDroid`)
- Integración de **`LibretroDroid`** en una `PlayerActivity` nativa (OpenGL ES + audio Oboe de baja latencia).
- Debido a las restricciones `W^X` / SELinux de Android 10–16 (`targetSdk 34`), los cores principales `*_libretro_android.so` (`arm64-v8a`) se empaquetan en `jniLibs/` dentro del APK:
  - **Nintendo:** NES (`fceumm`), SNES (`snes9x`), GB/GBC/GBA (`mgba`), N64 (`mupen64plus_next_gles3`), NDS (`melonds`).
  - **Sega:** Master System / Game Gear / Mega Drive / Sega CD (`genesis_plus_gx`), Dreamcast (`flycast`).
  - **Sony:** PS1 (`pcsx_rearmed` / `swanstation`), PSP (`ppsspp`).
  - **Arcade / Otros:** Neo Geo + CPS1/2/3 + Arcade (`fbneo`), PC Engine (`mednafen_pce_fast`), Atari 2600 (`stella`).
- **Controles:** gamepad táctil virtual adaptado por consola que se oculta automáticamente al conectar mando Bluetooth/USB o en consolas portátiles Android.
- **Menú rápido en partida:** guardar/cargar estado (múltiples slots con captura), avance rápido, reiniciar, opciones básicas y salir.

### C. Emuladores pesados en Android (`Intent` launcher)
- Para consolas que requieren emulador standalone (**PS2** → NetherSX2, **GC/Wii** → Dolphin, **3DS** → Azahar, **PS Vita** → Vita3K, **Switch** → Eden/Citron):
  - Si está instalado, lanzamiento directo vía `Intent` pasando el ROM.
  - Si no está instalado, guía directa con enlace oficial de instalación.

---

## 3. Arquitectura en Windows (Fase posterior)

- Reutiliza `systems-runtime.json`, biblioteca local, validador de BIOS y estructura `saves/` / `states/`.
- **Consolas Libretro:** proceso nativo hijo (abstracción `LibretroRunner`, compatible con RetroArch portable gestionado o reproductor C++/SDL2 propio) cargando `*_libretro.dll` bajo demanda.
- **Consolas pesadas (`.exe` standalone):** manifiesto en Cloudflare R2 con descarga bajo demanda + verificación **SHA-256** en modo portable (`PCSX2`, `Dolphin`, `Azahar`, `Cemu`, `RPCS3`, `Ryujinx`, `shadPS4`, `Vita3K`, `Xenia`, `xemu`, `Supermodel`, `Model 2`, etc.) + extractor `7z`.

---

## 4. Hitos de implementación (Estado `v0.1.0`)

1. **Hito 1 (Android — Base de ejecución) ✅ Completado:** `config/systems-runtime.json`, almacenamiento modular (`roms/`, `bios/`, `saves/`, `states/`, `logs/`), biblioteca local (`▶ Jugar` + pestaña y filtro **Mis juegos**), filtro `arm64-v8a` y extractor automático `.zip`/`.7z` con caché temporal LRU para SAF y protección Zip Slip.
2. **Hito 2 (Android — Motor Libretro nativo) ✅ Completado:** integración de `LibretroDroid 0.14.0`, `PlayerActivity` con `viewport` dinámico vertical/horizontal, descarga automatizada del pack de 12 cores `arm64-v8a` (`scripts/fetch-libretro-cores.cjs`), controles táctiles con háptica + auto-ocultamiento con mando físico, menú rápido in-game, guardado automático `.srm` y 4 slots de *save states* con miniatura.
3. **Hito 3 (Android — BIOS + Standalone) ✅ Completado:** gestor y validador MD5 de BIOS en Ajustes con importación SAF hacia `bios/<consola>/`, y lanzador por `Intent` (`FileProvider`) para PS2 (NetherSX2), GC/Wii (Dolphin), 3DS (Azahar), PS Vita (Vita3K) y Switch (Eden/Citron) con guía de instalación si faltan.
4. **Hito 4 (Windows — Emuladores) 🚧 Backend completado (UI pendiente):** portados el registro compartido `systems-runtime.json`, biblioteca local, validador BIOS, `LibretroRunner` (`*_libretro.dll`) y gestor portable `.exe` con verificación **SHA-256** (`src/emulator-runtime.cjs`, `src/libretro-runner.cjs`, `src/standalone-emulator-manager.cjs` + IPC). Pendiente conectar las vistas **Mis juegos**, **`▶ Jugar`** y el gestor de BIOS en `src/renderer.js` / `index.html`.

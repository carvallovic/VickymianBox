# VickymianBox ROM Manager

Aplicación multiplataforma (**Windows portable** y **Android APK nativo en Kotlin/Jetpack Compose**) diseñada para explorar, organizar y descargar juegos retro y modernos en múltiples consolas. Ofrece arranque instantáneo, búsqueda y filtros avanzados, agrupación inteligente de versiones, portadas bajo demanda y un gestor de descargas HTTP y BitTorrent a prueba de cortes de luz.

## Cómo usar la aplicación

### 1. Descargar e instalar
- **Windows (portable):** descarga **`VickymianBox ROM Manager 1.2.0.exe`** desde **Releases** y ejecútalo directamente (sin instalador). Tus datos locales quedan en `%APPDATA%\VickymianBox ROM Manager`.
- **Android (APK nativo):** descarga **`VickymianBox ROM Manager 1.2.0.apk`** desde **Releases** en tu teléfono, tablet o consola portátil Android (Android 8.0+), habilita *"Instalar apps de orígenes desconocidos"* si Android lo solicita e instálalo. En **Ajustes → Carpeta de descargas** o al pulsar **Descargar** puedes elegir memoria interna o tarjeta microSD.

### 2. Explorar consolas y juegos
- Al abrir la app verás de inmediato la pantalla **Selecciona una consola** con el buscador por nombre.
- Haz clic en una consola para cargar su catálogo al instante.
- En la barra lateral izquierda puedes volver en cualquier momento mediante **Todas las consolas**, consultar el total de títulos de la consola activa, ver **Favoritos**, **Más recientes** o abrir la cola de **Descargas**.
- Usa la barra de búsqueda (atajo `Ctrl + K`) y los filtros instantáneos por **Categoría**, **Género**, **Idioma**, **Año** y **Jugadores**, además del ordenamiento (*Destacados*, *Más nuevos*, *Más antiguos*, *Nombre A–Z*).
- Las distintas regiones o revisiones de un mismo título se agrupan automáticamente (similitud ≥ 90% sin mezclar secuelas) para mantener la grilla limpia.

### 3. Descargar juegos (HTTP y BitTorrent selectivo)
1. Haz clic en **↓ Descargar** en la tarjeta o en la ficha del juego. Si existen varias versiones/regiones, elige cuál deseas bajar.
2. Selecciona la carpeta donde quieres guardar el archivo.
3. Abre la pestaña **Descargas** para monitorear:
   - Progreso exacto y porcentaje.
   - Velocidad real promediada en ventana móvil de 10 segundos y **tiempo restante estimado (ETA)**.
   - Cantidad de *peers* en descargas BitTorrent.
   - Estados visuales claros (verde al completarse, atenuado al cancelarse y aviso si el servidor tarda en responder).
4. **Control total y tolerancia a fallos:**
   - Puedes **Pausar**, **Reanudar**, **Cancelar** (conservando historial para reintentar) y **Abrir carpeta** al finalizar.
   - **Catálogos con BitTorrent** (consolas modernas como Switch, Windows, PS3, PS4, etc.): descarga únicamente el archivo del juego elegido dentro del torrent, sin bajar el paquete completo.
   - **A prueba de cortes de luz y cierres inesperados:** al volver a abrir la app puedes reanudar tus descargas desde el punto guardado (verificando piezas SHA-1 en BitTorrent y usando rangos HTTP con reconexión automática si el servidor se bloquea o devuelve errores transitorios 5xx).

### 4. Configurar cuentas opcionales (cifradas en tu equipo)
Todas las claves y contraseñas se cifran localmente con el almacenamiento seguro de Windows (`safeStorage` / DPAPI) y nunca salen de tu equipo salvo hacia el servicio correspondiente:

- **Archive.org:** los enlaces públicos funcionan sin cuenta. Si un archivo requiere sesión de Archive.org, haz clic en **◈ Archive.org**, inicia sesión una vez y la app renovará la sesión automáticamente.
- **ScreenScraper (2.ª opción automática de portadas):** haz clic en **❖ ScreenScraper** e ingresa tu `Dev ID` y `Dev Password` (usuario/contraseña son opcionales).
- **TheGamesDB (búsqueda manual alternativa):** haz clic en **✦ TheGamesDB** y pega tu API key gratuita.

### 5. Portadas automáticas y búsqueda manual
Las portadas se cargan solo para los juegos visibles en pantalla y se guardan localmente para no repetir descargas:
1. **1.ª opción automática:** **Cloudflare R2** (resolución directa O(1) en formato `.webp` mediante el hash `img` del catálogo, sin consultas a APIs de terceros ni límites de tasa).
2. **2.ª opción automática:** **ScreenScraper** (si está configurado, para títulos sin portada en el CDN propio).
3. **Búsqueda manual:** si no aparece portada o quieres cambiarla, pulsa **Buscar portada / Cambiar portada** en cualquier juego para elegir manualmente desde **ScreenScraper**, **TheGamesDB** o **Libretro**.

### 6. Actualizaciones automáticas sin pérdida de datos (Cloudflare R2)
Tanto la versión **Windows portable** como la **APK nativa de Android** consultan automáticamente `releases/latest.json` en Cloudflare R2 al iniciar (y también bajo demanda desde **↑ Actualizar** en Windows o **Ajustes → Actualizaciones automáticas** en Android):
- **Integridad verificada:** solo aceptan descargas HTTPS desde el CDN oficial de Cloudflare R2 y validan la firma criptográfica **SHA-256** antes de aplicar cualquier binario.
- **Datos intactos en Windows:** al pulsar **Reiniciar y actualizar**, el `.exe` portable se reemplaza automáticamente con respaldo `.bak` de seguridad y se vuelve a abrir sin tocar `%APPDATA%\VickymianBox ROM Manager` (credenciales cifradas, favoritos, carátulas en caché y ROMs descargadas).
- **Datos intactos en Android:** cuando detecta una versión nueva, abre la descarga directa HTTPS en el navegador del sistema (sin requerir `REQUEST_INSTALL_PACKAGES`). Al abrir el APK descargado con la misma firma de lanzamiento se actualiza encima preservando credenciales en Android Keystore, favoritos, portadas, carpeta SAF y descargas.

---

## Catálogos cifrados y desarrollo

> [!NOTE]
> Este repositorio **no contiene archivos de catálogo ni claves de cifrado**. Los catálogos se mantienen únicamente en el entorno local del mantenedor y se compilan en un almacén binario comprimido y cifrado al construir la aplicación.

### Formato de catálogos locales (JSONL)
Para compilar la app con tus propios catálogos, coloca los archivos `.txt` (uno por consola, por ejemplo `snes.txt`, `3ds.txt`, `switch.txt`) dentro de una carpeta local `catalogos/` (ignorada por Git). Cada línea debe ser un objeto JSON completo:

```text
{"p":"Traducidas/juego.zip","n":"Nombre del juego","ext":".zip","urls":[{"u":"https://example.net/juego.zip"}],"desc":"Descripción","jugadores":"1-2","genero":"Acción","desarrollador":"Estudio","editor":"Independiente","region":"us","idioma":"es","anio":"2024"}
```

Para entradas BitTorrent, el registro incluye `"torrent": 1`, la URL del `.torrent` (o enlace de descarga) y `"t"` con la ruta del archivo específico dentro del torrent.

### Compilar catálogos y ejecutar en desarrollo

Requisitos: Windows 10 o superior, Node.js LTS y npm.

```powershell
npm.cmd install
npm.cmd run build:catalogs
npm.cmd start
```

`npm.cmd run build:catalogs` agrupa los juegos y genera `build-data/catalogs.vmb` (comprimido con Brotli y cifrado con AES-256-GCM por consola) junto con `build-data/vault-key.cjs` (ambos ignorados por Git).

### Validación y pruebas

```powershell
npm.cmd run check
npm.cmd test
```

### Generar ejecutables para Windows y Android (monorepo)

Un solo comando de catálogos (`npm.cmd run build:catalogs`) genera el almacén cifrado `catalogs.vmb` y las claves ofuscadas para **ambas plataformas** sin guardar secretos en Git. La versión de Android se sincroniza automáticamente con `version` de `package.json`.

```powershell
# Solo Windows portable (.exe)
npm.cmd run dist:portable

# Solo Android APK firmado (.apk) — requiere JDK 17/21 y Android SDK
npm.cmd run dist:android

# Ambos en un solo paso (.exe + .apk en release\)
npm.cmd run dist:all

# Generar manifiesto SHA-256 (latest.json) y publicar actualización en Cloudflare R2
npm.cmd run publish:update -- --manifest-only
```

Ambos archivos quedan en `release\` listos para adjuntar en el mismo Release de GitHub, sin incluir archivos `.txt` en texto plano.

---

## Estructura del proyecto

- `src/`: aplicación de escritorio Electron (Windows).
  - `src/main.cjs`, `src/preload.cjs`, `src/renderer.js`, `src/styles.css`
  - `src/catalog-vault.cjs` y `src/catalog-loader.cjs`: almacén binario cifrado AES-256-GCM + Brotli y carga bajo demanda.
  - `src/game-groups.cjs`: agrupación de versiones y títulos similares (≥ 90%) protegiendo secuelas.
  - `src/download.cjs`, `src/torrent-download.cjs`, `src/download-manager.cjs`: descargas HTTP y BitTorrent selectivas a prueba de fallos.
  - `src/archive-auth.cjs`, `src/artwork-store.cjs`, `src/auto-updater.cjs`, `src/user-data-migration.cjs`
- `android/`: aplicación nativa de Android en **Kotlin + Jetpack Compose** (lectura aleatoria del mismo `catalogs.vmb`, Android Keystore, `OkHttp`, `libtorrent4j` selectivo, `ForegroundService`, aviso de actualizaciones en Cloudflare R2 y selector de carpeta SAF/microSD).
- `scripts/pack-catalogs.cjs`, `scripts/build-android.cjs` y `scripts/publish-update-r2.cjs`: compilación cifrada compartida, empaquetado firmado del APK y publicación multiparte en Cloudflare R2.
- `consolas/` y `assets/`: iconos de consolas e identidad visual de VickymianBox.
- `test/`: pruebas unitarias y de integración (`node --test`).

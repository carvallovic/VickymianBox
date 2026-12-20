# VickymianBox ROM Manager

Aplicación portátil de escritorio para Windows diseñada para explorar, organizar y descargar juegos retro y modernos en múltiples consolas. Ofrece arranque instantáneo, búsqueda y filtros avanzados, agrupación inteligente de versiones, portadas bajo demanda y un gestor de descargas HTTP y BitTorrent a prueba de cortes de luz.

## Cómo usar la aplicación

### 1. Descargar y abrir (versión portable)
1. Descarga el ejecutable portable **`VickymianBox ROM Manager 1.0.0.exe`** desde la sección **Releases** de este repositorio.
2. Ejecútalo directamente: **no requiere instalación**.
3. Tus preferencias, favoritos, portadas guardadas, credenciales cifradas y cola de descargas se almacenan en tu perfil local de Windows (`%APPDATA%\VickymianBox ROM Manager`).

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
Las portadas se cargan solo para los juegos visibles en pantalla y se guardan localmente para no repetir consultas:
1. **1.ª opción automática:** Libretro (no requiere configuración).
2. **2.ª opción automática:** ScreenScraper (si está configurado).
3. **Búsqueda manual:** si no aparece portada o quieres cambiarla, pulsa **Buscar portada / Cambiar portada** en cualquier juego para elegir manualmente desde **Libretro**, **ScreenScraper** o **TheGamesDB**.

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

### Generar ejecutable portable para Windows

```powershell
npm.cmd run dist:portable
```

El comando compila automáticamente el almacén cifrado de catálogos y genera el ejecutable **solo portable** dentro de `release\`, sin incluir archivos `.txt` en texto plano.

---

## Estructura del proyecto

- `src/main.cjs`: proceso principal de Electron, IPC, seguridad y lector del almacén cifrado.
- `src/preload.cjs`: puente seguro `contextBridge` entre el proceso principal y la interfaz.
- `src/renderer.js` y `src/styles.css`: interfaz synthwave, carga bajo demanda por consola, filtros, portadas y cola de descargas.
- `src/catalog-loader.cjs`: normalización y carga perezosa de catálogos JSONL.
- `src/catalog-vault.cjs` y `scripts/pack-catalogs.cjs`: compilación, compresión Brotli y cifrado AES-256-GCM de catálogos con índice de acceso aleatorio.
- `src/game-groups.cjs`: agrupación de versiones y títulos similares (≥ 90%) protegiendo secuelas numéricas y romanas.
- `src/download.cjs`: descargas HTTP(S) con reanudación por rangos, reintentos ante errores 5xx y reconexión automática ante bloqueos.
- `src/torrent-download.cjs`: descargas BitTorrent selectivas por archivo con verificación SHA-1 de piezas y recuperación ante cortes de luz.
- `src/download-manager.cjs`: cola persistente cifrada, estimador de velocidad/ETA con ventana móvil de 10 s y pulso de actualización.
- `src/archive-auth.cjs`: autenticación segura para Archive.org.
- `src/artwork-store.cjs`: búsqueda y caché local de portadas (Libretro, ScreenScraper y TheGamesDB).
- `src/user-data-migration.cjs`: migración segura del perfil de usuario y portadas locales.
- `consolas/` y `assets/`: iconos de consolas e identidad visual de VickymianBox.
- `test/`: pruebas unitarias y de integración (`node --test`).

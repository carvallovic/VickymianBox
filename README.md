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

## Acceso y suscripciones

En Android y Windows, elige **Prueba gratuita de 3 días** para acceder sin cuenta. La primera activación necesita Internet; después puede continuarse sin conexión hasta el vencimiento, y la app la retoma al reiniciarse sin pedir inicio de sesión, con un aviso para crear una cuenta. La prueba solo incluye las consolas retro: las de `config/trial-locked-consoles.json` (PS2, GameCube, Dreamcast y superiores, arcades 3D y Windows) aparecen con candado y solo se habilitan con una cuenta registrada. Al terminar, es necesario crear una cuenta e iniciar sesión con el correo verificado. La cuenta nueva conserva sus propios tres días iniciales, adicionales a la prueba anónima. Desde los ajustes de cuenta de la prueba se puede volver al inicio de sesión.

Al activar **Recuérdame** en una cuenta se puede continuar en ese dispositivo sin volver a escribir la contraseña, incluso sin conexión mientras la licencia sea válida. Sin esa opción, se requiere volver a iniciar sesión con conexión al abrir de nuevo. El administrador puede ampliar el vencimiento o el límite de dispositivos, suspender cuentas y liberar dispositivos desde **Ajustes → Configuración de la cuenta → Administrar usuarios** en Android.

Para registrarse, elige **Crear cuenta** e introduce nombre de usuario, correo y contraseña dos veces. Una vez enviado el correo de verificación, la aplicación muestra una confirmación y vuelve al inicio de sesión con el correo rellenado; verifica el correo antes de iniciar sesión. Si la cuenta se crea pero falla el guardado del nombre o el envío del correo, puedes reintentar sin crear otra cuenta.

Los correos de verificación y recuperación se solicitan en español. Ambos pueden enviarse mediante Brevo si está configurado; de lo contrario se usa Firebase. Si el correo no aparece, revisa la carpeta de spam; su entrega depende del proveedor de correo.

Las cuentas normales pueden usar la última licencia válida sin conexión durante un máximo de tres días, sin superar el vencimiento de la suscripción. Una suspensión o eliminación de dispositivo no invalida inmediatamente una licencia ya guardada sin conexión. La comprobación de vencimiento depende del reloj del equipo y no es una protección infalible contra su manipulación. La cuenta propietaria requiere una primera validación en línea; después no tiene límite de dispositivos ni vencimiento sin conexión. Para administrar cuentas sigue necesitando conexión.

El correo y el identificador de Firebase se guardan en la base de cuentas junto con el vencimiento y los identificadores y nombres de los dispositivos. En Windows, el token de renovación y la clave del dispositivo se cifran mediante `safeStorage`/DPAPI; en Android Firebase gestiona la sesión y la clave del dispositivo se guarda en Android Keystore. Las contraseñas no se almacenan en la aplicación.

Para evitar reiniciar la prueba al reinstalar, la aplicación envía un resumen del identificador de Android (`ANDROID_ID`, asociado a firma, usuario y dispositivo) o del `MachineGuid` de Windows. El servicio guarda únicamente un identificador seudónimo calculado con una clave secreta, la plataforma y las fechas de inicio y vencimiento, independientemente de las estadísticas opcionales. Estos registros se conservan para impedir que una prueba ya vencida se reinicie; son identificadores persistentes, no datos anónimos. Tras reinstalar se necesita conexión para recuperar el plazo restante. La identificación puede cambiar al restablecer el dispositivo, reinstalar Windows, cambiar la firma de Android o manipular el sistema; las máquinas clonadas pueden compartir identidad. No es una protección infalible contra alteraciones del reloj, identificadores o máquinas virtuales. La aplicación comprueba el vencimiento periódicamente y al realizar operaciones protegidas; no puede detener necesariamente un emulador externo ya iniciado.

El panel de administración muestra como máximo 500 cuentas y 2000 dispositivos; no pagina. Si se elimina y recrea una cuenta de Firebase con el mismo correo, su suscripción anterior no se reasigna automáticamente: debe intervenir el administrador.

### Operación del servicio de cuentas

El Worker `workers/accounts` usa una base D1 independiente de estadísticas y los secretos `OWNER_UID` y `LICENSE_PRIVATE_KEY`. La clave pública y los identificadores públicos de Firebase se incluyen en `config/accounts-public.json`. Conserva una copia segura externa de la clave privada de licencias: perderla o cambiarla invalida las licencias emitidas y requiere actualizar la clave pública de la aplicación y volver a validar los dispositivos. No incorpores secretos ni la clave privada al repositorio.

En cada solicitud autenticada, el Worker consulta Firebase Authentication para comprobar la cuenta y la vigencia de la sesión; si Firebase no está disponible, responde con error de servicio y no concede nuevas licencias ni acceso administrativo. Una licencia previamente guardada sigue funcionando sin conexión según sus propias condiciones, incluso después de revocar la sesión. La configuración pública `FIREBASE_WEB_API_KEY` del Worker debe corresponder al mismo proyecto Firebase que las aplicaciones.

El esquema de la base está en `workers/accounts/schema.sql`; los cambios de esquema requieren una migración antes de publicar el Worker. La cuenta propietaria se identifica por el UID configurado como secreto, no por el correo visible.

Para las pruebas, configura `TRIAL_ID_KEY` como secreto aleatorio independiente (al menos 32 bytes) y conserva una copia segura: cambiarlo o perderlo hace que los identificadores anteriores dejen de reconocerse y permitiría reiniciar pruebas. Antes de desplegar, aplica `workers/accounts/migrations/0003_anonymous_trials.sql` a la base existente. El Worker limita aproximadamente a 30 por minuto y dirección de conexión las solicitudes de activación, por ubicación de Cloudflare; es una protección contra abuso, no una garantía de unicidad del dispositivo.

El resumen del panel privado de analítica consulta únicamente los conteos agregados del Worker de cuentas mediante el enlace `ACCOUNTS_METRICS`; su pestaña **Usuarios** consulta por el mismo enlace el detalle de cuentas, dispositivos y pruebas (consulta `docs/ANALITICA_ANONIMA.md`). Configura el mismo secreto aleatorio independiente `ACCOUNTS_METRICS_TOKEN` en ambos Workers y despliega primero cuentas y después analítica. Los conteos de cuentas vigentes excluyen al propietario y a las cuentas suspendidas; las pruebas vigentes cuentan dispositivos, no personas, y pueden incluir dispositivos cuyos propietarios también tengan una cuenta. No es posible reconstruir las pruebas anónimas anteriores a esta función.

### Correos de verificación con Brevo

El Worker puede generar enlaces de Firebase para verificación y recuperación, y enviarlos mediante la API transaccional de Brevo. Para verificar una cuenta se requiere una sesión Firebase vigente de esa cuenta sin verificar; el destinatario siempre es el correo de la sesión. La recuperación no requiere sesión y devuelve el mismo mensaje para cuentas existentes y no existentes. Cada intento cuenta incluso si falla el proveedor: se admiten hasta tres verificaciones por cuenta por hora, tres recuperaciones por correo por hora y diez recuperaciones por IP por hora, con un máximo compartido de 250 solicitudes por día UTC. Los identificadores de correo e IP para estos límites se guardan como HMAC durante un máximo de 24 horas desde su registro (se eliminan en la siguiente solicitud de correo). Los límites solo se aplican al envío personalizado, no a las licencias. El plan de Brevo y Firebase puede imponer otras cuotas. El Worker sirve el logo de `assets/` como recurso público; los correos incluyen texto alternativo.

Para configurarlo:

1. Verifica el remitente en Brevo y asegúrate de que los envíos transaccionales estén habilitados. Desactiva el seguimiento de aperturas y clics de los correos transaccionales en Brevo para no reescribir los enlaces de verificación.
2. En Google Cloud crea una cuenta de servicio dedicada al proyecto Firebase y asígnale un rol personalizado con el permiso `firebaseauth.users.sendEmail`. No uses una cuenta de servicio con permisos de administrador generales. Si las políticas de la organización impiden crear la clave, consulta al administrador.
3. En Cloudflare, en **Workers & Pages → vickymianbox-accounts → Settings → Variables and Secrets**, guarda como secretos `BREVO_API_KEY`, `BREVO_SENDER_EMAIL` (el remitente verificado), `FIREBASE_SERVICE_ACCOUNT` (el contenido completo del JSON de la cuenta de servicio) y `EMAIL_RATE_LIMIT_KEY` (una clave aleatoria independiente de al menos 32 bytes). No pegues claves en el código, el chat ni los registros. Guarda o elimina de forma segura la copia local de la clave de Firebase; si se expone, revócala y sustitúyela. Cambiar `EMAIL_RATE_LIMIT_KEY` reinicia los límites por dirección y conexión de solicitudes anteriores.
4. Aplica primero el esquema actualizado de D1 y despliega el Worker con `CUSTOM_EMAIL_ENABLED` en `false`. En ese estado las aplicaciones nuevas usan el envío normal de Firebase. Despliega este Worker antes de distribuir versiones de la aplicación que lo consulten.
5. Una vez configurados los secretos, cambia `CUSTOM_EMAIL_ENABLED` a `true` en `workers/accounts/wrangler.jsonc` y despliega el Worker. Prueba el registro y la confirmación con una cuenta real propia. Si Brevo o Firebase falla, se informa el error y no se cambia silenciosamente a Firebase; vuelve a poner el indicador en `false` para desactivarlo.

Las versiones anteriores de la aplicación pueden seguir enviando correos directamente con Firebase. Gmail u otro dominio gratuito puede provocar que Brevo cambie el remitente visible; incluso con un dominio propio autenticado no se garantiza la entrega fuera de spam.

## Cuentas de servicios opcionales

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

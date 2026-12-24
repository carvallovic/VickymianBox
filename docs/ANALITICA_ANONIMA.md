# Analítica Anónima y Privacidad — VickymianBox

Documentación técnica en español del sistema de telemetría anónima de uso implementado en **VickymianBox** a partir de la versión **`v0.2.2`**.

---

## 1. Principios de privacidad y compatibilidad con Google Play Protect

El sistema se diseñó sin SDKs externos para medir el uso de consolas, juegos y funciones, minimizando los datos recopilados:

- **Cero SDKs de terceros:** no incluye Firebase, Google Analytics, Mixpanel ni librerías de rastreo o publicidad.
- **Cero permisos nuevos en Android:** únicamente realiza peticiones `POST` por **HTTPS** usando el cliente `OkHttp` ya existente en la app.
- **Datos minimizados:** los diagnósticos automáticos no incluyen rutas locales, mensajes de excepciones ni trazas completas; no se recopilan cuentas, `ANDROID_ID`, IMEI, Advertising ID o MAC, y el Worker no guarda la dirección IP. Los reportes manuales incluyen texto libre: se advierte al usuario que no incluya información personal ni contraseñas.
- **Modelo de dispositivo:** Android envía el fabricante y modelo informados por el sistema al abrir la app. No son identificadores persistentes, pero combinados con país, fecha y eventos podrían contribuir a identificar indirectamente a alguien, especialmente en grupos pequeños.
- **Sesión efímera en memoria:** `AnalyticsClient` genera un `sessionToken` aleatorio de 12 caracteres al iniciar el proceso y lo descarta al cerrar la app (no se persiste en disco ni se usa para rastrear usuarios entre días).
- **Lista blanca estricta:** tanto el cliente Android como el Worker de Cloudflare rechazan cualquier evento fuera del conjunto permitido y sanean/recortan longitudes antes de guardar.
- **Control total del usuario (opt-out):** en *Ajustes → Estadísticas anónimas de uso*, el usuario puede desactivar el envío de telemetría en cualquier momento (`SecurePrefsStore.saveAnalyticsEnabled(false)`).
- **Envío no bloqueante (*fire-and-forget*):** si no hay conexión a internet o el endpoint no responde, los eventos se descartan silenciosamente sin afectar la experiencia ni mostrar errores.
- **Reportes de errores:** los automáticos respetan el interruptor de estadísticas. El formulario manual requiere consola, juego y descripción, informa los datos enviados y se envía por decisión expresa aunque las estadísticas estén desactivadas. Cuando un cierre automático no tiene contexto de juego o consola, se registra «No disponible», sin inventar datos.

Estos principios corresponden a la telemetría de uso. El servicio separado de cuentas utiliza un identificador seudónimo persistente para mantener el vencimiento de la prueba gratuita incluso al reinstalar; consulta «Acceso y suscripciones» en el README. El interruptor de telemetría no desactiva ese control de acceso.

---

## 2. Arquitectura (Cloudflare Workers + D1)

```text
Android App (AnalyticsClient.kt / OkHttp HTTPS)
        │  POST /v1/events (JSON saneado, sin PII)
        ▼
Cloudflare Worker (vickymianbox-analytics)
        │  Valida lista blanca + agrega métricas
        ▼
Cloudflare D1 (vickymianbox-analytics)
  ├── events         (registro de eventos anónimos + código de país ISO de Cloudflare)
  ├── bug_reports    (reportes manuales y diagnósticos automáticos)
  ├── game_stats     (totales agregados por consola + juego: descargas, jugadas, segundos, cambios de core)
  └── daily_metrics  (conteos agregados por día, plataforma y evento)
        │
        ▼
Panel web privado (/dashboard?token=...) y API JSON (/v1/stats?days=30&token=...)
```

---

## 3. Eventos registrados

| Evento | Cuándo se envía | Campos principales |
| --- | --- | --- |
| `app_open` | Al iniciar la aplicación | `platform`, `appVersion`, `sessionToken`, `deviceManufacturer`, `deviceModel` (Android) |
| `console_open` | Al abrir el catálogo de una consola | `consoleId` |
| `download_start` | Al iniciar una descarga (HTTP o BitTorrent) | `consoleId`, `gameName`, `detail` (`http`/`torrent`) |
| `download_complete` | Al finalizar una descarga correctamente | `consoleId`, `gameName`, `detail` |
| `download_fail` | Cuando una descarga falla | `consoleId`, `gameName`, `detail` |
| `game_play_start` | Al iniciar un juego en el emulador | `consoleId`, `gameName`, `core` |
| `game_play_end` | Al salir de la partida | `consoleId`, `gameName`, `core`, `durationSec` |
| `core_switch` | Al cambiar de core dentro del emulador | `consoleId`, `gameName`, `core`, `detail` |
| `feature_used` | Al usar funciones clave (p. ej. cambio de velocidad rápida, *save/load state*, importación de BIOS) | `consoleId`, `core`, `detail` |

> **Nota sobre país:** el código de país (2 letras, p. ej. `CL`, `MX`, `ES`) lo aporta el borde de Cloudflare (`request.cf.country`) sin almacenar nunca la dirección IP del cliente.

---

## 4. Endpoints del Worker (`workers/analytics/src/index.js`)

Base pública del servicio: `https://vickymianbox-analytics.vickymianbox.workers.dev`

- `GET /health`: verificación pública de estado (`{"ok":true,"service":"vickymianbox-analytics"}`).
- `POST /v1/events`: ingesta de un evento individual o lote (`{ "events": [...] }`, máximo 20 eventos y 16 KB por petición).
- `POST /v1/bugs`: recibe un reporte con origen, versión, dispositivo, consola, juego y descripción obligatorios; el cuerpo no puede superar 16 KB.
- `GET /v1/stats?days=30&token=<DASHBOARD_TOKEN>`: devuelve estadísticas agregadas en JSON (también acepta cabecera `Authorization: Bearer <DASHBOARD_TOKEN>`).
- `GET /dashboard?days=30&token=<DASHBOARD_TOKEN>`: panel web HTML oscuro con resumen de sesiones, top de juegos descargados y jugados, actividad por consola, tiempos de juego, versiones activas y distribución por país y dispositivo.
- `GET /dashboard/bugs?token=<DASHBOARD_TOKEN>`: página privada con los reportes y sus detalles, paginados de 100 en 100.
- `GET /dashboard/users?token=<DASHBOARD_TOKEN>&ver=todos|vigentes|gratis|vencidos`: pestaña privada de usuarios (ver abajo).

La pestaña **Usuarios** no es analítica anónima: muestra datos personales del servicio de cuentas (correo, fechas de registro y vencimiento, nombre y último uso de cada dispositivo) y las pruebas sin registro (código seudónimo corto, plataforma y fechas), sin la cuenta propietaria. «Gratis» es una cuenta que solo tiene sus 3 días iniciales; «Vigente» es una a la que se añadieron días, porque no se registran pagos. Los datos se consultan al abrir la página y no se copian a la base de analítica. Muestra como máximo 500 cuentas, 2000 dispositivos y 500 pruebas. Quien tenga el enlace con `DASHBOARD_TOKEN` puede verlos: no lo compartas y cámbialo si se expone.

El panel y `/v1/stats` agrupan las aperturas por fabricante y modelo, contando sesiones y aperturas en el período. Los eventos anteriores o de clientes que no informan esos campos aparecen como «No informado»; no se pueden reconstruir retroactivamente.

El panel incluye además en su resumen dos conteos actuales obtenidos del servicio de cuentas mediante un enlace entre Workers protegido con `ACCOUNTS_METRICS_TOKEN`: cuentas vigentes no suspendidas, excluido el propietario, y dispositivos cuya prueba anónima sigue vigente. El resumen solo recibe los números agregados, no identificadores ni datos de cuenta; no dependen del interruptor de telemetría ni del período seleccionado. Pueden solaparse y no representan personas únicas. Si el servicio de cuentas falla, el panel informa un error en lugar de mostrar ceros.

Android informa automáticamente los errores fatales conocidos del reproductor y los cierres inesperados de su proceso cuando la app recibe el resultado. Para excepciones JVM no capturadas de la app principal, guarda una descripción mínima en almacenamiento privado y trata de enviarla al iniciar de nuevo; si falla, la conserva para un próximo inicio. No puede detectar todos los cierres nativos, terminaciones forzadas o fallos de emuladores externos. Los reportes automáticos del reproductor se envían en segundo plano y pueden perderse si el proceso termina o no hay conexión. El texto libre de un reporte manual puede contener datos personales aunque se solicite no incluirlos.

> [!IMPORTANT]
> El secreto `DASHBOARD_TOKEN` **nunca** se guarda en Git ni en el APK. Vive únicamente como secreto encriptado en Cloudflare Workers y en la copia local ignorada por Git `build-data/analytics-dashboard.json`.

---

## 5. Archivos relevantes y mantenimiento

- **Backend (Cloudflare Workers + D1):**
  - `workers/analytics/schema.sql`: definición de tablas e índices D1 (`events`, `game_stats`, `daily_metrics`).
  - `workers/analytics/src/index.js`: Worker con validación, ingesta, consultas agregadas y panel HTML.
  - `workers/analytics/wrangler.jsonc`: configuración del Worker, enlace D1 `DB` y observabilidad habilitada.
  - `workers/accounts/`: control de licencias y fuente separada de los conteos agregados.
- **Cliente Android:**
  - `android/app/src/main/java/com/vickymianbox/rommanager/analytics/AnalyticsClient.kt`: cliente HTTPS `OkHttp`, lista blanca y saneamiento.
  - `android/app/src/main/java/com/vickymianbox/rommanager/analytics/BugReportClient.kt`: envío de reportes y recuperación de excepciones JVM pendientes.
  - `android/app/src/test/java/com/vickymianbox/rommanager/analytics/AnalyticsClientTest.kt`: pruebas unitarias de saneamiento, rechazo de eventos no permitidos y exigencia de HTTPS.
  - `android/app/src/main/java/com/vickymianbox/rommanager/ui/screens/SettingsScreen.kt`: interruptor de privacidad *"Estadísticas anónimas de uso"*.

### Comandos útiles (Wrangler)

```powershell
Set-Location workers\analytics

# Para una base nueva, crear el esquema completo:
npx wrangler d1 execute vickymianbox-analytics --remote --file=schema.sql

# Para la base existente creada antes de agregar dispositivos, aplicar UNA vez:
npx wrangler d1 execute vickymianbox-analytics --remote --file=migrations/0001_add_device.sql

# Para una base existente sin reportes:
npx wrangler d1 execute vickymianbox-analytics --remote --file=migrations/0002_bug_reports.sql

# Rotar el token privado del dashboard
npx wrangler secret put DASHBOARD_TOKEN

# Redesplegar el Worker tras cambios
npx wrangler deploy
```

En una base existente, aplica la migración antes de desplegar el Worker; los clientes anteriores siguen funcionando y los nuevos campos quedan vacíos. No ejecutes la migración sobre una base nueva creada con el `schema.sql` actual. El modelo comenzará a aparecer cuando los dispositivos actualicen la app y envíen una apertura con estadísticas habilitadas.

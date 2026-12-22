# Analítica Anónima y Privacidad — VickymianBox

Documentación técnica en español del sistema de telemetría anónima de uso implementado en **VickymianBox** a partir de la versión **`v0.2.2`**.

---

## 1. Principios de privacidad y compatibilidad con Google Play Protect

El sistema fue diseñado desde cero (sin SDKs externos) para medir qué consolas, juegos y funciones se utilizan más **sin comprometer la privacidad del usuario ni generar alertas de seguridad**:

- **Cero SDKs de terceros:** no incluye Firebase, Google Analytics, Mixpanel ni librerías de rastreo o publicidad.
- **Cero permisos nuevos en Android:** únicamente realiza peticiones `POST` por **HTTPS** usando el cliente `OkHttp` ya existente en la app.
- **Cero datos personales (PII):** nunca lee ni transmite cuentas, correos, nombres de usuario, `ANDROID_ID`, IMEI, Advertising ID, dirección MAC, rutas locales del teléfono ni direcciones IP.
- **Sesión efímera en memoria:** `AnalyticsClient` genera un `sessionToken` aleatorio de 12 caracteres al iniciar el proceso y lo descarta al cerrar la app (no se persiste en disco ni se usa para rastrear usuarios entre días).
- **Lista blanca estricta:** tanto el cliente Android como el Worker de Cloudflare rechazan cualquier evento fuera del conjunto permitido y sanean/recortan longitudes antes de guardar.
- **Control total del usuario (opt-out):** en *Ajustes → Estadísticas anónimas de uso*, el usuario puede desactivar el envío de telemetría en cualquier momento (`SecurePrefsStore.saveAnalyticsEnabled(false)`).
- **Envío no bloqueante (*fire-and-forget*):** si no hay conexión a internet o el endpoint no responde, los eventos se descartan silenciosamente sin afectar la experiencia ni mostrar errores.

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
| `app_open` | Al iniciar la aplicación | `platform`, `appVersion`, `sessionToken` |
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
- `GET /v1/stats?days=30&token=<DASHBOARD_TOKEN>`: devuelve estadísticas agregadas en JSON (también acepta cabecera `Authorization: Bearer <DASHBOARD_TOKEN>`).
- `GET /dashboard?days=30&token=<DASHBOARD_TOKEN>`: panel web HTML oscuro con resumen de sesiones, top de juegos descargados y jugados, actividad por consola, tiempos de juego, versiones activas y distribución por país.

> [!IMPORTANT]
> El secreto `DASHBOARD_TOKEN` **nunca** se guarda en Git ni en el APK. Vive únicamente como secreto encriptado en Cloudflare Workers y en la copia local ignorada por Git `build-data/analytics-dashboard.json`.

---

## 5. Archivos relevantes y mantenimiento

- **Backend (Cloudflare Workers + D1):**
  - `workers/analytics/schema.sql`: definición de tablas e índices D1 (`events`, `game_stats`, `daily_metrics`).
  - `workers/analytics/src/index.js`: Worker con validación, ingesta, consultas agregadas y panel HTML.
  - `workers/analytics/wrangler.jsonc`: configuración del Worker, enlace D1 `DB` y observabilidad habilitada.
- **Cliente Android:**
  - `android/app/src/main/java/com/vickymianbox/rommanager/analytics/AnalyticsClient.kt`: cliente HTTPS `OkHttp`, lista blanca y saneamiento.
  - `android/app/src/test/java/com/vickymianbox/rommanager/analytics/AnalyticsClientTest.kt`: pruebas unitarias de saneamiento, rechazo de eventos no permitidos y exigencia de HTTPS.
  - `android/app/src/main/java/com/vickymianbox/rommanager/ui/screens/SettingsScreen.kt`: interruptor de privacidad *"Estadísticas anónimas de uso"*.

### Comandos útiles (Wrangler)

```powershell
Set-Location workers\analytics

# Aplicar cambios de esquema a D1 remoto
npx wrangler d1 execute vickymianbox-analytics --remote --file=schema.sql

# Rotar el token privado del dashboard
npx wrangler secret put DASHBOARD_TOKEN

# Redesplegar el Worker tras cambios
npx wrangler deploy
```

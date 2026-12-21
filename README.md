# Hondana

Lector Android de **manga** y **novela ligera** para un homelab con **Kavita** y **Suwayomi-server**, sincronizado con **MyAnimeList**. Sustituye a ReadEra + Mihon en una sola app.

## Descargar

- **Versión estable**: el APK está en [Releases](../../releases/latest).
- **Última compilación**: en [Actions](../../actions/workflows/android.yml) → abre la última ejecución → artefacto `hondana-apk`.
- **Resultados de los tests**: en cada ejecución de Actions, la pestaña *Resultados de tests* y el artefacto `informes-tests` (informe HTML por módulo).

Para publicar una versión: `git tag v0.2.0 && git push origin v0.2.0`. El workflow adjunta el APK firmado a la Release y escribe las notas con los cambios desde la versión anterior.

## Estado

| Fase | Contenido | Estado |
|------|-----------|--------|
| 0 | Esqueleto, clientes Kavita/Suwayomi/MAL | ✅ |
| 1 | Room offline-first, ficha de serie, lector de manga completo, progreso al servidor | ✅ |
| 2 | Novela ligera: EPUB de Kavita con Readium | ⏳ |
| 3 | Sincronización automática con MyAnimeList | ⏳ |
| 4 | Descargas offline | ⏳ |
| 5 | Pulido (doble página, recorte, e-ink, TTS…) | ⏳ |

Diseño completo en [docs/ARQUITECTURA.md](docs/ARQUITECTURA.md).

## Compilar

Requisitos: JDK 17+ y Android SDK (o Android Studio).

```bash
./gradlew test assembleDebug
```

### Firma

Las versiones publicadas se firman siempre con la misma clave, para poder actualizar la app sin desinstalarla.

- **Local:** añadir a `local.properties` `signing.storeFile`, `signing.storePassword` y `signing.keyAlias`, y compilar con `./gradlew assembleRelease`.
- **CI:** secretos `HONDANA_KEYSTORE_BASE64` (el `.jks` en base64), `HONDANA_KEYSTORE_PASSWORD` y `HONDANA_KEY_ALIAS`. Sin ellos el APK se firma con una clave temporal y no se publica la Release.

La clave nunca se sube al repositorio. Si se pierde, la app instalada no podrá actualizarse.

Opcional, para MyAnimeList: crear un cliente en <https://myanimelist.net/apiconfig> con redirect `hondana://mal-auth` y añadir `mal.clientId=…` a `local.properties` (o el secreto `MAL_CLIENT_ID` en GitHub para el CI).

## Módulos

```
app             UI Compose, navegación, DI, repositorios, WorkManager
core/model      modelos de dominio
core/network    OkHttp + kotlinx.serialization
core/database   Room
source/api      interfaz MediaSource
source/kavita   cliente REST de Kavita
source/suwayomi cliente GraphQL de Suwayomi
tracker/api     interfaz Tracker
tracker/mal     OAuth2 PKCE + API v2 de MyAnimeList
```

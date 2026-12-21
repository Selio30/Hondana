# Hondana

Lector Android de **manga** y **novela ligera** para un homelab con **Kavita** y **Suwayomi-server**, sincronizado con **MyAnimeList**. Sustituye a ReadEra + Mihon en una sola app.

## Descargar

- **Versión estable**: el APK está en [Releases](../../releases/latest).
- **Última compilación**: en [Actions](../../actions/workflows/android.yml) → abre la última ejecución → artefacto `hondana-apk`.
- **Resultados de los tests**: en cada ejecución de Actions, la pestaña *Resultados de tests* y el artefacto `informes-tests` (informe HTML por módulo).

Para publicar una versión: `git tag v0.4.0 && git push origin v0.4.0`. El workflow adjunta el APK firmado a la Release y escribe las notas con los cambios desde la versión anterior.

## Funciones

- **Biblioteca unificada** de Kavita y Suwayomi: "Seguir leyendo", búsqueda y filtro manga / novela ligera.
- **Lector de manga**: RTL, LTR, vertical y webtoon (recordado por serie), zoom, teclas de volumen y capítulos encadenados. Doble página en horizontal, ajuste a pantalla/ancho/alto, recorte de bordes, escala de grises, invertir colores, atenuar y modo e-ink.
- **Lector de novela ligera** (Readium): temas Claro/Sepia/Oscuro/Negro, tipografía, márgenes, índice, modo scroll, **lectura en voz alta** con resaltado de la frase (también con la pantalla apagada, con controles en la notificación) y **diccionario** al seleccionar una palabra (RAE o Wiktionary).
- **Progreso** enviado al servidor y a **MyAnimeList** (vincular serie, estado, nota y capítulos/volúmenes leídos). Si no hay red, se guarda y se envía después.
- **Descargas offline**: capítulos y volúmenes desde la ficha (uno a uno, no leídos o todos), con progreso y reintentos. Se leen sin conexión. En Ajustes: solo Wi-Fi, borrar automáticamente lo ya leído, espacio usado y borrar todo.
- **Archivos del móvil**: abre EPUB y CBZ desde la biblioteca o con «Abrir con Hondana»; se leen igual que el resto.
- **Widget «Seguir leyendo»** con las tres últimas series, para continuar con un toque.
- **Credenciales cifradas** con Android Keystore (API key de Kavita, contraseña de Suwayomi y sesión de MAL). Compatible con autorrelleno de Bitwarden.

## Estado

| Fase | Contenido | Estado |
|------|-----------|--------|
| 0 | Esqueleto, clientes Kavita/Suwayomi/MAL | ✅ |
| 1 | Room offline-first, ficha de serie, lector de manga completo, progreso al servidor | ✅ |
| 2 | Novela ligera: EPUB de Kavita con Readium | ✅ |
| 3 | Sincronización automática con MyAnimeList | ✅ |
| 4 | Descargas offline y credenciales cifradas | ✅ |
| 5 | Pulido: doble página, recorte, filtros, e-ink, voz alta, diccionario, widget y archivos locales | ✅ |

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
app             UI Compose, navegación, DI, repositorios, descargas y sincronización (WorkManager), cifrado
core/model      modelos de dominio
core/network    OkHttp + kotlinx.serialization
core/database   Room
source/api      interfaz MediaSource
source/kavita   cliente REST de Kavita
source/suwayomi cliente GraphQL de Suwayomi
tracker/api     interfaz Tracker
tracker/mal     OAuth2 PKCE + API v2 de MyAnimeList
```

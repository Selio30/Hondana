# Hondana

Lector Android de **manga** y **novela ligera** para un homelab con **Kavita** y **Suwayomi-server**, sincronizado con **MyAnimeList**. Sustituye a ReadEra + Mihon en una sola app.

## Descargar

- **Versión estable**: el APK está en [Releases](../../releases/latest).
- **Última compilación**: en [Actions](../../actions/workflows/android.yml) → abre la última ejecución → artefacto `hondana-apk`.
- **Resultados de los tests**: en cada ejecución de Actions, la pestaña *Resultados de tests* y el artefacto `informes-tests` (informe HTML por módulo).

Para publicar una versión: `git tag v0.5.0 && git push origin v0.5.0`. El workflow adjunta el APK firmado a la Release y escribe las notas con los cambios desde la versión anterior.

## Funciones

- **Biblioteca unificada** de Kavita, Suwayomi y archivos del móvil: "Seguir leyendo", búsqueda, **estados de lectura** (leyendo, por leer, completada, en pausa, abandonada), **favoritos** y **categorías** propias. Vista en cuadrícula, compacta o lista; distintivos de no leídos, descargados y locales; orden por título, última lectura, no leídos, añadidas o novedades.
- **Novedades e Historial**: Hondana busca capítulos nuevos cada X horas (solo con Wi-Fi y saltando series terminadas, si quieres) y avisa con una notificación. Pestaña con lo nuevo por día y otra con lo último leído de cada serie.
- **Lector de manga**: RTL, LTR, vertical y webtoon (recordado por serie), zoom, teclas de volumen y capítulos encadenados. Doble página en horizontal, ajuste a pantalla/ancho/alto, recorte de bordes, escala de grises, invertir colores, atenuar y modo e-ink. **Zonas de toque** configurables (En L, Kindle, Bordes, Lados, invertidas), **páginas apaisadas** partidas en dos o giradas, **filtro de color** con modos de mezcla, **destello** para pantallas e-ink, aviso de **capítulos que faltan** y de si el siguiente está descargado, y **pulsación larga** sobre una página para guardarla, compartirla, copiarla o usarla como portada. Las tiras largas de webtoon se ven nítidas.
- **Lector de novela ligera** (Readium): temas Claro/Sepia/Oscuro/Negro, tipografía, márgenes, índice, modo scroll, **lectura en voz alta** con resaltado de la frase (también con la pantalla apagada, con controles en la notificación) y **diccionario** al seleccionar una palabra (RAE o Wiktionary). **Marcadores**, **citas** subrayadas en colores con **notas**, **búsqueda** en el libro, **notas al pie** en ventana, **brillo** deslizando por el borde izquierdo (incluso por debajo del mínimo) y cambio rápido día/noche tocando la esquina superior derecha.
- **Citas y marcadores** de todos los libros en una sección, con búsqueda y exportación a Markdown.
- **Estadísticas**: tiempo de lectura, rachas, gráfico de los últimos 14 días y series más leídas.
- **Progreso** enviado al servidor y a **MyAnimeList** (vincular serie, estado, nota y capítulos/volúmenes leídos). Si no hay red, se guarda y se envía después.
- **Descargas offline**: capítulos y volúmenes desde la ficha (uno a uno, no leídos o todos), con progreso y reintentos. Se leen sin conexión. En Ajustes: solo Wi-Fi, borrar automáticamente lo ya leído, espacio usado y borrar todo.
- **Archivos del móvil**: abre EPUB y CBZ desde la biblioteca o con «Abrir con Hondana»; se leen igual que el resto. Una **carpeta vigilada** importa sola lo nuevo; las subcarpetas y el `ComicInfo.xml` de los CBZ agrupan los capítulos en su serie.
- **Copia de seguridad** de biblioteca, progreso, categorías, citas, vínculos con MAL, estadísticas y ajustes (sin claves ni contraseñas).
- **Bloqueo** con huella, cara o PIN del móvil, y contenido oculto en apps recientes.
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
| 6 | Ideas de Mihon y ReadEra: zonas de toque, páginas apaisadas, categorías, novedades, citas, búsqueda, estadísticas, copia, carpeta vigilada y bloqueo | ✅ |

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

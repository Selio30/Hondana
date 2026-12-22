# Hondana

Lector para **Android 16 o posterior** de **manga** y **novela ligera** para un homelab con **Kavita** y **Suwayomi-server**, sincronizado con **MyAnimeList** y **AniList**. Sustituye a ReadEra + Mihon en una sola app.

## Descargar

- **Versión estable**: el APK está en [Releases](../../releases/latest).
- **Última compilación**: en [Actions](../../actions/workflows/android.yml) → abre la última ejecución → artefacto `hondana-apk`.
- **Resultados de los tests**: en cada ejecución de Actions, la pestaña *Resultados de tests* y el artefacto `informes-tests` (informe HTML por módulo).

Para publicar una versión: `git tag v0.8.0 && git push origin v0.8.0`. El workflow adjunta el APK firmado a la Release y escribe las notas con los cambios desde la versión anterior; si existe `.github/release-notes/<tag>.md`, su texto va delante.

## Funciones

- **Apariencia y privacidad**: tema Sistema/Claro/Oscuro, modo **negro puro (AMOLED)**, 6 paletas, acento dinámico extraído de la portada en la ficha, **modo incógnito** (pausa historial, estadísticas y sincronización), arranque directo al último libro y **Ajustes agrupados con iconos y buscador**, que dicen de un vistazo lo que hay puesto.
- **Biblioteca unificada** de Kavita, Suwayomi y archivos del móvil: **«Seguir leyendo» en grande** con la portada del volumen por el que vas, lo que queda y el avance; búsqueda siempre a mano (título, autor, género), **estados de lectura**, **favoritos** y **categorías** en pestañas deslizables con contador. Vista en cuadrícula (columnas configurables), compacta, solo portada o lista enriquecida con progreso y acciones rápidas; avance sobre cada portada y distintivos de no leídos, descargados, locales y **servidor (`K`/`S`/`L`)**; filtros para **ocultar las completadas y las +18** (por su género, la clasificación de Kavita o tu propia marca), por fuente y por estado; exploración por autores, formatos y géneros (los de cada fuente, unificados en español); filtro MAL y orden por título, última lectura, no leídos, añadidas, novedades, nota MAL, total de capítulos o aleatorio; **selección múltiple** por pulsación larga.
- **Buscar y añadir** series sin salir de la app con [manga-add](docs/ARQUITECTURA.md#46-buscador-manga-add), el buscador del homelab: se busca por título, se elige la ficha (con portada, fuente y capítulos) y el servidor la descarga y la completa con las demás fuentes, las de España primero. También añade novelas por título o enlace. Si algo no está en la biblioteca, se ofrece buscarlo. También se puede **compartir un título o un enlace** desde otra app (MyAnimeList, AniList, una web…).
- **Ficha de serie**: la portada viaja desde la biblioteca hasta su cabecera, avance y botón grande para **continuar por donde ibas**, fila de 4 acciones rápidas (favorito, estado/categorías, MAL o TTS directo en novelas, notas/editar metadatos locales), sinopsis desplegable, chips de género clicables, buscador de capítulos, **barra rápida** en listas largas, **filtros y orden por serie** (predeterminables), marcadores de capítulo, **gestos al deslizar** configurables y selección múltiple en lote.
- **Novedades e Historial**: Hondana busca capítulos nuevos cada X horas (solo con Wi-Fi, cargando, solo empezadas, categorías elegidas y saltando series terminadas) con un aviso por serie (portada, marcar como leído, descargar) y auto-descarga opcional; al buscarlos a mano cuenta el resultado. Pestaña con lo nuevo por día, con los capítulos de cada serie juntos, y otra con lo último leído.
- **Lector de manga**: RTL, LTR, vertical y webtoon con **perfiles por serie** (modo, orientación, ajuste, doble página, recorte), **bloqueo de orientación**, *cutout*/notch, fondo Negro/Gris/Blanco/Automático, barra rápida de 4 iconos, deslizador en píldora, indicador de página persistente, **auto-scroll**, margen y **navegador vertical rápido** en webtoon, desplazamiento con zoom (*navigate pan*) y teclas de volumen invertibles. Zonas de toque, páginas apaisadas partidas/giradas, filtro de color, destello e-ink, aviso de capítulos que faltan y pulsación larga sobre una página (guardar, compartir, copiar o usar como portada).
- **Lector de novela ligera** (Readium): **5 fuentes Google Fonts incluidas** (*Merriweather, Noto Serif, Alice, Comfortaa, Roboto*) + importación de `.ttf/.otf` propias, **grosor de fuente**, alineación/guionado, sangría y espaciado de párrafos, **dos columnas en horizontal**, **8 temas** con par rápido día/noche, **pie de página persistente** (progreso, marcas de capítulo, página, %, tiempo restante, reloj y batería), barra de brillo con modo Auto, **panel flotante** con vista previa en vivo, **visor de ilustraciones** con zoom, marcador rápido en esquina, **Traducir** y proveedor configurable de diccionario (*Auto, RAE, Wiktionary, Google, DeepL, Web*), citas con notas, búsqueda, notas al pie, **botón «Volver»** tras seguir un enlace o saltar a otra parte del libro, y **lectura en voz alta** desde lo que se ve en pantalla, con **voz a elegir** (se prueban sobre la propia frase) y **temporizador de apagado**.
- **Citas y marcadores** de todos los libros en una sección, con búsqueda y exportación a Markdown.
- **Estadísticas**: tiempo de lectura, rachas, gráfico de los últimos 14 días y series más leídas.
- **Progreso** enviado al servidor y a **MyAnimeList** y **AniList** (los dos a la vista en la ficha, con estado, nota y avance; el tracker solo avanza). **Vincula toda la biblioteca de una vez**: propone cada serie en los dos servicios y tú eliges cuáles. Si no hay red, se guarda y se envía después.
- **Fin de volumen** en novelas: al pasar de la última página, resumen con el progreso en la serie, tiempo de lectura, citas y marcadores, y acceso directo al siguiente volumen.
- **Descargas offline** que **siguen con la app cerrada**, con aviso de progreso para pausarlas o cancelarlas. La **cola no se pierde** si Android cierra la app o se apaga el móvil, espera si el servidor está caído y dice por qué ha fallado un capítulo. La cola se puede **reordenar** por capítulo o por serie. Otra pestaña enseña **lo que está bajando el servidor**, por dónde va cada serie, y permite reanudarlo. Concurrencia configurable, **descarga anticipada** al leer, auto-descarga de nuevos capítulos, borrado automático conservando los últimos 1–5 leídos y respetando marcadores, límite de espacio y limpieza de caché.
- **Archivos del móvil**: abre **EPUB, CBZ y PDF** (renderizado nativo con `PdfRenderer`) desde la biblioteca o con «Abrir con Hondana», con **re-vinculación** si un archivo desaparece. Una **carpeta vigilada** importa sola lo nuevo; las subcarpetas y el `ComicInfo.xml` de los CBZ agrupan los capítulos en su serie.
- **Copia de seguridad v2** (retrocompatible con v1) de biblioteca, progreso, categorías, citas, notas, marcadores, perfiles, vínculos con MAL, estadísticas y ajustes (sin claves ni contraseñas), más **copias automáticas programadas** con retención de las últimas N copias.
- **Bloqueo** con huella, cara o PIN del móvil, y contenido oculto en apps recientes.
- **Widget «Seguir leyendo»** en cinco tamaños (pequeño, barra pequeña, barra, mediano y grande) que se adapta al estirarlo: de una serie a doce, para continuar con un toque. Y otro de **novedades**, con las series que tienen capítulos nuevos y cuántos son.
- **Se actualiza sola** desde sus Releases de GitHub (con una clave de solo lectura, porque el repositorio es privado) y, si falla, guarda un **informe sin claves** para compartirlo.
- **Credenciales cifradas** con Android Keystore (API key de Kavita, contraseñas de Suwayomi y del buscador, y sesión de MAL). Compatible con autorrelleno de Bitwarden. **HTTP sin cifrar solo en la red local** (LAN y Tailscale); fuera de casa, HTTPS.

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
| 7 | Paridad Mihon/ReadEra: AMOLED, ficha renovada, filtros/swipe/lotes, fuentes/pie/ilustraciones EPUB, PDF nativo, cola de descargas y copias automáticas | ✅ |
| 8 | AniList, fin de volumen en novelas, Baseline Profiles, Kavita como fuente principal, textos en `strings.xml`, tests de Room y Lint en el CI | ✅ |
| 9 | Buscar y añadir series con manga-add, descargas que no se pierden y siguen en segundo plano, descargas del servidor, vincular toda la biblioteca, solo Android 16+ | ✅ |

Diseño completo en [docs/ARQUITECTURA.md](docs/ARQUITECTURA.md).

## Compilar

Requisitos: JDK 21+ y Android SDK (o Android Studio).

```bash
./gradlew test lintDebug assembleDebug
```

La versión `debug` se instala como app aparte («Hondana (pruebas)»), sin tocar la de uso diario ni sus datos.

### Firma

Las versiones publicadas se firman siempre con la misma clave, para poder actualizar la app sin desinstalarla.

- **Local:** añadir a `local.properties` `signing.storeFile`, `signing.storePassword` y `signing.keyAlias`, y compilar con `./gradlew assembleRelease`.
- **CI:** secretos `HONDANA_KEYSTORE_BASE64` (el `.jks` en base64), `HONDANA_KEYSTORE_PASSWORD` y `HONDANA_KEY_ALIAS`. Sin ellos el APK se firma con una clave temporal y no se publica la Release.

La clave nunca se sube al repositorio. Si se pierde, la app instalada no podrá actualizarse.

Opcional, para MyAnimeList: crear un cliente en <https://myanimelist.net/apiconfig> con redirect `hondana://mal-auth` y añadir `mal.clientId=…` a `local.properties` (o el secreto `MAL_CLIENT_ID` en GitHub para el CI).

Opcional, para AniList: crear un cliente en <https://anilist.co/settings/developer> con redirect `hondana://anilist-auth` y añadir `anilist.clientId=…` a `local.properties` (o el secreto `ANILIST_CLIENT_ID`).

### Baseline Profile

Con un móvil o emulador conectado, `./gradlew :app:generateReleaseBaselineProfile` genera el perfil en `app/src/release/generated/baselineProfiles/`; hay que subirlo al repositorio. El generador instala una build de la app con el mismo `applicationId`: mejor en un emulador que en el móvil de uso diario. `./gradlew :baselineprofile:connectedBenchmarkReleaseAndroidTest` mide el arranque con y sin perfil.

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
tracker/anilist API GraphQL de AniList (login implícito)
baselineprofile generador del Baseline Profile y benchmark de arranque
```

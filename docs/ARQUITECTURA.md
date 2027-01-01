# Hondana — Lector de manga y novela ligera para homelab

> Nombre provisional: **Hondana** (本棚, "estantería"). Sustituye a ReadEra (novela ligera) y Mihon (manga) en una sola app Android, conectada a **Kavita**, **Suwayomi-server** y **MyAnimeList**.

---

## 1. Objetivos

| # | Objetivo | Qué mejora frente a ReadEra / Mihon |
|---|----------|-------------------------------------|
| 1 | **Una sola biblioteca** para manga y novela ligera | Hoy tienes dos apps, dos progresos y dos listas de "seguir leyendo". |
| 2 | **El homelab es la fuente de verdad** | Mihon descarga por su cuenta; aquí Suwayomi descarga y Kavita sirve, la app solo consume y cachea. |
| 3 | **Progreso sincronizado en todas partes** | Leer en el móvil actualiza Kavita/Suwayomi **y** MAL sin pasos manuales. |
| 4 | **Offline de verdad** | Descargar volúmenes/capítulos al móvil para leer sin red; el progreso se envía al volver la conexión. |
| 5 | **Lectores de primera** | Lector de imágenes al nivel de Mihon y lector EPUB al nivel de ReadEra, con perfiles por serie. |

## 2. Experiencia de usuario

### 2.1 Navegación

```
┌─────────────┬──────────────┬─────────────┬──────────────┐
│  Inicio     │  Biblioteca  │  Descargas  │  Ajustes     │
└─────────────┴──────────────┴─────────────┴──────────────┘
```

- **Inicio**: "Seguir leyendo" (último capítulo de cada serie, mezclando manga y LN), "Novedades" (capítulos nuevos detectados por Suwayomi/Kavita), "Recién añadidos".
- **Biblioteca**: rejilla/lista unificada con filtros por *fuente* (Kavita, Suwayomi, local), *tipo* (manga, manhwa, LN), *estado de lectura*, *estado MAL* y *categoría/colección*. Búsqueda global en todas las fuentes.
- **Ficha de serie**: portada, sinopsis, metadatos y enlace MAL, lista de volúmenes/capítulos con progreso, botón "Continuar", descarga en lote, estado MAL editable en línea (nota, estado, capítulos).
- **Descargas**: cola, espacio usado, borrado automático de lo ya leído.

### 2.2 Lector de imágenes (manga / manhwa)

- Modos: paginado **RTL** / **LTR**, **vertical continuo** (webtoon) con o sin separación, **doble página** automática en horizontal (con detección de páginas dobles para no partirlas).
- **Autodetección del modo** por serie: tipo de biblioteca de Kavita, etiquetas (`Manhwa`, `Webtoon`) o relación de aspecto de las primeras páginas.
- **Recorte automático de bordes** blancos/negros, escalado (ajustar a ancho/alto/pantalla/original), zoom con doble toque e inteligente.
- **Zonas de toque configurables** (L, Kindle, bordes) + teclas de volumen + gestos.
- **Precarga** de N páginas siguientes y del capítulo siguiente; entre capítulos, en los dos sentidos, una página intermedia que dice de cuál a cuál se pasa.
- Filtros: brillo propio, temperatura, escala de grises, invertir colores; **modo e-ink** (sin animaciones, refresco completo opcional).
- **Perfil por serie**: el modo de lectura, recorte y escalado se recuerdan por serie, con valores por defecto por tipo.

### 2.3 Lector de texto (novela ligera, EPUB)

- Motor: **Readium Kotlin Toolkit** (EPUB 2/3, paginación, CFI, marcadores, búsqueda, TTS).
- Tipografía: fuente (incluidas fuentes propias), tamaño, interlineado, márgenes, justificado, guionado.
- Temas: claro, sepia, oscuro, AMOLED y personalizado; modo paginado o scroll.
- **Ilustraciones** a pantalla completa con zoom (muy habitual en LN).
- Selección de texto → **diccionario / traducción**, marcadores, subrayados y notas exportables.
- **TTS** con una voz natural hecha en el móvil o con el motor del sistema, la voz que se elija y avance automático (§12, «Voces naturales»).
- **Volver tras un salto** (`JumpHistory`): al seguir un enlace del libro, abrir un resultado de búsqueda, un marcador o una cita, usar el índice o mover la barra, aparece «Volver a la página N». Se va al usarlo, con la ✕ o al leer más de 5 páginas en el destino; tras un enlace también vale «Atrás». Mientras se mira una nota o una cita no se mueve el punto de lectura ni se envía progreso, y caer en el 99 % por un salto no da el volumen por leído: las notas suelen estar al final y los trackers no retroceden.
- Barra de progreso por capítulo y por volumen, tiempo estimado de lectura restante.

### 2.4 Detalles que marcan diferencia

- Al terminar un capítulo: pantalla "siguiente" que indica si está descargado, si hay nuevos en el servidor y qué se ha enviado a MAL.
- Al terminar un volumen de LN: proponer el siguiente volumen (Kavita lo agrupa por serie).
- Material You con colores dinámicos extraídos de la portada en la ficha de serie.
- Widgets de "Seguir leyendo" en la pantalla de inicio (fase posterior).

## 3. Arquitectura

### 3.1 Principios

1. **Offline-first**: la UI solo observa **Room**. Los repositorios refrescan desde la red y escriben en Room.
2. **Fuentes y trackers son plugins internos** detrás de interfaces comunes (`MediaSource`, `Tracker`). Añadir Komga u otro tracker no toca la UI (AniList entró así en la fase 8).
3. **Módulos Kotlin/JVM puros** para red y lógica (testeables sin emulador y portables a KMP si algún día se quiere escritorio/iOS).
4. **MVVM + flujo unidireccional**: `Screen (Compose) ← StateFlow ← ViewModel ← Repository ← (Room, MediaSource, Tracker)`.

### 3.2 Módulos

```
:app                    Android · UI Compose, navegación, DI (Koin), ViewModels, WorkManager
:core:model             JVM · modelos de dominio (Series, Chapter, Page, ReadingProgress…)
:core:network           JVM · OkHttp, kotlinx.serialization, utilidades comunes
:core:database          Android · Room (servidores, series, capítulos, progreso, enlaces MAL, cola de sync)
:source:api             JVM · interfaz MediaSource + capacidades
:source:kavita          JVM · cliente REST de Kavita
:source:suwayomi        JVM · cliente GraphQL de Suwayomi-server
:tracker:api            JVM · interfaz Tracker
:tracker:mal            JVM · OAuth2 PKCE + API v2 de MyAnimeList
:tracker:anilist        JVM · API GraphQL de AniList
:tracker:mangaupdates   JVM · API de MangaUpdates
:baselineprofile        Android test · generador del Baseline Profile y benchmark de arranque
```

Fases posteriores: `:source:local` (EPUB/CBZ/PDF del dispositivo), `:reader:image`, `:reader:text` (Readium) como módulos propios cuando crezcan.

### 3.3 Stack

| Área | Elección |
|------|----------|
| Lenguaje / UI | Kotlin 2.4 · Jetpack Compose · Material 3 (AGP 9.5, compileSdk 37.1) |
| DI | Koin |
| Red | OkHttp + Retrofit (REST) · GraphQL "a mano" sobre OkHttp (sin generar esquema) |
| Serialización | kotlinx.serialization |
| Imágenes | Coil 3 con el mismo OkHttp (cabeceras de autenticación por fuente) |
| Persistencia | Room · DataStore · credenciales cifradas con Android Keystore |
| Trabajo en segundo plano | JobScheduler (descargas) · WorkManager (cola de sincronización, comprobación de novedades) |
| EPUB | Readium Kotlin Toolkit 3.4 (fase 2) |

### 3.4 Modelo de datos (Room)

```
server(id, type[KAVITA|SUWAYOMI], name, urls[], auth…)
series(id, serverId, remoteId, title, kind[MANGA|LIGHT_NOVEL], coverUrl, readingMode, …)
chapter(id, seriesId, remoteId, volume, number, title, pageCount, isRead, lastPageRead, downloaded, …)
sync_queue(id, chapterId, target[server|mal|anilist|mangaupdates], page, completed, createdAt, attempts)
registry_queue(seriesId, changedAt)
track_link(seriesId, tracker, remoteId, status, score, chaptersRead, volumesRead, lastSynced)
category(id, name, position) · series_category(seriesId, categoryId)
annotation(id, chapterId, kind[bookmark|highlight], locator JSON, text, note, color, createdAt)
reading_log(day, seriesId, durationMs, pages)
```

Desde la versión 3 de la base de datos (migración automática 2→3), `series` guarda además la portada elegida por el usuario (`customCover`), el estado de lectura, favorito y la fecha en que se añadió; `chapter` guarda cuándo apareció en una comprobación de novedades (`fetchedAtEpochMs`).

Desde la versión 5 (4→5, también automática), `series.volumeCover` guarda la portada del tomo por el que se va. La calcula `VolumeCovers` al refrescar, al empezar o acabar un capítulo y al marcarlos. Si lo que toca es un tomo entero (EPUB, o un CBZ sin capítulos sueltos), la da el servidor o, en un libro importado, el propio archivo; por capítulos sueltos, ver la versión 9. Sin empezar sale la del primer tomo: la que da el servidor para la serie es a menudo la del último. Un extra en imágenes no lleva portada, así que se queda la última que se supiera. Los extras marcados de paso con otros capítulos no adelantan el tomo (`withoutStrayExtras`). Orden de prioridad: `customCover`, `volumeCover`, `coverUrl`.

`volumeCover` no cambia hasta tener la imagen en el móvil (`CoverLoader`). Al empezar un tomo se traen ya las de los tres siguientes: así cambia también leyendo sin red, y nunca queda un hueco.

Desde la versión 7 (6→7, también automática), `series.adult` guarda si el usuario ha dicho que una serie es solo para adultos o que no lo es; sin decir nada (`null`) lo deciden sus géneros (`Genres.isAdult`). Kavita no da un género sino una clasificación por edad: a partir de «Adults Only» (13) se añade el género `+18`.

Desde la versión 8 (7→8, también automática), `series.revision` guarda cómo estaba la serie en el servidor cuando se trajeron sus capítulos (§10, «Novedades»). `series.score`, `startedOn` y `finishedOn` son del seguimiento propio (§4.3d), y `registry_queue`, lo pendiente de enviar al registro (§4.7).

Desde la versión 9 (8→9, también automática), `series_volumes` guarda los tomos de las series que se leen por capítulos sueltos: la portada de cada uno y de qué tomo es cada capítulo. Lo pide `VolumeCatalog` a MangaDex, sin cuenta y una vez al día; la obra se busca por el título, pero solo vale si tiene la misma ficha de AniList o MyAnimeList. La edición a color lleva la misma y otros tomos: solo se coge si es la que se tiene. Si es la única que la lleva (Demon Slayer), ella misma dice cuál es la normal. Se piden también los capítulos retirados (`includeUnavailable=1`): de las obras con licencia no queda casi ninguno disponible, pero conservan su tomo (Jujutsu Kaisen pasa de 26 capítulos con tomo a 284, y One Piece, de 654 a 1191). De qué tomo es cada capítulo lo dicen tres, y los junta `LooseVolumes`: Kavita, si el archivo lo lleva puesto (`ComicInfo.xml` o su nombre); el nombre del capítulo («Vol.12 Ch.101»), que Kavita no siempre mira, y MangaDex. Mandan los dos primeros; si solo lo llevan unos pocos, valen los que cuadren con lo calculado, porque a veces toma por tomo la temporada («S3»). Los que no dice ninguno se calculan (`WorkVolumes.tomeOf`): los tomos de alrededor se llenan hasta tener los capítulos que suelen llevar los de esa zona, y los de en medio se reparten el resto. Quitando tramos a ocho obras reales acertó entre el 92 y el 100 %, y los demás se van un tomo. Los que siguen al último tomo que ha salido no están en ninguno. Si serían más de cinco tomos, la obra lleva dos numeraciones (en One Punch-Man, la de los tomos y la de la web): lo que se sabe vale hasta donde se separan (`withoutOtherNumbering`), y el resto se reparte hasta el último capítulo de la numeración que haya en casa. Cuál es lo dicen los idiomas: cada uno sigue la suya, así que se mira hasta dónde llega cada uno de los que siguen al día (`ends`; los demás se quedaron a medias) y vale el que acaba más cerca de lo último que hay en la biblioteca. En One Punch-Man, unos van por el 246 y otros por el 318, y es el mismo capítulo. Si MangaDex no conoce la obra, basta con que lo lleven en el nombre algunos capítulos, como el primero y el último de cada tomo. `track_link.adopted` dice si el seguimiento propio ya ha cogido lo que decía ese servicio (§4.3d).

Desde la versión 10 (9→10, también automática), `chapter.onServer` separa lo que el servidor ya no tiene y sigue en el móvil, y `chapter.fileSinceEpochMs` guarda desde cuándo tiene el servidor el archivo de cada capítulo (§5).

Desde la versión 11 (10→11, también automática), `series.identity` distingue a cada serie de otra que haya tenido su número: en Kavita, cuándo la encontró; en Suwayomi, de qué fuente es y cuál es allí. Un servidor instalado de cero lo vuelve a numerar todo, y cambiar a otro es lo mismo: cada número es ahora de otra serie. Cuando alguna no coincide, `SeriesDao.syncSource` reconoce las series por el título y deja sin número (`~` y algo que no se repite) las que no aparecen y todos los capítulos. Los de cada serie se emparejan por el tomo y el número al volver a pedirlos, y entonces se le dice al servidor lo que se hubiera leído. Mientras tanto no se envía ni se descarga nada suyo (`SourceManager.awaitSame`): acabaría en otra serie. Una copia de seguridad se recupera con las mismas reglas.

**La ficha agrupa los capítulos por tomos** (`ChapterGroups.kt`) con esos mismos datos, si hay al menos dos y se ordenan por número. Los calculados, solo si llevan de media tres capítulos o más: con menos no aportan nada. La cabecera cuenta el tomo entero aunque haya un filtro puesto, y dice «aprox.» si alguno de sus capítulos se ha calculado. Al entrar solo sale abierto el tomo por el que se va, y no cambia mientras se está en la ficha: marcar su último capítulo no lo cierra de golpe. Los tomos enteros y los extras van sueltos, en su sitio, y lo que se busca, seguido.

**Las portadas se quedan en el móvil** (`ImageCache`), en su propio sitio (`files/portadas`, hasta 1 GB): la primera vez que se ven, y las de los tomos que vienen, por adelantado. Las páginas que se leen sin descargar van en otro (250 MB, en la caché de Android). Antes compartían ese, y unos cuantos capítulos las echaban. «Limpiar caché» solo borra las páginas y los libros.

**Las portadas se mantienen al día** (`CoverUpdates`). Coil guarda las imágenes y no las vuelve a pedir, y en Kavita la dirección es la misma aunque cambie la imagen. Al refrescar la biblioteca o una ficha se pregunta si ha cambiado (`If-Modified-Since`); si es así, se trae la nueva y su fecha se pone detrás de la dirección (`…?seriesId=10#1798410264`), que pasa a ser otra. Lo que va detrás de «#» no se envía al servidor. Suwayomi dice él mismo cuándo cambió (`thumbnailUrlLastFetched`).

El orden de lectura no lo da el SQL sino `ReadingOrder`: los especiales de Kavita van al final, los capítulos sin tomo detrás de los que lo tienen y, si la numeración es corrida, manda el número.

La versión 6 (5→6, automática) añade `download_queue(position, chapterId, error)`, la cola de descargas (§5).

### 3.5 Sincronización de progreso

```
Lector ──(página cambiada, con debounce)──► Room.chapter.lastPageRead
                                             │
                                             ├─► sync_queue (server)        ─► Kavita/Suwayomi
                                             └─► al terminar capítulo/volumen, si la serie está vinculada:
                                                 sync_queue (mal / anilist) ─► MyAnimeList / AniList
```

- **La cola** la envía `ProgressSync` desde un `SyncWorker` (WorkManager, con red, reintentos exponenciales). Cada aviso nuevo sustituye al que estuviera esperando: la cola está en la base de datos, y lo nuevo no puede quedarse horas detrás de un envío que falló. Se retoma también al abrir la app y al volver a entrar en un servidor o servicio.
- **Nada se pierde ni estorba**: con el servidor apagado se deja para luego sin probar capítulo a capítulo; lo de un servidor quitado de Ajustes o un servicio sin sesión espera a que vuelva; lo que el servidor rechaza no impide enviar lo demás, y solo se tira si lleva días así. Lo de un capítulo que el servidor ya no tiene se tira sin preguntar.
- **Abrir no es leer**: hasta que no se pasa de página no se guarda ni se envía nada. Antes de abrir se trae lo que se haya leído en la web del servidor (`SeriesRepository.catchUp`, como mucho segundo y medio), y si no contesta, abrir tampoco puede hacerlo retroceder.
- **Conflictos**: gana el **más avanzado**, salvo que haya un cambio local pendiente o hecho mientras el servidor contestaba (marcar como no leído, por ejemplo): entonces manda el local. Y si el archivo del servidor es otro que el que se leyó y allí consta sin leer, manda el servidor (§5).
- **Los servicios solo avanzan**: nunca se reduce lo leído, salvo al corregirlo a mano. La fecha de inicio solo se pone al empezar de verdad, no al vincular algo ya leído; la nota de AniList no se redondea; una relectura no se toca.

## 4. Integraciones

### 4.1 Kavita (novela ligera y manga ya organizado)

- **Autenticación**: clave *OPDS* del usuario (Ajustes de usuario → *Auth Keys / OPDS* en Kavita; antes, la *API key* de *3rd Party Clients*) → `POST /api/Plugin/authenticate?apiKey=…&pluginName=Hondana` devuelve un JWT. Un interceptor de OkHttp lo añade como `Authorization: Bearer` y lo renueva ante un `401`.
- **Endpoints principales**:
  - `GET  /api/Library/libraries` — bibliotecas (tipo: Manga, Comic, Book, LightNovel…).
  - `POST /api/Series/v2?PageNumber=&PageSize=` — series filtradas y paginadas.
  - `GET  /api/Series/{id}` · `GET /api/Series/metadata?seriesId=` — ficha.
  - `GET  /api/Series/volumes?seriesId=` — volúmenes con sus capítulos.
  - `GET  /api/Reader/image?chapterId=&page=&apiKey=` — página de imagen.
  - `GET  /api/Download/chapter?chapterId=` — archivo completo (EPUB/CBZ) para leer offline.
  - `GET  /api/Reader/get-progress?chapterId=` · `POST /api/Reader/progress` — progreso.
  - `GET  /api/Image/series-cover?seriesId=&apiKey=` — portada.
- **Novela ligera**: en vez de usar las páginas HTML que genera Kavita (`/api/Book/{id}/book-page`), se **descarga el EPUB** y se renderiza con Readium: mejor tipografía, paginación y funcionamiento offline. El progreso se traduce a página de Kavita (`pageNum`) para que también se vea en la web.
- **Argumento** (`String.synopsis`, también con Suwayomi): algunas webs le ponen delante la nota y cuántos siguen la serie, y detrás sus otros títulos y enlaces. Se quita al traerlo, que si no en la ficha no se veía de qué va.
- **MAL**: Kavita guarda enlaces externos en los metadatos de la serie (`webLinks`); si contienen `myanimelist.net/manga/{id}`, el enlace con MAL se crea solo.

### 4.2 Suwayomi-server (manga desde extensiones)

- **API**: GraphQL en `/api/graphql`. Imágenes de página por REST: `/api/v1/manga/{mangaId}/chapter/{index}/page/{n}`.
- **Autenticación**: Basic Auth (`server.basicAuthEnabled`) o sin autenticación en LAN; el cliente soporta ambas.
- **Operaciones**:
  - `categories`, `mangas(condition: {inLibrary: true})` — biblioteca y categorías.
  - `manga(id) { chapters { nodes { … } } }` — capítulos.
  - `fetchChapterPages(input: {chapterId})` — lista de URLs de páginas.
  - `updateChapter(input: {id, patch: {isRead, lastPageRead}})` — progreso.
  - `enqueueChapterDownloads` / `fetchChapters` — pedir al servidor que descargue o busque nuevos capítulos.
  - `downloadStatus` y `startDownloader` — lo que está bajando el servidor y reanudarlo si se ha parado (§5).
- **MAL**: Suwayomi tiene sus propios trackers; si ya están configurados se reutiliza el `remoteId` de MAL (`manga.trackRecords`); si no, búsqueda manual en la app.

### 4.3 MyAnimeList

- **Registro**: crear un cliente en <https://myanimelist.net/apiconfig> (tipo *Android*), con *redirect URI* `hondana://mal-auth`. El `client_id` va en `local.properties` (`mal.clientId=…`), nunca en el repositorio.
- **OAuth2 + PKCE**: MAL solo admite `code_challenge_method=plain`. Flujo: Custom Tab → `https://myanimelist.net/v1/oauth2/authorize` → redirección a `hondana://mal-auth?code=…` → `POST /v1/oauth2/token` → access token (≈31 días) + refresh token.
- **API v2** (`https://api.myanimelist.net/v2`):
  - `GET /manga?q=` — búsqueda (las novelas ligeras están en la base de *manga* con `media_type=light_novel`).
  - `GET /manga/{id}?fields=my_list_status,num_chapters,num_volumes`.
  - `PATCH /manga/{id}/my_list_status` — `status`, `num_chapters_read`, `num_volumes_read`, `score`, `start_date`, `finish_date`.
  - `GET /users/@me/mangalist` — importar la lista para emparejar series.
- **Emparejamiento**: (1) enlace en metadatos de Kavita, (2) track record de Suwayomi, (3) búsqueda por título y confirmación del usuario. Se guarda en `track_link`.
- **LN por volúmenes**: en novela ligera se sincroniza `num_volumes_read` (y capítulos si MAL los tiene).

### 4.3b AniList

- **Registro**: cliente en <https://anilist.co/settings/developer> con *redirect URI* `hondana://anilist-auth`; `anilist.clientId=…` en `local.properties`.
- **Login con concesión implícita**: Custom Tab → `https://anilist.co/api/v2/oauth/authorize?response_type=token` → `hondana://anilist-auth#access_token=…`. El token dura un año y no se renueva; se guarda cifrado y solo se acepta si el login se inició desde la app. Una sesión caducada llega como 400 «Invalid token» (o 401) y se cierra.
- **API GraphQL** (`https://graphql.anilist.co`): `Page.media(search, type: MANGA)` (búsqueda, sin sesión), `Media.mediaListEntry` y `SaveMediaListEntry`. Las novelas ligeras son `MANGA` con formato `NOVEL`.
- **Nota**: se lee y escribe en escala 0–100 (`score(format: POINT_100)` y `scoreRaw`) para no depender del formato que el usuario tenga en AniList; en Hondana es 0–10.
- **Varios trackers**: `TrackRepository` recibe la lista de trackers; `track_link` ya tenía la columna `tracker`, así que no hay migración. La cola envía el progreso a todos los que tengan sesión y la ficha muestra un selector cuando hay más de uno. Kavita puede traer el enlace `anilist.co/manga/{id}` como sugerencia.
- **Vincular la biblioteca** (Ajustes → Servidores y seguimiento): `LibraryLinker` propone de una vez todas las series sin vincular y solo toca las listas con lo que se marque. AniList hace de catálogo para los dos trackers (`AniListCatalog`, sin sesión), porque cada obra trae también su `idMal`: con un enlace del servidor, o estando ya vinculada en uno, sale el id del otro. Esas van marcadas; las demás se buscan por título (también en otros idiomas y sinónimos, y sin mezclar un manga con su novela) y se confirman a mano, con las dos portadas a la vista. Las series que nunca se han abierto se cargan antes, para enviar también lo que ya se había leído.
- **Límite de peticiones**: AniList admite unas decenas por minuto. Los títulos se buscan de diez en diez en una sola petición y, si contesta 429, se espera lo que pida (`Retry-After`) y se sigue.

### 4.3c MangaUpdates

- Conoce obras que no están en los otros dos, también dōjinshi. API REST (`https://api.mangaupdates.com/v1`), descrita en su `openapi.yaml`.
- **Sesión**: no tiene OAuth. `PUT /account/login` con usuario y contraseña da un token, que se guarda cifrado; la contraseña no se guarda. Si caduca (401) se cierra y hay que volver a entrar.
- **El estado es la lista** en la que está la serie (0 leyendo, 1 pendiente, 2 completada, 3 abandonada, 4 en pausa). Las listas propias del usuario se respetan al leer.
- **No dice de cuántos capítulos es una obra**: `latest_chapter` son los traducidos (145 en Haikyu!!, que tiene 402). Los tomos sí, si ha terminado. Por eso la da por completada quien lo sabe: la app, si la obra ha terminado y está leída entera (`advancedBy(ended = …)`). Si después se lee otro capítulo, es que no lo estaba, y vuelve a la lista de leyendo.
- **Cuenta un tomo de más**: al cambiar algo de una serie que va por 0 tomos pone 1, aunque solo se le envíe el capítulo, y su web hace lo mismo (visto con una cuenta real). No se puede evitar. Por eso una obra se completa por los tomos leídos aquí, no por los que diga el servicio: si no, las de un solo tomo se completaban al leer un par de capítulos.
- Entre dos cambios quiere cinco segundos (HTTP 412): se espera y se repite. Su norma pide identificarse en `User-Agent`.
- **Enlaces**: `mangaupdates.com/series/ul2du3n/…` lleva el id en base 36. Al vincular la biblioteca solo se usa si Kavita lo trae, y se comprueba que una novela no apunte a su manga, que allí es otra obra.

### 4.3d Seguimiento propio

- `OwnTracking`: estado, nota y fechas de cada serie, sin ninguna cuenta. El estado es el de siempre (`series.readingStatus`), para no tener dos que se contradigan. En la ficha es la fila «Hondana», y está siempre.
- **El avance es lo marcado en la app**: no hay otro número guardado. Un extra marcado de paso con los demás, como el 113.5 yendo por el 51, no cuenta (`withoutStrayExtras`): el 113 está sin leer o, si aún no ha llegado, queda muy lejos de lo leído. La portada sigue la misma regla. Se corrige como en los servicios (`SeriesRepository.setProgress` marca o desmarca hasta ahí, y eso va al servidor). Lo que está a medias más adelante también se quita, salvo el capítulo que viene justo después: «Continuar» ya va a él, y perdería la página (`TrackProgress.changes`). «Por leer» lo deja a 0 y quita las fechas, avisando antes de cuántos capítulos se desmarcan. Los servicios vinculados no bajan solos.
- **Coge lo que digan los servicios vinculados** (`TrackAdoption`): por dónde se va, estado, nota y fechas. La primera vez, todo; después, solo lo que haya cambiado allí, para no deshacer lo que se corrija en la fila de Hondana. Lo leído solo avanza, y si aquí se va por delante manda lo de aquí. Se mira al vincular, al abrir la ficha y, para las que ya estaban vinculadas, una vez al abrir la app.
- **Avanza solo al leer**, con la misma regla que los servicios: nunca deshace lo elegido a mano. Se completa si la obra ha terminado y no falta nada por leer; estar al día de una que sigue saliendo no cuenta, ni de una a la que le faltan capítulos en la biblioteca. Que ha terminado lo dice Kavita o un servicio que sepa de cuántos capítulos es: Kavita da por abiertas las que no conoce. Si el servicio cuenta unos pocos más, son los extras (207 en Demon Slayer, que acaba en el 205): no hacen falta, y allí se apuntan todos para que también la dé por completada. Si se sabe después que ha terminado, se completa al actualizarse la ficha.
- **Vuelve a «Leyendo» si llegan más** (`OwnTracking.arrived`, al traer los capítulos o importar un archivo): una obra acabada se puede estar bajando poco a poco. Solo si se había leído entera; si se dio por completada sin leerlo todo, o ya se terminó en un servicio, se queda.
- **Fechas**: solo se ponen si de verdad se empieza o se termina ahora. Lo que ya iba empezado, o lo que se marca de golpe, se queda sin fecha, y se puede poner a mano.
- En incógnito no se apunta nada.

### 4.4 Conectividad con el homelab

- Cada servidor admite **varias URLs** (p. ej. `http://192.168.1.10:5000` en LAN y `https://kavita.tudominio` o la IP de Tailscale fuera). Se prueba en orden y se recuerda la última que funcionó.
- HTTP sin cifrar solo hacia la red local: loopback, rangos privados, enlace local, IPv6 ULA y Tailscale (`100.64.0.0/10`). Como `network_security_config` no admite rangos de IP, lo impone `CleartextLocalOnlyInterceptor` en el cliente OkHttp común (`core/network`), con la IP a la que se conecta de verdad y antes de enviar cabeceras; fuera de casa, HTTPS o VPN.

### 4.5 Despliegue de referencia

- Kavita y Suwayomi en Docker, publicados por HTTPS a través de Nginx Proxy Manager con un certificado comodín.
- URLs públicas por HTTPS (funcionan dentro y fuera de casa si el DNS de la LAN apunta al proxy), una para Kavita y otra para Suwayomi.
- Suwayomi con autenticación `SIMPLE_LOGIN`: la app usa la mutación GraphQL `login` (JWT con `accessToken` + `refreshToken`), compatible también con `UI_LOGIN`.
- Los detalles de cada instalación (IPs, puertos, usuarios) se pueden apuntar en `docs/HOMELAB.local.md`: Git ignora los `*.local.md`.

### 4.6 Buscador (manga-add)

Opcional: sin configurarlo, la app funciona igual y las series se añaden desde Kavita o Suwayomi. Está en [hondana-servidor](https://github.com/Selio30/hondana-servidor); aquí se cuenta lo que Hondana espera de él.

`manga-add` es un servicio propio del homelab al que se le dice qué obra se quiere. Él la busca en las fuentes en español de Suwayomi por todos sus títulos, se queda con las que la tienen mejor (España primero, que numeren igual y que se dejen descargar), evita duplicados y encola los capítulos. `MangaFinder` es su cliente: Hondana no repite nada de eso.

- **Sesión**: `POST /login` con usuario y contraseña → cookie de 30 días. Si caduca se entra otra vez; si la contraseña falla no se insiste, porque el servicio bloquea la dirección tras varios intentos.
- **Buscar**: `POST /buscar` pregunta a los catálogos (AniList, MangaUpdates) qué obras se llaman así, que es cosa de segundos, y `GET /candidatos` las enseña. Cada una lleva su ficha en JSON en `data-obra` (`FinderWork`), y la página, `data-busqueda="obras"`. **Añadir**: `POST /anadir_obra` con su id; `GET /trabajo` cuenta el progreso.
- **Lo que no está en los catálogos** se busca en las fuentes: `POST /anadir` (`modo=elegir`, 20–70 s) y `POST /elegir` con la ficha de una de ellas, o `/anadir` (`modo=auto`) para que elija el servidor. Un servidor que aún no tenga `/buscar` lleva a `/trabajo`, y entonces se hace así desde el principio. Las novelas, con `/novela_anadir`.
- El servicio contesta con páginas web: `FinderPages` las lee con jsoup. Si se cambia su diseño hay que revisarlo ahí; los tests llevan una copia de cada página.
- Solo se enseña lo pedido desde la app: el servicio guarda también la última búsqueda hecha desde su web.

### 4.7 Registro de lectura

También opcional: un servicio propio, `hondana-registro`, que guarda lo que se lee en Hondana, con su historial, también de lo que no está en ningún servicio. Es independiente de la app y está en [hondana-servidor](https://github.com/Selio30/hondana-servidor).

- **La app envía cómo está cada serie que cambia** (`Registry`, `POST /api/series`), no lo que ha cambiado: si algo se pierde, lo siguiente lo arregla. El servicio compara y apunta los avances. También si lo que cambia es el servidor: capítulos que se quitan, o que son otros y vuelven a estar sin leer. Lo pendiente espera en `registry_queue` y sale por la misma cola que el resto (§3.5).
- **Peticiones**: `GET /api/ping` para comprobar la dirección y la clave, y `POST /api/series`, las dos con `Authorization: Bearer <clave>`. La respuesta tiene que contener `hondana-registro`; si no, la app entiende que en esa dirección hay otra cosa.
- **Al conectarlo** se envía todo lo leído hasta entonces.
- **Lo que se envía** está en [`registro-ejemplo.json`](../app/src/test/resources/registro-ejemplo.json), copia del `ejemplo.json` del servicio, y `RegistryTest` lo comprueba: si cambia el formato, hay que cambiarlo en los dos.

## 5. Descargas offline

- **Cola en la base de datos** (`download_queue`, §3.4): lo pendiente, su orden y por qué falló cada cosa. La pausa se guarda en los ajustes. Nada de esto depende de que la app siga viva.
- **`DownloadRunner`** vacía la cola, de 1 a 4 capítulos a la vez según Ajustes, y recoge lo que se añada mientras tanto. Tres intentos por capítulo; si no hay manera, pregunta al servidor (`ping`): si está caído, sus capítulos se quedan pendientes y se reintenta más tarde; si responde, el fallo es de ese capítulo y se sigue con los demás.
- **`DownloadJobs`** decide con qué se ejecuta. Con la app a la vista, una *transferencia iniciada por el usuario* (`DownloadJobService`, JobScheduler): sigue con la app cerrada, lleva su propio aviso y no tiene las cuotas de los trabajos normales, que desde Android 16 cortan también a WorkManager con servicio en primer plano. Android no deja empezarla en segundo plano, así que para los capítulos nuevos que se encuentran solos queda un trabajo de WorkManager (`DownloadWorker`), que la transferencia releva al abrir la app.
- **`DownloadNotices`**: progreso con «Pausar» y «Cancelar todo», pausa y fallos. El permiso se pide con la primera descarga.
- **Descargas del servidor**: si hay un Suwayomi configurado, la pantalla tiene otra pestaña con lo que él está bajando a su biblioteca (`ServerDownloadsSource`): por dónde va cada serie, cuánto falta, lo que ha fallado y un botón para reanudar si se ha parado. Se pregunta cada 4 s y solo mientras se mira. `startDownloader` puede tardar medio minuto en contestar aunque ya haya arrancado, así que no se espera su respuesta: lo confirma la siguiente consulta.
- Red: solo Wi-Fi (por defecto) o cualquiera; además exige espacio libre. Cambiarlo se aplica a lo que ya está en cola.
- Manga: el capítulo se pide **entero, en un solo archivo** (`Download/chapter`, el CBZ tal como está en el servidor) y se saca en el móvil: página a página eran unas 22 peticiones por capítulo. Si la descarga se corta se pide solo lo que falta (`Range`), y desde el principio si en el servidor el archivo ya es otro (`If-Range`, con la fecha que se guarda en la del archivo a medias).
- **Página a página** (`Reader/image`) cuando no se puede de otra forma: Suwayomi, un usuario de Kavita sin permiso para descargar, un CBR, o un archivo que no trae justo las páginas que dice Kavita o las reparte en carpetas, donde el orden podría ser otro. Lo que ya se hubiera empezado así se termina así.
- En los dos casos las páginas quedan como **imágenes sueltas** (`0001.webp`, `0002.jpg`…) en la carpeta del capítulo. Se preparan en `{capítulo}.part` y se renombra al terminar: cada página se escribe aparte y se renombra, para no dar por buena una cortada, y nunca queda un capítulo a medias marcado como descargado. Se prefirió a guardar el CBZ porque el lector las abre directamente sin descomprimir.
- LN: el **EPUB** original de Kavita.
- **Carpeta «Hondana»** (`HondanaFolder`): `/sdcard/Hondana/Descargas/{servidor}/{serie}/{capítulo}`, con los nombres que se ven en la app (`fileName` los deja válidos también en Windows; los repetidos llevan detrás su id). Se conserva al desinstalar. Necesita `MANAGE_EXTERNAL_STORAGE`: el selector de carpetas de Android (SAF) no lo exige, pero es muy lento con decenas de miles de páginas, y la app no se publica en Google Play. Sin el permiso se usa `Android/data/{paquete}/files/downloads`. La app de pruebas tiene su propia carpeta, «Hondana (pruebas)».
- **Paso a la carpeta** (`DownloadMover`): lo descargado antes de tenerla se copia capítulo a capítulo con WorkManager, se compara y entonces se cambia `downloadedPath`, solo si nadie lo ha cambiado mientras. Lo antiguo se borra la siguiente vez que se abre la app, tras compararlo otra vez: un lector abierto no pierde sus páginas y, si algo se corta, se sigue leyendo de donde estaba.
- **Tras reinstalar** (`ChapterDownloader.relink`): al abrir la app y al restaurar una copia se apunta como descargado lo que ya está en la carpeta.
- El lector usa la copia local si existe (`downloadedPath`), con o sin red; el progreso hecho offline va a `sync_queue` como siempre.
- Ficha: icono por capítulo (descargar / progreso, toca para cancelar / descargado, toca para borrar / error, toca para reintentar) y menú "Descargar no leídos", "Descargar todo", "Borrar descargas de esta serie". Ajustes: solo Wi-Fi, espacio usado y "Borrar todo".
- Opción "Borrar lo ya leído": tras cada sincronización y al abrir la app se borran las descargas de capítulos leídos, salvo el último leído de cada serie (puede seguir abierto). El límite de espacio llegó en la fase 7.
- **Si en el servidor el capítulo ya es otro archivo** (una traducción mejor, uno que estaba en otro idioma), Kavita lo sigue dando por el mismo capítulo. Se sabe por la fecha del archivo (`fileSinceEpochMs`) o porque ya no tiene las mismas páginas, al actualizar la ficha (`SeriesRepository.refresh`): lo descargado antes se vuelve a bajar (`DownloadRepository.replaceOutdated`), lo que se quedó a medias se empieza de nuevo y las páginas se piden con otra dirección (`v=`), para que no salgan las que estaban guardadas. Si en Kavita consta sin leer, se queda sin leer. Los relojes del servidor y del móvil pueden no cuadrar: hacen falta cinco minutos de diferencia. Lo que hay que renovar se apunta en la cola de una sola vez y no se borra nada: lo antiguo deja de leerse y se queda en su sitio hasta que la descarga lo sustituye. Si se borrara antes, al salir de la ficha o cerrarse la app a la mitad habría capítulos que ni están descargados ni se van a bajar. Por eso `ChapterDownloader.holds` no da por bueno lo que hay en la carpeta solo porque esté entero, y al quitar algo de la cola se borra también lo antiguo. Si el archivo de ahora trae otro nombre, va a otra carpeta y lo antiguo se queda al lado: se borra en cuanto llega lo nuevo, y al abrir la app lo que quedara de antes (`deleteOldCopies`). Ya no está apuntado en ningún sitio, y en la carpeta puede haber cosas del usuario, así que se piden tres cosas: que lleve el número de un capítulo descargado, que sea más antiguo que la copia que se usa y que dentro solo haya páginas seguidas con los nombres de la app. La fecha del archivo del servidor no sirve para eso: a veces vuelve a uno anterior.
- **Lo que el servidor ya no tiene** se quita, salvo si está descargado o tiene citas, que no se podría recuperar. Eso se aparta (`onServer = 0`): sale al final de la ficha, en «Ya no están en el servidor», se puede leer si está en el móvil y las descargas se borran de una vez. No cuenta como capítulo de la serie: ni para lo que queda por leer, ni para «Seguir leyendo», ni para los servicios de seguimiento. Si vuelve al servidor, vuelve a su sitio. Si lo que se va es la serie entera, sus descargas se borran en Ajustes → Descargas → Espacio, porque ya no tiene ficha.

## 6. Seguridad

- La API key de Kavita, la contraseña de Suwayomi y los tokens de MAL se guardan cifrados con **AES-256-GCM** usando una clave del **Android Keystore** (`hondana_secrets`, no exportable). Formato `enc1:` + Base64(IV + texto cifrado), en DataStore.
- Los valores antiguos en texto plano se cifran solos al arrancar la app (`encryptLegacySecrets`). Si la clave se pierde (p. ej. restaurar en otro móvil), el valor se descarta y se pide de nuevo, sin fallar.
- Nunca se escriben secretos en logs.
- Kavita exige la API key en la URL de las portadas, pero la dirección se guarda **sin ella**: `SourceManager.authorizeImage` la añade justo al pedir cada imagen. Hasta la 0.7.1 iba dentro y, con ella, en las copias de seguridad; al arrancar se limpia la base de datos (`removeCoverKeys`) y `Backup` la quita al exportar y al restaurar copias antiguas.
- HTTP sin cifrar solo en la red local (ver §4.4), así la API key de Kavita o la contraseña de Suwayomi no salen en claro a Internet.
- Copia automática de Android con reglas propias (`data_extraction_rules.xml`): se copian base de datos, ajustes, portadas propias y fuentes; se excluyen las portadas que da el servidor, la caché de EPUB, las descargas, las copias de archivos del móvil (solo viajan en la transferencia directa entre móviles) y los tokens de MAL, que no se podrían descifrar.
- El `client_id` de MAL y cualquier secreto van en `local.properties` (ignorado por git).

## 7. Hoja de ruta

| Fase | Contenido | Resultado |
|------|-----------|-----------|
| **0 · Esqueleto** ✅ | Módulos, clientes Kavita/Suwayomi/MAL, pantallas base | Compila, conecta y lista series |
| **1 · MVP manga** ✅ | Room como fuente de verdad, ficha de serie, lector de imágenes (paginado + vertical), progreso a servidor | Sustituye a Mihon para lectura desde Suwayomi |
| **2 · Novela ligera** ✅ | Descarga de EPUB desde Kavita, lector Readium, temas y tipografía, progreso a Kavita | Sustituye a ReadEra para tu biblioteca Kavita |
| **3 · MyAnimeList** ✅ | Login, emparejamiento, sincronización automática, edición de estado en ficha | Listas MAL siempre al día |
| **4 · Offline** ✅ | Descargas WorkManager, cola de sincronización, gestión de espacio | Lectura sin conexión |
| **5 · Pulido** ✅ | Doble página, recorte de bordes, perfiles por serie, e-ink, TTS, diccionario, widgets, archivos locales | Experiencia superior a ambas apps |
| **6 · Lo mejor de Mihon y ReadEra** ✅ | Zonas de toque, páginas apaisadas, categorías y estados, novedades, historial, citas, búsqueda, estadísticas, copia, carpeta vigilada, bloqueo | Todo lo que se echaba de menos de ambas |
| **7 · Paridad completa** ✅ | AMOLED puro, ficha renovada, filtros/marcadores/swipe/lotes, perfiles/orientación/auto-scroll, fuentes y pie EPUB, ilustraciones, PDF nativo, cola de descargas y copias automáticas | Sustituto completo de Mihon + ReadEra |
| **8 · Calidad y seguimiento** ✅ | AniList, fin de volumen LN, Baseline Profiles, Kavita como fuente principal, `strings.xml`, tests de Room/ViewModels, Lint y Dependabot | Más rápida, mantenible y con dos trackers |
| **9 · Buscar y descargar** ✅ | Buscador manga-add, cola de descargas persistente y en segundo plano, descargas del servidor, vincular toda la biblioteca, solo Android 16+ | No hace falta salir de la app para añadir una serie ni para saber cómo va |
| **10 · Diseño y comodidad** ✅ | Diseño renovado, filtros para ocultar completadas y +18, compartir con Hondana, avisos por serie, widget de novedades, actualización desde la app e informe de fallos | Más clara y más cómoda en el día a día |
| **11 · Tus datos, a la vista** ✅ | Descargas y copias en la carpeta «Hondana», corregir el capítulo por el que se va, gesto del manga, +18 ocultas en toda la app y copia antes de actualizar | Nada se pierde al desinstalar y el progreso es el de verdad |
| **12 · Revisión general** ✅ | Repaso de toda la app en busca de fallos: progreso, servidores, lectores, biblioteca, descargas, copias y ajustes, con pruebas de los flujos enteros | Hace lo que dice, también cuando algo falla por el camino |
| **13 · Todo lo que lees, apuntado** ✅ | Seguimiento propio con nota y fechas, MangaUpdates, registro en el homelab, capítulos en un solo archivo y novedades solo donde haya cambios | Se lleva la cuenta también de lo que no está en ningún servicio |

## 8. Estado de la fase 1

- **Room como fuente de verdad**: la biblioteca y las fichas se pintan desde la base de datos local y se refrescan desde los servidores (tirar hacia abajo para actualizar).
- **Progreso offline-first**: cada página se guarda al instante en Room y se encola en `sync_queue`; se envía cuando hay red, con reintentos (§3.5). Solo queda un cambio pendiente por capítulo y destino.
- **Fusión de progreso**: al refrescar, si hay un cambio local pendiente manda el local; si no, gana el más avanzado (lectura en otro dispositivo).
- **Convención de páginas**: en todo el modelo `lastPageRead` son páginas leídas en base 1; Suwayomi (índice base 0) se convierte en su cliente.
- **Biblioteca**: "Seguir leyendo", búsqueda, filtro manga/LN, contador de no leídos.
- **Ficha**: botón Continuar/Empezar, orden ascendente/descendente, marcar leído/no leído y "marcar anteriores como leídos" (pulsación larga). Con todo leído (`ReadOffer`) el botón no continúa nada: en una obra terminada, con la misma regla que la completa sola (§4.3d) o si se ha dado por completada a mano, es «Volver a leer» y abre el primero; en las demás dice que se está al día y abre el último. Un libro que se quedó por el final empieza otra vez (`ReaderRoute.direction`).
- **Lector**: capítulos encadenados en los dos sentidos, con pantalla de transición y precarga del siguiente; RTL/LTR/vertical/webtoon recordado por serie (webtoon automático si el género es manhwa/webtoon); zonas de toque; teclas de volumen; zoom con doble toque y pellizco; barra de páginas; saltar a capítulo anterior/siguiente; pantalla completa y pantalla siempre encendida.

## 9. Estado de la fase 5

- **Lector de manga**: panel de ajustes (icono de la barra superior) con el modo de lectura de la serie y ajustes globales guardados en DataStore (`MangaSettings`):
  - Ajuste de página: pantalla, ancho (desplazamiento vertical) o alto (desplazamiento horizontal).
  - **Doble página**: no / solo en horizontal / siempre. Los pliegos se calculan en `Spreads`: la portada de cada capítulo puede ir sola, las páginas apaisadas (detectadas al cargar) van solas y nunca se mezclan capítulos. En RTL la primera página va a la derecha.
  - **Hacia dónde se avanza** va aparte del orden de las páginas: `ReadingMode.PAGED_RTL_LEFT` es manga (`rightToLeft`) pero la página siguiente queda a la derecha (`nextOnLeft` es falso), así que se desliza y se toca como en un cómic.
  - **Recorte de bordes** blancos o negros (`CropBorders` sobre una copia reducida de la imagen, aplicado como transformación de Coil).
  - Filtros: escala de grises, invertir colores y atenuar.
  - **Modo e-ink**: fondo blanco y paso de página sin animación.
- **Novela ligera**: **lectura en voz alta** con Readium TTS y el motor de voz del sistema. Resalta la frase que se lee y pasa de página con ella; frase anterior/siguiente, pausa y velocidad (0,8× a 2×, se recuerda). Suena también con la pantalla apagada o la app en segundo plano: `SpeechService` (media3 `MediaSessionService`) publica el navegador TTS como reproductor, con controles en la notificación y en la pantalla de bloqueo. Se para al cerrar la app desde recientes.
- **Descargas**: borrado automático de lo ya leído (ver §5).
- **Diccionario**: al seleccionar texto en una novela aparece «Diccionario» en el menú (junto a Copiar o Traducir). Abre la RAE si el libro está en español y Wiktionary en su idioma si no (`Dictionary`), en una pestaña del navegador.
- **Archivos del móvil**: botón de archivo en la biblioteca y «Abrir con Hondana» desde el gestor de archivos, para EPUB y CBZ. `LocalLibrary` copia el archivo a `files/local/{uuid}/` (los CBZ se extraen a páginas numeradas en orden natural), saca título, autor, sinopsis y portada del EPUB, y crea una serie de la fuente `local` con un único capítulo ya "descargado". Esa fuente no se refresca ni envía progreso a ningún servidor (la cola lo descarta), sus archivos no los tocan el borrado de descargas ni el de lo ya leído, y se puede vincular con MyAnimeList como cualquier otra. Desde la ficha se quita de la biblioteca y se borra la copia.
- **Widget «Seguir leyendo»** para la pantalla de inicio: las tres últimas series leídas con su portada (cargada con Coil y la autenticación de su servidor). Un toque abre el lector en el capítulo que toca (`OpenRequests`). Se repinta solo cuando cambia lo último leído. «Seguir leyendo», aquí y en la biblioteca, solo lleva series con algo por leer (`SeriesDao.observeContinueReading`).
- Los perfiles de lector por serie completos y el límite de espacio para descargas se completaron en la fase 7.

## 10. Estado de la fase 6

Revisión de Mihon (Apache-2.0) y ReadEra para traer lo que aporta. Las ideas y algunos detalles (regiones de las zonas de toque, modos de mezcla del filtro de color, restricciones de la búsqueda de novedades, campos de `ComicInfo.xml`) siguen a Mihon; el código es propio. La lista está en [NOTICE](../NOTICE).

- **Lector de manga**:
  - **Zonas de toque** (`TapZones`): Automático, En L, Kindle, Bordes, Lados o desactivadas, con inversión horizontal/vertical y vista previa 3×3 en los ajustes. En RTL se reflejan.
  - **Páginas apaisadas** en modo de una página (`Spreads.single`): enteras, partidas en dos mitades (en RTL primero la derecha) o giradas 90°; se hace con una transformación de Coil (`PartTransformation`).
  - **Pulsación larga** sobre una página: guardar en Imágenes/Hondana (MediaStore), compartir o copiar (FileProvider sobre `cache/shared`) y usar como portada de la serie (`Covers`, en `files/covers`; se restablece desde la ficha).
  - **Filtro de color** con intensidad y modo de mezcla (normal, multiplicar, trama, superponer, aclarar, oscurecer) y **destello** negro o blanco cada N páginas para pantallas e-ink.
  - **Transición de capítulo**: avisa si faltan capítulos entre los dos (`ChapterGaps`) y de si el otro está descargado. Sale en los dos sentidos, como en Mihon: «Terminado / Siguiente» al avanzar y «Anterior / Actual» al retroceder. El anterior no se pide hasta que se retrocede, y se pone delante de lo que hay (`ReaderViewModel.prependPreviousChapter`): por eso cada elemento se sigue por su clave y no por su número. A él se entra por el final, y mirarlo no es leerlo: no se guarda nada hasta que se retrocede a donde se dejó.
  - **Webtoon nítido**: en vertical se piden bitmaps de hasta 1440×16384 (Coil limita a 4096 por defecto y las tiras altas salían borrosas).
- **Biblioteca**: estados de lectura, favoritos, categorías (desde la ficha: «Estado y categorías»), vistas, distintivos y orden (`LibraryPrefs`, `LibraryFilter`).
  - **Ocultar completadas**: las marcadas como completadas, las que lo están en MyAnimeList o AniList (si no se les ha puesto otro estado) y las leídas enteras cuya obra ha terminado. Estar al día de una que sigue saliendo no cuenta. Al buscar sí salen, para no volver a descargar algo que ya se tiene.
  - **Filtros a la vista**: los de «Ver solo», estado y seguimiento salen debajo del tipo mientras están puestos, y se quitan ahí. Los de «Ocultar» no, porque suelen quedarse siempre.
  - **Ocultar +18**: por género o por la marca de «Estado y categorías», también al buscar. Si lo que se busca está oculto, se dice y se ofrece quitar los filtros; si es una sola serie y la tapa este ajuste, también abrir su ficha sin cambiar nada. Las +18 no se enseñan tampoco en Novedades, Historial, Citas, Estadísticas (cuentan en el total, sin nombrarlas), avisos ni widgets (`HiddenSeries`); las completadas solo se ocultan en la biblioteca y su «Seguir leyendo».
  - **Géneros** (`Genres`): cada fuente los escribe a su manera («Action», «Accion», «Acción»); se enseñan y se filtran como uno solo.
- **Novedades**: `LibraryUpdates` refresca las series cada X horas con WorkManager (solo Wi-Fi y batería no baja, si se elige; salta las terminadas, abandonadas o completadas) y avisa con una notificación que abre la pestaña Novedades. Los capítulos nuevos se marcan con `fetchedAtEpochMs`.
  - Un capítulo es nuevo **hasta que se avisa de él**: se guarda cuándo empezó la búsqueda y se borra al avisar. Si Android la corta a la mitad, lo que ya había traído sale en la siguiente.
  - Las portadas se miran después de avisar y en otro trabajo (`CoverUpdateWorker`): son muchas peticiones, algunas a MangaDex.
  - Solo se piden los capítulos de las series que han cambiado. La lista de Kavita ya dice cuándo llegó el último capítulo, cuántas páginas hay y cuántas se han leído (`Series.revision`): si es lo mismo que la última vez, no hay nada nuevo. Cada 7 días se piden igual, porque ahí no se nota que una obra haya terminado o que cambie un título. Un servidor que no da ese dato, o que falla al darlo, se mira entero.
- **Historial**: último capítulo leído de cada serie, por día. Quitar una serie (ahí o manteniéndola pulsada en «Seguir leyendo») borra también su tiempo de lectura; lo leído no cambia (`ChapterDao.forget`). Borrar todo solo olvida las fechas.
- **Novela ligera**: marcadores y citas (`annotation`, con el `Locator` de Readium en JSON) pintadas como decoraciones; tocar una abre su nota. Búsqueda con el `SearchService` de Readium. Notas al pie en una ventana (`shouldFollowInternalLink` con `FootnoteContext`). Brillo por el borde izquierdo: por encima del 20 % ajusta el brillo de la ventana; por debajo lo deja al mínimo y añade una capa negra. Cambio rápido día/noche en la esquina superior derecha.
- **Citas**: sección en la pestaña Más con todas las citas, búsqueda, compartir y exportar a Markdown (`Quotes`).
- **Estadísticas**: `TrackReading` cuenta el tiempo con la app en primer plano y actividad (huecos de más de 5 min sin pasar página no cuentan) y lo guarda por día y serie en `reading_log`. Pantalla con totales, rachas, gráfico y series más leídas.
- **Copia de seguridad** (`Backup`): JSON comprimido `.hondana` con biblioteca, capítulos (leído, página, locator), estados, favoritos, categorías, citas, vínculos con MAL, estadísticas y ajustes de lectura. No incluye API keys, contraseñas ni descargas. Restaurar fusiona: no borra nada, lo leído en cualquiera de los dos queda leído y gana la página más avanzada; las series del móvil cuyo archivo no está se saltan. No envía nada a los servidores ni a MAL.
- **Dónde y cuándo** (`Backups`): en `Hondana/Copias`, sin tener que elegir nada, o en la carpeta que se elija con el selector de Android. Cada día por defecto; de las automáticas se guardan las últimas.
- **Carpeta vigilada** (`LocalFolder`): carpeta elegida con el selector del sistema (permiso persistente de solo lectura). Al abrir la app, al pulsar «Buscar ahora» y en cada búsqueda de novedades importa los EPUB y CBZ nuevos. La subcarpeta da el nombre de la serie; el `ComicInfo.xml` de un CBZ (serie, título, número, volumen, autor, géneros, sentido de lectura) y la colección del EPUB mandan sobre ella. El XML se lee sin DOCTYPE para evitar entidades externas.
- **Bloqueo**: `androidx.biometric` con huella/cara o PIN del móvil, al abrir o tras 1, 5 o 30 min en segundo plano; con `FLAG_SECURE` mientras está activo (sin vista previa en recientes ni capturas). Activarlo o quitarlo pide autenticarse.

## 11. Estado de la fase 7

Revisión directa de Mihon y ReadEra en dispositivo físico para completar la paridad de funciones y UI:

- **Base de datos v4** (`AutoMigration(3, 4)`): `notes`, `readerProfile` y `chapterPrefs` en `series`, `bookmarked` en `chapter`, y `trackScore`/`tracked` en `SeriesWithUnread`.
- **Apariencia y privacidad**: tema Sistema/Claro/Oscuro, negro puro AMOLED, 6 paletas, color de acento extraído de la portada (`CoverColor`), modo incógnito, arranque directo al último libro y **Ajustes por secciones con buscador**.
- **Biblioteca y ficha renovada**: pestañas deslizables de categorías con contador, distintivo y filtro por servidor (`kavita`/`suwayomi`/`local`), columnas configurables, vista Solo portada, vista Lista con progreso y acciones rápidas, exploración por autores/formatos/géneros, selección múltiple en lote, cabecera difuminada, 4 acciones rápidas (TTS directo en novelas), filtros/orden por serie, marcadores de capítulo, gestos swipe, notas y edición de metadatos locales.
- **Lector de manga**: perfiles por serie (`SeriesReaderProfile`), bloqueo de orientación, *cutout*, fondo Negro/Gris/Blanco/Automático, ajustes en 3 pestañas, deslizador en píldora (invertido en RTL), barra rápida de 4 iconos, indicador de página persistente, auto-scroll, margen lateral y navegador vertical rápido en webtoon, invertir teclas de volumen, velocidad de zoom y *navigate pan*.
- **Lector EPUB**: 5 fuentes Google Fonts incluidas en `assets/fonts/` (*Merriweather, Noto Serif, Alice, Comfortaa, Roboto*) + importación `.ttf/.otf`, grosor de fuente, alineación y guionado, sangría/espaciado, dos columnas en horizontal (`ColumnCount.TWO`), 8 temas con par rápido día/noche, pie de página persistente (progreso, marcas de capítulo, páginas, tiempo restante, reloj y batería), barra de brillo con Auto, panel flotante en vivo, visor de ilustraciones con zoom, marcador en esquina, Traducir + proveedor de diccionario configurable y temporizador de apagado en TTS.
- **PDF nativo, descargas y copias**: `PdfPageFetcher` con `PdfRenderer` serializado por `Mutex` y re-vinculación de archivos locales desaparecidos; cola de descargas (`DownloadsScreen`) con pausa/reanudar, concurrencia configurable, descarga anticipada (*download ahead*), retención de últimos 1–5 leídos respetando marcadores, límite de espacio y auto-descarga de nuevos capítulos; copias `.hondana` v2 (retrocompatibles con v1) y `AutoBackup` periódico con retención.

## 12. Estado de la fase 8

- **Kavita como fuente principal**: Suwayomi descarga a la carpeta que lee Kavita, así que cada serie salía dos veces. `SuwayomiVisibility` (Ajustes → Biblioteca): ocultar Suwayomi (por defecto, ni se consulta), mostrar solo las series que no están en Kavita, o todas. Ocultar no borra progreso ni descargas.
- **AniList** (§4.3b) junto a MyAnimeList.
- **Fin de volumen** en novelas: al pasar de la última página, `VolumeEndSheet` con volúmenes leídos de la serie, tiempo acumulado (`reading_log`), citas y marcadores del volumen, trackers vinculados y botones para el siguiente volumen o la ficha. Si se cierra y se vuelve a avanzar, empieza el siguiente. Con el dedo las páginas las pasa Readium, que no dice que ya no hay más: lo mira `Modifier.onSwipe`.
- **Volumen anterior** en novelas: al retroceder desde la primera página sale una pantalla que dice cuál es (`PreviousVolumePage`), y al insistir se abre por el final (`ReaderRoute.direction`). Es como abrir una cita: por dónde se iba en él y lo leído no cambian.
- **Baseline Profiles**: `profileinstaller` en la app (instala ya los perfiles de Compose y demás librerías) y módulo `:baselineprofile` con el generador (arranque y pestañas) y un benchmark de arranque en frío.
- **Descargas**: reanudar vuelve a encolar lo pendiente, el límite de concurrencia se lee en vivo y `runCatchingCancellable` sustituye a `runCatching` para no tragarse las cancelaciones de corrutinas.
- **Calidad**: Kotlin 2.5, OkHttp 5, Retrofit 3, targetSdk 37; Android Lint en el CI (SARIF en *Code scanning*); Dependabot; tests de migraciones de Room 1→4 (Robolectric + `MigrationTestHelper`), del DAO de series, de `LibraryRepository` y de ViewModels; pantallas grandes partidas en ficheros por responsabilidad; textos de la UI en `strings.xml` (lo generado fuera de Compose —Toasts, errores de repositorio, notificaciones— sigue en código).

### Retoques de la 0.7.2

- **Portada del volumen** en curso y **orden de lectura** propio (§3.4).
- **Novedades**: `LibraryUpdates.runNow` espera a que termine la búsqueda y la pantalla cuenta el resultado, también si algún servidor falla.
- **Lector de novela**: el hueco del texto no depende de las barras ni del pie, así que abrir el menú no lo vuelve a paginar; `overflow-wrap` en la raíz parte las palabras que no caben y que descuadraban el capítulo; enlaces y selección legibles en temas oscuros.
- **Voz alta**: `SpeechStart` busca entre los párrafos del capítulo el que se ve en pantalla; el motor no entiende la posición del lector y empezaba por el principio.
- **Volver tras un salto** (§2.3) y portadas sin la API key de Kavita (§6).
- **Arranque**: `MainActivity` quita el lector de Readium que Android restaura sin libro tras cerrar el proceso.
- **Explorar por autores** junta las distintas formas de escribir un nombre japonés (`exploreId`).

### Fase 9

- **Buscar y añadir** con manga-add (§4.6) y **descargas** rehechas (§5).
- **Descargas del servidor** (§5) y **vincular la biblioteca** de una vez con MyAnimeList y AniList (§4.3b).
- **Elegir la voz** de la lectura en voz alta (`SpeechVoices`): las del motor del móvil en el idioma del libro, primero las de su región. Al tocar una se repite con ella la frase actual y se recuerda por idioma (`BookSettings.ttsVoices`). Las de Google solo tienen un código, así que se numeran; las que se generan en internet suenan mejor. Si la elegida falla (sin conexión o sin descargar) se sigue con la predeterminada.
- **«Escuchar» desde la ficha** no llegaba a leer: se preguntaba qué se veía en pantalla antes de que la página pudiera contestar, y Readium no deja cancelar esa espera (`suspendCoroutine`). `visibleLocator` pregunta aparte, con un límite de tiempo, y repite.
- **Compartir con Hondana** (`SharedText`): un enlace de MyAnimeList o AniList da el título exacto (por el catálogo de AniList) y se busca solo; de otra web o de un mensaje se saca el título más probable y se puede corregir antes de buscar. Si la obra ya está en la biblioteca, se abre su ficha.
- **Avisos de capítulos nuevos** (`NewChapterNotices`): uno por serie, con su portada, «Marcar como leído» y «Descargar» (si no se descargan solos), agrupados bajo un resumen.
- **Actualizarse desde la app** (`AppUpdater`, Ajustes → Acerca de): mira la última Release de GitHub al abrir la app, como mucho una vez al día. Con el repositorio público no necesita nada más; si es privado, una clave de solo lectura («Contents: read»), que se guarda cifrada. Si GitHub no acepta la clave, prueba sin ella. La versión de pruebas no mira sola. El APK se comprueba con la huella SHA-256 que da GitHub y lo instala Android (`PackageInstaller`), que exige la misma firma. Antes de pasárselo se hace una copia de seguridad; si no se puede, se actualiza igual.
- **Informe de fallos** (`CrashReports`): si la app falla se guarda la causa, sin claves, y se enseña `CrashActivity`, que va en otro proceso porque el de la app ya no sirve. Si no estaba a la vista, se cuenta al volver a abrirla.
- **Orden de la cola** (`DownloadRepository.move`): un capítulo o una serie entera pueden bajar antes o quedarse para el final.
- **Barra rápida** (`FastScroller`) en los capítulos y en la biblioteca, a partir de 40 elementos.
- **Widget de novedades** (`NewsWidget`): las series con capítulos nuevos sin leer y cuántos son. Comparte diseño con «Seguir leyendo».
- **Ajustes, «Más» y seguimiento** con filas agrupadas e icono (`ui/components/Options.kt`), como los ajustes de Android. Cada sección dice lo que tiene puesto, los campos de cada servidor solo se abren al tocarlo y en la ficha se ven a la vez MyAnimeList y AniList; al tocar uno se abre su hoja (`TrackSheet`) y desvincular pide confirmación.
- **Barra de selección** (`SelectionBar`): la única para las acciones de varias series o capítulos; deja hueco para los botones de Android.
- **Corregir el progreso** en la hoja de seguimiento (`TrackRepository.setProgress`): es lo único que puede hacer retroceder a un tracker. Cambia los dos servicios y, salvo que se desmarque, deja lo leído en Hondana justo hasta ahí; si no, al acabar otro capítulo se volvería a enviar lo de antes.
- **Hojas que suben desde abajo**: siempre con `HondanaSheet`, nunca con `ModalBottomSheet`. Se abren enteras, porque a media altura lo que no cabe queda detrás de los botones de Android; las de ajustes de los lectores (`lowered`) no pasan de media pantalla, para ver la página mientras se cambia, y se desplazan por dentro. Encima de los botones queda una franja de 24 dp sin nada que tocar: un dedo que iba a «atrás» puso sin querer un filtro que asomaba por debajo. La de Material 3 1.5.0, si cambia de tamaño mientras se arrastra, se queda marcada como «en movimiento» y se traga todos los toques hasta que se cierra; le pasaba a la que mide casi lo que la pantalla y a la que recibe resultados mientras se sube. Al actualizar Material se puede comprobar si sigue haciendo falta usando la suya en `HondanaSheetTest`.
- **Menú del lector de novela** (`BookReaderBars`): arriba solo lo que se lee (`ReaderTitle`, hasta dos líneas y compartido con el de manga), las ilustraciones y escuchar. Abajo, una píldora con la página, el avance, el tiempo que queda, la orientación, el marcador y los volúmenes, y una barra de herramientas con nombre; en horizontal, sin él y con la píldora en una sola línea para no quitar altura, y todo apartado de la cámara y de los botones de Android, que quedan a los lados (`besideSystemBars`, también en el de manga). El brillo se abre en la propia barra. Lo que flota (la voz, «Volver») se coloca según lo que midan las barras.
- **`DesignPreviews`** dibuja las pantallas con datos inventados en `app/build/previews`, sin móvil: `HONDANA_PREVIEWS=1`. Salen dentro de `PhoneScreen`, la plantilla del móvil (esquinas, cámara y barras con las medidas que da `dumpsys display`), para ver qué se corta. Lo que se escriba pegado al borde de abajo se aparta con `bottomCornerInset`. De ahí salen también las imágenes del README (`docs/imagenes`), menos la del lector de novelas, que es del móvil porque Readium necesita un WebView.
- **Android 16 como mínimo** (`minSdk 36`): la app es para un solo móvil con Android 17, así que no hay código para versiones anteriores. Los tests con Robolectric simulan Android 16 y necesitan Java 21.
- **Zona de la cámara** en el lector de manga: desde Android 15 el sistema ignora `layoutInDisplayCutoutMode`, así que se aparta el contenido con los *insets*.
- **Explorar por autores**: tampoco cuenta el nombre en japonés entre paréntesis.
- **Widget** adaptable: `WidgetViews` monta una versión por tamaño (`WidgetLayout.BY_SIZE`) y Android elige la que cabe. Las subclases de `ContinueWidget` solo sirven para ofrecer varios tamaños en el selector, con las portadas del usuario como vista previa. El test deja en `app/build/widgets` una imagen de cada tamaño.

### Fase 12

Repaso de toda la app. Lo que conviene saber para no volver a tropezar:

- **Pantallas que conviven**: al pasar de una pantalla a otra, la que se va sigue viva (y recibiendo toques) lo que dura la animación, y termina *después* de que la nueva empiece. Por eso lo que el lector cambia en la ventana lo deshace solo el último que lo puso (`ReaderSystem`), y toda la navegación pasa por `NavBackStackEntry.go`, que no hace nada si la pantalla ya no es la de delante.
- **Lo que tarda, en el ámbito de la app** (`CoroutineScope` de Koin) y no en el de la pantalla: borrar, marcar, importar, restaurar. El resultado se cuenta con `AppMessages`, que enseña la actividad.
- **Gestos y ajustes**: `pointerInput(Unit)` y `LaunchedEffect(Unit)` se quedan con las funciones del principio. Dentro, siempre `rememberUpdatedState`.
- **Lector de manga**: `ReaderModes` (página a página y hacia abajo), `ReaderPages` y `ReaderZoom`. En vertical un capítulo acaba al ver el final de su última página, no al empezarla, y solo si todo lo que se ve por encima ha cargado (`endsSeen`): una página sin cargar ocupa toda la pantalla, porque con menos asoma el final y el capítulo se daría por leído al abrirlo. La posición en pantalla que guarda Android solo vale para el mismo lector (`ReaderViewModel.session`); si cierra la app, se vuelve al capítulo por el que se iba.
- **Lector de novela**: el final lo dice el número de página (`PaginationListener`), no comparar posiciones. Hacia abajo, las teclas de volumen bajan una pantalla con JavaScript, porque Readium solo sabe pasar de archivo. Las fuentes propias se sirven como si fueran parte del libro (`BookRepository.OwnFonts`): la página no puede leer archivos del móvil. Con la pantalla apagada, por dónde se va lo dice la voz.
- **Por dónde se va en una novela son palabras, no un porcentaje** (`BookPlace`): al cambiar la letra, girar el móvil o cambiar los márgenes el libro se reparte en otras páginas, y el porcentaje de Readium cae en otra. Se guardan las primeras palabras de la página y se vuelve a ellas; mientras sigan a la vista no se cambian por otras, o cada cambio retrocedería un poco. El estado del fragmento de Readium no se guarda: Android lo separa por orientación y devolvía a una página vieja.
- **Hojas y teclado**: un campo que recibe el foco mientras la hoja aún sube la deja fuera de la pantalla (`focusOnShow` espera a que llegue), y el teclado de una hoja solo lo esconde el `LocalSoftwareKeyboardController` leído *dentro* de ella.
- **Archivos importados**: cada uno guarda su huella, y el mismo no entra dos veces. Android repite el último «Abrir con» cuando la app se actualiza.
- **Servidores**: una dirección mal escrita se rechaza al guardarla y, si aun así llegara, no da servidor en vez de cerrar la app (`SourceManager`). Los servidores solo se crean de nuevo cuando cambian sus ajustes, no con cualquier otro.
- **Un EPUB es un tomo**, también los importados del móvil: a MyAnimeList y AniList van como volúmenes. Si Kavita sustituye un archivo crea otro capítulo; se reconoce por el tomo y el número y conserva las citas y lo leído.
- **Pruebas de flujos enteros**: `TestApp` arranca la app con sus piezas de verdad, una base de datos en memoria y un Kavita de pega (`FakeKavita`); `ComposeScreen` dibuja una pantalla y la toca.

### Voces naturales

La lectura en voz alta puede usar **Supertonic 3** en vez del motor del sistema. Todo pasa en el móvil: no se envía ningún texto. El código está en `speech/`.

- **Qué va en el APK y qué se descarga.** El motor es `sherpa-onnx` (25 MB, 10 comprimido), que solo se publica en las Releases de GitHub: por eso hay un repositorio Ivy en `settings.gradle.kts`, y al compilar se comprueba su huella (`gradle/verification-metadata.xml`). Los 139 MB de voces los baja `NaturalVoices` de Hugging Face, de una revisión fija y comprobando la huella de cada archivo; si se corta, sigue por donde iba. Se guardan en `files/voces` y no entran en las copias de Android.
- **`NaturalEngine` es un `TtsEngine` de Readium**, así que resaltar, saltar, el temporizador, la notificación y leer con la pantalla apagada son los mismos que con la voz del sistema. `BookSpeech` abre uno u otro y, si se cambia entre los dos, empieza por el párrafo en el que se iba. Si la natural falla, sigue la del móvil.
- **Lo que tarda.** En un Snapdragon 8 Elite Gen 5 hace la voz unas cuatro veces más rápido de lo que suena, con dos hilos (con cuatro, más lento). Una frase no se puede dejar a medias ni oír hasta que está entera, así que se trabaja por delante: `UpcomingSentences` recorre el libro partiéndolo igual que Readium y `SpeechClips` tiene siempre hechas unas 400 letras, unos 25 segundos. Solo se espera al empezar o al saltar; para que sea menos de un segundo, el principio de esa frase se separa por una coma.
- **Frases.** `SpeechTokenizer` junta las muy cortas («—¿Qué? —preguntó Hana—.»): sueltas suenan cortadas y cuestan casi lo mismo que una entera. Las largas se parten por un signo, nunca entre dos palabras si se puede evitar. El silencio que trae cada trozo se quita y se pone el que toca: coma, punto o fin de párrafo.
- **Texto.** `SpeechText` quita comillas, guiones de diálogo y símbolos. `SpanishText` escribe con letras las cifras, las horas, los números romanos y las siglas: con cifras, la voz calcula mal lo que dura y se atropella.
- **Idioma.** Estas voces los hablan todos, así que hay que decirles cuál. Se mira en el texto (`SpeechLanguage`), porque la ficha de muchos libros dice el del original.
- **Elegir voz.** La hoja «Voz» (`VoiceSheet`) es la misma escuchando un libro y en Ajustes → Lector. La de los ajustes (`BookSettings.ttsVoice`) vale para todos los libros; la que se elige escuchando uno, solo para su idioma (`ttsVoices`), y manda sobre la otra. En los ajustes no hay libro abierto, así que cada voz dice una muestra (`VoiceSample`).
- **Velocidad.** De 0,8× a 1,5× la hace la propia voz; el resto lo acelera `AudioTrack` sin cambiar el tono. Al cambiarla, Readium para la frase y la pide otra vez; el motor lo reconoce y sigue por donde iba.
- **Pantalla apagada.** Un `WakeLock` mientras lee: entre frase y frase no suena nada y Android dormiría el móvil.
- **Seguir a la voz con la página.** `applyDecorations` de Readium no se puede cancelar: al salir del libro justo cuando la voz cambiaba de frase, se movía una página ya cerrada y la app fallaba. Después de esa espera hay que comprobar que se sigue ahí.
- **Memoria.** Cargadas ocupan unos 200 MB; se sueltan un minuto después de dejar de leer. Todo lo de `sherpa-onnx` va en un solo hilo, porque soltarlo mientras genera cerraría la app.

## 13. Cómo compilar

1. Abrir la carpeta en Android Studio (o `./gradlew assembleDebug`).
2. Opcional: añadir `mal.clientId=TU_CLIENT_ID` y `anilist.clientId=TU_CLIENT_ID` a `local.properties`.
3. Instalar en el móvil y configurar servidores en **Ajustes**.
4. La variante `debug` es una app aparte (`dev.hondana.app.debug`, «Hondana (pruebas)») con sus propios datos: probar cambios no toca la de uso diario.

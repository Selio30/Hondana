<div align="center">

<img src="docs/imagenes/icono.png" width="104" alt="Icono de Hondana: tres libros en una balda">

# Hondana

**Tu manga y tus novelas ligeras en una sola app, conectada a tu homelab.**

[![Android CI](../../actions/workflows/android.yml/badge.svg)](../../actions/workflows/android.yml)
![Android 16+](https://img.shields.io/badge/Android-16%2B-3DDC84?logo=android&logoColor=white)
![Kotlin 2.5](https://img.shields.io/badge/Kotlin-2.5-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack_Compose-Material_3-4285F4?logo=jetpackcompose&logoColor=white)
[![Licencia Apache 2.0](https://img.shields.io/badge/Licencia-Apache_2.0-blue)](LICENSE)

[Capturas](#capturas) · [Funciones](#funciones) · [Requisitos](#requisitos) · [Puesta en marcha](#puesta-en-marcha) · [Compilar](#compilar) · [Arquitectura](docs/ARQUITECTURA.md)

</div>

<p align="center"><img src="docs/imagenes/cabecera.webp" alt="Estadísticas, lector de novelas, biblioteca, ficha de una serie y lector de manga"></p>

**Hondana** (本棚, «estantería» en japonés) lee tus series desde **Kavita** y **Suwayomi-server**, funciona sin conexión y mantiene tu progreso al día en **MyAnimeList** y **AniList**. Hace en una sola app lo que antes hacían ReadEra y Mihon.

- **Una sola biblioteca** para lo que hay en tus servidores y en el móvil, sea manga o novela.
- **Dos lectores a medida**: uno para manga y webtoon, y otro para novela ligera con lectura en voz alta.
- **Pensada para leer sin conexión**: las descargas siguen con la app cerrada y el progreso se envía cuando vuelve la red.
- **Tuya**: claves cifradas en el móvil, bloqueo con huella y modo incógnito.

## Capturas

| Biblioteca | Ficha de la serie | Novedades | Filtros |
|:---:|:---:|:---:|:---:|
| <img src="docs/imagenes/biblioteca.webp" width="180" alt="Biblioteca con «Seguir leyendo» en grande y la cuadrícula de portadas"> | <img src="docs/imagenes/ficha.webp" width="180" alt="Ficha de una serie con su avance y el botón para continuar"> | <img src="docs/imagenes/novedades.webp" width="180" alt="Capítulos nuevos agrupados por día y por serie"> | <img src="docs/imagenes/filtros.webp" width="180" alt="Filtros de la biblioteca para ocultar las series completadas y las +18"> |

| Lector de manga | Lector de novela | Estadísticas | Tema claro |
|:---:|:---:|:---:|:---:|
| <img src="docs/imagenes/lector-manga.webp" width="180" alt="Página de manga con la barra de páginas y los accesos rápidos"> | <img src="docs/imagenes/lector-novela.webp" width="180" alt="Página de una novela con los nombres de los personajes en color"> | <img src="docs/imagenes/estadisticas.webp" width="180" alt="Tiempo de lectura, racha y gráfico de los últimos 14 días"> | <img src="docs/imagenes/tema-claro.webp" width="180" alt="La biblioteca con el tema claro"> |

<sub>Las series, las portadas y los textos de las capturas son inventados.</sub>

## Funciones

<details open>
<summary><b>Biblioteca</b></summary>

- **«Seguir leyendo»** en grande, con la portada del volumen por el que vas, lo que queda y el avance. Lo terminado deja de salir hasta que llega un capítulo nuevo.
- Vistas en **cuadrícula, compacta, solo portada o lista**, con columnas configurables, avance sobre cada portada y distintivos de no leídos, descargados y servidor (`K`/`S`/`L`).
- **Filtros** por fuente, estado, seguimiento, descargas y favoritos, y para **ocultar las completadas y las +18** (por su género, la clasificación de Kavita o tu propia marca). Las +18 tampoco salen en Novedades, Historial, avisos ni widgets.
- **Categorías** en pestañas deslizables, estados de lectura, favoritos y selección múltiple.
- Orden por título, última lectura, no leídos, añadidas, novedades, nota, total de capítulos o aleatorio.
- Exploración por autores, formatos y géneros, unificados en español aunque cada fuente los escriba a su manera.

</details>

<details>
<summary><b>Ficha de la serie</b></summary>

- La portada viaja desde la biblioteca hasta la cabecera, que toma su color.
- Avance y botón grande para **continuar por donde ibas**.
- Favorito, estado y categorías, seguimiento, notas y, en las novelas, escuchar.
- **Capítulos agrupados por tomos**, con la portada de cada uno y lo que llevas leído, aunque en el servidor estén sueltos. Se pueden seleccionar o descargar tomos enteros.
- Capítulos con páginas, fecha y descarga; buscador, barra rápida en listas largas, marcadores, gestos al deslizar y selección múltiple.
- Filtros y orden propios de cada serie, que también se pueden dejar como predeterminados.

</details>

<details>
<summary><b>Lector de manga</b></summary>

- Lectura **de derecha a izquierda, de izquierda a derecha, vertical y webtoon**, con un sentido para todo el manga y un perfil para cada serie. El manga se puede pasar deslizando a la derecha o a la izquierda.
- Doble página, páginas apaisadas partidas o giradas, recorte de bordes y bloqueo de orientación.
- Zonas de toque, teclas de volumen, desplazamiento automático y navegador vertical en webtoon.
- Fondo a elegir, filtro de color y destello para pantallas de tinta electrónica.
- Pulsación larga sobre una página para guardarla, compartirla, copiarla o usarla como portada.
- Los capítulos se encadenan **hacia delante y hacia atrás**, con una página intermedia que dice de cuál a cuál pasas y si falta alguno.

</details>

<details>
<summary><b>Lector de novela ligera</b></summary>

- Cinco fuentes incluidas (Merriweather, Noto Serif, Alice, Comfortaa y Roboto) y las que importes en `.ttf` u `.otf`.
- Grosor, alineación, guionado, sangría, espaciado y dos columnas en horizontal, con vista previa en vivo.
- **Ocho temas**, con un par rápido de día y noche.
- Menú con el título completo, el avance por capítulos y cada herramienta con su nombre: índice, búsqueda, citas, brillo y texto.
- **Pie de página** con el progreso, el tiempo que queda, el reloj y la batería.
- **Lectura en voz alta** desde lo que se ve en pantalla, con temporizador de apagado, también con la pantalla apagada.
- **Voces naturales** para escuchar, diez y en 31 idiomas. Se descargan una vez (139 MB), desde los ajustes o mientras escuchas un libro, y funcionan sin internet, todo en el móvil.
- Citas con notas, marcadores, búsqueda, notas al pie, diccionario, traducción y visor de ilustraciones.
- Al terminar un volumen, un resumen con acceso al siguiente; al retroceder desde la primera página, el anterior, abierto por el final.
- Botón «Volver» tras seguir un enlace.

</details>

<details>
<summary><b>Novedades, historial y estadísticas</b></summary>

- Busca capítulos nuevos cada cierto tiempo, con las condiciones que elijas: Wi-Fi, cargando, solo series empezadas o ciertas categorías.
- **Un aviso por serie**, con su portada y botones para marcar como leído o descargar.
- Historial con lo último leído de cada serie. Una serie se puede quitar de él, de «Seguir leyendo» y de las estadísticas a la vez.
- Tiempo de lectura, rachas, gráfico de los últimos 14 días y series más leídas.
- Todas las citas y marcadores en una sección, con búsqueda y exportación a Markdown.

</details>

<details>
<summary><b>Descargas</b></summary>

- Siguen **con la app cerrada**, con un aviso para pausarlas o cancelarlas.
- La cola no se pierde si Android cierra la app o se apaga el móvil, espera si el servidor está caído y explica por qué ha fallado un capítulo.
- Se puede reordenar por capítulo o por serie.
- Descarga anticipada al leer, descarga automática de lo nuevo, borrado de lo ya leído y límite de espacio.
- Si en el servidor se **sustituye un capítulo**, su descarga se renueva sola. Los que el servidor ya no tiene salen aparte, al final de la ficha, hasta que los borres.
- Van a la carpeta **`Hondana/Descargas`** del móvil, por servidor, serie y capítulo. No se pierden al desinstalar la app, que las reconoce al volver a instalarla.
- Otra pestaña enseña **lo que está bajando el servidor** y permite reanudarlo.

</details>

<details>
<summary><b>Seguimiento propio, en MyAnimeList, AniList y MangaUpdates</b></summary>

- **Seguimiento propio**, sin ninguna cuenta: estado, nota y fechas de cualquier serie, que se ponen solos al leer.
- Los tres servicios a la vez y a la vista en la ficha, con estado, nota y avance.
- El progreso se envía solo y nunca retrocede. Sin red, se guarda y se envía después.
- Si el capítulo por el que vas no es correcto, se corrige tocándolo, y se ajusta a la vez en los servicios y en Hondana.
- **Vincula toda la biblioteca de una vez**: propone cada serie en los servicios que tengas y tú eliges cuáles.
- **Registro de lectura** en tu servidor: guarda cada avance con su historial, también de lo que no está en ningún servicio. Necesita un [servicio aparte](#servicios-opcionales).

</details>

<details>
<summary><b>Buscar y añadir series</b></summary>

Necesita un buscador en tu servidor, que es un [servicio aparte](#servicios-opcionales). Sin él, las series se añaden desde Kavita o Suwayomi y aparecen solas en la app.

- Se busca por cualquiera de sus títulos y se elige la obra. El servidor encuentra los capítulos en español, los de España primero, y los descarga.
- También añade novelas, por título o enlace.
- Se puede **compartir con Hondana** un título o un enlace desde otra app.

</details>

<details>
<summary><b>Archivos, copias y privacidad</b></summary>

- Abre **EPUB, CBZ y PDF** del móvil, y una carpeta vigilada importa sola lo nuevo. Las subcarpetas y el `ComicInfo.xml` de los CBZ juntan los capítulos en su serie.
- Copia de seguridad de toda la biblioteca, sin claves ni contraseñas, a mano, automática cada día y antes de actualizar la app. Va a **`Hondana/Copias`** o a la carpeta que elijas.
- Claves cifradas con Android Keystore y compatibles con el autorrelleno de Bitwarden. HTTP sin cifrar solo en la red local; fuera de casa, HTTPS.
- Bloqueo con huella, cara o PIN, contenido oculto en las apps recientes y **modo incógnito**.
- Widgets de «Seguir leyendo», en cinco tamaños, y de novedades.
- Temas claro, oscuro y **negro puro**, con seis paletas, y arranque directo en lo último que leías.
- Si la app falla, guarda un informe sin claves para poder compartirlo.

</details>

## Requisitos

- Un móvil con **Android 16 o posterior**.
- Al menos una de estas fuentes. Se pueden usar las tres a la vez:

| Fuente | Para qué se usa |
|--------|-----------------|
| [Kavita](https://www.kavitareader.com) | Manga y novela ligera ya organizados: leer, descargar y guardar el progreso |
| [Suwayomi-server](https://github.com/Suwayomi/Suwayomi-Server) | Manga desde sus extensiones y cola de descargas del servidor |
| Archivos del móvil | EPUB, CBZ y PDF, sin ningún servidor |

Hondana no trae contenido: se conecta a los servidores que ya tengas. Si aún no tienes ninguno, [hondana-servidor](https://github.com/Selio30/hondana-servidor) los monta todos con Docker. La interfaz está solo en español.

## Puesta en marcha

### 1. Instalar la app

Descarga el APK de la [última versión](../../releases/latest) e instálalo. Al abrirla por primera vez pide «Acceso a todos los archivos», que es lo que Android exige para escribir en la carpeta `Hondana`. Sin él funciona igual, pero las descargas se borran al desinstalarla.

### 2. Conectar tus servidores

En **Más → Ajustes → Servidores y seguimiento**, toca cada servidor, rellena sus datos y pulsa «Guardar y probar conexión».

| Servidor | Dirección de ejemplo | Qué más pide |
|----------|----------------------|--------------|
| Kavita | `http://192.168.1.10:5000` o `https://kavita.example.com` | La clave *OPDS* de tu usuario, que está en sus ajustes de Kavita (*Auth Keys / OPDS*; antes, la *API key* de *3rd Party Clients*) |
| Suwayomi-server | `http://192.168.1.10:4567` o `https://suwayomi.example.com` | Usuario y contraseña, y si usa login o Basic Auth. Si no tiene autenticación, se dejan vacíos |

- **Si usas los dos**, la biblioteca enseña solo las series de Kavita, pensando en que Suwayomi descargue a la carpeta que lee Kavita. Se cambia en **Ajustes → Biblioteca → Series de Suwayomi**.
- **En casa** vale HTTP, con la IP o el nombre del servidor en la red local, o con Tailscale.
- **Fuera de casa** hace falta HTTPS, con un proxy inverso como Nginx Proxy Manager o Caddy, o una VPN. Hondana no envía nada por HTTP fuera de la red local.
- Si usas una autoridad de certificación propia, instala su certificado en Android y la app lo aceptará.
- **Si instalas Kavita de cero o cambias a otro**, pon aquí su dirección y su clave. Las series se reconocen por el título y conservan lo leído, las notas y las descargas.

### 3. Seguimiento, si quieres

En el mismo apartado se conectan [MyAnimeList](https://myanimelist.net), [AniList](https://anilist.co) y [MangaUpdates](https://www.mangaupdates.com). El seguimiento propio no necesita ninguna cuenta.

### Actualizaciones

La app mira en GitHub, como mucho una vez al día, si hay una versión nueva. Avisa en «Más» y la instala ella misma, desde **Ajustes → Acerca de Hondana**. No hace falta ninguna clave.

### Servicios opcionales

Dos funciones dependen de servicios propios, que están en [hondana-servidor](https://github.com/Selio30/hondana-servidor) junto con Kavita y Suwayomi. Todo lo demás funciona sin ellos.

| Servicio | Qué añade | Sin él |
|----------|-----------|--------|
| [Buscador](https://github.com/Selio30/hondana-servidor/tree/main/buscador) (`manga-add`) | Buscar series por título y pedirlas al servidor desde el botón **+** o al compartir con Hondana | Se añaden desde Kavita o Suwayomi, y la app las muestra igual |
| [Registro de lectura](https://github.com/Selio30/hondana-servidor/tree/main/registro) | Guardar en tu servidor el historial completo de lo que lees | El historial, las estadísticas y el seguimiento propio siguen en el móvil y en sus copias de seguridad |

Si prefieres hacer uno propio, en la documentación está lo que la app espera del [buscador](docs/ARQUITECTURA.md#46-buscador-manga-add) y del [registro](docs/ARQUITECTURA.md#47-registro-de-lectura).

## Compilar

Hace falta el JDK 21 o posterior y el SDK de Android, o Android Studio.

```bash
./gradlew assembleDebug          # APK de pruebas
./gradlew test lintDebug         # pruebas y análisis del código
```

La versión de pruebas se instala como otra app, «Hondana (pruebas)», sin tocar la de uso diario ni sus datos. No busca actualizaciones sola.

No hace falta ninguna clave para compilar. Sin las de MyAnimeList y AniList, esos dos servicios salen como no disponibles y el resto funciona.

### Claves

Van en `local.properties`, que nunca se sube al repositorio. En GitHub Actions son secretos.

| `local.properties` | Secreto en GitHub | Para qué |
|--------------------|-------------------|----------|
| `signing.storeFile`<br>`signing.storePassword`<br>`signing.keyAlias` | `HONDANA_KEYSTORE_BASE64`<br>`HONDANA_KEYSTORE_PASSWORD`<br>`HONDANA_KEY_ALIAS` | Firmar las versiones publicadas |
| `mal.clientId` | `MAL_CLIENT_ID` | Iniciar sesión en MyAnimeList. El cliente se crea en [su web](https://myanimelist.net/apiconfig) con la redirección `hondana://mal-auth` |
| `anilist.clientId` | `ANILIST_CLIENT_ID` | Iniciar sesión en AniList. El cliente se crea en [su web](https://anilist.co/settings/developer) con la redirección `hondana://anilist-auth` |

> **Importante:** todas las versiones se firman con la misma clave para poder actualizar la app sin desinstalarla. Si se pierde, la que esté instalada no podrá actualizarse.

<details>
<summary><b>Publicar tu propia versión desde un fork</b></summary>

1. Activa GitHub Actions en el fork y crea los secretos de la tabla. Para la firma, genera tu propia clave con `keytool` y guárdala en Base64.
2. Sube una etiqueta con la versión, la misma que `versionName` en `app/build.gradle.kts`:

```bash
git tag v0.14.13 && git push origin v0.14.13
```

GitHub Actions compila, firma y adjunta el APK a la Release, y escribe las notas con los cambios desde la versión anterior. Si existe `.github/release-notes/<tag>.md`, su texto va delante. Sin los secretos de firma, el APK lleva una clave temporal y no se publica nada.

- **De dónde se actualiza**: cada versión busca las nuevas en el repositorio que la compiló (`GITHUB_REPOSITORY`, que Actions rellena sola). Si compilas en tu equipo, pon esa variable con tu `usuario/repositorio`; si no, mirará en este, y Android no deja instalar encima una versión firmada con otra clave.
- **Fork privado**: en **Ajustes → Acerca de Hondana** se puede guardar una clave de GitHub de solo lectura para que vea tus versiones.
- **El APK de cada cambio**, aunque no se haya publicado, está en [Actions](../../actions/workflows/android.yml): en la última ejecución, el artefacto `hondana-apk`. Hay que tener sesión iniciada en GitHub.

</details>

<details>
<summary><b>Perfil de arranque (Baseline Profile)</b></summary>

Con un móvil o emulador conectado, `./gradlew :app:generateReleaseBaselineProfile` genera el perfil en `app/src/release/generated/baselineProfiles/`, que hay que subir al repositorio. El generador instala una versión con el mismo `applicationId`: mejor en un emulador que en el móvil de uso diario. `./gradlew :baselineprofile:connectedBenchmarkReleaseAndroidTest` mide el arranque con y sin él.

</details>

<details>
<summary><b>Ver las pantallas sin un móvil</b></summary>

Con la variable de entorno `HONDANA_PREVIEWS=1`, `./gradlew :app:testDebugUnitTest --tests "*DesignPreviews*"` dibuja las pantallas con datos inventados en `app/build/previews`. De ahí salen casi todas las capturas de esta página.

</details>

## Cómo está hecha

Kotlin y Jetpack Compose con Material 3, Room como fuente de verdad, Koin, Coil, WorkManager y [Readium](https://readium.org) para los EPUB. Cada cambio pasa en GitHub Actions por las pruebas, Android Lint y la compilación del APK.

| Módulo | Contenido |
|--------|-----------|
| `app` | Interfaz, navegación, descargas, sincronización y cifrado |
| `core/model` · `core/network` · `core/database` | Modelos de dominio, red y base de datos |
| `source/api` · `source/kavita` · `source/suwayomi` | Interfaz común de las fuentes y sus clientes (REST y GraphQL) |
| `tracker/api` · `tracker/mal` · `tracker/anilist` | Interfaz común del seguimiento y sus clientes |
| `baselineprofile` | Perfil de arranque y su medición |

El diseño completo y el porqué de cada decisión están en [docs/ARQUITECTURA.md](docs/ARQUITECTURA.md).

<details>
<summary><b>Fases del proyecto</b></summary>

| Fase | Contenido |
|:----:|-----------|
| 0 | Esqueleto y clientes de Kavita, Suwayomi y MyAnimeList |
| 1 | Biblioteca sin conexión, ficha, lector de manga y progreso al servidor |
| 2 | Novela ligera: EPUB de Kavita con Readium |
| 3 | Sincronización automática con MyAnimeList |
| 4 | Descargas y credenciales cifradas |
| 5 | Doble página, recorte, filtros, voz alta, diccionario, widget y archivos del móvil |
| 6 | Categorías, novedades, citas, búsqueda, estadísticas, copias, carpeta vigilada y bloqueo |
| 7 | Negro puro, selección por lotes, fuentes e ilustraciones de los EPUB, PDF y cola de descargas |
| 8 | AniList, fin de volumen, perfiles de arranque y Lint en cada cambio |
| 9 | Buscar y añadir series, descargas en segundo plano y del servidor, y vincular toda la biblioteca |
| 10 | Diseño renovado, filtros para ocultar series, compartir con Hondana, avisos por serie y actualización desde la app |
| 11 | Descargas y copias en la carpeta «Hondana», corregir el progreso, gesto del manga y +18 ocultas en toda la app |
| 12 | Revisión general: progreso, servidores, lectores, biblioteca, descargas y copias |
| 13 | Seguimiento propio con nota y fechas, MangaUpdates, registro de lectura en tu servidor y descargas en un solo archivo |
| 14 | Capítulos agrupados por tomos, portadas que se quedan en el móvil y voces naturales para escuchar |

</details>

## Licencia y créditos

Hondana se publica con la licencia [Apache 2.0](LICENSE). Las fuentes incluidas llevan la suya, la [SIL Open Font License 1.1](app/src/main/assets/fonts/licencias).

Proyecto personal, sin relación con Kavita, Suwayomi, MyAnimeList, AniList, MangaUpdates, Mihon ni ReadEra. No es un fork de [Mihon](https://github.com/mihonapp/mihon) (Apache 2.0), pero varias ideas y algunos detalles vienen de ahí: están en [NOTICE](NOTICE). Otras ideas vienen de ReadEra.

Las voces naturales son [Supertonic 3](https://github.com/supertone-inc/supertonic) y suenan con [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx).

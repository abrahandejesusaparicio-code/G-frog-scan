<div align="center">

<img src="docs/banner.png" alt="G-frog Scan: escanea tu tarea hecha a mano y entrégala en Moodle sin salir del celular" width="100%">

<br><br>

[![Versión](https://img.shields.io/github/v/release/abrahandejesusaparicio-code/G-frog-scan?style=for-the-badge&color=2e7d32&labelColor=0b0d0c&label=versi%C3%B3n)](https://github.com/abrahandejesusaparicio-code/G-frog-scan/releases/latest)
[![Descargas](https://img.shields.io/github/downloads/abrahandejesusaparicio-code/G-frog-scan/total?style=for-the-badge&color=43a047&labelColor=0b0d0c&label=descargas)](https://github.com/abrahandejesusaparicio-code/G-frog-scan/releases)
[![Android](https://img.shields.io/badge/Android-10%2B-81c784?style=for-the-badge&labelColor=0b0d0c&logo=android&logoColor=white&label=plataforma)](#-instalación)
[![Licencia](https://img.shields.io/badge/MIT-1b5e20?style=for-the-badge&labelColor=0b0d0c&label=licencia)](LICENSE)

[![Kotlin](https://img.shields.io/badge/Kotlin-Compose-2e7d32?style=flat-square&logo=kotlin&logoColor=white)](https://developer.android.com/compose)
[![OpenCV](https://img.shields.io/badge/OpenCV-bordes%20y%20limpieza-43a047?style=flat-square&logo=opencv&logoColor=white)](https://opencv.org)
[![Moodle](https://img.shields.io/badge/Moodle-API%20m%C3%B3vil-f98012?style=flat-square&logo=moodle&logoColor=white)](https://docs.moodle.org/dev/Web_service_API_functions)
![Sin Google Play](https://img.shields.io/badge/sin%20Google%20Play-todo%20en%20el%20tel%C3%A9fono-5f6b62?style=flat-square)

**[Descargar](#-instalación)** · **[Moodle](#-entregar-en-moodle)** · **[Cómo funciona](#%EF%B8%8F-cómo-funciona)** · **[Privacidad](#-privacidad)** · **[Compilar](#%EF%B8%8F-compilar-desde-el-código)** · **[English](#-english)**

</div>

---

## ✨ ¿Qué es?

Hacer la tarea a mano es fácil; entregarla no tanto. Hay que tomar fotos torcidas, pasarlas por una
app llena de anuncios o con marca de agua, juntar las páginas en un PDF, entrar a Moodle, buscar la
materia, buscar la tarea y subir el archivo.

**G-frog Scan** hace todo eso en un solo lugar. Tomas las fotos, la app encuentra los bordes de la
hoja, la endereza y la limpia, y guarda un PDF. Luego te muestra las tareas pendientes de tus
materias de **Moodle ULatina** y lo entrega en la que elijas. Solo te dice «Entregado» cuando
Moodle lo confirma.

<div align="center">
<img src="docs/home.png" alt="Inicio con las tareas que vencen pronto y los escaneos recientes" width="30%">
&nbsp;
<img src="docs/homework.png" alt="Lista de tareas pendientes de Moodle" width="30%">
&nbsp;
<img src="docs/sent.png" alt="Tarea entregada y verificada en Moodle" width="30%">
</div>

> [!NOTE]
> Por ahora la app está en inglés. Las capturas usan una cuenta de demostración con datos falsos.

## 🚀 Características

| | |
|---|---|
| 📷 **Cámara propia** | Disparo **manual** (nada se captura hasta que tocas el botón) y el contorno de la hoja resaltado en vivo, estable aunque tiemble la mano. |
| 📐 **Bordes automáticos** | Encuentra la hoja y la endereza. Si se equivoca, arrastras las esquinas con una lupa, o usas *Auto detect* o *Whole photo*. |
| 🧼 **Filtros** | *Magic* quita sombras y deja el papel blanco; también *Original*, *Gray* y *B&W* (que borra la cuadrícula del papel). |
| 📄 **Varias páginas** | Toma todas las que quieras, ordénalas, gíralas o bórralas, y vuelve a la cámara sin perder nada. |
| 💾 **PDF, JPG o PNG** | Un PDF dentro de la app, o una imagen por página en tu galería. También puedes **agregar páginas** a un PDF ya guardado. |
| 🖼️ **Importar fotos** | Pasa por la misma limpieza las fotos que ya tienes (por ejemplo, las de WhatsApp). |
| 🎓 **Entregar en Moodle** | Ve tus tareas pendientes de este cuatrimestre y entrega el PDF en la correcta. Sugiere la tarea según el nombre del escaneo. |
| 🔐 **Recuerda tu sesión** | Entras una vez; si Moodle cierra la sesión, vuelve a entrar sola. |
| 🔄 **Se actualiza sola** | Al abrirla revisa si hay versión nueva y la instala con un toque. |
| 🐸 **Con personalidad** | Una rana animada que parpadea, revisa hojas, sube tu PDF a la nube y celebra contigo. |

<div align="center">
<img src="docs/review.png" alt="Páginas escaneadas, en orden" width="30%">
&nbsp;
<img src="docs/edit_corners.png" alt="Ajuste de esquinas sobre la foto original" width="30%">
&nbsp;
<img src="docs/edit_look.png" alt="Página enderezada y limpia con el filtro Magic" width="30%">
</div>

## 📥 Instalación

> [!TIP]
> Descarga desde **[Releases](https://github.com/abrahandejesusaparicio-code/G-frog-scan/releases/latest)** solo la primera vez. Después, la app avisa sola cuando hay una versión nueva.

1. En el celular, abre la [última versión](https://github.com/abrahandejesusaparicio-code/G-frog-scan/releases/latest) y descarga el archivo **`G-frog-Scan-….apk`** (ignora los *Source code*).
2. Ábrelo. Si Android pregunta, permite **«Instalar apps desconocidas»** para tu navegador o tu gestor de archivos.
3. Si aparece **Play Protect** («app no verificada»): **Más detalles → Instalar de todas formas**. Pasa porque la app no viene de Google Play.
4. Listo: abre **G-frog Scan**.

Necesita **Android 10 o más nuevo** y no usa los servicios de Google Play, así que funciona en cualquier teléfono Android.
También puedes instalarla y actualizarla con [Obtainium](https://github.com/ImranR98/Obtainium) usando la dirección de este repositorio.

### 🔄 Actualizar

Cada vez que abres la app, pregunta a GitHub si hay una versión nueva (como mucho una vez por
minuto). Si la hay, aparece arriba la tarjeta **«Version X is ready»** con las novedades y el botón
**Download & install**. La primera vez Android te pide permitir que G-frog instale actualizaciones.

También puedes buscar cuando quieras con el botón de actualización (arriba a la derecha) o en el
menú lateral → **Check for updates**. Tus escaneos se conservan al actualizar.

### 🗑️ Desinstalar

Como cualquier app: mantenla presionada → **Desinstalar**. Ojo: eso borra los PDF guardados dentro de
la app y tu sesión de Moodle. Las imágenes JPG o PNG que guardaste en la galería se quedan.

## 🧭 Uso

1. Toca la barra **Scan a page…** (o el botón verde de la cámara) y toma una foto por página.
   El **+** de la izquierda importa fotos de la galería.
2. Toca **Done**. Revisa las páginas; toca una para ajustar las esquinas, el filtro o girarla.
3. **Save**: ponle nombre y elige PDF, JPG o PNG. O toca **Save & send to Moodle**.
4. Abajo tienes tres pestañas: **Inicio** (saludo, lo que vence pronto y tus últimos escaneos),
   **Tareas** (Moodle) y **Escaneos** (todos, con buscador). El menú ☰ tiene lo demás.

### 🎓 Entregar en Moodle

<img src="docs/send_panel.png" alt="Panel para enviar el PDF a una tarea" width="40%" align="right">

1. Entra en la pestaña **Tareas** con tu ID y contraseña de ULatina (los mismos de Moodle).
   Con **Remember me** marcado no tendrás que volver a escribirlos.
2. La app muestra solo las materias **de este cuatrimestre**. Si falta alguna o sobra otra,
   **Edit subjects** te deja mostrarla u ocultarla.
3. En un escaneo, toca el birrete 🎓 y elige la tarea. La que coincide con el nombre del
   escaneo aparece marcada como **Looks like this one**.
4. El panel te enseña el archivo y los límites de Moodle (tamaño, cantidad, tipos). Si la tarea ya
   tiene un archivo, eliges si lo **mantienes** o lo **reemplazas**.
5. **Send to Moodle**. La rana sube el PDF y, cuando Moodle confirma, verás **Turned in!**.
   En casi todas las materias de ULatina, enviar ya cuenta como entregado; puedes reemplazar el
   archivo hasta la fecha límite.

<br clear="right">

## ⚙️ Cómo funciona

**Escaneo:** todo pasa en el teléfono.

```
CameraX (vista previa + foto)  → contorno en vivo, suavizado entre cuadros
OpenCV: Canny + HoughLinesP    → candidatos de 4 esquinas, puntuados por ángulos, paralelismo,
                                 bordes que los respaldan y área
warpPerspective                → la hoja derecha
filtro Magic / Gray / B&W      → aplana sombras, papel blanco, umbral adaptativo
PdfBox                         → PDF con páginas a lo ancho de A4
```

**Moodle:** usa la misma **API de servicios web** que la app oficial de Moodle para móviles
(`moodle_mobile_app`), sin simular clics en la página:

```
login/token.php                                  → token de sesión
core_webservice_get_site_info                    → quién eres
core_course_get_enrolled_courses_by_timeline_classification (inprogress)
                                                 → materias de este cuatrimestre
mod_assign_get_assignments                       → tareas y sus límites
mod_assign_get_submission_status                 → qué falta y qué ya entregaste
webservice/upload.php                            → sube el PDF (área de borrador)
mod_assign_save_submission                       → lo adjunta a la tarea
mod_assign_submit_for_grading                    → solo si el profesor usa borradores
mod_assign_get_submission_status                 → vuelve a leer, para confirmar la entrega
```

El servidor de ULatina no envía uno de sus certificados intermedios (Sectigo DV R36). La app lo
trae incluido y lo acepta **solo** para `moodle.ulatina.edu.pa`.

## 🔐 Privacidad

- Solo habla con `moodle.ulatina.edu.pa` y, para las actualizaciones, con GitHub. No hay servidores
  propios, ni anuncios, ni analíticas, ni telemetría.
- Las fotos se procesan en el teléfono; nada se sube a ningún lado salvo el PDF que tú decides enviar a Moodle.
- Lo que guarda:

| Dónde | Qué |
|---|---|
| Almacenamiento interno de la app (`scans/`) | Tus PDF. |
| `Pictures/G-frog Scan/<nombre>/` | Las páginas que guardas como JPG o PNG. |
| Preferencias `moodle` | El token de Moodle y, **solo con Remember me**, tu ID y contraseña. Todo cifrado con AES-GCM y una clave del **Android Keystore** que no sale del teléfono. |
| Preferencias `moodle_courses`, `moodle_sent`, `moodle_profile` | Qué materias mostraste u ocultaste, qué escaneo enviaste a qué tarea, y tu nombre para el saludo. |
| Caché `updates/` | La última actualización descargada. |

- **Log out and forget me** (menú ⋮ en Tareas) borra el token, la contraseña guardada y tu nombre.

## 🛠️ Compilar desde el código

Necesitas el JDK que trae Android Studio y el Android SDK.

```bash
git clone https://github.com/abrahandejesusaparicio-code/G-frog-scan.git
cd G-frog-scan
export JAVA_HOME=/opt/android-studio/jbr
./gradlew assembleDebug        # debug: ARM + x86_64, corre en el emulador
./gradlew assembleRelease      # release firmada, solo ARM (necesita tu propio keystore)
```

En las compilaciones **debug**, entrar a Moodle con `demo` / `demo` usa datos de prueba, sin tocar el servidor.

### Publicar una versión

```bash
./release.sh 1.4 "Novedades"      # versión nueva: etiqueta v1.4 y release nueva
./release.sh fix "Qué se arregló" # arreglo: nueva compilación dentro de la release actual
```

El script exige un árbol de git limpio. Sube el `versionCode`, compila y firma el APK como
`G-frog-Scan-<versión>-build<N>.apk`, hace commit y push, y publica en GitHub Releases.
Las apps instaladas comparan ese número de compilación con el suyo, así que un arreglo dentro de la
misma release también les llega.

<details>
<summary><b>Archivos del código</b> (<code>app/src/main/java/com/gfrog/scan/</code>)</summary>

```
MainActivity.kt     arranque (OpenCV, PdfBox), navegación entre pantallas, inicio, paneles
Home.kt             pestañas, barra de escaneo inferior, menú lateral, saludo, «Due soon»
CameraScreen.kt     cámara CameraX con disparo manual, contorno en vivo, flash, enfoque
ReviewScreen.kt     cuadrícula de páginas, agregar páginas, panel de guardado
EditPageScreen.kt   esquinas con lupa, filtros, giro, orden, borrar
ScanSession.kt      páginas en curso, caché de vistas previas, agregar a un PDF existente
DocDetector.kt      detección de la hoja con OpenCV y suavizado del contorno en vivo
PageProcessor.kt    corrección de perspectiva y filtros
ScanStore.kt        PDF guardados, exportar JPG/PNG a la galería, renombrar, borrar
PdfMerger.kt        agrega páginas a un PDF existente
Updater.kt          buscar, descargar e instalar actualizaciones desde GitHub
Moodle.kt           cliente de la API de Moodle, inicio de sesión, cifrado, materias activas
MoodleScreen.kt     lista de tareas, materias, inicio de sesión, flujo de entrega
FrogMascot.kt       la rana animada y sus estados de ánimo
Ui.kt               tema, animaciones, panel inferior reutilizable
```

</details>

## ⚠️ Aviso

Proyecto personal y **no oficial**. No está afiliado a la Universidad Latina de Panamá ni a Moodle.
Usa la API pública que Moodle ofrece a su propia app para móviles, con tu cuenta y tus permisos de
estudiante. Revisa siempre en Moodle que tu entrega quedó bien.

## 🇬🇧 English

**G-frog Scan** is a document scanner for Android (10+) that also turns in homework on ULatina's
Moodle. Take photos of handwritten pages, and the app finds the edges, straightens and cleans each page,
and saves a PDF (or JPG/PNG). It then lists your pending assignments for this term and uploads the
PDF to the one you pick, reporting success only after Moodle confirms it. Everything runs on the phone,
with no Google Play Services, ads or tracking. The app UI is in English.
[Download the latest APK](https://github.com/abrahandejesusaparicio-code/G-frog-scan/releases/latest).
It updates itself after that.

---

<div align="center">
<sub>Hecho con 🐸 para dejar de pelear con fotos torcidas a las 11:58 p. m.</sub>
</div>

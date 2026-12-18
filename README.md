<div align="center">

# 📄 OpenScan

**Escáner de documentos para Android — 100% gratis, 100% local.**

`Kotlin` · `Jetpack Compose` · `Material 3` · `CameraX` · `Room`

[![Android](https://img.shields.io/badge/Android-8.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white)](#requirements)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.x-7F52FF?style=flat-square&logo=kotlin&logoColor=white)](#stack)
[![Licencia](https://img.shields.io/badge/Licencia-MIT-0b3d24?style=flat-square&logo=opensourceinitiative&logoColor=white)](LICENSE)
[![MVP](https://img.shields.io/badge/estado-MVP%20abierto%20a%20sugerencias-orange?style=flat-square)](#-qué-hace-hoy--what-it-does-today)

**[⬇ Download APK](#-download--descarga)** · **[💡 Suggestions / Sugerencias](#-sugerencias--suggestions)**

</div>

---

> ### 🇪🇸 Español
> **OpenScan es un MVP.** Funciona y es utilizable hoy, pero es un proyecto en construcción hecho por una persona. Si algo falta o se puede hacer mejor, **tu sugerencia vale más que un like**: ábrela en [Issues](../../issues).
>
> **No hay nube, no hay cuentas, no hay suscripciones.** La app **no declara el permiso `INTERNET`**: técnicamente no puede enviar tus archivos a ningún sitio.

> ### 🇬🇧 English
> **OpenScan is an MVP.** It works and is usable today, but it's a one-person project under construction. If something is missing or could be better, **your suggestion is worth more than a like**: open it in [Issues](../../issues).
>
> **No cloud, no accounts, no subscriptions.** The app **does not declare the `INTERNET` permission**: it technically cannot send your files anywhere.

---

## 📱 Capturas / Screenshots

<table>
  <tr>
    <td width="33%"><img src="screenshots/home.png" alt="Home" width="100%"><br><sub><b>Inicio / Home</b></sub></td>
    <td width="33%"><img src="screenshots/editor.png" alt="Editor" width="100%"><br><sub><b>Editor y filtros / Editor & filters</b></sub></td>
    <td width="33%"><img src="screenshots/pdf-nombre.png" alt="Naming" width="100%"><br><sub><b>Nombrar el PDF / Name the PDF</b></sub></td>
  </tr>
  <tr>
    <td width="33%"><img src="screenshots/pdf-listo.png" alt="Done" width="100%"><br><sub><b>PDF listo / PDF ready</b></sub></td>
    <td width="33%"><img src="screenshots/historial.png" alt="History" width="100%"><br><sub><b>Historial / History</b></sub></td>
    <td width="33%"><img src="screenshots/historial-menu.png" alt="History menu" width="100%"><br><sub><b>Opciones del documento / Document options</b></sub></td>
  </tr>
</table>

---

## ✅ Qué hace hoy / What it does today

### 🇪🇸 Español

| Función | Detalle |
|---|---|
| 📷 **Captura** | Cámara (CameraX) o importación múltiple desde la galería |
| ✂️ **Recorte** | Ajuste manual por 4 esquinas con corrección de perspectiva |
| 🎛 **Filtros** | Original, Documento, B/N, Alto contraste |
| 📄 **Editor** | Rotar, reordenar y eliminar páginas |
| 📕 **PDF** | Ligero (JPEG incrustado), guardado en almacenamiento privado |
| 🗂 **Historial** | Abrir, compartir, renombrar, borrar y guardar copia |

### 🇬🇧 English

| Feature | Details |
|---|---|
| 📷 **Capture** | CameraX or multi-import from gallery |
| ✂️ **Crop** | Manual 4-corner adjustment with perspective correction |
| 🎛 **Filters** | Original, Document, B/W, High contrast |
| 📄 **Editor** | Rotate, reorder and delete pages |
| 📕 **PDF** | Lightweight (embedded JPEG), saved to private storage |
| 🗂 **History** | Open, share, rename, delete and save a copy |

---

## 🔜 Qué se quiere mejorar / What's next

### 🇪🇸 Español

Estas son las mejoras planeadas (sin fecha prometida — es un MVP):

- Escaneo automático de bordes con detección de contorno
- OCR para buscar texto dentro de los PDFs
- Modo sin conexión más rápido en equipos modestos
- Exportar a múltiples tamaños de papel (Carta, A4, Oficio)
- Contraseña opcional para el PDF
- Widgets y acceso rápido desde otras apps

### 🇬🇧 English

Planned improvements (no promised dates — it's an MVP):

- Automatic edge detection with contour detection
- OCR to search text inside PDFs
- Faster offline mode on modest devices
- Export to multiple paper sizes (Letter, A4, Legal)
- Optional PDF password
- Widgets and quick access from other apps

---

## 💡 Sugerencias / Suggestions

### 🇪🇸 Español

¿Usaste OpenScan y algo te faltó? ¿Se te ocurrió una función o encontraste un error?

1. Revisa si ya existe en [Issues](../../issues)
2. Si no, ábrelo con: qué pasó, en qué teléfono, paso a paso y una captura si puedes
3. Etiqueta como `sugerencia` o `bug` — respondo a todos

Las ideas de la comunidad deciden el roadmap.

### 🇬🇧 English

Did you use OpenScan and miss something? Found a bug or have an idea?

1. Check if it already exists in [Issues](../../issues)
2. If not, open it with: what happened, your phone, steps to reproduce and a screenshot if you can
3. Label it `suggestion` or `bug` — I reply to everything

Community ideas decide the roadmap.

---

## 📦 Download / Descarga

### 🇪🇸 Español

El APK se publica en **GitHub Releases** (no está en Google Play y no hay suscripciones):

1. Entra a **[Releases](../../releases)** → selecciona la última versión
2. En **Assets** toca `OpenScan-<versión>-debug.apk` → se descarga a tu celular
3. Si Android bloquea la instalación: **Ajustes → Instalar apps desconocidas → tu navegador → permitir**

> ⚠️ **Nota honesta:** es un **build de debug** (firmado con la keystore de depuración de Android Studio). Sirve para probar la app; no es una build de producción firmada con un keystore propio.

**URL directa de descarga** (forma que tiene la URL una vez publicado el release):

```
https://github.com/<USUARIO>/<REPO>/releases/download/<TAG>/OpenScan-<versión>-debug.apk
```

Por ejemplo, con usuario `urreadiego0518-code`, repo `OpenScan` y tag `v1.0.0`:

```
https://github.com/urreadiego0518-code/OpenScan/releases/download/v1.0.0/OpenScan-1.0.0-debug.apk
```

### 🇬🇧 English

The APK is published on **GitHub Releases** (not on Google Play, no subscriptions):

1. Go to **[Releases](../../releases)** → pick the latest version
2. Under **Assets** tap `OpenScan-<version>-debug.apk` → downloads to your phone
3. If Android blocks the install: **Settings → Install unknown apps → your browser → allow**

> ⚠️ **Honest note:** this is a **debug build** (signed with Android Studio's debug keystore). It's meant for testing the app; it is not a production build signed with a personal keystore.

**Direct download URL** (the shape of the URL once the release is published):

```
https://github.com/<USER>/<REPO>/releases/download/<TAG>/OpenScan-<version>-debug.apk
```

For example, with user `urreadiego0518-code`, repo `OpenScan` and tag `v1.0.0`:

```
https://github.com/urreadiego0518-code/OpenScan/releases/download/v1.0.0/OpenScan-1.0.0-debug.apk
```

---

## 🛠 Compilar desde terminal / Build from terminal

### 🇪🇸 Español

Requisitos: JDK 17+ (JBR 21 funciona) y Android SDK.

```bash
cd OpenScan

# Compilar APK de debug (APK en app/build/outputs/apk/debug/)
JAVA_HOME=/home/durrea/.jdks/jbr-21.0.13.1 ./gradlew assembleDebug

# Instalar en el celular conectado por USB
JAVA_HOME=/home/durrea/.jdks/jbr-21.0.13.1 ./gradlew installDebug
```

También funciona desde Android Studio: abrir la carpeta, esperar el Gradle Sync y pulsar **Run**.

### 🇬🇧 English

Requirements: JDK 17+ (JBR 21 works) and the Android SDK.

```bash
cd OpenScan

# Build debug APK (output in app/build/outputs/apk/debug/)
JAVA_HOME=/home/durrea/.jdks/jbr-21.0.13.1 ./gradlew assembleDebug

# Install on the phone connected via USB
JAVA_HOME=/home/durrea/.jdks/jbr-21.0.13.1 ./gradlew installDebug
```

Android Studio also works: open the folder, wait for the Gradle Sync and hit **Run**.

---

## 🧰 Stack

`Kotlin` · `Jetpack Compose` · `Material 3` · `MVVM + StateFlow` · `CameraX` · `Room` · `Navigation Compose`

### Requirements / Requisitos

- Android 8.0+ (minSdk 26) · compileSdk/targetSdk 35
- JDK 17+ · Gradle wrapper incluido

## 🗂 Estructura / Structure

```
app/src/main/java/com/openscan/app/
├── core/        ImageProcessor, PdfGenerator, FileShare
├── data/        Room, FileStorage, DocumentRepository
├── domain/      Quad, ScanPage, ScanFilter, ScannedDocument
├── navigation/  OpenScanNavHost
└── ui/          theme, components, screens (home, camera, crop, editor, history)
```

## 🔒 Privacidad / Privacy

### 🇪🇸 Español
Todo se procesa en el dispositivo. Los PDFs viven en `filesDir/pdfs/` (privado de la app) y solo salen si tú los compartes. **Sin permiso `INTERNET` declarado.**

### 🇬🇧 English
Everything is processed on the device. PDFs live in `filesDir/pdfs/` (app-private) and only leave if you share them. **No `INTERNET` permission declared.**

---

## 📄 Licencia / License

[MIT](LICENSE) — haz fork, modifica y comparte. / fork, modify and share.

<div align="center">
  <sub>Hecho a mano en México · Built in Mexico — <a href="https://github.com/urreadiego0518-code">urreadiego0518-code</a></sub>
</div>

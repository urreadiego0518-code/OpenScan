# RECUPERACION.md — Docluma (Fase 1 + 1.1 + 1.2 + R-3)

## 1. Procedencia del código
- **Origen real recuperado:** `/tmp/OpenScan_audit` (copia de trabajo intacta de la sesión actual; no se reconstruyó código desde cero).
- **Respaldos verificados e intactos (sin modificar):**
  - `/tmp/OpenScan_backups_fase1` (pre-Fase 1)
  - `/tmp/OpenScan_backups_fase1_1` (pre-Fase 1.1)
  - `/tmp/OpenScan_backups_fase1_2` (pre-Fase 1.2)
  - `/tmp/OpenScan_backups_r3` (pre-corrección R-3)
- **Commit base de Git:** `5991d11` (`docs: agrega 6 capturas reales de la app y activa la galería del README`), rama `main`, sin commits ni pushes nuevos.

## 2. Etapas recuperadas (confirmadas en disco)
- **Fase 1:**
  - Caché LRU `core/BitmapCache.kt` (acotada a ~1/8 del heap, máx. 24 MB).
  - Optimización bilinear en `ImageProcessor.localMeanLuma()`.
  - Metadatos PDF actualizados a `/Creator (Docluma) /Producer (Docluma)` con zona horaria en `/CreationDate` (`PdfGenerator.kt`).
  - `values/strings.xml` (ES) y `values-en/strings.xml` (EN) con 36 claves simétricas + `ic_launcher_monochrome.xml`.
  - Limpieza de código muerto (`coil-compose`, `shareDir`/`shared/`, `renderThumbnail()`, import `Flow`, comentario Gradle 9.4+).
  - `AGENTS.md` y `docs/ESTADO_ACTUAL.md`.
- **Fase 1.1:**
  - `pdfMutex` en `DocumentRepository.kt` serializando `createDocument`, `rename`, `delete` y `recoverQuarantinedFiles`.
  - Cuarentena `.deleting` y recuperación conservadora (`RecoveryReport`), sin borrar archivos ambiguos ni huérfanos.
  - `DocumentDao.findByFileName()`.
  - Cancelación cooperativa en `ImageProcessor.renderPage()` + `PageImage.kt` (`ensureActive()` antes de `BitmapCache.put()` e `isActive` antes de actualizar UI, sin `recycle()` inseguro).
  - Separación de `cameraInitError` y `captureError` en `CameraScreen.kt`.
  - Conexión de las 36/36 claves `strings.xml` ES/EN.
- **Fase 1.2:**
  - **R-1:** `onDiagnostic` conectado a `android.util.Log` (`TAG = "DoclumaStorage"`) en `AppContainer.kt`.
  - **R-2:** `SessionViewModel.createCaptureFile()` y `releaseCaptureFile()` en `Dispatchers.IO`; `CameraScreen.capture()` off-main-thread.
  - **R-5:** comprobación periódica `if ((y and 63) == 0) checkCancelled()` en `ImageProcessor.localMeanLuma()`.
  - **R-6:** uso consistente de `.canonicalPath`.
  - **R-7:** pruebas fortalecidas de consistencia Room ↔ disco ↔ `.deleting` y symlinks.
- **Corrección R-3 (TOCTOU):**
  - `FileStorage.clearInactiveTemp()` enumera primero `cWorkDir.listFiles()` y, para cada archivo, verifica `cPath !in activeWorkPaths` y ejecuta `file.delete()` atómicamente dentro del mismo `synchronized(activeWorkPaths)`.
  - Hook `internal suspend fun clearInactiveTempForTest(onBeforeList, onAfterList)` para pruebas deterministas.
  - Pruebas en `FileStorageTest.kt`: `deterministicToctouAfterListFilesPreservesNewActiveFile()`, `deterministicToctouBeforeListFilesPreservesNewActiveFile()` y `concurrentNewWorkFileAndClearInactiveTempOnMultiThreadPool()`.

## 3. Archivos principales modificados / añadidos
- `app/build.gradle.kts`, `gradle/libs.versions.toml`, `gradle.properties`
- `app/src/main/java/com/openscan/app/AppContainer.kt`
- `app/src/main/java/com/openscan/app/OpenScanApp.kt`
- `app/src/main/java/com/openscan/app/core/BitmapCache.kt` (nuevo)
- `app/src/main/java/com/openscan/app/core/ImageProcessor.kt`
- `app/src/main/java/com/openscan/app/core/PdfGenerator.kt`
- `app/src/main/java/com/openscan/app/data/DocumentDao.kt`
- `app/src/main/java/com/openscan/app/data/DocumentRepository.kt`
- `app/src/main/java/com/openscan/app/data/FileStorage.kt`
- `app/src/main/java/com/openscan/app/navigation/OpenScanNavHost.kt`
- `app/src/main/java/com/openscan/app/ui/components/PageImage.kt`
- `app/src/main/java/com/openscan/app/ui/screens/camera/CameraScreen.kt`
- `app/src/main/java/com/openscan/app/ui/screens/editor/EditorScreen.kt`
- `app/src/main/java/com/openscan/app/ui/screens/editor/SessionViewModel.kt`
- `app/src/main/java/com/openscan/app/ui/screens/history/HistoryViewModel.kt`
- `app/src/main/java/com/openscan/app/ui/screens/home/HomeScreen.kt`
- `app/src/main/res/drawable/ic_launcher_monochrome.xml` (nuevo)
- `app/src/main/res/mipmap-anydpi/ic_launcher.xml`, `ic_launcher_round.xml`
- `app/src/main/res/values/strings.xml`, `app/src/main/res/values-en/strings.xml` (nuevo)
- `app/src/main/res/xml/file_paths.xml`
- `app/src/test/java/com/openscan/app/domain/QuadTest.kt` (nuevo)
- `app/src/test/java/com/openscan/app/core/DocumentUtilsTest.kt` (nuevo)
- `app/src/test/java/com/openscan/app/core/PdfGeneratorTest.kt` (nuevo)
- `app/src/test/java/com/openscan/app/data/DocumentRepositoryTest.kt` (nuevo)
- `app/src/test/java/com/openscan/app/data/FileStorageTest.kt` (nuevo)
- `AGENTS.md` (nuevo), `docs/ESTADO_ACTUAL.md` (nuevo), `RECUPERACION.md` (nuevo en el ZIP)

## 4. Verificación de no-regresiones
- `applicationId`: `com.openscan.app`
- `versionCode`: `1`
- `versionName`: `"1.0.0"`
- Permisos en `AndroidManifest.xml`: únicamente `CAMERA` (sin `INTERNET`)
- Firma: sin `signingConfigs` añadidos

## 5. Pruebas ejecutadas y pendientes
- **Ejecutadas realmente:** inspección de código/diff, verificación estática de `strings.xml` ES/EN (`36/36` usadas, `0` sin usar, `0` faltantes), verificación de existencia de todos los respaldos y generación íntegra de este ZIP.
- **Pendientes (no ejecutadas en este entorno):**
  - `./gradlew testDebugUnitTest`
  - `./gradlew lintDebug`
  - `./gradlew assembleDebug`
  - Pruebas manuales en dispositivo/emulador y benchmark de RAM/CPU de `localMeanLuma()`.

## 6. Limitaciones de la recuperación
- En este contenedor, `sdkmanager` no puede descargar Android SDK 35 debido a un error de *truststore* SSL del sistema (`javax.net.ssl.SSLException: the trustAnchors parameter must be non-empty`). No se modificaron `/etc` ni certificados.
- El ZIP excluye `.git`, `.gradle`, `.kotlin`, `build`, `app/build`, `.idea`, `local.properties`, keystores y APKs/AABs.
- El repositorio original `/tmp/OpenScan_audit` y los 4 respaldos no fueron modificados al generar este paquete.

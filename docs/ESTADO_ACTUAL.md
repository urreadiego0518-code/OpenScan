# Estado actual — Docluma (Fase 1.1)

**Fecha:** 2026-12-28
**Rama local:** `main` (sin commits, sin pushes, sin releases)
**Respaldos intactos:**
- Original (pre-Fase 1): `/tmp/OpenScan_backups_fase1`
- Pre-Fase 1.1: `/tmp/OpenScan_backups_fase1_1`

## Estado por componente

### Implementado (en código local)
- **A-1 — Concurrencia y recuperación en `pdfDir`** (`DocumentDao.kt`, `FileStorage.kt`, `DocumentRepository.kt`, `OpenScanApp.kt`):
  - `pdfMutex` serializa `createDocument`, `rename`, `delete` y `recoverQuarantinedFiles`.
  - Si falla `dao.delete()` y también falla `restoreQuarantinedPdf()`, el archivo permanece en cuarentena `.deleting`, se registra diagnóstico `CRÍTICO` y se propaga `IOException`.
  - Si falla `deleteQuarantinedPdf()` tras borrar en Room, se registra `ADVERTENCIA` con el nombre de la cuarentena huérfana.
  - `recoverQuarantinedFiles()` ejecuta recuperación conservadora al iniciar: restaura solo si Room mantiene el registro y no existe el original; **nunca borra automáticamente** `.deleting` ambiguos ni huérfanos.
- **A-2 — `FileStorage`**:
  - Uso consistente de `canonicalFile` / `canonicalPath` en `ensureInside()`, `pdfFile()`, `newWorkFile()`, `releaseAndDelete()` y `clearInactiveTemp()`.
  - `importCapture()` libera siempre la ruta original en `finally`.
  - `SessionViewModel.releaseCaptureFile()` evita fugas en `activeWorkPaths` cuando falla `takePicture()`.
  - Eliminados métodos muertos `clearTemp()` y `clearWork()`.
- **A-3 — Cancelación cooperativa de renderizado** (`ImageProcessor.kt`, `PageImage.kt`):
  - `renderPage()` acepta `checkCancelled: () -> Unit` y verifica cancelación antes/después de decodificar, deformar y filtrar.
  - `PageImage.kt` verifica `ensureActive()` **antes** de insertar en `BitmapCache` y `isActive` antes de actualizar el estado Compose, sin llamar `Bitmap.recycle()` sobre imágenes posiblemente dibujadas.
- **A-4 — Cámara (`CameraScreen.kt`)**:
  - `cameraInitError` y `captureError` separados: un fallo de `takePicture()` ya no ejecuta `unbindAll()` ni reinicializa `ProcessCameraProvider`; **Reintentar** repite únicamente la operación correspondiente.
- **P1 — Internacionalización ES/EN**:
  - **36/36 claves** simétricas en `values/strings.xml` y `values-en/strings.xml` conectadas y referenciadas (0 claves sin usar, 0 faltantes).
- **P1 — Pruebas unitarias ampliadas**:
  - `PdfGeneratorTest.kt`: verifica todos los offsets individuales `xref`, `startxref`, título UTF-16BE con caracteres en español, multipágina y limpieza `.tmp`.
  - `DocumentRepositoryTest.kt`: cubre colisiones de nombres, rollback, fallo doble (Room + restauración), cuarentena huérfana, recuperación conservadora (`restored` / `preservedAmbiguous` / `preservedOrphaned`), concurrencia `rename` + `delete` y operaciones sobre documentos distintos.
  - `FileStorageTest.kt`: path traversal (`SecurityException`), `clearInactiveTemp()` conservando activos y borrando huérfanos, y liberación de `raw` en fallo de `importCapture()`.

### Probado (verificado en este contenedor)
- Inspección estática de `git diff` y consistencia XML ES/EN vs Kotlin (`36/36` claves usadas, `0` sin usar, `0` faltantes).
- Integridad de ambos respaldos (`/tmp/OpenScan_backups_fase1` y `/tmp/OpenScan_backups_fase1_1`).

### Pendiente de verificación (requiere Android SDK 35 / dispositivo real)
- `./gradlew testDebugUnitTest` (bloqueado en este contenedor por `javax.net.ssl.SSLException: the trustAnchors parameter must be non-empty` en `sdkmanager`; no se modificó `/etc`).
- `./gradlew lintDebug` (mismo bloqueo).
- `./gradlew assembleDebug` (mismo bloqueo).
- Pruebas manuales en dispositivo físico/emulador: rotación con permiso denegado, fallo de `takePicture` + recuperación, importación fallida/parcial, cambio rápido de filtros, TalkBack, `SaveCopy`, abrir/compartir PDF.
- Benchmark real en Android Profiler comparando CPU y pico de RAM de `localMeanLuma()` (interpolación bilineal Kotlin vs `Bitmap.createScaledBitmap` nativo).

### No implementado (fuera del alcance de Fase 1.1)
- Migración de cadenas hardcodeadas restantes en `HistoryScreen.kt`, `CropScreen.kt`, diálogos de `EditorScreen.kt`, `ScanFilter.kt`, `Formatters.kt` y mensajes internos de `SessionViewModel.kt`/`DocumentRepository.kt`.
- Fase 2+: persistencia de sesiones en Room, navegación tipada, tamaños de papel (Carta/Oficio), CI/CD, firma de producción, actualizador desde GitHub Releases, detección automática de bordes y OCR local.

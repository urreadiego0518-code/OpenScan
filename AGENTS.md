# AGENTS.md — Docluma (antes OpenScan)

## Principios del proyecto
- **Privacidad y operación local:** no agregar `INTERNET` ni telemetría fuera de un *flavor* dedicado y aprobado explícitamente.
- **Identidad y compatibilidad:** no cambiar `applicationId` (`com.openscan.app`), claves de firma ni `versionCode`/`versionName` sin autorización expresa.
- **Cambios mínimos y verificables:** trabajar en fases pequeñas, crear respaldos antes de editar archivos críticos, no eliminar respaldos ni sobrescribir cambios previos.
- **Honestidad de pruebas:** nunca afirmar que una compilación o prueba pasó si no fue ejecutada realmente en el entorno.
- **Control de versiones:** no hacer `commit`, `push` ni publicar releases sin autorización explícita del propietario.

## Arquitectura actual
- `app/src/main/java/com/openscan/app/`
  - `core/`: `BitmapCache`, `DocumentUtils`, `FileShare`, `ImageProcessor`, `PdfGenerator`.
  - `data/`: `AppDatabase` (Room v1, esquema versionado en `app/schemas/`), `DocumentDao`, `DocumentEntity`, `DocumentRepository` (con rollback en `rename`/`delete`), `FileStorage` (con `activeWorkPaths` + `workMutex` + `ensureInside`).
  - `domain/`: modelos puros (`Quad`, `Corner`, `ScanFilter`, `ScanPage`, `ScannedDocument`).
  - `navigation/`: `OpenScanNavHost`.
  - `ui/`: pantallas Compose + Material 3 (`home`, `camera`, `crop`, `editor`, `history`) y `components` (`CornerCropView`, `PageImage`, `Formatters`).
- `app/src/test/java/com/openscan/app/`: pruebas unitarias JVM (`QuadTest`, `DocumentUtilsTest`, `PdfGeneratorTest`, `DocumentRepositoryTest`).

## Comandos esperados en entorno con Android SDK 35
```bash
./gradlew testDebugUnitTest
./gradlew lintDebug
./gradlew assembleDebug
```

package com.openscan.app.ui.screens.camera

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.util.Size
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openscan.app.R
import com.openscan.app.core.DocumentEdgeDetector
import com.openscan.app.domain.Quad
import com.openscan.app.ui.components.pagesLabel
import com.openscan.app.ui.screens.editor.SessionViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine

private suspend fun Context.awaitCameraProvider(): ProcessCameraProvider =
    suspendCoroutine { cont ->
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener(
            {
                try {
                    cont.resume(future.get())
                } catch (e: Exception) {
                    cont.resumeWithException(e)
                }
            },
            ContextCompat.getMainExecutor(this)
        )
    }

@Composable
fun CameraScreen(
    vm: SessionViewModel,
    onDone: () -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val state by vm.state.collectAsStateWithLifecycle()
    val pageCount = state.pages.size
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    val mainExecutor = remember(context) { ContextCompat.getMainExecutor(context) }

    fun cameraGranted() =
        ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    var hasPermission by remember { mutableStateOf(cameraGranted()) }
    var permissionAsked by rememberSaveable { mutableStateOf(false) }
    var autoCaptureEnabled by rememberSaveable { mutableStateOf(true) }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasPermission = granted
        permissionAsked = true
    }
    LaunchedEffect(Unit) {
        if (!hasPermission) permissionLauncher.launch(Manifest.permission.CAMERA)
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { hasPermission = cameraGranted() }

    val previewView = remember {
        PreviewView(context).apply { scaleType = PreviewView.ScaleType.FIT_CENTER }
    }
    val imageCapture = remember {
        ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY).build()
    }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    DisposableEffect(Unit) {
        onDispose { analysisExecutor.shutdownNow() }
    }

    val autoController = remember { AutoCaptureController() }
    var autoUi by remember { mutableStateOf(autoController.uiState) }

    LaunchedEffect(autoCaptureEnabled) {
        autoController.setEnabled(autoCaptureEnabled)
        autoUi = autoController.uiState
    }

    var camera by remember { mutableStateOf<Camera?>(null) }
    var cameraInitError by remember { mutableStateOf<String?>(null) }
    var captureError by remember { mutableStateOf<String?>(null) }
    var cameraRetryTick by remember { mutableStateOf(0) }
    var capturing by remember { mutableStateOf(false) }
    var flashOn by remember { mutableStateOf(false) }

    fun capture(isAutomatic: Boolean = false) {
        if (capturing || camera == null) return
        capturing = true
        autoController.onCaptureStarted()
        autoUi = autoController.uiState
        if (!isAutomatic) {
            autoController.onManualCapture(SystemClock.elapsedRealtime())
        }
        scope.launch {
            val file: File = try {
                vm.createCaptureFile()
            } catch (e: CancellationException) {
                capturing = false
                autoController.onCaptureFinished(SystemClock.elapsedRealtime())
                autoUi = autoController.uiState
                throw e
            } catch (_: Exception) {
                capturing = false
                autoController.onCaptureFinished(SystemClock.elapsedRealtime())
                autoUi = autoController.uiState
                captureError = context.getString(R.string.camera_error_capture)
                return@launch
            }
            val options = ImageCapture.OutputFileOptions.Builder(file).build()
            imageCapture.takePicture(
                options,
                mainExecutor,
                object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                        capturing = false
                        captureError = null
                        autoController.onCaptureFinished(SystemClock.elapsedRealtime())
                        autoUi = autoController.uiState
                        vm.addCapture(file)
                    }

                    override fun onError(exception: ImageCaptureException) {
                        capturing = false
                        vm.releaseCaptureFile(file)
                        autoController.onCaptureFinished(SystemClock.elapsedRealtime())
                        autoUi = autoController.uiState
                        captureError = context.getString(R.string.camera_error_capture)
                    }
                }
            )
        }
    }

    LaunchedEffect(hasPermission, cameraRetryTick) {
        if (!hasPermission) return@LaunchedEffect
        try {
            val provider = context.awaitCameraProvider()
            val preview = Preview.Builder().build()
            preview.setSurfaceProvider(previewView.surfaceProvider)

            @Suppress("DEPRECATION")
            val imageAnalysis = ImageAnalysis.Builder()
                .setTargetResolution(Size(640, 480))
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
                .also { analysis ->
                    analysis.setAnalyzer(analysisExecutor) { image ->
                        try {
                            val detection = DocumentEdgeDetector.detect(image)
                            val now = SystemClock.elapsedRealtime()
                            mainExecutor.execute {
                                val shouldTrigger = autoController.onFrame(detection, now)
                                autoUi = autoController.uiState
                                if (shouldTrigger && !capturing) {
                                    capture(isAutomatic = true)
                                }
                            }
                        } catch (_: Exception) {
                            // Si falla el análisis de un frame, se continúa sin afectar la captura manual.
                        } finally {
                            image.close()
                        }
                    }
                }

            provider.unbindAll()
            camera = provider.bindToLifecycle(
                lifecycleOwner,
                CameraSelector.DEFAULT_BACK_CAMERA,
                preview,
                imageCapture,
                imageAnalysis
            )
            cameraInitError = null
            try {
                awaitCancellation()
            } finally {
                imageAnalysis.clearAnalyzer()
                provider.unbindAll()
                camera = null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            cameraInitError = context.getString(R.string.camera_error_init)
        }
    }

    LaunchedEffect(flashOn) {
        imageCapture.flashMode = if (flashOn) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF
    }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            vm.consumeMessage()
        }
    }

    val leave: () -> Unit = { if (pageCount > 0) onDone() else onClose() }
    BackHandler { leave() }

    Scaffold(
        containerColor = Color.Black,
        contentColor = Color.White,
        snackbarHost = { SnackbarHost(snackbar) }
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (hasPermission) {
                AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
                DocumentOverlay(
                    quad = autoUi.detectedQuad,
                    phase = autoUi.phase,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                PermissionRationale(
                    askedBefore = permissionAsked,
                    onRequest = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                    onOpenSettings = {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                                .setData(Uri.fromParts("package", context.packageName, null))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    },
                    onBack = leave
                )
            }

            // Barra superior: cerrar, toggle auto/manual, flash
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp)
                    .align(Alignment.TopCenter),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = leave) {
                    Icon(Icons.Filled.Close, stringResource(R.string.camera_close), tint = Color.White)
                }

                if (hasPermission) {
                    FilterChip(
                        selected = autoCaptureEnabled,
                        onClick = { autoCaptureEnabled = !autoCaptureEnabled },
                        leadingIcon = {
                            Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        label = {
                            Text(
                                stringResource(
                                    if (autoCaptureEnabled) R.string.camera_auto_on else R.string.camera_auto_off
                                )
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = scheme.tertiary.copy(alpha = 0.85f),
                            selectedLabelColor = scheme.onTertiary,
                            selectedLeadingIconColor = scheme.onTertiary,
                            containerColor = Color.Black.copy(alpha = 0.55f),
                            labelColor = Color.White,
                            iconColor = Color.White
                        )
                    )
                }

                if (camera?.cameraInfo?.hasFlashUnit() == true) {
                    IconButton(onClick = { flashOn = !flashOn }) {
                        Icon(
                            if (flashOn) Icons.Filled.FlashOn else Icons.Filled.FlashOff,
                            stringResource(if (flashOn) R.string.camera_flash_on else R.string.camera_flash_off),
                            tint = Color.White
                        )
                    }
                } else {
                    Box(Modifier.size(48.dp))
                }
            }

            // Indicador visual del estado de detección
            if (hasPermission) {
                val statusText = when {
                    capturing -> stringResource(R.string.camera_status_capturing)
                    !autoCaptureEnabled -> stringResource(R.string.camera_status_manual)
                    autoUi.phase == AutoCapturePhase.READY -> stringResource(R.string.camera_status_ready)
                    autoUi.phase == AutoCapturePhase.STABILIZING -> stringResource(R.string.camera_status_hold_still)
                    autoUi.phase == AutoCapturePhase.COOLDOWN -> stringResource(R.string.camera_status_captured)
                    else -> stringResource(R.string.camera_status_searching)
                }
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = Color.Black.copy(alpha = 0.62f),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 64.dp)
                ) {
                    Text(
                        statusText,
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }
            }

            cameraInitError?.let { err ->
                ErrorOverlay(
                    message = err,
                    onDismiss = { cameraInitError = null },
                    onRetry = {
                        cameraInitError = null
                        cameraRetryTick++
                    },
                    modifier = Modifier.align(Alignment.Center)
                )
            }

            captureError?.let { err ->
                ErrorOverlay(
                    message = err,
                    onDismiss = { captureError = null },
                    onRetry = {
                        captureError = null
                        capture(isAutomatic = false)
                    },
                    modifier = Modifier.align(Alignment.Center)
                )
            }

            if (hasPermission) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 20.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (state.lastCapturedPage != null) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = Color.Black.copy(alpha = 0.62f)
                        ) {
                            TextButton(onClick = {
                                vm.retakeLastCapture()
                                autoController.reset()
                                autoUi = autoController.uiState
                            }) {
                                Icon(
                                    Icons.Outlined.Refresh,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    " " + stringResource(R.string.camera_retake_last),
                                    color = Color.White
                                )
                            }
                        }
                    }

                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            if (pageCount > 0) {
                                Surface(shape = RoundedCornerShape(12.dp), color = Color.White.copy(alpha = 0.18f)) {
                                    Text(
                                        pagesLabel(pageCount),
                                        color = Color.White,
                                        style = MaterialTheme.typography.labelLarge,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                    )
                                }
                            }
                        }
                        Box(
                            Modifier
                                .size(80.dp)
                                .border(4.dp, Color.White, CircleShape)
                                .padding(8.dp)
                                .clip(CircleShape)
                                .background(if (capturing) Color.Gray else scheme.tertiary)
                                .clickable(
                                    enabled = !capturing && camera != null,
                                    onClickLabel = stringResource(R.string.camera_take_photo)
                                ) { capture(isAutomatic = false) },
                            contentAlignment = Alignment.Center
                        ) {
                            if (capturing) {
                                CircularProgressIndicator(Modifier.size(28.dp), color = Color.White, strokeWidth = 3.dp)
                            }
                        }
                        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                            Button(
                                onClick = onDone,
                                enabled = pageCount > 0,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = scheme.primary,
                                    contentColor = scheme.onPrimary
                                )
                            ) {
                                Icon(Icons.Filled.Check, null, Modifier.size(18.dp))
                                Text(" " + stringResource(R.string.camera_done))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DocumentOverlay(
    quad: Quad?,
    phase: AutoCapturePhase,
    modifier: Modifier = Modifier
) {
    if (quad == null) return
    val strokeColor = when (phase) {
        AutoCapturePhase.READY, AutoCapturePhase.CAPTURING -> Color(0xFF22C55E)
        AutoCapturePhase.STABILIZING -> Color(0xFFF59E0B)
        AutoCapturePhase.COOLDOWN -> Color(0xFF38BDF8)
        else -> Color.White.copy(alpha = 0.75f)
    }
    val fillColor = strokeColor.copy(alpha = 0.14f)

    Canvas(modifier = modifier) {
        val pts = quad.toList().map { Offset(it.x * size.width, it.y * size.height) }
        val path = Path().apply {
            moveTo(pts[0].x, pts[0].y)
            lineTo(pts[1].x, pts[1].y)
            lineTo(pts[2].x, pts[2].y)
            lineTo(pts[3].x, pts[3].y)
            close()
        }
        drawPath(path, color = fillColor)
        drawPath(path, color = strokeColor, style = Stroke(width = 6f))
        pts.forEach { corner ->
            drawCircle(color = strokeColor, radius = 12f, center = corner)
        }
    }
}

@Composable
private fun ErrorOverlay(
    message: String,
    onDismiss: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color.Black.copy(alpha = 0.82f),
        modifier = modifier.padding(32.dp)
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(message, color = Color.White, textAlign = TextAlign.Center)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.camera_dismiss), color = Color.White)
                }
                Button(onClick = onRetry) {
                    Text(stringResource(R.string.camera_retry))
                }
            }
        }
    }
}

@Composable
private fun PermissionRationale(
    askedBefore: Boolean,
    onRequest: () -> Unit,
    onOpenSettings: () -> Unit,
    onBack: () -> Unit
) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            stringResource(R.string.camera_perm_title),
            style = MaterialTheme.typography.titleLarge,
            color = Color.White,
            textAlign = TextAlign.Center
        )
        Text(
            stringResource(R.string.camera_perm_body),
            color = Color.White.copy(alpha = 0.8f),
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(vertical = 16.dp)
        )
        Button(onClick = onRequest) { Text(stringResource(R.string.camera_perm_grant)) }
        if (askedBefore) {
            TextButton(onClick = onOpenSettings) { Text(stringResource(R.string.camera_perm_settings)) }
        }
        TextButton(onClick = onBack) { Text(stringResource(R.string.camera_back)) }
    }
}

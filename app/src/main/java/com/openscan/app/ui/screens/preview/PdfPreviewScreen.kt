package com.openscan.app.ui.screens.preview

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openscan.app.R
import com.openscan.app.core.FileShare
import com.openscan.app.core.formatFileSize
import com.openscan.app.domain.ScannedDocument
import com.openscan.app.ui.components.pagesLabel
import com.openscan.app.ui.screens.editor.ExportState
import com.openscan.app.ui.screens.editor.PreviewState
import com.openscan.app.ui.screens.editor.SessionViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.min
import kotlin.math.roundToInt

private class PdfRendererHandle(
    private val descriptor: ParcelFileDescriptor,
    val renderer: PdfRenderer
) {
    val pageCount: Int get() = renderer.pageCount

    fun renderPage(index: Int, maxWidth: Int = 1400): Bitmap? {
        if (index !in 0 until pageCount) return null
        return synchronized(this) {
            renderer.openPage(index).use { page ->
                val scale = min(2f, maxWidth.toFloat() / page.width.coerceAtLeast(1))
                val w = (page.width * scale).roundToInt().coerceAtLeast(1)
                val h = (page.height * scale).roundToInt().coerceAtLeast(1)
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                bmp.eraseColor(Color.WHITE)
                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bmp
            }
        }
    }

    fun close() {
        synchronized(this) {
            try {
                renderer.close()
            } finally {
                descriptor.close()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfPreviewScreen(
    vm: SessionViewModel,
    onBackToOrganizer: () -> Unit,
    onFinished: () -> Unit
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val preview by vm.previewPdf.collectAsStateWithLifecycle()
    val export by vm.export.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme

    var docName by rememberSaveable { mutableStateOf(vm.suggestedName()) }
    var saveSource by remember { mutableStateOf<File?>(null) }

    val saveCopy = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        val source = saveSource
        if (uri != null && source != null) {
            scope.launch {
                val ok = FileShare.saveCopy(context, source, uri)
                Toast.makeText(
                    context,
                    context.getString(if (ok) R.string.editor_save_copy_ok else R.string.editor_save_copy_fail),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    LaunchedEffect(state.sessionRevision, state.pages.size) {
        if (state.pages.isNotEmpty()) {
            vm.ensurePreviewPdf()
        }
    }

    val exporting = export is ExportState.Running
    BackHandler(enabled = !exporting) {
        if (preview is PreviewState.Generating) vm.cancelPreview()
        onBackToOrganizer()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.preview_title)) },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            if (preview is PreviewState.Generating) vm.cancelPreview()
                            onBackToOrganizer()
                        },
                        enabled = !exporting
                    ) {
                        Icon(
                            Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.preview_back_organizer)
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                when (val p = preview) {
                    PreviewState.Idle -> CircularProgressIndicator()

                    is PreviewState.Generating -> {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(24.dp)
                        ) {
                            CircularProgressIndicator()
                            Text(
                                stringResource(R.string.preview_generating, p.done, p.total),
                                style = MaterialTheme.typography.bodyMedium
                            )
                            LinearProgressIndicator(
                                progress = { if (p.total == 0) 0f else p.done.toFloat() / p.total },
                                modifier = Modifier.fillMaxWidth()
                            )
                            TextButton(onClick = {
                                vm.cancelPreview()
                                onBackToOrganizer()
                            }) {
                                Text(stringResource(R.string.common_cancel))
                            }
                        }
                    }

                    is PreviewState.Failed -> {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(24.dp)
                        ) {
                            Text(
                                p.message,
                                color = scheme.error,
                                textAlign = TextAlign.Center
                            )
                            Button(onClick = { vm.ensurePreviewPdf(force = true) }) {
                                Text(stringResource(R.string.camera_retry))
                            }
                        }
                    }

                    is PreviewState.Ready -> {
                        PdfPagerViewer(file = p.file)
                    }
                }
            }

            Surface(
                tonalElevation = 2.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = docName,
                        onValueChange = { docName = it },
                        singleLine = true,
                        label = { Text(stringResource(R.string.preview_name_label)) },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !exporting
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onBackToOrganizer,
                            enabled = !exporting,
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text(stringResource(R.string.preview_edit_order))
                        }

                        Button(
                            onClick = { vm.exportPdf(docName) },
                            enabled = preview is PreviewState.Ready && !exporting,
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = scheme.tertiary,
                                contentColor = scheme.onTertiary
                            )
                        ) {
                            Icon(Icons.Outlined.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text("  " + stringResource(R.string.preview_save_pdf))
                        }
                    }
                }
            }
        }
    }

    when (val e = export) {
        ExportState.Idle -> Unit

        is ExportState.Running -> AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(R.string.preview_saving_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    LinearProgressIndicator(
                        progress = { if (e.total == 0) 0f else e.done.toFloat() / e.total },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(stringResource(R.string.preview_generating, e.done, e.total))
                }
            },
            confirmButton = {
                TextButton(onClick = vm::cancelExport) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )

        is ExportState.Done -> PreviewExportDoneDialog(
            document = e.document,
            onOpen = {
                val file = vm.fileFor(e.document)
                if (file == null || !FileShare.openPdf(context, file)) {
                    Toast.makeText(context, context.getString(R.string.preview_no_viewer), Toast.LENGTH_LONG).show()
                }
            },
            onShare = {
                val file = vm.fileFor(e.document)
                if (file == null || !FileShare.sharePdf(context, file, e.document.name)) {
                    Toast.makeText(context, context.getString(R.string.preview_share_fail), Toast.LENGTH_LONG).show()
                }
            },
            onSaveCopy = {
                val file = vm.fileFor(e.document)
                if (file != null) {
                    saveSource = file
                    saveCopy.launch(file.name)
                } else {
                    Toast.makeText(context, context.getString(R.string.editor_save_copy_missing), Toast.LENGTH_LONG).show()
                }
            },
            onFinish = {
                vm.clearSession()
                onFinished()
            }
        )

        is ExportState.Failed -> AlertDialog(
            onDismissRequest = vm::dismissExport,
            title = { Text(stringResource(R.string.preview_save_failed)) },
            text = { Text(e.message) },
            confirmButton = {
                TextButton(onClick = vm::dismissExport) {
                    Text(stringResource(R.string.camera_dismiss))
                }
            }
        )
    }
}

@Composable
private fun PdfPagerViewer(file: File) {
    val handle = remember(file.absolutePath, file.lastModified()) {
        runCatching {
            val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            PdfRendererHandle(fd, PdfRenderer(fd))
        }.getOrNull()
    }

    DisposableEffect(handle) {
        onDispose { handle?.close() }
    }

    if (handle == null || handle.pageCount == 0) {
        Text(
            stringResource(R.string.preview_render_error),
            color = MaterialTheme.colorScheme.error,
            textAlign = TextAlign.Center
        )
        return
    }

    val pagerState = rememberPagerState(pageCount = { handle.pageCount })

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) { pageIndex ->
            var bitmap by remember(handle, pageIndex) { mutableStateOf<Bitmap?>(null) }
            LaunchedEffect(handle, pageIndex) {
                bitmap = withContext(Dispatchers.Default) {
                    runCatching { handle.renderPage(pageIndex) }.getOrNull()
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 4.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer),
                contentAlignment = Alignment.Center
            ) {
                val bmp = bitmap
                if (bmp != null && !bmp.isRecycled) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = stringResource(
                            R.string.preview_page_indicator,
                            pageIndex + 1,
                            handle.pageCount
                        ),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(8.dp)
                    )
                } else {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.dp)
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.secondaryContainer
        ) {
            Text(
                stringResource(
                    R.string.preview_page_indicator,
                    pagerState.currentPage + 1,
                    handle.pageCount
                ),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )
        }
    }
}

@Composable
private fun PreviewExportDoneDialog(
    document: ScannedDocument,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onSaveCopy: () -> Unit,
    onFinish: () -> Unit
) {
    AlertDialog(
        onDismissRequest = {},
        icon = { Icon(Icons.Outlined.CheckCircle, null, tint = MaterialTheme.colorScheme.tertiary) },
        title = { Text(stringResource(R.string.preview_done_title), textAlign = TextAlign.Center) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(document.name, style = MaterialTheme.typography.titleMedium)
                Text(
                    "${pagesLabel(document.pageCount)} · ${formatFileSize(document.sizeBytes)}.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FilledTonalButton(onClick = onOpen, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.preview_action_open))
                }
                FilledTonalButton(onClick = onShare, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.preview_action_share))
                }
                FilledTonalButton(onClick = onSaveCopy, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.preview_action_save_copy))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onFinish) {
                Text(stringResource(R.string.camera_done))
            }
        }
    )
}

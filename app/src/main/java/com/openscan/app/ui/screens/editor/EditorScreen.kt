package com.openscan.app.ui.screens.editor

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Rotate90DegreesCw
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openscan.app.R
import com.openscan.app.core.FileShare
import com.openscan.app.core.formatFileSize
import com.openscan.app.domain.ScanFilter
import com.openscan.app.domain.ScannedDocument
import com.openscan.app.ui.components.PageImage
import com.openscan.app.ui.components.pagesLabel
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    vm: SessionViewModel,
    onBack: () -> Unit,
    onCrop: (pageId: String) -> Unit,
    onAddFromCamera: () -> Unit,
    onOpenOrganizer: () -> Unit,
    onOpenPreview: () -> Unit,
    onFinished: () -> Unit
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val export by vm.export.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val scheme = MaterialTheme.colorScheme

    var showDiscard by remember { mutableStateOf(false) }
    var saveSource by remember { mutableStateOf<File?>(null) }

    val pages = state.pages
    val selected = state.selectedPage
    val exporting = export is ExportState.Running

    val pickImages = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        if (uris.isNotEmpty()) vm.importUris(uris)
    }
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

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            vm.consumeMessage()
        }
    }

    val requestLeave: () -> Unit = { if (pages.isNotEmpty()) showDiscard = true else onBack() }
    BackHandler(enabled = !exporting) { requestLeave() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (pages.isEmpty()) stringResource(R.string.editor_title_empty)
                        else stringResource(R.string.editor_title_pages, pages.size)
                    )
                },
                navigationIcon = {
                    IconButton(onClick = requestLeave) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.camera_back))
                    }
                },
                actions = {
                    if (pages.isNotEmpty()) {
                        IconButton(onClick = onOpenOrganizer) {
                            Icon(Icons.Outlined.GridView, stringResource(R.string.editor_open_organizer))
                        }
                    }
                    IconButton(onClick = onAddFromCamera) {
                        Icon(Icons.Outlined.CameraAlt, stringResource(R.string.editor_add_camera))
                    }
                    IconButton(onClick = {
                        pickImages.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }) {
                        Icon(Icons.Outlined.PhotoLibrary, stringResource(R.string.editor_add_gallery))
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbar) }
    ) { padding ->
        if (pages.isEmpty() || selected == null) {
            EmptyEditor(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                importing = state.isImporting,
                onCamera = onAddFromCamera,
                onGallery = {
                    pickImages.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
            )
        } else {
            val listState = rememberLazyListState()
            LaunchedEffect(state.selectedIndex) {
                if (state.selectedIndex >= 0) listState.animateScrollToItem(state.selectedIndex)
            }
            val index = state.selectedIndex

            Column(
                Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(scheme.surfaceContainer)
                ) {
                    PageImage(
                        page = selected,
                        maxSide = 1200,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(8.dp)
                    )
                    if (state.isImporting) {
                        CircularProgressIndicator(
                            Modifier
                                .align(Alignment.TopEnd)
                                .padding(12.dp)
                                .size(22.dp),
                            strokeWidth = 2.dp
                        )
                    }
                }

                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    ActionItem(Icons.Outlined.Crop, stringResource(R.string.editor_crop)) { onCrop(selected.id) }
                    ActionItem(Icons.Outlined.Rotate90DegreesCw, stringResource(R.string.editor_rotate)) { vm.rotate(selected.id) }
                    ActionItem(
                        icon = Icons.AutoMirrored.Outlined.ArrowBack,
                        label = stringResource(R.string.editor_move_short),
                        contentDescription = stringResource(R.string.editor_move_left),
                        enabled = index > 0
                    ) { vm.move(selected.id, -1) }
                    ActionItem(
                        icon = Icons.AutoMirrored.Outlined.ArrowForward,
                        label = stringResource(R.string.editor_move_short),
                        contentDescription = stringResource(R.string.editor_move_right),
                        enabled = index < pages.lastIndex
                    ) { vm.move(selected.id, +1) }
                    ActionItem(Icons.Outlined.Delete, stringResource(R.string.editor_delete)) { vm.delete(selected.id) }
                }

                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ScanFilter.entries.forEach { filter ->
                        FilterChip(
                            selected = selected.filter == filter,
                            onClick = { vm.setFilter(selected.id, filter) },
                            label = { Text(filter.label) }
                        )
                    }
                    TextButton(onClick = { vm.setFilterForAll(selected.filter) }) {
                        Text(stringResource(R.string.editor_apply_all))
                    }
                }

                LazyRow(
                    state = listState,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    itemsIndexed(pages, key = { _, p -> p.id }) { i, page ->
                        val isSelected = page.id == selected.id
                        Box(
                            Modifier
                                .size(width = 72.dp, height = 96.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.White)
                                .border(
                                    if (isSelected) 3.dp else 1.dp,
                                    if (isSelected) scheme.primary else scheme.outlineVariant,
                                    RoundedCornerShape(10.dp)
                                )
                                .clickable { vm.select(page.id) }
                        ) {
                            PageImage(
                                page = page,
                                maxSide = 320,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(2.dp)
                            )
                            Surface(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(4.dp),
                                shape = RoundedCornerShape(6.dp),
                                color = scheme.primary
                            ) {
                                Text(
                                    "${i + 1}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = scheme.onPrimary,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }
                }

                Button(
                    onClick = onOpenPreview,
                    enabled = !exporting,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .height(56.dp),
                    shape = RoundedCornerShape(18.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = scheme.tertiary,
                        contentColor = scheme.onTertiary
                    )
                ) {
                    Icon(Icons.Outlined.PictureAsPdf, null)
                    Text(
                        "  " + stringResource(R.string.editor_preview_pdf, pagesLabel(pages.size)),
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }
        }
    }

    if (showDiscard) {
        AlertDialog(
            onDismissRequest = { showDiscard = false },
            title = { Text(stringResource(R.string.editor_discard_title)) },
            text = { Text(stringResource(R.string.editor_discard_body, pagesLabel(pages.size))) },
            confirmButton = {
                TextButton(onClick = {
                    showDiscard = false
                    vm.clearSession()
                    onBack()
                }) { Text(stringResource(R.string.editor_discard_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showDiscard = false }) {
                    Text(stringResource(R.string.editor_discard_keep))
                }
            }
        )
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

        is ExportState.Done -> ExportDoneDialog(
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
private fun ExportDoneDialog(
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
        confirmButton = { TextButton(onClick = onFinish) { Text(stringResource(R.string.camera_done)) } }
    )
}

@Composable
private fun ActionItem(
    icon: ImageVector,
    label: String,
    contentDescription: String = label,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        IconButton(onClick = onClick, enabled = enabled) { Icon(icon, contentDescription = contentDescription) }
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun EmptyEditor(modifier: Modifier, importing: Boolean, onCamera: () -> Unit, onGallery: () -> Unit) {
    Column(
        modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        if (importing) {
            CircularProgressIndicator()
            Text(stringResource(R.string.home_importing), modifier = Modifier.padding(top = 16.dp))
        } else {
            Text(stringResource(R.string.organizer_empty), style = MaterialTheme.typography.titleLarge)
            Text(
                stringResource(R.string.editor_empty_body),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(vertical = 12.dp)
            )
            Button(onClick = onCamera) { Text(stringResource(R.string.camera_take_photo)) }
            TextButton(onClick = onGallery) { Text(stringResource(R.string.home_import)) }
        }
    }
}

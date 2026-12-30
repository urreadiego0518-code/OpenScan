package com.openscan.app.ui.screens.organizer

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DragIndicator
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openscan.app.R
import com.openscan.app.domain.ScanPage
import com.openscan.app.ui.components.PageImage
import com.openscan.app.ui.screens.editor.SessionViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OrganizerScreen(
    vm: SessionViewModel,
    onBack: () -> Unit,
    onPreviewPdf: () -> Unit
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val pages = state.pages
    val gridState = rememberLazyGridState()
    val scheme = MaterialTheme.colorScheme

    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragOffsetX by remember { mutableFloatStateOf(0f) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    var pagePendingDelete by remember { mutableStateOf<ScanPage?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.organizer_title))
                        Text(
                            text = if (pages.size == 1) {
                                stringResource(R.string.organizer_count_one)
                            } else {
                                stringResource(R.string.organizer_count_many, pages.size)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.organizer_back)
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (pages.isEmpty()) {
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        stringResource(R.string.organizer_empty),
                        style = MaterialTheme.typography.bodyLarge,
                        color = scheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                Text(
                    stringResource(R.string.organizer_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )

                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 148.dp),
                    state = gridState,
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    itemsIndexed(pages, key = { _, page -> page.id }) { index, page ->
                        val isDragging = draggingId == page.id
                        val cardLabel = stringResource(R.string.organizer_page_desc, index + 1, pages.size)

                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = scheme.surfaceContainer),
                            elevation = CardDefaults.cardElevation(defaultElevation = if (isDragging) 8.dp else 1.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .zIndex(if (isDragging) 1f else 0f)
                                .graphicsLayer {
                                    if (isDragging) {
                                        translationX = dragOffsetX
                                        translationY = dragOffsetY
                                        scaleX = 1.04f
                                        scaleY = 1.04f
                                    }
                                }
                                .border(
                                    width = if (isDragging) 2.dp else 1.dp,
                                    color = if (isDragging) scheme.primary else scheme.outlineVariant,
                                    shape = RoundedCornerShape(14.dp)
                                )
                                .pointerInput(page.id) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = {
                                            draggingId = page.id
                                            dragOffsetX = 0f
                                            dragOffsetY = 0f
                                        },
                                        onDragEnd = {
                                            draggingId = null
                                            dragOffsetX = 0f
                                            dragOffsetY = 0f
                                        },
                                        onDragCancel = {
                                            draggingId = null
                                            dragOffsetX = 0f
                                            dragOffsetY = 0f
                                        },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            dragOffsetX += dragAmount.x
                                            dragOffsetY += dragAmount.y

                                            val layoutInfo = gridState.layoutInfo
                                            val currentItem = layoutInfo.visibleItemsInfo
                                                .firstOrNull { it.key == page.id } ?: return@detectDragGesturesAfterLongPress
                                            val centerX = currentItem.offset.x + currentItem.size.width / 2f + dragOffsetX
                                            val centerY = currentItem.offset.y + currentItem.size.height / 2f + dragOffsetY

                                            val targetItem = layoutInfo.visibleItemsInfo.firstOrNull { item ->
                                                item.key != page.id &&
                                                    centerX in item.offset.x.toFloat()..(item.offset.x + item.size.width).toFloat() &&
                                                    centerY in item.offset.y.toFloat()..(item.offset.y + item.size.height).toFloat()
                                            }
                                            if (targetItem != null) {
                                                vm.moveTo(page.id, targetItem.index)
                                                dragOffsetX -= (targetItem.offset.x - currentItem.offset.x)
                                                dragOffsetY -= (targetItem.offset.y - currentItem.offset.y)
                                            }
                                        }
                                    )
                                }
                                .semantics { contentDescription = cardLabel }
                        ) {
                            Column(modifier = Modifier.padding(8.dp)) {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(0.75f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color.White)
                                ) {
                                    PageImage(
                                        page = page,
                                        maxSide = 280,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(4.dp)
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = scheme.primary,
                                        modifier = Modifier
                                            .align(Alignment.TopStart)
                                            .padding(6.dp)
                                    ) {
                                        Text(
                                            text = "${index + 1}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = scheme.onPrimary,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                        )
                                    }
                                    Icon(
                                        imageVector = Icons.Outlined.DragIndicator,
                                        contentDescription = stringResource(R.string.organizer_drag_handle),
                                        tint = scheme.onSurfaceVariant,
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(4.dp)
                                            .size(20.dp)
                                    )
                                }

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    IconButton(
                                        onClick = { vm.move(page.id, -1) },
                                        enabled = index > 0,
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(
                                            Icons.Outlined.ArrowUpward,
                                            contentDescription = stringResource(R.string.organizer_move_earlier, index + 1),
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    IconButton(
                                        onClick = { vm.move(page.id, +1) },
                                        enabled = index < pages.lastIndex,
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(
                                            Icons.Outlined.ArrowDownward,
                                            contentDescription = stringResource(R.string.organizer_move_later, index + 1),
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    IconButton(
                                        onClick = { pagePendingDelete = page },
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(
                                            Icons.Outlined.Delete,
                                            contentDescription = stringResource(R.string.organizer_delete_page, index + 1),
                                            tint = scheme.error,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Button(
                onClick = onPreviewPdf,
                enabled = pages.isNotEmpty(),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .height(54.dp),
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = scheme.tertiary,
                    contentColor = scheme.onTertiary
                )
            ) {
                Icon(Icons.Outlined.PictureAsPdf, contentDescription = null)
                Text(
                    "  " + stringResource(R.string.organizer_preview_pdf),
                    style = MaterialTheme.typography.titleMedium
                )
            }
        }
    }

    pagePendingDelete?.let { target ->
        val num = pages.indexOfFirst { it.id == target.id } + 1
        AlertDialog(
            onDismissRequest = { pagePendingDelete = null },
            title = { Text(stringResource(R.string.organizer_delete_confirm_title)) },
            text = { Text(stringResource(R.string.organizer_delete_confirm_body, num)) },
            confirmButton = {
                TextButton(onClick = {
                    vm.delete(target.id)
                    pagePendingDelete = null
                }) {
                    Text(stringResource(R.string.editor_delete), color = scheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pagePendingDelete = null }) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }
}

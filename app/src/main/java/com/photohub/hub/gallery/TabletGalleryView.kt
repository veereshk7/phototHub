package com.photohub.hub.gallery

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.ViewCompact
import androidx.compose.material.icons.filled.ViewModule
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.photohub.core.deletion.MediaDeletionManager
import com.photohub.core.discovery.QrCodeUtils
import com.photohub.core.gallery.VaultMediaItem
import com.photohub.ui.util.OrientationMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.net.URLEncoder

enum class MediaFilter(val label: String) {
    ALL("All"),
    PHOTOS("Photos"),
    VIDEOS("Videos")
}

enum class GridDensity(val label: String, val minSizeDp: Dp) {
    COMPACT("Compact", 104.dp),
    COMFORTABLE("Normal", 148.dp),
    LARGE("Large", 210.dp);

    fun next(): GridDensity = when (this) {
        COMPACT -> COMFORTABLE
        COMFORTABLE -> LARGE
        LARGE -> COMPACT
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TabletGalleryView(
    items: List<VaultMediaItem>,
    storageDir: File,
    isServerRunning: Boolean,
    localIp: String,
    orientationMode: OrientationMode,
    activeFilter: MediaFilter,
    onActiveFilterChange: (MediaFilter) -> Unit,
    selectedMediaIndex: Int?,
    onSelectedMediaIndexChange: (Int?) -> Unit,
    onToggleServer: () -> Unit,
    onRotateScreen: () -> Unit,
    onSetOrientationMode: (OrientationMode) -> Unit,
    onRefresh: () -> Unit,
    externalQrTrigger: Int = 0
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var gridDensity by rememberSaveable { mutableStateOf(GridDensity.COMFORTABLE) }
    var showQrSheet by rememberSaveable { mutableStateOf(false) }
    var isRefreshing by remember { mutableStateOf(false) }

    LaunchedEffect(externalQrTrigger) {
        if (externalQrTrigger > 0) {
            showQrSheet = true
        }
    }

    val filteredItems = remember(items, activeFilter) {
        when (activeFilter) {
            MediaFilter.ALL -> items
            MediaFilter.PHOTOS -> items.filter { !it.isVideo }
            MediaFilter.VIDEOS -> items.filter { it.isVideo }
        }
    }

    if (selectedMediaIndex != null && filteredItems.isNotEmpty()) {
        MediaDetailViewer(
            items = filteredItems,
            initialIndex = selectedMediaIndex.coerceIn(0, filteredItems.lastIndex),
            orientationMode = orientationMode,
            onRotateScreen = onRotateScreen,
            onSetOrientationMode = onSetOrientationMode,
            onClose = { onSelectedMediaIndexChange(null) }
        )
        return
    }

    val freeSpaceText = remember(items, storageDir) {
        if (!storageDir.exists()) storageDir.mkdirs()
        MediaDeletionManager.formatBytes(storageDir.usableSpace)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
    ) {
        // Single slim, airy filter row — keeps focus on the photos
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 2.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MediaFilter.entries.forEach { filter ->
                    FilterChip(
                        selected = activeFilter == filter,
                        onClick = { onActiveFilterChange(filter) },
                        label = { Text(filter.label) },
                        shape = CircleShape
                    )
                }
            }

            if (items.isNotEmpty()) {
                val countLabel = if (items.size == 1) "1 item" else "${items.size} items"
                Text(
                    text = "$countLabel • $freeSpaceText free",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )
            }

            IconButton(onClick = { gridDensity = gridDensity.next() }) {
                Icon(
                    imageVector = when (gridDensity) {
                        GridDensity.COMPACT -> Icons.Default.ViewCompact
                        GridDensity.COMFORTABLE -> Icons.Default.ViewModule
                        GridDensity.LARGE -> Icons.Default.GridView
                    },
                    contentDescription = "Grid size: ${gridDensity.label}",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Gallery Content with Pull-to-Refresh
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = {
                coroutineScope.launch {
                    isRefreshing = true
                    onRefresh()
                    delay(450)
                    isRefreshing = false
                }
            },
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            if (filteredItems.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.widthIn(max = 380.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.size(64.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = when (activeFilter) {
                                        MediaFilter.VIDEOS -> Icons.Default.Videocam
                                        MediaFilter.PHOTOS -> Icons.Default.Photo
                                        MediaFilter.ALL -> Icons.Default.PhotoLibrary
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(30.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Text(
                            text = if (items.isNotEmpty()) "No ${activeFilter.label} yet" else "No media yet",
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = when {
                                items.isNotEmpty() -> "Switch to All to see your saved items."
                                isServerRunning -> "Send photos or videos from your phone to http://$localIp:8989."
                                else -> "Start the Hub to receive media over Wi-Fi."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (!isServerRunning) {
                                Button(onClick = onToggleServer, shape = CircleShape) {
                                    Icon(Icons.Default.Wifi, contentDescription = null)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Start Hub")
                                }
                            } else {
                                Button(onClick = { showQrSheet = true }, shape = CircleShape) {
                                    Icon(Icons.Default.QrCode2, contentDescription = null)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Pair Phone")
                                }
                            }
                            FilledTonalButton(onClick = onRefresh, shape = CircleShape) {
                                Icon(Icons.Default.Refresh, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Refresh")
                            }
                        }
                    }
                }
            } else {
                val groupedItems = remember(filteredItems) {
                    filteredItems.groupBy { it.formattedHeaderDate }
                }
                val indexByPath = remember(filteredItems) {
                    filteredItems.withIndex().associate { (idx, item) -> item.file.absolutePath to idx }
                }

                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = gridDensity.minSizeDp),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    groupedItems.forEach { (dateHeader, mediaList) ->
                        item(span = { GridItemSpan(maxLineSpan) }, key = "header_$dateHeader") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 14.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = dateHeader,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "${mediaList.size}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        itemsIndexed(
                            items = mediaList,
                            key = { _, mediaItem -> mediaItem.file.absolutePath }
                        ) { _, mediaItem ->
                            val globalIndex = indexByPath[mediaItem.file.absolutePath] ?: return@itemsIndexed
                            MediaThumbnailCard(
                                item = mediaItem,
                                onClick = { onSelectedMediaIndexChange(globalIndex) }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showQrSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val encodedName = remember { URLEncoder.encode(Build.MODEL, "UTF-8") }
        val qrUrl = "photohub://connect?ip=$localIp&port=8989&name=$encodedName"
        val serverUrl = "http://$localIp:8989"
        val qrBitmap = remember(qrUrl) { QrCodeUtils.generateQrImageBitmap(qrUrl, 512, 512) }

        ModalBottomSheet(
            onDismissRequest = { showQrSheet = false },
            sheetState = sheetState,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text("Pair with ${Build.MODEL}", style = MaterialTheme.typography.titleLarge)
                Text(
                    text = "Scan from your phone or open the address below in a browser on the same Wi-Fi.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = Color.White,
                    tonalElevation = 2.dp
                ) {
                    qrBitmap?.let {
                        Image(
                            bitmap = it,
                            contentDescription = "Pairing QR Code",
                            modifier = Modifier
                                .padding(16.dp)
                                .size(220.dp)
                        )
                    }
                }

                FilledTonalButton(
                    onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("PhotoHub URL", serverUrl))
                        Toast.makeText(context, "Copied $serverUrl", Toast.LENGTH_SHORT).show()
                    },
                    shape = CircleShape
                ) {
                    Text(serverUrl, fontWeight = FontWeight.SemiBold)
                    Spacer(modifier = Modifier.width(8.dp))
                    Icon(Icons.Default.ContentCopy, contentDescription = "Copy address", modifier = Modifier.size(16.dp))
                }

                Button(
                    onClick = { showQrSheet = false },
                    shape = CircleShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 360.dp)
                ) {
                    Text("Done")
                }
            }
        }
    }
}

@Composable
fun MediaThumbnailCard(
    item: VaultMediaItem,
    onClick: () -> Unit
) {
    val context = LocalContext.current

    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable { onClick() }
    ) {
        AsyncImage(
            model = ImageRequest.Builder(context)
                .data(item.file)
                .crossfade(true)
                .build(),
            contentDescription = item.name,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )

        if (item.isVideo) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.6f))
                        )
                    )
            )
            Surface(
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.6f),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Icon(
                        Icons.Default.PlayArrow,
                        contentDescription = "Video",
                        tint = Color.White,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = item.formattedSize,
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

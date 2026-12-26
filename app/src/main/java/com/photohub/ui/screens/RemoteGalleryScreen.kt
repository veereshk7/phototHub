package com.photohub.ui.screens

import android.net.Uri
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ScreenLockLandscape
import androidx.compose.material.icons.filled.ScreenLockPortrait
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.photohub.core.deletion.MediaDeletionManager
import com.photohub.core.model.FolderInfo
import com.photohub.core.model.RemoteMediaItem
import com.photohub.hub.gallery.MediaFilter
import com.photohub.sender.client.HubMediaClient
import com.photohub.ui.util.OrientationMode
import kotlinx.coroutines.launch

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RemoteGalleryScreen(
    serverIp: String,
    serverPort: Int,
    orientationMode: OrientationMode,
    selectedIndex: Int?,
    onSelectedIndexChange: (Int?) -> Unit,
    activeFilter: MediaFilter,
    onActiveFilterChange: (MediaFilter) -> Unit,
    onRotateScreen: () -> Unit,
    onSetOrientationMode: (OrientationMode) -> Unit,
    onGoToSendTab: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val client = remember { HubMediaClient(context) }

    var remoteItems by remember { mutableStateOf<List<RemoteMediaItem>>(emptyList()) }
    var folders by remember { mutableStateOf<List<FolderInfo>>(emptyList()) }
    var selectedFolder by remember { mutableStateOf("") } // "" = All media
    var serverName by remember { mutableStateOf("") }
    var clientIp by remember { mutableStateOf("") }
    var isIsolated by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var newFolderName by remember { mutableStateOf("") }
    var folderToRename by remember { mutableStateOf<String?>(null) }
    var renameDraft by remember { mutableStateOf("") }
    var folderToDelete by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        onDispose { client.close() }
    }

    val refreshAll: () -> Unit = {
        if (serverIp.isNotBlank()) {
            coroutineScope.launch {
                isLoading = true
                errorMessage = null
                val foldersRes = client.fetchFolders(serverIp, serverPort)
                foldersRes.onSuccess { resp ->
                    folders = resp.folders
                    isIsolated = resp.isolatedByIp
                    clientIp = resp.clientIp
                }
                val listRes = client.fetchRemoteMediaList(serverIp, serverPort, selectedFolder)
                listRes.onSuccess { response ->
                    remoteItems = response.items
                    serverName = response.serverName
                    isIsolated = response.isolatedByIp
                    clientIp = response.clientIp
                }.onFailure { err ->
                    errorMessage = err.message ?: "Could not connect to Main Hub"
                }
                isLoading = false
            }
        }
    }

    LaunchedEffect(serverIp, serverPort, selectedFolder) {
        if (serverIp.isNotBlank()) {
            refreshAll()
        }
    }

    val filteredItems = remember(remoteItems, activeFilter) {
        when (activeFilter) {
            MediaFilter.ALL -> remoteItems
            MediaFilter.PHOTOS -> remoteItems.filter { !it.isVideo }
            MediaFilter.VIDEOS -> remoteItems.filter { it.isVideo }
        }
    }

    if (selectedIndex != null && filteredItems.isNotEmpty()) {
        RemoteMediaViewer(
            items = filteredItems,
            initialIndex = selectedIndex.coerceIn(0, filteredItems.lastIndex),
            serverIp = serverIp,
            serverPort = serverPort,
            client = client,
            orientationMode = orientationMode,
            onRotateScreen = onRotateScreen,
            onSetOrientationMode = onSetOrientationMode,
            onDeleted = {
                onSelectedIndexChange(null)
                refreshAll()
            },
            onClose = { onSelectedIndexChange(null) }
        )
        return
    }

    if (serverIp.isBlank()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            contentAlignment = Alignment.Center
        ) {
            ElevatedCard(
                shape = MaterialTheme.shapes.extraLarge,
                colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.widthIn(max = 460.dp)
            ) {
                Column(
                    modifier = Modifier.padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        Icons.Default.CloudOff,
                        contentDescription = null,
                        modifier = Modifier.size(56.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text("No Main Hub Connected", style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = "Select your Main Hub tablet on the Send tab (or enter its IP address) to browse, organize folders, stream, and download your media.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Button(onClick = onGoToSendTab, shape = CircleShape) {
                        Text("Choose Main Hub")
                    }
                }
            }
        }
        return
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Folder Bar (Create / Select / Rename / Delete)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 12.dp, top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = selectedFolder.isEmpty(),
                onClick = { selectedFolder = "" },
                label = { Text("All Folders") },
                shape = CircleShape
            )
            folders.forEach { folder ->
                FilterChip(
                    selected = selectedFolder == folder.name,
                    onClick = { selectedFolder = folder.name },
                    leadingIcon = { Icon(Icons.Default.Folder, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("${folder.name} (${folder.itemCount})") },
                    shape = CircleShape
                )
            }
            FilterChip(
                selected = false,
                onClick = {
                    newFolderName = ""
                    showCreateFolderDialog = true
                },
                leadingIcon = { Icon(Icons.Default.CreateNewFolder, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("New Folder") },
                shape = CircleShape
            )
            if (selectedFolder.isNotEmpty()) {
                IconButton(onClick = {
                    renameDraft = selectedFolder
                    folderToRename = selectedFolder
                }) {
                    Icon(Icons.Default.Edit, contentDescription = "Rename folder", modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = { folderToDelete = selectedFolder }) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = "Delete folder",
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        // Slim Filter + Private IP indicator row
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
                if (isIsolated && clientIp.isNotBlank()) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                Icons.Default.Shield,
                                contentDescription = null,
                                modifier = Modifier.size(13.dp),
                                tint = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Text(
                                text = "Private • $clientIp",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                }
            }

            IconButton(onClick = refreshAll) {
                Icon(Icons.Default.Refresh, contentDescription = "Refresh remote gallery")
            }
        }

        errorMessage?.let { error ->
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "Failed to load from $serverIp: $error",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        PullToRefreshBox(
            isRefreshing = isLoading,
            onRefresh = refreshAll,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            if (filteredItems.isEmpty() && !isLoading) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = if (errorMessage != null) "Tap refresh to retry." else if (selectedFolder.isNotEmpty()) "No media in \"$selectedFolder\"." else "No media found for your device.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 136.dp),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    itemsIndexed(
                        items = filteredItems,
                        key = { _, item -> "${item.folder}/${item.name}" }
                    ) { index, item ->
                        val thumbUrl = "http://$serverIp:$serverPort${item.thumbUrl}"
                        var isDownloading by remember(item.folder, item.name) { mutableStateOf(false) }

                        Box(
                            modifier = Modifier
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                .clickable { onSelectedIndexChange(index) }
                        ) {
                            AsyncImage(
                                model = ImageRequest.Builder(context)
                                    .data(thumbUrl)
                                    .crossfade(true)
                                    .build(),
                                contentDescription = item.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )

                            Surface(
                                shape = CircleShape,
                                color = Color.Black.copy(alpha = 0.58f),
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(6.dp)
                                    .size(32.dp)
                                    .clickable(enabled = !isDownloading) {
                                        coroutineScope.launch {
                                            isDownloading = true
                                            val result = client.downloadMediaToDevice(serverIp, serverPort, item)
                                            result.onSuccess {
                                                Toast.makeText(context, "Saved ${item.name} to Gallery", Toast.LENGTH_SHORT).show()
                                            }.onFailure { err ->
                                                Toast.makeText(context, "Download failed: ${err.message}", Toast.LENGTH_LONG).show()
                                            }
                                            isDownloading = false
                                        }
                                    }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    if (isDownloading) {
                                        CircularProgressIndicator(
                                            color = Color.White,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    } else {
                                        Icon(
                                            Icons.Default.Download,
                                            contentDescription = "Download ${item.name}",
                                            tint = Color.White,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }

                            if (item.folder.isNotEmpty() && selectedFolder.isEmpty()) {
                                Surface(
                                    shape = CircleShape,
                                    color = Color.Black.copy(alpha = 0.6f),
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .padding(6.dp)
                                ) {
                                    Text(
                                        text = item.folder,
                                        color = Color.White,
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                    )
                                }
                            }

                            if (item.isVideo) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(40.dp)
                                        .align(Alignment.BottomCenter)
                                        .background(
                                            Brush.verticalGradient(
                                                colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.65f))
                                            )
                                        )
                                )
                                Surface(
                                    shape = CircleShape,
                                    color = Color.Black.copy(alpha = 0.65f),
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Default.PlayArrow, contentDescription = "Video", tint = Color.White, modifier = Modifier.size(12.dp))
                                        Text(
                                            text = MediaDeletionManager.formatBytes(item.sizeBytes),
                                            color = Color.White,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateFolderDialog) {
        AlertDialog(
            onDismissRequest = { showCreateFolderDialog = false },
            title = { Text("New Folder") },
            text = {
                OutlinedTextField(
                    value = newFolderName,
                    onValueChange = { newFolderName = it },
                    label = { Text("Folder name") },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium
                )
            },
            confirmButton = {
                Button(
                    enabled = newFolderName.isNotBlank(),
                    onClick = {
                        val name = newFolderName.trim()
                        showCreateFolderDialog = false
                        coroutineScope.launch {
                            client.createFolder(serverIp, serverPort, name)
                                .onSuccess { info ->
                                    selectedFolder = info.name
                                    refreshAll()
                                }
                                .onFailure { err ->
                                    Toast.makeText(context, "Could not create folder: ${err.message}", Toast.LENGTH_LONG).show()
                                }
                        }
                    }
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showCreateFolderDialog = false }) { Text("Cancel") }
            }
        )
    }

    folderToRename?.let { oldName ->
        AlertDialog(
            onDismissRequest = { folderToRename = null },
            title = { Text("Rename Folder") },
            text = {
                OutlinedTextField(
                    value = renameDraft,
                    onValueChange = { renameDraft = it },
                    label = { Text("New name") },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium
                )
            },
            confirmButton = {
                Button(
                    enabled = renameDraft.isNotBlank() && renameDraft.trim() != oldName,
                    onClick = {
                        val newName = renameDraft.trim()
                        folderToRename = null
                        coroutineScope.launch {
                            client.renameFolder(serverIp, serverPort, oldName, newName)
                                .onSuccess { info ->
                                    if (selectedFolder == oldName) selectedFolder = info.name
                                    refreshAll()
                                }
                                .onFailure { err ->
                                    Toast.makeText(context, "Rename failed: ${err.message}", Toast.LENGTH_LONG).show()
                                }
                        }
                    }
                ) { Text("Rename") }
            },
            dismissButton = {
                TextButton(onClick = { folderToRename = null }) { Text("Cancel") }
            }
        )
    }

    folderToDelete?.let { name ->
        AlertDialog(
            onDismissRequest = { folderToDelete = null },
            title = { Text("Delete Folder?") },
            text = { Text("Delete \"$name\" and all files inside it from the Main Hub?") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        folderToDelete = null
                        coroutineScope.launch {
                            client.deleteFolder(serverIp, serverPort, name, recursive = true)
                                .onSuccess {
                                    if (selectedFolder == name) selectedFolder = ""
                                    refreshAll()
                                }
                                .onFailure { err ->
                                    Toast.makeText(context, "Delete failed: ${err.message}", Toast.LENGTH_LONG).show()
                                }
                        }
                    }
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { folderToDelete = null }) { Text("Cancel") }
            }
        )
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun RemoteMediaViewer(
    items: List<RemoteMediaItem>,
    initialIndex: Int,
    serverIp: String,
    serverPort: Int,
    client: HubMediaClient,
    orientationMode: OrientationMode,
    onRotateScreen: () -> Unit,
    onSetOrientationMode: (OrientationMode) -> Unit,
    onDeleted: () -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val pagerState = rememberPagerState(
        initialPage = initialIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0)),
        pageCount = { items.size }
    )
    val currentIndex = pagerState.currentPage
    val currentItem = items.getOrNull(currentIndex) ?: return

    var showChrome by remember { mutableStateOf(true) }
    var rotationDegrees by remember { mutableFloatStateOf(0f) }
    var isZoomed by remember { mutableStateOf(false) }
    var isDownloading by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }

    LaunchedEffect(currentIndex) {
        rotationDegrees = 0f
        isZoomed = false
    }

    val animatedRotation by animateFloatAsState(
        targetValue = rotationDegrees,
        animationSpec = spring(stiffness = 380f),
        label = "RemotePhotoRotation"
    )

    val exoPlayer = remember(context) { ExoPlayer.Builder(context).build() }

    DisposableEffect(currentItem, serverIp, serverPort) {
        if (currentItem.isVideo) {
            val streamUri = Uri.parse("http://$serverIp:$serverPort${currentItem.streamUrl}")
            exoPlayer.setMediaItem(MediaItem.fromUri(streamUri))
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
        } else {
            exoPlayer.stop()
        }
        onDispose { exoPlayer.stop() }
    }

    DisposableEffect(Unit) {
        onDispose { exoPlayer.release() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = !isZoomed,
            modifier = Modifier.fillMaxSize()
        ) { page ->
            val pageItem = items[page]
            val streamUrl = "http://$serverIp:$serverPort${pageItem.streamUrl}"
            if (pageItem.isVideo) {
                if (page == currentIndex) {
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                player = exoPlayer
                                useController = true
                            }
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer(rotationZ = animatedRotation)
                    )
                } else {
                    AsyncImage(
                        model = "http://$serverIp:$serverPort${pageItem.thumbUrl}",
                        contentDescription = pageItem.name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            } else {
                var scale by remember(pageItem.folder, pageItem.name) { mutableFloatStateOf(1f) }
                var offset by remember(pageItem.folder, pageItem.name) { mutableStateOf(Offset.Zero) }
                val transformState = rememberTransformableState { zoomChange, panChange, _ ->
                    val next = (scale * zoomChange).coerceIn(1f, 5f)
                    scale = next
                    offset = if (next > 1.01f) offset + panChange else Offset.Zero
                    if (page == currentIndex) isZoomed = next > 1.05f
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(pageItem.folder, pageItem.name) {
                            detectTapGestures(
                                onTap = { showChrome = !showChrome },
                                onDoubleTap = {
                                    if (scale > 1.05f) {
                                        scale = 1f
                                        offset = Offset.Zero
                                        if (page == currentIndex) isZoomed = false
                                    } else {
                                        scale = 2.5f
                                        if (page == currentIndex) isZoomed = true
                                    }
                                }
                            )
                        }
                        .transformable(state = transformState, canPan = { scale > 1.05f }),
                    contentAlignment = Alignment.Center
                ) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(streamUrl)
                            .crossfade(true)
                            .build(),
                        contentDescription = pageItem.name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer(
                                scaleX = scale,
                                scaleY = scale,
                                rotationZ = if (page == currentIndex) animatedRotation else 0f,
                                translationX = offset.x,
                                translationY = offset.y
                            )
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = showChrome,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.72f), Color.Transparent)))
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClose) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                }
                Spacer(modifier = Modifier.width(6.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        currentItem.name,
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        buildString {
                            if (currentItem.folder.isNotEmpty()) append("${currentItem.folder} • ")
                            append(MediaDeletionManager.formatBytes(currentItem.sizeBytes))
                        },
                        color = Color.White.copy(alpha = 0.78f),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                IconButton(onClick = onRotateScreen) {
                    Icon(
                        imageVector = when (orientationMode) {
                            OrientationMode.AUTO -> Icons.Default.ScreenRotation
                            OrientationMode.LANDSCAPE -> Icons.Default.ScreenLockLandscape
                            OrientationMode.PORTRAIT -> Icons.Default.ScreenLockPortrait
                        },
                        contentDescription = "Rotate screen",
                        tint = Color.White
                    )
                }
                if (orientationMode != OrientationMode.AUTO) {
                    TextButton(onClick = { onSetOrientationMode(OrientationMode.AUTO) }) {
                        Text("Auto", color = Color.White)
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = showChrome,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 20.dp)
        ) {
            Surface(shape = CircleShape, color = Color(0xCC1B1F26), tonalElevation = 6.dp) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilledTonalIconButton(
                        onClick = {
                            if (currentIndex > 0) coroutineScope.launch { pagerState.animateScrollToPage(currentIndex - 1) }
                        },
                        enabled = currentIndex > 0,
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = Color.White.copy(alpha = 0.14f),
                            contentColor = Color.White,
                            disabledContainerColor = Color.Transparent,
                            disabledContentColor = Color.White.copy(alpha = 0.3f)
                        )
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Previous")
                    }

                    Text(
                        "${currentIndex + 1} / ${items.size}",
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = 6.dp)
                    )

                    FilledTonalIconButton(
                        onClick = {
                            if (currentIndex < items.lastIndex) coroutineScope.launch { pagerState.animateScrollToPage(currentIndex + 1) }
                        },
                        enabled = currentIndex < items.lastIndex,
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = Color.White.copy(alpha = 0.14f),
                            contentColor = Color.White,
                            disabledContainerColor = Color.Transparent,
                            disabledContentColor = Color.White.copy(alpha = 0.3f)
                        )
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Next")
                    }

                    FilledTonalIconButton(
                        onClick = { rotationDegrees += 90f },
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = Color.White.copy(alpha = 0.18f),
                            contentColor = Color.White
                        )
                    ) {
                        Icon(Icons.AutoMirrored.Filled.RotateRight, contentDescription = "Rotate 90°")
                    }

                    FilledTonalIconButton(
                        onClick = {
                            coroutineScope.launch {
                                isDownloading = true
                                val result = client.downloadMediaToDevice(serverIp, serverPort, currentItem)
                                result.onSuccess {
                                    Toast.makeText(context, "Downloaded ${currentItem.name}", Toast.LENGTH_SHORT).show()
                                }.onFailure { err ->
                                    Toast.makeText(context, "Download failed: ${err.message}", Toast.LENGTH_LONG).show()
                                }
                                isDownloading = false
                            }
                        },
                        enabled = !isDownloading,
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.9f),
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        if (isDownloading) {
                            CircularProgressIndicator(
                                color = MaterialTheme.colorScheme.onPrimary,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                        } else {
                            Icon(Icons.Default.Download, contentDescription = "Download")
                        }
                    }

                    IconButton(onClick = { showDeleteDialog = true }) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete from Hub", tint = Color(0xFFFF8A80))
                    }
                }
            }
        }
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text("Delete from Main Hub?") },
            text = { Text("Remove \"${currentItem.name}\" from your Hub folder?") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        showDeleteDialog = false
                        coroutineScope.launch {
                            client.deleteRemoteMedia(serverIp, serverPort, currentItem.name, currentItem.folder)
                                .onSuccess {
                                    Toast.makeText(context, "Deleted from Hub", Toast.LENGTH_SHORT).show()
                                    onDeleted()
                                }
                                .onFailure { err ->
                                    Toast.makeText(context, "Delete failed: ${err.message}", Toast.LENGTH_LONG).show()
                                }
                        }
                    }
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) { Text("Cancel") }
            }
        )
    }
}

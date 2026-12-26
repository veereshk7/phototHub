package com.photohub

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.SendToMobile
import androidx.compose.material.icons.automirrored.outlined.SendToMobile
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.ScreenLockLandscape
import androidx.compose.material.icons.filled.ScreenLockPortrait
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SettingsEthernet
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.WifiFind
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.photohub.core.deletion.DeletionAction
import com.photohub.core.deletion.MediaDeletionManager
import com.photohub.core.deletion.VerifiedTransferItem
import com.photohub.core.discovery.DiscoveredHub
import com.photohub.core.discovery.NsdPhoneBrowser
import com.photohub.core.hub.HubController
import com.photohub.core.model.FolderInfo
import com.photohub.core.model.HandshakeRequest
import com.photohub.core.model.MediaItemManifest
import com.photohub.core.settings.AppPreferences
import com.photohub.core.settings.DeviceRole
import com.photohub.hub.gallery.MediaFilter
import com.photohub.hub.gallery.TabletGalleryView
import com.photohub.sender.client.HubMediaClient
import com.photohub.ui.screens.RemoteGalleryScreen
import com.photohub.ui.screens.RoleSelectionScreen
import com.photohub.ui.screens.SettingsScreen
import com.photohub.ui.theme.PhotoHubTheme
import com.photohub.ui.util.OrientationMode
import com.photohub.ui.util.applyOrientationMode
import com.photohub.ui.util.findActivity
import com.photohub.ui.util.toggleLandscapePortrait
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val app = application as PhotoHubApp
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1001)
        }

        setContent {
            PhotoHubTheme {
                PhotoHubRootScreen(
                    appPreferences = app.appPreferences,
                    hubController = app.hubController
                )
            }
        }
    }

    // Intentionally do NOT stop HubController in onDestroy():
    // MediaTransferService owns the Hub server so Main keeps streaming when screen is locked or app is closed.
}

private enum class MainTab(val label: String) {
    VAULT("Vault"),
    SETTINGS("Settings")
}

private enum class ClientTab(val label: String) {
    SEND("Send"),
    BROWSE("Browse"),
    SETTINGS("Settings")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhotoHubRootScreen(
    appPreferences: AppPreferences,
    hubController: HubController
) {
    val deviceRole by appPreferences.deviceRole.collectAsState()
    val deviceName by appPreferences.deviceName.collectAsState()
    val lastServerIp by appPreferences.lastServerIp.collectAsState()
    val isolateByClientIp by appPreferences.isolateByClientIp.collectAsState()
    val isHubRunning by hubController.isRunning.collectAsState()
    val localIp by hubController.localIp.collectAsState()
    val hubError by hubController.lastError.collectAsState()
    val mediaItems by hubController.mediaScanner.mediaItems.collectAsState()

    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val configuration = LocalConfiguration.current

    var orientationMode by rememberSaveable { mutableStateOf(OrientationMode.AUTO) }
    var mainTab by rememberSaveable { mutableStateOf(MainTab.VAULT) }
    var clientTab by rememberSaveable { mutableStateOf(ClientTab.SEND) }

    var activeFilter by rememberSaveable { mutableStateOf(MediaFilter.ALL) }
    var selectedMainViewerIndex by rememberSaveable { mutableStateOf<Int?>(null) }
    var selectedRemoteViewerIndex by rememberSaveable { mutableStateOf<Int?>(null) }

    var connectedClientIp by rememberSaveable { mutableStateOf(lastServerIp) }
    var connectedClientPort by rememberSaveable { mutableIntStateOf(HubController.DEFAULT_PORT) }
    var showMainQrSheetTrigger by remember { mutableIntStateOf(0) }

    // Keep local IP & server lifecycle aligned with chosen role
    LaunchedEffect(deviceRole) {
        when (deviceRole) {
            DeviceRole.MAIN -> {
                hubController.startHub()
            }
            DeviceRole.CLIENT -> {
                hubController.stopHub()
            }
            null -> Unit
        }
    }

    // First-run role onboarding screen
    val role = deviceRole
    if (role == null) {
        RoleSelectionScreen(
            onRoleConfirmed = { chosen ->
                appPreferences.setDeviceRole(chosen)
                mainTab = MainTab.VAULT
                clientTab = ClientTab.SEND
            }
        )
        return
    }

    val onRotateClick: () -> Unit = {
        activity?.let {
            orientationMode = it.toggleLandscapePortrait(configuration.orientation)
        }
    }

    val onSetOrientationMode: (OrientationMode) -> Unit = { mode ->
        orientationMode = mode
        activity?.applyOrientationMode(mode)
    }

    val onToggleHub: () -> Unit = {
        if (isHubRunning) hubController.stopHub() else hubController.startHub()
    }

    val onChangeRole: (DeviceRole) -> Unit = { newRole ->
        selectedMainViewerIndex = null
        selectedRemoteViewerIndex = null
        appPreferences.setDeviceRole(newRole)
        mainTab = MainTab.VAULT
        clientTab = ClientTab.SEND
    }

    // Full-screen immersive viewer bypasses navigation chrome
    val mainViewerIdx = selectedMainViewerIndex
    if (role == DeviceRole.MAIN && mainTab == MainTab.VAULT && mainViewerIdx != null && mediaItems.isNotEmpty()) {
        TabletGalleryView(
            items = mediaItems,
            storageDir = hubController.storageDir,
            isServerRunning = isHubRunning,
            localIp = localIp,
            orientationMode = orientationMode,
            activeFilter = activeFilter,
            onActiveFilterChange = { activeFilter = it },
            selectedMediaIndex = mainViewerIdx,
            onSelectedMediaIndexChange = { selectedMainViewerIndex = it },
            onToggleServer = onToggleHub,
            onRotateScreen = onRotateClick,
            onSetOrientationMode = onSetOrientationMode,
            onRefresh = { hubController.refreshNetworkAndScan() }
        )
        return
    }

    val remoteViewerIdx = selectedRemoteViewerIndex
    if (role == DeviceRole.CLIENT && clientTab == ClientTab.BROWSE && remoteViewerIdx != null && connectedClientIp.isNotBlank()) {
        RemoteGalleryScreen(
            serverIp = connectedClientIp,
            serverPort = connectedClientPort,
            orientationMode = orientationMode,
            selectedIndex = remoteViewerIdx,
            onSelectedIndexChange = { selectedRemoteViewerIndex = it },
            activeFilter = activeFilter,
            onActiveFilterChange = { activeFilter = it },
            onRotateScreen = onRotateClick,
            onSetOrientationMode = onSetOrientationMode,
            onGoToSendTab = { clientTab = ClientTab.SEND }
        )
        return
    }

    // Adaptive Navigation: NavigationRail on tablets/landscape, NavigationBar on phones/portrait
    NavigationSuiteScaffold(
        navigationSuiteItems = {
            if (role == DeviceRole.MAIN) {
                MainTab.entries.forEach { tab ->
                    val selected = mainTab == tab
                    item(
                        selected = selected,
                        onClick = { mainTab = tab },
                        icon = {
                            Icon(
                                imageVector = when (tab) {
                                    MainTab.VAULT -> if (selected) Icons.Filled.PhotoLibrary else Icons.Outlined.PhotoLibrary
                                    MainTab.SETTINGS -> if (selected) Icons.Filled.Settings else Icons.Outlined.Settings
                                },
                                contentDescription = tab.label
                            )
                        },
                        label = { Text(tab.label, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal) }
                    )
                }
            } else {
                ClientTab.entries.forEach { tab ->
                    val selected = clientTab == tab
                    item(
                        selected = selected,
                        onClick = { clientTab = tab },
                        icon = {
                            Icon(
                                imageVector = when (tab) {
                                    ClientTab.SEND -> if (selected) Icons.AutoMirrored.Filled.SendToMobile else Icons.AutoMirrored.Outlined.SendToMobile
                                    ClientTab.BROWSE -> if (selected) Icons.Filled.CloudQueue else Icons.Outlined.CloudQueue
                                    ClientTab.SETTINGS -> if (selected) Icons.Filled.Settings else Icons.Outlined.Settings
                                },
                                contentDescription = tab.label
                            )
                        },
                        label = { Text(tab.label, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal) }
                    )
                }
            }
        }
    ) {
        Scaffold(
            topBar = {
                val (title, subtitle) = when (role) {
                    DeviceRole.MAIN -> when (mainTab) {
                        MainTab.VAULT -> "PhotoHub" to if (isHubRunning) "$localIp:${hubController.port}" else "Hub offline"
                        MainTab.SETTINGS -> "Settings" to deviceName
                    }
                    DeviceRole.CLIENT -> when (clientTab) {
                        ClientTab.SEND -> "Send Media" to if (connectedClientIp.isNotBlank()) connectedClientIp else deviceName
                        ClientTab.BROWSE -> "Browse Hub" to if (connectedClientIp.isNotBlank()) connectedClientIp else "Not connected"
                        ClientTab.SETTINGS -> "Settings" to deviceName
                    }
                }

                TopAppBar(
                    title = {
                        Column {
                            Text(title, style = MaterialTheme.typography.titleLarge)
                            if (role == DeviceRole.MAIN && mainTab == MainTab.VAULT) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable { onToggleHub() }
                                        .padding(vertical = 1.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (isHubRunning) Color(0xFF4CAF50) else MaterialTheme.colorScheme.outline
                                            )
                                    )
                                    Text(
                                        text = if (isHubRunning) "Live • $subtitle" else "Hub off • Tap to start",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            } else {
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    },
                    actions = {
                        if (role == DeviceRole.MAIN && mainTab == MainTab.VAULT && isHubRunning) {
                            FilledTonalIconButton(onClick = { showMainQrSheetTrigger++ }) {
                                Icon(
                                    imageVector = Icons.Default.QrCode2,
                                    contentDescription = "Show pairing QR code"
                                )
                            }
                        }
                        FilledTonalIconButton(onClick = onRotateClick) {
                            Icon(
                                imageVector = when (orientationMode) {
                                    OrientationMode.AUTO -> Icons.Default.ScreenRotation
                                    OrientationMode.LANDSCAPE -> Icons.Default.ScreenLockLandscape
                                    OrientationMode.PORTRAIT -> Icons.Default.ScreenLockPortrait
                                },
                                contentDescription = "Rotate screen (${orientationMode.label})"
                            )
                        }
                        if (orientationMode != OrientationMode.AUTO) {
                            TextButton(
                                onClick = { onSetOrientationMode(OrientationMode.AUTO) },
                                contentPadding = PaddingValues(horizontal = 8.dp)
                            ) {
                                Text("Auto")
                            }
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
                )
            },
            containerColor = MaterialTheme.colorScheme.surface
        ) { innerPadding ->
            AnimatedContent(
                targetState = Triple(role, mainTab, clientTab),
                transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
                modifier = Modifier
                    .padding(innerPadding)
                    .fillMaxSize(),
                label = "RoleTabTransition"
            ) { (activeRole, activeMainTab, activeClientTab) ->
                if (activeRole == DeviceRole.MAIN) {
                    when (activeMainTab) {
                        MainTab.VAULT -> Column(modifier = Modifier.fillMaxSize()) {
                            hubError?.let { err ->
                                Surface(
                                    color = MaterialTheme.colorScheme.errorContainer,
                                    shape = MaterialTheme.shapes.medium,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = err,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.padding(12.dp)
                                    )
                                }
                            }
                            TabletGalleryView(
                                items = mediaItems,
                                storageDir = hubController.storageDir,
                                isServerRunning = isHubRunning,
                                localIp = localIp,
                                orientationMode = orientationMode,
                                activeFilter = activeFilter,
                                onActiveFilterChange = { activeFilter = it },
                                selectedMediaIndex = mainViewerIdx,
                                onSelectedMediaIndexChange = { selectedMainViewerIndex = it },
                                onToggleServer = onToggleHub,
                                onRotateScreen = onRotateClick,
                                onSetOrientationMode = onSetOrientationMode,
                                onRefresh = { hubController.refreshNetworkAndScan() },
                                externalQrTrigger = showMainQrSheetTrigger
                            )
                        }
                        MainTab.SETTINGS -> SettingsScreen(
                            currentRole = activeRole,
                            deviceName = deviceName,
                            orientationMode = orientationMode,
                            isHubRunning = isHubRunning,
                            localIp = localIp,
                            hubPort = hubController.port,
                            vaultPath = hubController.storageDir.absolutePath,
                            isolateByClientIp = isolateByClientIp,
                            onIsolateByClientIpChange = { appPreferences.setIsolateByClientIp(it) },
                            onChangeRole = onChangeRole,
                            onSaveDeviceName = { appPreferences.setDeviceName(it) },
                            onOrientationModeChange = onSetOrientationMode,
                            onToggleHub = onToggleHub
                        )
                    }
                } else {
                    when (activeClientTab) {
                        ClientTab.SEND -> PhoneSenderScreen(
                            initialManualIp = connectedClientIp,
                            onTargetHubChanged = { ip, port ->
                                connectedClientIp = ip
                                connectedClientPort = port
                                if (ip.isNotBlank()) appPreferences.setLastServerIp(ip)
                            },
                            onOpenRemoteGallery = { clientTab = ClientTab.BROWSE }
                        )
                        ClientTab.BROWSE -> RemoteGalleryScreen(
                            serverIp = connectedClientIp,
                            serverPort = connectedClientPort,
                            orientationMode = orientationMode,
                            selectedIndex = selectedRemoteViewerIndex,
                            onSelectedIndexChange = { selectedRemoteViewerIndex = it },
                            activeFilter = activeFilter,
                            onActiveFilterChange = { activeFilter = it },
                            onRotateScreen = onRotateClick,
                            onSetOrientationMode = onSetOrientationMode,
                            onGoToSendTab = { clientTab = ClientTab.SEND }
                        )
                        ClientTab.SETTINGS -> SettingsScreen(
                            currentRole = activeRole,
                            deviceName = deviceName,
                            orientationMode = orientationMode,
                            isHubRunning = isHubRunning,
                            localIp = localIp,
                            hubPort = hubController.port,
                            vaultPath = hubController.storageDir.absolutePath,
                            isolateByClientIp = isolateByClientIp,
                            onIsolateByClientIpChange = { appPreferences.setIsolateByClientIp(it) },
                            onChangeRole = onChangeRole,
                            onSaveDeviceName = { appPreferences.setDeviceName(it) },
                            onOrientationModeChange = onSetOrientationMode,
                            onToggleHub = onToggleHub
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhoneSenderScreen(
    initialManualIp: String = "",
    onTargetHubChanged: (ip: String, port: Int) -> Unit = { _, _ -> },
    onOpenRemoteGallery: () -> Unit = {}
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val client = remember { HubMediaClient(context) }
    val nsdBrowser = remember { NsdPhoneBrowser(context) }
    val deletionManager = remember { MediaDeletionManager(context) }

    val discoveredHubs by nsdBrowser.discoveredHubs.collectAsState()

    var selectedHub by remember { mutableStateOf<DiscoveredHub?>(null) }
    var connectionModeIndex by rememberSaveable { mutableIntStateOf(if (initialManualIp.isNotBlank()) 1 else 0) }
    var manualIp by rememberSaveable { mutableStateOf(initialManualIp) }

    var availableFolders by remember { mutableStateOf<List<FolderInfo>>(emptyList()) }
    var selectedUploadFolder by rememberSaveable { mutableStateOf("") }
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var newFolderDraft by remember { mutableStateOf("") }

    var transferStatus by remember { mutableStateOf("Select your Main Hub and choose photos or videos to send.") }
    var isTransferring by remember { mutableStateOf(false) }
    var currentFileIndex by remember { mutableIntStateOf(0) }
    var totalFilesCount by remember { mutableIntStateOf(0) }
    var progressFraction by remember { mutableFloatStateOf(0f) }
    var currentSpeedText by remember { mutableStateOf("") }
    var statusBannerText by remember { mutableStateOf<String?>(null) }
    var statusBannerIsError by remember { mutableStateOf(false) }

    val verifiedItems = remember { mutableStateListOf<VerifiedTransferItem>() }
    var showFreeUpSpaceSheet by remember { mutableStateOf(false) }
    var pendingReclaimedBytes by remember { mutableLongStateOf(0L) }
    var pendingDeleteAfterPermission by remember { mutableStateOf(false) }

    val deleteLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spaceText = MediaDeletionManager.formatBytes(pendingReclaimedBytes)
            statusBannerIsError = false
            statusBannerText = "Reclaimed $spaceText of local storage."
            verifiedItems.clear()
        } else {
            statusBannerIsError = false
            statusBannerText = "Deletion cancelled. Files remain safely stored on the Main Hub."
        }
    }

    val executeDeletion: () -> Unit = {
        coroutineScope.launch {
            val action = deletionManager.requestDeletionForItems(
                items = verifiedItems.toList(),
                totalBytesToReclaim = pendingReclaimedBytes
            )
            when (action) {
                is DeletionAction.RequiresUserConsent -> {
                    deleteLauncher.launch(action.intentSenderRequest)
                }
                is DeletionAction.Completed -> {
                    val spaceText = MediaDeletionManager.formatBytes(pendingReclaimedBytes)
                    statusBannerIsError = false
                    statusBannerText = "Reclaimed $spaceText of local storage."
                    verifiedItems.clear()
                }
                is DeletionAction.Error -> {
                    statusBannerIsError = true
                    statusBannerText = action.message
                }
            }
        }
    }

    val mediaPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        if (pendingDeleteAfterPermission) {
            pendingDeleteAfterPermission = false
            if (MediaDeletionManager.hasAnyMediaReadPermission(context)) {
                executeDeletion()
            } else {
                statusBannerIsError = true
                statusBannerText = "Media permission is needed to resolve and delete shared files. You can grant it in Settings."
            }
        }
    }

    DisposableEffect(Unit) {
        nsdBrowser.startBrowsing()
        onDispose {
            nsdBrowser.destroy()
            client.close()
        }
    }

    val activeIp = if (connectionModeIndex == 0) {
        selectedHub?.host.orEmpty()
    } else {
        manualIp.trim()
    }
    val activePort = if (connectionModeIndex == 0) (selectedHub?.port ?: HubController.DEFAULT_PORT) else HubController.DEFAULT_PORT

    LaunchedEffect(activeIp, activePort) {
        if (activeIp.isNotBlank()) {
            onTargetHubChanged(activeIp, activePort)
            client.fetchFolders(activeIp, activePort).onSuccess { resp ->
                availableFolders = resp.folders
            }
        }
    }

    val pickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 100)
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        if (activeIp.isBlank()) {
            transferStatus = "Please select a discovered Main Hub or enter an IP address first."
            return@rememberLauncherForActivityResult
        }

        coroutineScope.launch {
            isTransferring = true
            statusBannerText = null
            verifiedItems.clear()
            progressFraction = 0f
            currentSpeedText = ""
            currentFileIndex = 0
            totalFilesCount = uris.size
            transferStatus = "Connecting to $activeIp..."

            val manifests = withContext(Dispatchers.IO) {
                uris.mapIndexed { idx, uri ->
                    var size = 0L
                    var name = "media_$idx.jpg"
                    context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                        val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                        val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (cursor.moveToFirst()) {
                            if (sizeIndex != -1) size = cursor.getLong(sizeIndex)
                            if (nameIndex != -1) name = cursor.getString(nameIndex)
                        }
                    }
                    // Resolve Photo Picker synthetic names (e.g. 1000058401.jpg) to real MediaStore metadata if permitted
                    val resolvedUri = deletionManager.resolveToMediaStoreUri(uri, name, size)
                    if (resolvedUri != null) {
                        context.contentResolver.query(
                            resolvedUri,
                            arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                            null,
                            null,
                            null
                        )?.use { cursor ->
                            if (cursor.moveToFirst()) {
                                val realNameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                                val realSizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                                if (realNameIdx != -1) cursor.getString(realNameIdx)?.let { if (it.isNotBlank()) name = it }
                                if (realSizeIdx != -1 && size <= 0L) size = cursor.getLong(realSizeIdx)
                            }
                        }
                    }
                    MediaItemManifest(
                        id = uri.toString(),
                        fileName = name,
                        mimeType = context.contentResolver.getType(uri) ?: "application/octet-stream",
                        sizeBytes = size,
                        dateModified = System.currentTimeMillis()
                    )
                }
            }

            val handshakeResult = client.sendHandshake(
                serverIp = activeIp,
                port = activePort,
                request = HandshakeRequest(
                    deviceName = Build.MODEL,
                    deviceId = Build.ID,
                    items = manifests,
                    folder = selectedUploadFolder
                )
            )

            handshakeResult.onFailure {
                transferStatus = "Connection failed: ${it.message ?: "Unable to reach Main Hub"}"
                statusBannerIsError = true
                statusBannerText = "Check that both devices share the same Wi-Fi network and Main Hub is running."
            }.onSuccess { response ->
                val toUpload = manifests.filter { response.acceptedItemIds.contains(it.id) }
                totalFilesCount = toUpload.size
                val skipped = response.duplicateItemIds.size
                transferStatus = if (toUpload.isEmpty()) {
                    "All $skipped selected items already exist on the Main Hub."
                } else {
                    "Uploading ${toUpload.size} items" + if (skipped > 0) " ($skipped duplicates skipped)" else ""
                }

                var failedCount = 0
                var lastError: String? = null

                for ((index, item) in toUpload.withIndex()) {
                    currentFileIndex = index + 1
                    val uri = uris.firstOrNull { it.toString() == item.id } ?: continue
                    val uploadResult = client.uploadSingleMedia(
                        serverIp = activeIp,
                        port = activePort,
                        item = item,
                        contentUri = uri,
                        folder = selectedUploadFolder,
                        onProgress = { sent, total, speedBytes ->
                            val speedMB = speedBytes / (1024f * 1024f)
                            currentSpeedText = "%.1f MB/s".format(speedMB)
                            progressFraction = if (total > 0) sent.toFloat() / total.toFloat() else 0f
                        }
                    )

                    uploadResult.onSuccess { ack ->
                        if (ack.status == "VERIFIED") {
                            verifiedItems.add(
                                VerifiedTransferItem(
                                    uri = uri,
                                    fileName = item.fileName,
                                    sizeBytes = item.sizeBytes,
                                    sha256 = ack.serverSha256
                                )
                            )
                        } else {
                            failedCount++
                            lastError = ack.message
                        }
                    }.onFailure { err ->
                        failedCount++
                        lastError = err.message
                    }
                }

                progressFraction = if (toUpload.isNotEmpty() && failedCount == 0) 1f else progressFraction
                transferStatus = if (failedCount == 0) {
                    "Done — ${verifiedItems.size} items verified with SHA-256."
                } else {
                    "Finished: ${verifiedItems.size} verified, $failedCount failed (${lastError ?: "unknown error"})."
                }

                if (verifiedItems.isNotEmpty()) {
                    pendingReclaimedBytes = verifiedItems.sumOf { it.sizeBytes }
                    showFreeUpSpaceSheet = true
                }
            }

            isTransferring = false
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWide = maxWidth >= 700.dp

        val discoveryCard: @Composable () -> Unit = {
            ElevatedCard(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.elevatedCardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(44.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Devices,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Main Hub Target", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = if (activeIp.isNotBlank()) "Connected target: $activeIp:$activePort" else "Choose how to connect",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        SegmentedButton(
                            selected = connectionModeIndex == 0,
                            onClick = { connectionModeIndex = 0 },
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                            icon = {
                                SegmentedButtonDefaults.Icon(active = connectionModeIndex == 0) {
                                    Icon(Icons.Default.WifiFind, contentDescription = null, modifier = Modifier.size(18.dp))
                                }
                            },
                            label = { Text("Auto-Discover") }
                        )
                        SegmentedButton(
                            selected = connectionModeIndex == 1,
                            onClick = { connectionModeIndex = 1 },
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                            icon = {
                                SegmentedButtonDefaults.Icon(active = connectionModeIndex == 1) {
                                    Icon(Icons.Default.SettingsEthernet, contentDescription = null, modifier = Modifier.size(18.dp))
                                }
                            },
                            label = { Text("Manual IP") }
                        )
                    }

                    AnimatedContent(
                        targetState = connectionModeIndex,
                        label = "ConnectionModeContent"
                    ) { mode ->
                        if (mode == 0) {
                            if (discoveredHubs.isEmpty()) {
                                val pulseTransition = rememberInfiniteTransition(label = "scanPulse")
                                val pulseAlpha by pulseTransition.animateFloat(
                                    initialValue = 0.45f,
                                    targetValue = 1f,
                                    animationSpec = infiniteRepeatable(
                                        animation = tween(900, easing = LinearEasing),
                                        repeatMode = RepeatMode.Reverse
                                    ),
                                    label = "pulseAlpha"
                                )
                                Surface(
                                    shape = MaterialTheme.shapes.medium,
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(16.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                                    ) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(22.dp),
                                            strokeWidth = 2.5.dp
                                        )
                                        Column {
                                            Text(
                                                "Scanning local Wi-Fi…",
                                                style = MaterialTheme.typography.labelLarge,
                                                modifier = Modifier.alpha(pulseAlpha)
                                            )
                                            Text(
                                                "Make sure Main Hub is turned on (even if tablet is locked).",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    discoveredHubs.forEach { hub ->
                                        val isSelected = selectedHub?.id == hub.id
                                        Surface(
                                            shape = MaterialTheme.shapes.medium,
                                            color = if (isSelected) {
                                                MaterialTheme.colorScheme.primaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.surfaceContainer
                                            },
                                            border = if (isSelected) {
                                                BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                                            } else {
                                                null
                                            },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(MaterialTheme.shapes.medium)
                                                .clickable { selectedHub = hub }
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(14.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(10.dp)
                                                        .clip(CircleShape)
                                                        .background(Color(0xFF2E7D32))
                                                )
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(hub.name, style = MaterialTheme.typography.titleMedium)
                                                    Text(
                                                        "${hub.host}:${hub.port}",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = if (isSelected) {
                                                            MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                                        } else {
                                                            MaterialTheme.colorScheme.onSurfaceVariant
                                                        }
                                                    )
                                                }
                                                if (isSelected) {
                                                    Icon(
                                                        Icons.Default.CheckCircle,
                                                        contentDescription = "Selected",
                                                        tint = MaterialTheme.colorScheme.primary
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        } else {
                            OutlinedTextField(
                                value = manualIp,
                                onValueChange = { manualIp = it },
                                label = { Text("Main Hub IP Address") },
                                placeholder = { Text("e.g. 192.168.1.50") },
                                modifier = Modifier.fillMaxWidth(),
                                shape = MaterialTheme.shapes.medium,
                                singleLine = true
                            )
                        }
                    }

                    if (activeIp.isNotBlank()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "Upload Folder",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                FilterChip(
                                    selected = selectedUploadFolder.isEmpty(),
                                    onClick = { selectedUploadFolder = "" },
                                    label = { Text("No Folder") },
                                    shape = CircleShape
                                )
                                availableFolders.forEach { folder ->
                                    FilterChip(
                                        selected = selectedUploadFolder == folder.name,
                                        onClick = { selectedUploadFolder = folder.name },
                                        leadingIcon = { Icon(Icons.Default.Folder, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                        label = { Text(folder.name) },
                                        shape = CircleShape
                                    )
                                }
                                FilterChip(
                                    selected = false,
                                    onClick = {
                                        newFolderDraft = ""
                                        showCreateFolderDialog = true
                                    },
                                    leadingIcon = { Icon(Icons.Default.CreateNewFolder, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                    label = { Text("New Folder") },
                                    shape = CircleShape
                                )
                            }
                        }

                        FilledTonalButton(
                            onClick = onOpenRemoteGallery,
                            shape = CircleShape,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.CloudQueue, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Browse & Download from Hub")
                        }
                    }
                }
            }
        }

        val transferCard: @Composable () -> Unit = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Button(
                    onClick = {
                        pickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                        )
                    },
                    enabled = activeIp.isNotBlank() && !isTransferring,
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                ) {
                    Icon(Icons.Default.CloudUpload, contentDescription = null)
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = if (isTransferring) "Sending Media…" else "Select Photos & Videos to Send",
                        style = MaterialTheme.typography.labelLarge
                    )
                }

                ElevatedCard(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.elevatedCardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Transfer Status", style = MaterialTheme.typography.titleMedium)
                            if (totalFilesCount > 0 && isTransferring) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.secondaryContainer
                                ) {
                                    Text(
                                        text = "$currentFileIndex / $totalFilesCount",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }

                        Text(
                            text = transferStatus,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (isTransferring || progressFraction > 0f) {
                            LinearProgressIndicator(
                                progress = { progressFraction.coerceIn(0f, 1f) },
                                strokeCap = StrokeCap.Round,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(10.dp)
                                    .clip(CircleShape)
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (currentSpeedText.isNotBlank()) {
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.primaryContainer
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.Speed,
                                                contentDescription = null,
                                                modifier = Modifier.size(14.dp),
                                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                                            )
                                            Text(
                                                text = currentSpeedText,
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = "${(progressFraction * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }

                AnimatedVisibility(visible = statusBannerText != null) {
                    statusBannerText?.let { banner ->
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = if (statusBannerIsError) {
                                MaterialTheme.colorScheme.errorContainer
                            } else {
                                MaterialTheme.colorScheme.tertiaryContainer
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = if (statusBannerIsError) Icons.Default.ErrorOutline else Icons.Default.VerifiedUser,
                                    contentDescription = null,
                                    tint = if (statusBannerIsError) {
                                        MaterialTheme.colorScheme.onErrorContainer
                                    } else {
                                        MaterialTheme.colorScheme.onTertiaryContainer
                                    }
                                )
                                Text(
                                    text = banner,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = if (statusBannerIsError) {
                                        MaterialTheme.colorScheme.onErrorContainer
                                    } else {
                                        MaterialTheme.colorScheme.onTertiaryContainer
                                    }
                                )
                            }
                        }
                    }
                }

                if (verifiedItems.isNotEmpty() && !showFreeUpSpaceSheet) {
                    FilledTonalButton(
                        onClick = {
                            pendingReclaimedBytes = verifiedItems.sumOf { it.sizeBytes }
                            showFreeUpSpaceSheet = true
                        },
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.DeleteSweep, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Free Up ${MediaDeletionManager.formatBytes(verifiedItems.sumOf { it.sizeBytes })}")
                    }
                }
            }
        }

        if (isWide) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalAlignment = Alignment.Top
            ) {
                Box(modifier = Modifier.weight(1f)) { discoveryCard() }
                Box(modifier = Modifier.weight(1f)) { transferCard() }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                discoveryCard()
                transferCard()
            }
        }
    }

    if (showFreeUpSpaceSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val spaceText = MediaDeletionManager.formatBytes(pendingReclaimedBytes)

        ModalBottomSheet(
            onDismissRequest = { showFreeUpSpaceSheet = false },
            sheetState = sheetState,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(56.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Default.DeleteSweep,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }

                Text("Free Up Local Storage?", style = MaterialTheme.typography.headlineMedium)

                Text(
                    text = "${verifiedItems.size} photos and videos were verified with SHA-256 on the Main Hub. Remove the local copies to reclaim $spaceText?",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = { showFreeUpSpaceSheet = false },
                        shape = CircleShape,
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                    ) {
                        Text("Keep Copies")
                    }
                    Button(
                        onClick = {
                            showFreeUpSpaceSheet = false
                            if (MediaDeletionManager.hasAnyMediaReadPermission(context)) {
                                executeDeletion()
                            } else {
                                pendingDeleteAfterPermission = true
                                mediaPermLauncher.launch(MediaDeletionManager.requiredMediaPermissions())
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary
                        ),
                        shape = CircleShape,
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                    ) {
                        Text("Free $spaceText")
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
                    value = newFolderDraft,
                    onValueChange = { newFolderDraft = it },
                    label = { Text("Folder name") },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium
                )
            },
            confirmButton = {
                Button(
                    enabled = newFolderDraft.isNotBlank() && activeIp.isNotBlank(),
                    onClick = {
                        val name = newFolderDraft.trim()
                        showCreateFolderDialog = false
                        coroutineScope.launch {
                            client.createFolder(activeIp, activePort, name)
                                .onSuccess { info ->
                                    selectedUploadFolder = info.name
                                    client.fetchFolders(activeIp, activePort).onSuccess { resp ->
                                        availableFolders = resp.folders
                                    }
                                }
                                .onFailure { err ->
                                    statusBannerIsError = true
                                    statusBannerText = "Could not create folder: ${err.message}"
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
}

package com.photohub.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PermMedia
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.photohub.core.deletion.MediaDeletionManager
import com.photohub.core.settings.DeviceRole
import com.photohub.ui.util.OrientationMode

@SuppressLint("BatteryLife")
@Composable
fun SettingsScreen(
    currentRole: DeviceRole,
    deviceName: String,
    orientationMode: OrientationMode,
    isHubRunning: Boolean,
    localIp: String,
    hubPort: Int,
    vaultPath: String,
    isolateByClientIp: Boolean,
    onIsolateByClientIpChange: (Boolean) -> Unit,
    onChangeRole: (DeviceRole) -> Unit,
    onSaveDeviceName: (String) -> Unit,
    onOrientationModeChange: (OrientationMode) -> Unit,
    onToggleHub: () -> Unit
) {
    val context = LocalContext.current
    var nameDraft by remember(deviceName) { mutableStateOf(deviceName) }
    var permissionRefreshKey by remember { mutableIntStateOf(0) }

    val mediaPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        permissionRefreshKey++
    }

    val notificationPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        permissionRefreshKey++
    }

    val isBatteryUnrestricted = remember(permissionRefreshKey) {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    val mediaPermissionStatus = remember(permissionRefreshKey) {
        MediaDeletionManager.mediaPermissionStatusLabel(context)
    }
    val hasFullMediaAccess = remember(permissionRefreshKey) {
        MediaDeletionManager.hasFullMediaReadPermission(context)
    }

    val notificationsGranted = remember(permissionRefreshKey) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Device Role Switcher
        ElevatedCard(
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Device Role", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Switch between Main Hub (receiver & stream server) and Client (sender & remote viewer).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    DeviceRole.entries.forEachIndexed { index, role ->
                        val selected = role == currentRole
                        SegmentedButton(
                            selected = selected,
                            onClick = { if (!selected) onChangeRole(role) },
                            shape = SegmentedButtonDefaults.itemShape(index = index, count = DeviceRole.entries.size),
                            icon = {
                                SegmentedButtonDefaults.Icon(active = selected) {
                                    Icon(
                                        imageVector = if (role == DeviceRole.MAIN) Icons.Default.Dns else Icons.Default.CloudUpload,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            },
                            label = { Text(role.title) }
                        )
                    }
                }
            }
        }

        // Device Name
        ElevatedCard(
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Device Name", style = MaterialTheme.typography.titleMedium)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = nameDraft,
                        onValueChange = { nameDraft = it },
                        label = { Text("Shown on Wi-Fi discovery") },
                        singleLine = true,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.weight(1f)
                    )
                    FilledTonalButton(
                        onClick = {
                            onSaveDeviceName(nameDraft)
                            Toast.makeText(context, "Saved device name", Toast.LENGTH_SHORT).show()
                        },
                        enabled = nameDraft.isNotBlank() && nameDraft.trim() != deviceName,
                        shape = CircleShape
                    ) {
                        Text("Save")
                    }
                }
            }
        }

        // Screen Orientation Control
        ElevatedCard(
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.ScreenRotation, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("Screen Rotation", style = MaterialTheme.typography.titleMedium)
                }

                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    OrientationMode.entries.forEachIndexed { index, mode ->
                        SegmentedButton(
                            selected = orientationMode == mode,
                            onClick = { onOrientationModeChange(mode) },
                            shape = SegmentedButtonDefaults.itemShape(index = index, count = OrientationMode.entries.size),
                            label = { Text(mode.label) }
                        )
                    }
                }
            }
        }

        // Main Hub Background & Lock-Screen Streaming Settings
        if (currentRole == DeviceRole.MAIN) {
            ElevatedCard(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text("Main Hub & Lock-Screen Streaming", style = MaterialTheme.typography.titleMedium)

                    val serverUrl = "http://$localIp:$hubPort"
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (isHubRunning) "Streaming Server Online" else "Streaming Server Stopped",
                                    style = MaterialTheme.typography.labelLarge
                                )
                                Text(
                                    text = "Browser URL: $serverUrl",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            FilledTonalButton(
                                onClick = {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    clipboard.setPrimaryClip(ClipData.newPlainText("PhotoHub Server", serverUrl))
                                    Toast.makeText(context, "Copied $serverUrl", Toast.LENGTH_SHORT).show()
                                },
                                shape = CircleShape
                            ) {
                                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Copy")
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = onToggleHub, shape = CircleShape) {
                            Text(if (isHubRunning) "Stop Hub Server" else "Start Hub Server")
                        }
                    }

                    // Private Per-IP Client Isolation Toggle
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                Icons.Default.Shield,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Private Per-IP Client Access", style = MaterialTheme.typography.labelLarge)
                                Text(
                                    text = if (isolateByClientIp) {
                                        "On — each device IP can only view, organize, and delete its own uploads"
                                    } else {
                                        "Off — all connected devices share the same gallery"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = isolateByClientIp,
                                onCheckedChange = onIsolateByClientIpChange
                            )
                        }
                    }

                    PermissionRow(
                        icon = Icons.Default.BatteryChargingFull,
                        title = "Keep Alive When Locked (Battery)",
                        status = if (isBatteryUnrestricted) "Unrestricted — safe for lock-screen streaming" else "Optimized — Android may sleep Wi-Fi when locked",
                        isGranted = isBatteryUnrestricted,
                        actionLabel = if (isBatteryUnrestricted) "Open Settings" else "Allow Unrestricted",
                        onAction = {
                            val intent = if (!isBatteryUnrestricted) {
                                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                    data = Uri.parse("package:${context.packageName}")
                                }
                            } else {
                                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                            }
                            try {
                                context.startActivity(intent)
                            } catch (_: Exception) {
                                context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                            }
                            permissionRefreshKey++
                        }
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Default.Folder,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "Vault: $vaultPath",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Permissions Card (Fixes Deletion + Foreground Notification)
        ElevatedCard(
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text("Permissions", style = MaterialTheme.typography.titleMedium)

                PermissionRow(
                    icon = Icons.Default.PermMedia,
                    title = "Photos & Videos Access",
                    status = "$mediaPermissionStatus — required for deleting shared items",
                    isGranted = hasFullMediaAccess,
                    actionLabel = if (hasFullMediaAccess) "App Settings" else "Grant Access",
                    onAction = {
                        if (hasFullMediaAccess) {
                            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                data = Uri.parse("package:${context.packageName}")
                            }
                            context.startActivity(intent)
                        } else {
                            mediaPermLauncher.launch(MediaDeletionManager.requiredMediaPermissions())
                        }
                    }
                )

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    PermissionRow(
                        icon = Icons.Default.Notifications,
                        title = "Foreground Service Notification",
                        status = if (notificationsGranted) "Granted — keeps Hub status visible" else "Not granted — required on Android 13+",
                        isGranted = notificationsGranted,
                        actionLabel = if (notificationsGranted) "Refresh" else "Allow",
                        onAction = {
                            if (notificationsGranted) {
                                permissionRefreshKey++
                            } else {
                                notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionRow(
    icon: ImageVector,
    title: String,
    status: String,
    isGranted: Boolean,
    actionLabel: String,
    onAction: () -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (isGranted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
            )
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(title, style = MaterialTheme.typography.labelLarge)
                    Icon(
                        imageVector = if (isGranted) Icons.Default.CheckCircle else Icons.Default.Warning,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = if (isGranted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                    )
                }
                Text(
                    text = status,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Normal
                )
            }
            OutlinedButton(onClick = onAction, shape = CircleShape) {
                Text(actionLabel)
            }
        }
    }
}

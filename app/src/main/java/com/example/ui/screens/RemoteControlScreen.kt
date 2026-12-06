package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.DateUtils
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AirplanemodeActive
import androidx.compose.material.icons.rounded.AirplanemodeInactive
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FlashlightOff
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.PhonelinkRing
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.SignalCellular4Bar
import androidx.compose.material.icons.rounded.SignalCellularOff
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.CommandType
import com.example.data.NetworkTypeValue
import com.example.data.PairedDevice
import com.example.data.RingerModeValue
import com.example.data.UiState
import com.google.firebase.Timestamp
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun RemoteControlScreen(
    devicesState: UiState<List<PairedDevice>>,
    selectedDeviceId: String?,
    localDeviceId: String,
    isSendingCommand: Boolean,
    onSelectDevice: (String) -> Unit,
    onSendCommand: (PairedDevice, CommandType, Int) -> Unit,
    onRemoveDevice: (PairedDevice) -> Unit,
    onShowMessage: (String) -> Unit,
    onRetrySync: () -> Unit
) {
    val context = LocalContext.current
    var pendingRemoveDevice by remember { mutableStateOf<PairedDevice?>(null) }

    when (devicesState) {
        is UiState.Loading -> {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = "Connecting to paired phones…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        is UiState.Error -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "Sync Error",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = devicesState.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Button(
                            onClick = onRetrySync,
                            modifier = Modifier.testTag("retry_sync_button")
                        ) {
                            Text("Retry Sync")
                        }
                    }
                }
            }
        }

        is UiState.Success -> {
            val devices = devicesState.data
            val targetDevice = devices.firstOrNull { it.id == selectedDeviceId }
                ?: devices.firstOrNull { it.id != localDeviceId }
                ?: devices.firstOrNull()

            if (targetDevice == null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Rounded.Smartphone,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(48.dp)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "Registering this phone…",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedButton(onClick = onRetrySync) {
                            Text("Sync Now")
                        }
                    }
                }
                return
            }

            var volumeSliderValue by remember(targetDevice.id) {
                mutableFloatStateOf(targetDevice.mediaVolumePercent.toFloat().coerceIn(0f, 100f))
            }
            LaunchedEffect(targetDevice.mediaVolumePercent) {
                volumeSliderValue = targetDevice.mediaVolumePercent.toFloat().coerceIn(0f, 100f)
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // 1. Paired Device Selector Row
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "PAIRED DEVICES (${devices.size})",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (devices.size == 1) {
                                Text(
                                    text = "Self-test active • Sign in on 2nd phone",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }

                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(devices, key = { it.id }) { device ->
                                DeviceChip(
                                    device = device,
                                    isSelected = device.id == targetDevice.id,
                                    isThisPhone = device.id == localDeviceId,
                                    onClick = { onSelectDevice(device.id) }
                                )
                            }
                        }
                    }
                }

                // 2. Live Telemetry Hero Card
                item {
                    TelemetryHeroCard(
                        device = targetDevice,
                        isThisPhone = targetDevice.id == localDeviceId,
                        isBusy = isSendingCommand,
                        onRefresh = {
                            onSendCommand(targetDevice, CommandType.SYNC_STATUS, 0)
                        },
                        onRequestRemove = {
                            pendingRemoveDevice = targetDevice
                        }
                    )
                }

                // 3. Connectivity & Hotspot Section Header
                item {
                    SectionHeader(
                        title = stringResource(R.string.section_connectivity),
                        badge = "REMOTE"
                    )
                }

                // 4. Local Hotspot Direct Toggle Hero Card
                item {
                    LocalHotspotControlCard(
                        device = targetDevice,
                        enabled = !isSendingCommand,
                        onToggle = { turnOn ->
                            onSendCommand(
                                targetDevice,
                                if (turnOn) CommandType.LOCAL_HOTSPOT_ON else CommandType.LOCAL_HOTSPOT_OFF,
                                0
                            )
                        },
                        onCopyCredentials = { ssid, pass ->
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            val clipText = "SSID: $ssid\nPassword: $pass"
                            cm?.setPrimaryClip(ClipData.newPlainText("Hotspot Credentials", clipText))
                            onShowMessage("Copied hotspot SSID & password")
                        }
                    )
                }

                // 5. Mobile Data, Internet Hotspot & Wi-Fi OS Panel Controls
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        ConnectivityPanelRow(
                            title = "Mobile Data",
                            statusText = if (targetDevice.mobileDataEnabled) "ON" else "OFF",
                            isActive = targetDevice.mobileDataEnabled,
                            icon = if (targetDevice.mobileDataEnabled) {
                                Icons.Rounded.SignalCellular4Bar
                            } else {
                                Icons.Rounded.SignalCellularOff
                            },
                            actionLabel = "Open Panel",
                            tag = "command_mobile_data_panel",
                            enabled = !isSendingCommand,
                            onAction = {
                                onSendCommand(targetDevice, CommandType.OPEN_MOBILE_DATA_SETTINGS, 0)
                            }
                        )

                        ConnectivityPanelRow(
                            title = "Internet Hotspot",
                            statusText = "Tethering",
                            isActive = false,
                            icon = Icons.Rounded.Router,
                            actionLabel = "Open Settings",
                            tag = "command_internet_hotspot_settings",
                            enabled = !isSendingCommand,
                            onAction = {
                                onSendCommand(targetDevice, CommandType.OPEN_HOTSPOT_SETTINGS, 0)
                            }
                        )

                        ConnectivityPanelRow(
                            title = "Wi-Fi Radio",
                            statusText = if (targetDevice.wifiEnabled) "ON" else "OFF",
                            isActive = targetDevice.wifiEnabled,
                            icon = if (targetDevice.wifiEnabled) Icons.Rounded.Wifi else Icons.Rounded.WifiOff,
                            actionLabel = "Open Panel",
                            tag = "command_wifi_panel",
                            enabled = !isSendingCommand,
                            onAction = {
                                onSendCommand(targetDevice, CommandType.OPEN_WIFI_SETTINGS, 0)
                            }
                        )

                        ConnectivityPanelRow(
                            title = "Airplane Mode",
                            statusText = if (targetDevice.airplaneModeOn) "ON" else "OFF",
                            isActive = targetDevice.airplaneModeOn,
                            icon = if (targetDevice.airplaneModeOn) {
                                Icons.Rounded.AirplanemodeActive
                            } else {
                                Icons.Rounded.AirplanemodeInactive
                            },
                            actionLabel = "Open Settings",
                            tag = "command_airplane_mode_settings",
                            enabled = !isSendingCommand,
                            onAction = {
                                onSendCommand(targetDevice, CommandType.OPEN_AIRPLANE_MODE_SETTINGS, 0)
                            }
                        )

                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
                            border = BorderStroke(
                                1.dp,
                                MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Info,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.size(18.dp).padding(top = 1.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = stringResource(R.string.os_panel_info),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }

                // 6. Direct Hardware Controls Section Header
                item {
                    SectionHeader(
                        title = stringResource(R.string.section_hardware),
                        badge = "DIRECT"
                    )
                }

                // 7. Flashlight & Locate Ring Row
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        QuickHardwareTile(
                            modifier = Modifier.weight(1f),
                            title = "Flashlight",
                            subtitle = if (targetDevice.flashlightOn) "Torch ON" else "Torch OFF",
                            icon = if (targetDevice.flashlightOn) {
                                Icons.Rounded.FlashlightOn
                            } else {
                                Icons.Rounded.FlashlightOff
                            },
                            active = targetDevice.flashlightOn,
                            accentColor = MaterialTheme.colorScheme.tertiary,
                            tag = "command_flashlight_toggle",
                            enabled = !isSendingCommand,
                            onClick = {
                                onSendCommand(
                                    targetDevice,
                                    if (targetDevice.flashlightOn) {
                                        CommandType.FLASHLIGHT_OFF
                                    } else {
                                        CommandType.FLASHLIGHT_ON
                                    },
                                    0
                                )
                            }
                        )

                        QuickHardwareTile(
                            modifier = Modifier.weight(1f),
                            title = "Ring Phone",
                            subtitle = "Sound & Vibrate",
                            icon = Icons.Rounded.PhonelinkRing,
                            active = false,
                            accentColor = MaterialTheme.colorScheme.secondary,
                            tag = "command_ring_find",
                            enabled = !isSendingCommand,
                            onClick = {
                                onSendCommand(targetDevice, CommandType.RING_FIND, 0)
                            }
                        )
                    }
                }

                // 8. Ringer Mode Segmented Card
                item {
                    RingerControlCard(
                        currentMode = RingerModeValue.fromWire(targetDevice.ringerMode),
                        enabled = !isSendingCommand,
                        onSelectMode = { mode ->
                            val cmd = when (mode) {
                                RingerModeValue.NORMAL -> CommandType.RINGER_NORMAL
                                RingerModeValue.VIBRATE -> CommandType.RINGER_VIBRATE
                                RingerModeValue.SILENT -> CommandType.RINGER_SILENT
                            }
                            onSendCommand(targetDevice, cmd, 0)
                        }
                    )
                }

                // 9. Media Volume Card
                item {
                    VolumeControlCard(
                        sliderValue = volumeSliderValue,
                        onSliderChange = { volumeSliderValue = it },
                        enabled = !isSendingCommand,
                        onApplyVolume = {
                            onSendCommand(
                                targetDevice,
                                CommandType.SET_VOLUME,
                                volumeSliderValue.roundToInt().coerceIn(0, 100)
                            )
                        }
                    )
                }

                // 10. Opt-In Approximate Location Card
                item {
                    LocationControlCard(
                        device = targetDevice,
                        enabled = !isSendingCommand,
                        onRefreshLocation = {
                            onSendCommand(targetDevice, CommandType.REQUEST_LOCATION, 0)
                        },
                        onOpenMaps = { lat, lng, label ->
                            val geoUri = Uri.parse(
                                "geo:$lat,$lng?q=$lat,$lng(${Uri.encode(label)})"
                            )
                            val mapIntent = Intent(Intent.ACTION_VIEW, geoUri)
                            try {
                                context.startActivity(mapIntent)
                            } catch (_: Exception) {
                                onShowMessage("No maps app available to open coordinates.")
                            }
                        }
                    )
                }

                // 11. YouTube App Launch & Playback Stop Card
                item {
                    YouTubeControlCard(
                        enabled = !isSendingCommand,
                        onOpenYouTube = {
                            onSendCommand(targetDevice, CommandType.OPEN_YOUTUBE, 0)
                        },
                        onStopYouTube = {
                            onSendCommand(targetDevice, CommandType.STOP_YOUTUBE, 0)
                        }
                    )
                }

                item { Spacer(modifier = Modifier.height(12.dp)) }
            }

            pendingRemoveDevice?.let { toRemove ->
                AlertDialog(
                    onDismissRequest = { pendingRemoveDevice = null },
                    title = { Text("Remove Paired Phone?") },
                    text = {
                        Text(
                            "Remove \"${toRemove.deviceName.ifBlank { toRemove.modelName }}\" from your paired list? Useful for clearing old entries after reinstalling the app."
                        )
                    },
                    confirmButton = {
                        Button(
                            onClick = {
                                onRemoveDevice(toRemove)
                                pendingRemoveDevice = null
                            },
                            modifier = Modifier.testTag("confirm_remove_device_button")
                        ) {
                            Text("Remove")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { pendingRemoveDevice = null }) {
                            Text("Cancel")
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun DeviceChip(
    device: PairedDevice,
    isSelected: Boolean,
    isThisPhone: Boolean,
    onClick: () -> Unit
) {
    val containerColor = if (isSelected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surface
    }
    val borderColor = if (isSelected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = BorderStroke(if (isSelected) 1.5.dp else 1.dp, borderColor),
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("device_chip_${device.id}")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(
                        if (device.receiverActive) MaterialTheme.colorScheme.secondary
                        else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                    )
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column {
                Text(
                    text = device.deviceName.ifBlank { device.modelName },
                    style = MaterialTheme.typography.titleSmall,
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (isThisPhone) {
                    Text(
                        text = "THIS PHONE",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

@Composable
private fun TelemetryHeroCard(
    device: PairedDevice,
    isThisPhone: Boolean,
    isBusy: Boolean,
    onRefresh: () -> Unit,
    onRequestRemove: () -> Unit
) {
    val netType = NetworkTypeValue.fromWire(device.networkType)
    val ringer = RingerModeValue.fromWire(device.ringerMode)
    val lastUpdated = device.updatedAt ?: device.createdAt ?: Timestamp.now()
    val relativeTime = DateUtils.getRelativeTimeSpanString(
        lastUpdated.toDate().time,
        System.currentTimeMillis(),
        DateUtils.SECOND_IN_MILLIS,
        DateUtils.FORMAT_ABBREV_RELATIVE
    ).toString()

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = device.deviceName.ifBlank { device.modelName },
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (isThisPhone) {
                            Spacer(modifier = Modifier.width(8.dp))
                            StatusPill(
                                text = "LOCAL",
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = "${device.modelName} • Synced $relativeTime",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!isThisPhone) {
                        IconButton(
                            onClick = onRequestRemove,
                            modifier = Modifier.testTag("remove_paired_device_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Remove paired device",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                    IconButton(
                        onClick = onRefresh,
                        enabled = !isBusy,
                        modifier = Modifier.testTag("refresh_target_status_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh target phone status",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TelemetryBadge(
                    modifier = Modifier.weight(1f),
                    icon = if (device.charging) Icons.Rounded.BatteryChargingFull else Icons.Rounded.BatteryStd,
                    label = "BATTERY",
                    value = "${device.batteryLevel}%",
                    highlight = device.charging
                )
                TelemetryBadge(
                    modifier = Modifier.weight(1f),
                    icon = when (netType) {
                        NetworkTypeValue.WIFI -> Icons.Rounded.Wifi
                        NetworkTypeValue.CELLULAR -> Icons.Rounded.SignalCellular4Bar
                        NetworkTypeValue.OFFLINE -> Icons.Rounded.WifiOff
                    },
                    label = "NETWORK",
                    value = netType.label,
                    highlight = netType != NetworkTypeValue.OFFLINE
                )
                TelemetryBadge(
                    modifier = Modifier.weight(1f),
                    icon = when (ringer) {
                        RingerModeValue.NORMAL -> Icons.Rounded.NotificationsActive
                        RingerModeValue.VIBRATE -> Icons.Rounded.Vibration
                        RingerModeValue.SILENT -> Icons.Rounded.NotificationsOff
                    },
                    label = "RINGER",
                    value = ringer.label,
                    highlight = false
                )
            }

            if (!device.receiverActive) {
                Spacer(modifier = Modifier.height(12.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Remote listener is paused on this device. Enable it in This Phone to execute incoming commands.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun TelemetryBadge(
    modifier: Modifier = Modifier,
    icon: ImageVector,
    label: String,
    value: String,
    highlight: Boolean
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (highlight) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun LocalHotspotControlCard(
    device: PairedDevice,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    onCopyCredentials: (String, String) -> Unit
) {
    val active = device.localHotspotActive

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = if (active) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(
            width = if (active) 1.5.dp else 1.dp,
            color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (active) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WifiTethering,
                            contentDescription = "Local Wi-Fi Hotspot",
                            tint = if (active) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                            modifier = Modifier.padding(12.dp).size(24.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(14.dp))
                    Column {
                        Text(
                            text = "Local Wi-Fi Hotspot",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = if (active) "Active • Local peer Wi-Fi network" else "Direct ON/OFF hotspot trigger",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Switch(
                    checked = active,
                    onCheckedChange = onToggle,
                    enabled = enabled,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                        checkedTrackColor = MaterialTheme.colorScheme.primary
                    ),
                    modifier = Modifier.testTag("local_hotspot_switch")
                )
            }

            AnimatedVisibility(visible = active && device.hotspotSsid.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 14.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "SSID: ${device.hotspotSsid}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            if (device.hotspotPassphrase.isNotBlank()) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "PASS: ${device.hotspotPassphrase}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                        FilledTonalButton(
                            onClick = {
                                onCopyCredentials(device.hotspotSsid, device.hotspotPassphrase)
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier.testTag("copy_hotspot_credentials_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = "Copy credentials",
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.copy_credentials))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConnectivityPanelRow(
    title: String,
    statusText: String,
    isActive: Boolean,
    icon: ImageVector,
    actionLabel: String,
    tag: String,
    enabled: Boolean,
    onAction: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (isActive) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    }
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (isActive) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(10.dp).size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isActive) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }

            FilledTonalButton(
                onClick = onAction,
                enabled = enabled,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                modifier = Modifier.testTag(tag)
            ) {
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.labelLarge
                )
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun QuickHardwareTile(
    modifier: Modifier = Modifier,
    title: String,
    subtitle: String,
    icon: ImageVector,
    active: Boolean,
    accentColor: Color,
    tag: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (active) accentColor.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (active) 1.5.dp else 1.dp,
            color = if (active) accentColor else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(18.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(tag)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Surface(
                shape = CircleShape,
                color = if (active) accentColor else MaterialTheme.colorScheme.surfaceVariant
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = if (active) MaterialTheme.colorScheme.background else accentColor,
                    modifier = Modifier.padding(10.dp).size(22.dp)
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun RingerControlCard(
    currentMode: RingerModeValue,
    enabled: Boolean,
    onSelectMode: (RingerModeValue) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Ringer Mode",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                RingerModeValue.entries.forEach { mode ->
                    val selected = mode == currentMode
                    val icon = when (mode) {
                        RingerModeValue.NORMAL -> Icons.Rounded.NotificationsActive
                        RingerModeValue.VIBRATE -> Icons.Rounded.Vibration
                        RingerModeValue.SILENT -> Icons.Rounded.NotificationsOff
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        border = BorderStroke(
                            1.dp,
                            if (selected) MaterialTheme.colorScheme.primary else Color.Transparent
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(enabled = enabled) { onSelectMode(mode) }
                            .testTag("command_ringer_${mode.wireValue}")
                    ) {
                        Column(
                            modifier = Modifier.padding(vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = mode.label,
                                tint = if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = mode.label,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VolumeControlCard(
    sliderValue: Float,
    onSliderChange: (Float) -> Unit,
    enabled: Boolean,
    onApplyVolume: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Media Volume",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Text(
                    text = "${sliderValue.roundToInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Slider(
                    value = sliderValue,
                    onValueChange = onSliderChange,
                    valueRange = 0f..100f,
                    enabled = enabled,
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.primary,
                        activeTrackColor = MaterialTheme.colorScheme.primary
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("media_volume_slider")
                )
                Button(
                    onClick = onApplyVolume,
                    enabled = enabled,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier.testTag("apply_volume_button")
                ) {
                    Text("Set")
                }
            }
        }
    }
}

@Composable
private fun LocationControlCard(
    device: PairedDevice,
    enabled: Boolean,
    onRefreshLocation: () -> Unit,
    onOpenMaps: (Double, Double, String) -> Unit
) {
    val sharingOn = device.locationSharingEnabled
    val hasCoords = sharingOn && device.hasLocation
    val formattedCoords = if (hasCoords) {
        String.format(Locale.US, "%.4f, %.4f", device.lastLatitude, device.lastLongitude)
    } else {
        null
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (hasCoords) 1.5.dp else 1.dp,
            color = if (hasCoords) {
                MaterialTheme.colorScheme.secondary.copy(alpha = 0.6f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.LocationOn,
                        contentDescription = null,
                        tint = if (sharingOn) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Approximate Location",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                StatusPill(
                    text = if (sharingOn) "SHARED" else "OFF",
                    containerColor = if (sharingOn) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                    contentColor = if (sharingOn) {
                        MaterialTheme.colorScheme.secondary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (formattedCoords != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                        Text(
                            text = formattedCoords,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.testTag("remote_location_coords")
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Approximate foreground coordinates (opt-in)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                Text(
                    text = if (!sharingOn) {
                        "Location sharing is off on this phone. Turn on Share Approximate Location in its This Phone tab to opt in."
                    } else {
                        "Location sharing is enabled, but no coordinates are synced yet. Tap Refresh while LinkSwitch is open on that phone."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalButton(
                    onClick = onRefreshLocation,
                    enabled = enabled,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("command_request_location")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MyLocation,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Refresh")
                }

                Button(
                    onClick = {
                        onOpenMaps(
                            device.lastLatitude,
                            device.lastLongitude,
                            device.deviceName.ifBlank { device.modelName }
                        )
                    },
                    enabled = hasCoords,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.secondary,
                        contentColor = MaterialTheme.colorScheme.onSecondary
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("open_location_maps_button")
                ) {
                    Text("Open Maps")
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun YouTubeControlCard(
    enabled: Boolean,
    onOpenYouTube: () -> Unit,
    onStopYouTube: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.SmartDisplay,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "YouTube Control",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                StatusPill(
                    text = "APP",
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "Launch YouTube on the paired phone, or stop playback and request the Home screen.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onOpenYouTube,
                    enabled = enabled,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("command_open_youtube")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Open YouTube")
                }

                FilledTonalButton(
                    onClick = onStopYouTube,
                    enabled = enabled,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("command_stop_youtube")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.StopCircle,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Stop YouTube")
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String, badge: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground
        )
        StatusPill(
            text = badge,
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun StatusPill(
    text: String,
    containerColor: Color,
    contentColor: Color
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = containerColor
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = contentColor,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

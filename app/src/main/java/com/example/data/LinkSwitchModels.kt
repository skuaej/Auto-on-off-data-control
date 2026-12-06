package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

enum class RingerModeValue(val wireValue: String, val label: String) {
    NORMAL("normal", "Normal"),
    VIBRATE("vibrate", "Vibrate"),
    SILENT("silent", "Silent");

    companion object {
        fun fromWire(raw: String): RingerModeValue =
            entries.firstOrNull { it.wireValue == raw } ?: NORMAL
    }
}

enum class NetworkTypeValue(val wireValue: String, val label: String) {
    WIFI("wifi", "Wi-Fi"),
    CELLULAR("cellular", "Mobile Data"),
    OFFLINE("offline", "Offline");

    companion object {
        fun fromWire(raw: String): NetworkTypeValue =
            entries.firstOrNull { it.wireValue == raw } ?: OFFLINE
    }
}

enum class CommandType(val wireValue: String, val label: String) {
    LOCAL_HOTSPOT_ON("LOCAL_HOTSPOT_ON", "Start Local Hotspot"),
    LOCAL_HOTSPOT_OFF("LOCAL_HOTSPOT_OFF", "Stop Local Hotspot"),
    OPEN_HOTSPOT_SETTINGS("OPEN_HOTSPOT_SETTINGS", "Open Hotspot Settings"),
    OPEN_MOBILE_DATA_SETTINGS("OPEN_MOBILE_DATA_SETTINGS", "Open Mobile Data Panel"),
    OPEN_WIFI_SETTINGS("OPEN_WIFI_SETTINGS", "Open Wi-Fi Panel"),
    OPEN_AIRPLANE_MODE_SETTINGS("OPEN_AIRPLANE_MODE_SETTINGS", "Open Airplane Mode Settings"),
    FLASHLIGHT_ON("FLASHLIGHT_ON", "Flashlight On"),
    FLASHLIGHT_OFF("FLASHLIGHT_OFF", "Flashlight Off"),
    RINGER_NORMAL("RINGER_NORMAL", "Ringer: Normal"),
    RINGER_VIBRATE("RINGER_VIBRATE", "Ringer: Vibrate"),
    RINGER_SILENT("RINGER_SILENT", "Ringer: Silent"),
    SET_VOLUME("SET_VOLUME", "Set Media Volume"),
    RING_FIND("RING_FIND", "Ring & Locate Phone"),
    REQUEST_LOCATION("REQUEST_LOCATION", "Check Approximate Location"),
    OPEN_YOUTUBE("OPEN_YOUTUBE", "Open YouTube"),
    STOP_YOUTUBE("STOP_YOUTUBE", "Stop YouTube"),
    SYNC_STATUS("SYNC_STATUS", "Refresh Live Status");

    companion object {
        fun fromWire(raw: String): CommandType? =
            entries.firstOrNull { it.wireValue == raw }
    }
}

enum class CommandStatus(val wireValue: String, val label: String) {
    PENDING("pending", "Pending"),
    EXECUTED("executed", "Executed"),
    NEEDS_PERMISSION("needs_permission", "Permission Needed"),
    FAILED("failed", "Failed");

    companion object {
        fun fromWire(raw: String): CommandStatus =
            entries.firstOrNull { it.wireValue == raw } ?: FAILED
    }
}

@Keep
@IgnoreExtraProperties
data class PairedDevice(
    @DocumentId val id: String = "",
    val userId: String = "",
    val deviceName: String = "",
    val modelName: String = "",
    val receiverActive: Boolean = true,
    val wifiEnabled: Boolean = false,
    val mobileDataEnabled: Boolean = false,
    val airplaneModeOn: Boolean = false,
    val localHotspotActive: Boolean = false,
    val hotspotSsid: String = "",
    val hotspotPassphrase: String = "",
    val flashlightOn: Boolean = false,
    val ringerMode: String = RingerModeValue.NORMAL.wireValue,
    val mediaVolumePercent: Long = 50L,
    val batteryLevel: Long = 100L,
    val charging: Boolean = false,
    val networkType: String = NetworkTypeValue.OFFLINE.wireValue,
    val locationSharingEnabled: Boolean = false,
    val hasLocation: Boolean = false,
    val lastLatitude: Double = 0.0,
    val lastLongitude: Double = 0.0,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class RemoteCommand(
    @DocumentId val id: String = "",
    val userId: String = "",
    val targetDeviceId: String = "",
    val targetDeviceName: String = "",
    val senderDeviceId: String = "",
    val senderDeviceName: String = "",
    val commandType: String = CommandType.SYNC_STATUS.wireValue,
    val payloadValue: Long = 0L,
    val status: String = CommandStatus.PENDING.wireValue,
    val resultMessage: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

data class DeviceTelemetrySnapshot(
    val wifiEnabled: Boolean,
    val mobileDataEnabled: Boolean,
    val airplaneModeOn: Boolean,
    val localHotspotActive: Boolean,
    val hotspotSsid: String,
    val hotspotPassphrase: String,
    val flashlightOn: Boolean,
    val ringerMode: RingerModeValue,
    val mediaVolumePercent: Int,
    val batteryLevel: Int,
    val charging: Boolean,
    val networkType: NetworkTypeValue,
    val locationSharingEnabled: Boolean,
    val hasLocation: Boolean,
    val lastLatitude: Double,
    val lastLongitude: Double
)

data class CommandExecutionOutcome(
    val status: CommandStatus,
    val message: String
)

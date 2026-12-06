package com.example.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.CommandExecutionOutcome
import com.example.data.CommandStatus
import com.example.data.CommandType
import com.example.data.DeviceTelemetrySnapshot
import com.example.data.LinkSwitchRepository
import com.example.data.PairedDevice
import com.example.data.RemoteCommand
import com.example.data.UiState
import com.example.hardware.DeviceControlManager
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Collections

class LinkSwitchViewModel(
    private val repository: LinkSwitchRepository,
    private val deviceControlManager: DeviceControlManager,
    private val currentUserId: String
) : ViewModel() {

    val localDeviceId: String = deviceControlManager.getOrCreateDeviceId()
    val localModelName: String = deviceControlManager.buildHardwareModelName()

    private val _localDeviceName = MutableStateFlow(deviceControlManager.getDeviceName())
    val localDeviceName: StateFlow<String> = _localDeviceName.asStateFlow()

    private val _receiverActive = MutableStateFlow(deviceControlManager.getReceiverActive())
    val receiverActive: StateFlow<Boolean> = _receiverActive.asStateFlow()

    private val _localTelemetry = MutableStateFlow(deviceControlManager.captureTelemetry())
    val localTelemetry: StateFlow<DeviceTelemetrySnapshot> = _localTelemetry.asStateFlow()

    private val _selectedTargetDeviceId = MutableStateFlow<String?>(null)
    val selectedTargetDeviceId: StateFlow<String?> = _selectedTargetDeviceId.asStateFlow()

    private val _isSendingCommand = MutableStateFlow(false)
    val isSendingCommand: StateFlow<Boolean> = _isSendingCommand.asStateFlow()

    private val _hasHotspotPermission = MutableStateFlow(deviceControlManager.hasHotspotPermission())
    val hasHotspotPermission: StateFlow<Boolean> = _hasHotspotPermission.asStateFlow()

    private val _hasLocationPermission = MutableStateFlow(deviceControlManager.hasLocationPermission())
    val hasLocationPermission: StateFlow<Boolean> = _hasLocationPermission.asStateFlow()

    private val _locationSharingEnabled = MutableStateFlow(deviceControlManager.getLocationSharingEnabled())
    val locationSharingEnabled: StateFlow<Boolean> = _locationSharingEnabled.asStateFlow()

    private val _hasDndAccess = MutableStateFlow(deviceControlManager.hasDoNotDisturbAccess())
    val hasDndAccess: StateFlow<Boolean> = _hasDndAccess.asStateFlow()

    private val _hasMediaControlAccess = MutableStateFlow(deviceControlManager.hasMediaControlAccess())
    val hasMediaControlAccess: StateFlow<Boolean> = _hasMediaControlAccess.asStateFlow()

    private val _snackbarMessages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val snackbarMessages: SharedFlow<String> = _snackbarMessages.asSharedFlow()

    private val inFlightCommandIds: MutableSet<String> =
        Collections.synchronizedSet(mutableSetOf())

    private var incomingCommandsJob: Job? = null
    private var heartbeatJob: Job? = null

    val devicesState: StateFlow<UiState<List<PairedDevice>>> =
        repository.observeDevices(currentUserId)
            .map<List<PairedDevice>, UiState<List<PairedDevice>>> { devices ->
                autoSelectTargetDeviceIfNeeded(devices)
                UiState.Success(devices)
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing paired devices", rootError)
                emit(UiState.Error(rootError.localizedMessage ?: "Failed to sync devices"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )

    val commandsState: StateFlow<UiState<List<RemoteCommand>>> =
        repository.observeCommands(currentUserId)
            .map<List<RemoteCommand>, UiState<List<RemoteCommand>>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing commands", rootError)
                emit(UiState.Error(rootError.localizedMessage ?: "Failed to sync activity"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )

    init {
        syncLocalDeviceTelemetry()
        startHeartbeatLoop()
        if (_receiverActive.value) {
            startIncomingCommandListener()
        }
    }

    private fun autoSelectTargetDeviceIfNeeded(devices: List<PairedDevice>) {
        val currentSelection = _selectedTargetDeviceId.value
        val stillExists = currentSelection != null && devices.any { it.id == currentSelection }
        if (!stillExists && devices.isNotEmpty()) {
            // Prefer selecting another paired phone first; fall back to this phone for self-testing
            val otherPhone = devices.firstOrNull { it.id != localDeviceId }
            _selectedTargetDeviceId.value = otherPhone?.id ?: devices.first().id
        }
    }

    fun selectTargetDevice(deviceId: String) {
        _selectedTargetDeviceId.value = deviceId
    }

    fun refreshPermissionStates() {
        _hasHotspotPermission.value = deviceControlManager.hasHotspotPermission()
        _hasLocationPermission.value = deviceControlManager.hasLocationPermission()
        _hasDndAccess.value = deviceControlManager.hasDoNotDisturbAccess()
        _hasMediaControlAccess.value = deviceControlManager.hasMediaControlAccess()
    }

    fun requiredHotspotPermissions(): Array<String> =
        deviceControlManager.requiredHotspotPermissions()

    fun openDoNotDisturbSettings() {
        deviceControlManager.openDoNotDisturbAccessSettings()
    }

    fun openMediaControlSettings() {
        deviceControlManager.openMediaControlAccessSettings()
    }

    fun syncLocalDeviceTelemetry(showToast: Boolean = false) {
        viewModelScope.launch {
            refreshPermissionStates()
            val snapshot = deviceControlManager.captureTelemetry()
            _localTelemetry.value = snapshot
            val result = repository.upsertLocalDevice(
                userId = currentUserId,
                deviceId = localDeviceId,
                deviceName = _localDeviceName.value,
                modelName = localModelName,
                receiverActive = _receiverActive.value,
                telemetry = snapshot
            )
            if (showToast) {
                if (result.isSuccess) {
                    _snackbarMessages.tryEmit("Live status synced to cloud")
                } else {
                    _snackbarMessages.tryEmit(
                        result.exceptionOrNull()?.localizedMessage ?: "Status sync failed"
                    )
                }
            }
        }
    }

    fun renameLocalDevice(newName: String) {
        val trimmed = newName.trim().take(60)
        if (trimmed.isEmpty()) {
            _snackbarMessages.tryEmit("Device name cannot be empty")
            return
        }
        deviceControlManager.saveDeviceName(trimmed)
        _localDeviceName.value = trimmed
        viewModelScope.launch {
            val result = repository.renameDevice(currentUserId, localDeviceId, trimmed)
            if (result.isSuccess) {
                _snackbarMessages.tryEmit("Renamed phone to $trimmed")
            } else {
                _snackbarMessages.tryEmit(
                    result.exceptionOrNull()?.localizedMessage ?: "Could not rename device"
                )
            }
        }
    }

    fun toggleReceiverActive(active: Boolean) {
        deviceControlManager.saveReceiverActive(active)
        _receiverActive.value = active
        if (active) {
            startIncomingCommandListener()
        } else {
            stopIncomingCommandListener()
        }
        viewModelScope.launch {
            val result = repository.setReceiverActive(currentUserId, localDeviceId, active)
            if (result.isSuccess) {
                _snackbarMessages.tryEmit(
                    if (active) "Remote command listener enabled"
                    else "Remote command listener paused"
                )
            } else {
                _snackbarMessages.tryEmit(
                    result.exceptionOrNull()?.localizedMessage ?: "Failed to update listener state"
                )
            }
        }
    }

    fun toggleLocationSharing(enabled: Boolean) {
        deviceControlManager.saveLocationSharingEnabled(enabled)
        _locationSharingEnabled.value = enabled
        viewModelScope.launch {
            val snapshot = deviceControlManager.captureTelemetry()
            _localTelemetry.value = snapshot
            val result = repository.setLocationSharing(
                userId = currentUserId,
                deviceId = localDeviceId,
                enabled = enabled,
                hasLocation = snapshot.hasLocation,
                latitude = snapshot.lastLatitude,
                longitude = snapshot.lastLongitude
            )
            if (result.isSuccess) {
                _snackbarMessages.tryEmit(
                    if (enabled) "Opt-in approximate location sharing enabled"
                    else "Location sharing turned off and cleared"
                )
            } else {
                _snackbarMessages.tryEmit(
                    result.exceptionOrNull()?.localizedMessage ?: "Failed to update location sharing"
                )
            }
        }
    }

    fun removePairedDevice(device: PairedDevice) {
        if (device.id == localDeviceId) {
            _snackbarMessages.tryEmit("Cannot remove the current active phone")
            return
        }
        viewModelScope.launch {
            val result = repository.removeDevice(currentUserId, device.id)
            if (result.isSuccess) {
                if (_selectedTargetDeviceId.value == device.id) {
                    _selectedTargetDeviceId.value = localDeviceId
                }
                _snackbarMessages.tryEmit("Removed ${device.deviceName}")
            } else {
                _snackbarMessages.tryEmit(
                    result.exceptionOrNull()?.localizedMessage ?: "Could not remove device"
                )
            }
        }
    }

    fun sendRemoteCommand(
        targetDevice: PairedDevice,
        commandType: CommandType,
        payloadValue: Int = 0
    ) {
        viewModelScope.launch {
            _isSendingCommand.value = true
            try {
                val result = repository.sendCommand(
                    userId = currentUserId,
                    targetDeviceId = targetDevice.id,
                    targetDeviceName = targetDevice.deviceName,
                    senderDeviceId = localDeviceId,
                    senderDeviceName = _localDeviceName.value,
                    commandType = commandType,
                    payloadValue = payloadValue
                )
                if (result.isSuccess) {
                    val targetLabel = if (targetDevice.id == localDeviceId) {
                        "this phone"
                    } else {
                        targetDevice.deviceName
                    }
                    _snackbarMessages.tryEmit("Sent \"${commandType.label}\" to $targetLabel")
                } else {
                    _snackbarMessages.tryEmit(
                        result.exceptionOrNull()?.localizedMessage ?: "Failed to dispatch command"
                    )
                }
            } finally {
                _isSendingCommand.value = false
            }
        }
    }

    fun clearCompletedCommands(commands: List<RemoteCommand>) {
        val completedIds = commands
            .filter { it.status != CommandStatus.PENDING.wireValue && it.id.isNotBlank() }
            .map { it.id }
        if (completedIds.isEmpty()) return
        viewModelScope.launch {
            val result = repository.deleteCompletedCommands(currentUserId, completedIds)
            if (result.isSuccess) {
                _snackbarMessages.tryEmit("Cleared ${completedIds.size} completed logs")
            } else {
                _snackbarMessages.tryEmit(
                    result.exceptionOrNull()?.localizedMessage ?: "Failed to clear logs"
                )
            }
        }
    }

    private fun startIncomingCommandListener() {
        incomingCommandsJob?.cancel()
        incomingCommandsJob = viewModelScope.launch {
            repository.observePendingCommandsForDevice(currentUserId, localDeviceId)
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    Log.w(TAG, "Pending command listener error", firestoreError ?: error)
                }
                .collect { pendingCommands ->
                    if (!_receiverActive.value) return@collect
                    for (cmd in pendingCommands) {
                        if (cmd.id.isBlank()) continue
                        if (inFlightCommandIds.add(cmd.id)) {
                            launch { processIncomingCommand(cmd) }
                        }
                    }
                }
        }
    }

    private suspend fun processIncomingCommand(command: RemoteCommand) {
        try {
            val type = CommandType.fromWire(command.commandType)
            val outcome = if (type != null) {
                deviceControlManager.executeCommand(type, command.payloadValue.toInt())
            } else {
                CommandExecutionOutcome(
                    status = CommandStatus.FAILED,
                    message = "Unsupported command type: ${command.commandType}"
                )
            }

            repository.completeCommand(currentUserId, command.id, outcome)

            // Push fresh hardware state immediately after executing command
            val freshTelemetry = deviceControlManager.captureTelemetry()
            _localTelemetry.value = freshTelemetry
            repository.upsertLocalDevice(
                userId = currentUserId,
                deviceId = localDeviceId,
                deviceName = _localDeviceName.value,
                modelName = localModelName,
                receiverActive = _receiverActive.value,
                telemetry = freshTelemetry
            )

            _snackbarMessages.tryEmit(outcome.message)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed executing incoming command ${command.id}", e)
            repository.completeCommand(
                currentUserId,
                command.id,
                CommandExecutionOutcome(
                    status = CommandStatus.FAILED,
                    message = e.localizedMessage ?: "Execution error"
                )
            )
        } finally {
            inFlightCommandIds.remove(command.id)
        }
    }

    private fun startHeartbeatLoop() {
        heartbeatJob?.cancel()
        heartbeatJob = viewModelScope.launch {
            while (isActive) {
                delay(HEARTBEAT_INTERVAL_MS)
                syncLocalDeviceTelemetry(showToast = false)
            }
        }
    }

    private fun stopIncomingCommandListener() {
        incomingCommandsJob?.cancel()
        incomingCommandsJob = null
    }

    fun prepareForSignOut() {
        stopIncomingCommandListener()
        heartbeatJob?.cancel()
        heartbeatJob = null
    }

    override fun onCleared() {
        super.onCleared()
        prepareForSignOut()
        deviceControlManager.release()
    }

    private companion object {
        const val TAG = "LinkSwitchVM"
        const val STOP_TIMEOUT_MILLIS = 5000L
        const val HEARTBEAT_INTERVAL_MS = 25_000L
    }
}

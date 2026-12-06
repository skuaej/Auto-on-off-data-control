package com.example.data

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class LinkSwitchRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    private fun devicesCollection(uid: String) =
        db.collection("users").document(uid).collection("devices")

    private fun commandsCollection(uid: String) =
        db.collection("users").document(uid).collection("commands")

    fun observeDevices(userId: String): Flow<List<PairedDevice>> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank" }
        val path = "users/$userId/devices"
        emitAll(
            devicesCollection(userId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        PairedDevice::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.updatedAt ?: it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeCommands(userId: String): Flow<List<RemoteCommand>> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank" }
        val path = "users/$userId/commands"
        emitAll(
            commandsCollection(userId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        RemoteCommand::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                        .take(50)
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observePendingCommandsForDevice(
        userId: String,
        targetDeviceId: String
    ): Flow<List<RemoteCommand>> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank" }
        require(targetDeviceId.isNotBlank()) { "Target device ID must not be blank" }
        val path = "users/$userId/commands"
        emitAll(
            commandsCollection(userId)
                .whereEqualTo("targetDeviceId", targetDeviceId)
                .whereEqualTo("status", CommandStatus.PENDING.wireValue)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        RemoteCommand::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedBy { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun upsertLocalDevice(
        userId: String,
        deviceId: String,
        deviceName: String,
        modelName: String,
        receiverActive: Boolean,
        telemetry: DeviceTelemetrySnapshot
    ): Result<Unit> {
        val docPath = "users/$userId/devices/$deviceId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            require(deviceId.isNotBlank()) { "Device ID cannot be blank" }

            val cleanName = deviceName.trim().take(60).ifEmpty { "My Android Phone" }
            val cleanModel = modelName.trim().take(80).ifEmpty { "Android Device" }
            val docRef = devicesCollection(uid).document(deviceId)
            val existingSnap = docRef.get().await()

            if (existingSnap.exists()) {
                val updateMap = mapOf(
                    "deviceName" to cleanName,
                    "modelName" to cleanModel,
                    "receiverActive" to receiverActive,
                    "wifiEnabled" to telemetry.wifiEnabled,
                    "mobileDataEnabled" to telemetry.mobileDataEnabled,
                    "airplaneModeOn" to telemetry.airplaneModeOn,
                    "localHotspotActive" to telemetry.localHotspotActive,
                    "hotspotSsid" to telemetry.hotspotSsid.take(64),
                    "hotspotPassphrase" to telemetry.hotspotPassphrase.take(64),
                    "flashlightOn" to telemetry.flashlightOn,
                    "ringerMode" to telemetry.ringerMode.wireValue,
                    "mediaVolumePercent" to telemetry.mediaVolumePercent.coerceIn(0, 100),
                    "batteryLevel" to telemetry.batteryLevel.coerceIn(0, 100),
                    "charging" to telemetry.charging,
                    "networkType" to telemetry.networkType.wireValue,
                    "locationSharingEnabled" to telemetry.locationSharingEnabled,
                    "hasLocation" to telemetry.hasLocation,
                    "lastLatitude" to telemetry.lastLatitude.coerceIn(-90.0, 90.0),
                    "lastLongitude" to telemetry.lastLongitude.coerceIn(-180.0, 180.0),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.update(updateMap).await()
            } else {
                val createMap = mapOf(
                    "userId" to uid,
                    "deviceName" to cleanName,
                    "modelName" to cleanModel,
                    "receiverActive" to receiverActive,
                    "wifiEnabled" to telemetry.wifiEnabled,
                    "mobileDataEnabled" to telemetry.mobileDataEnabled,
                    "airplaneModeOn" to telemetry.airplaneModeOn,
                    "localHotspotActive" to telemetry.localHotspotActive,
                    "hotspotSsid" to telemetry.hotspotSsid.take(64),
                    "hotspotPassphrase" to telemetry.hotspotPassphrase.take(64),
                    "flashlightOn" to telemetry.flashlightOn,
                    "ringerMode" to telemetry.ringerMode.wireValue,
                    "mediaVolumePercent" to telemetry.mediaVolumePercent.coerceIn(0, 100),
                    "batteryLevel" to telemetry.batteryLevel.coerceIn(0, 100),
                    "charging" to telemetry.charging,
                    "networkType" to telemetry.networkType.wireValue,
                    "locationSharingEnabled" to telemetry.locationSharingEnabled,
                    "hasLocation" to telemetry.hasLocation,
                    "lastLatitude" to telemetry.lastLatitude.coerceIn(-90.0, 90.0),
                    "lastLongitude" to telemetry.lastLongitude.coerceIn(-180.0, 180.0),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(createMap).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun renameDevice(userId: String, deviceId: String, newName: String): Result<Unit> {
        val docPath = "users/$userId/devices/$deviceId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            val trimmed = newName.trim().take(60)
            require(trimmed.isNotEmpty()) { "Device name cannot be empty" }
            devicesCollection(uid).document(deviceId).update(
                mapOf(
                    "deviceName" to trimmed,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun setReceiverActive(
        userId: String,
        deviceId: String,
        active: Boolean
    ): Result<Unit> {
        val docPath = "users/$userId/devices/$deviceId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            devicesCollection(uid).document(deviceId).update(
                mapOf(
                    "receiverActive" to active,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun setLocationSharing(
        userId: String,
        deviceId: String,
        enabled: Boolean,
        hasLocation: Boolean,
        latitude: Double,
        longitude: Double
    ): Result<Unit> {
        val docPath = "users/$userId/devices/$deviceId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            devicesCollection(uid).document(deviceId).update(
                mapOf(
                    "locationSharingEnabled" to enabled,
                    "hasLocation" to if (enabled) hasLocation else false,
                    "lastLatitude" to if (enabled && hasLocation) latitude.coerceIn(-90.0, 90.0) else 0.0,
                    "lastLongitude" to if (enabled && hasLocation) longitude.coerceIn(-180.0, 180.0) else 0.0,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun removeDevice(userId: String, deviceId: String): Result<Unit> {
        val docPath = "users/$userId/devices/$deviceId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            devicesCollection(uid).document(deviceId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun sendCommand(
        userId: String,
        targetDeviceId: String,
        targetDeviceName: String,
        senderDeviceId: String,
        senderDeviceName: String,
        commandType: CommandType,
        payloadValue: Int = 0
    ): Result<String> {
        var docPath = "users/$userId/commands"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            require(targetDeviceId.isNotBlank()) { "Target device ID cannot be blank" }
            require(senderDeviceId.isNotBlank()) { "Sender device ID cannot be blank" }

            val docRef = commandsCollection(uid).document()
            docPath = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "targetDeviceId" to targetDeviceId,
                "targetDeviceName" to targetDeviceName.trim().take(60).ifEmpty { "Target Phone" },
                "senderDeviceId" to senderDeviceId,
                "senderDeviceName" to senderDeviceName.trim().take(60).ifEmpty { "Controller" },
                "commandType" to commandType.wireValue,
                "payloadValue" to payloadValue.coerceIn(0, 100),
                "status" to CommandStatus.PENDING.wireValue,
                "resultMessage" to "",
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun completeCommand(
        userId: String,
        commandId: String,
        outcome: CommandExecutionOutcome
    ): Result<Unit> {
        val docPath = "users/$userId/commands/$commandId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            require(commandId.isNotBlank()) { "Command ID cannot be blank" }
            require(outcome.status != CommandStatus.PENDING) {
                "Completion status must be a terminal state"
            }

            commandsCollection(uid).document(commandId).update(
                mapOf(
                    "status" to outcome.status.wireValue,
                    "resultMessage" to outcome.message.take(240),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteCompletedCommands(
        userId: String,
        commandIds: List<String>
    ): Result<Unit> {
        val path = "users/$userId/commands"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            if (commandIds.isEmpty()) return Result.success(Unit)
            val batch = db.batch()
            commandIds.take(50).forEach { id ->
                if (id.isNotBlank()) {
                    batch.delete(commandsCollection(uid).document(id))
                }
            }
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }
}

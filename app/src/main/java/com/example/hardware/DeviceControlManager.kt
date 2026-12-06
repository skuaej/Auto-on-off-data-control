package com.example.hardware

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.location.Location
import android.location.LocationManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.RingtoneManager
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.data.CommandExecutionOutcome
import com.example.data.CommandStatus
import com.example.data.CommandType
import com.example.data.DeviceTelemetrySnapshot
import com.example.data.NetworkTypeValue
import com.example.data.RingerModeValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.math.roundToInt

class DeviceControlManager(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val mainHandler = Handler(Looper.getMainLooper())

    private val wifiManager =
        appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    private val audioManager =
        appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val notificationManager =
        appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
    private val cameraManager =
        appContext.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
    private val locationManager =
        appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
    private val mediaSessionManager =
        appContext.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager

    @Volatile
    private var localHotspotReservation: WifiManager.LocalOnlyHotspotReservation? = null

    @Volatile
    private var currentHotspotSsid: String = ""

    @Volatile
    private var currentHotspotPassphrase: String = ""

    @Volatile
    private var torchCurrentlyOn: Boolean = false

    @Volatile
    private var cachedLocation: Pair<Double, Double>? = null

    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            torchCurrentlyOn = enabled
        }
    }

    init {
        try {
            cameraManager?.registerTorchCallback(torchCallback, mainHandler)
        } catch (e: Exception) {
            Log.w(TAG, "Unable to register torch callback: ${e.message}")
        }
    }

    fun getOrCreateDeviceId(): String {
        val existing = prefs.getString(KEY_DEVICE_ID, null)
        if (!existing.isNullOrBlank()) return existing
        val cleanUuid = UUID.randomUUID().toString().replace("-", "").take(12)
        val created = "dev_$cleanUuid"
        prefs.edit().putString(KEY_DEVICE_ID, created).apply()
        return created
    }

    fun getDeviceName(): String {
        val stored = prefs.getString(KEY_DEVICE_NAME, null)
        if (!stored.isNullOrBlank()) return stored
        val defaultName = buildHardwareModelName().take(60)
        prefs.edit().putString(KEY_DEVICE_NAME, defaultName).apply()
        return defaultName
    }

    fun saveDeviceName(name: String) {
        val clean = name.trim().take(60)
        if (clean.isNotEmpty()) {
            prefs.edit().putString(KEY_DEVICE_NAME, clean).apply()
        }
    }

    fun getReceiverActive(): Boolean = prefs.getBoolean(KEY_RECEIVER_ACTIVE, true)

    fun saveReceiverActive(active: Boolean) {
        prefs.edit().putBoolean(KEY_RECEIVER_ACTIVE, active).apply()
    }

    fun getLocationSharingEnabled(): Boolean = prefs.getBoolean(KEY_LOCATION_SHARING, false)

    fun saveLocationSharingEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_LOCATION_SHARING, enabled).apply()
        if (!enabled) {
            cachedLocation = null
        }
    }

    fun hasLocationPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun buildHardwareModelName(): String {
        val manufacturer = Build.MANUFACTURER.orEmpty().trim()
        val model = Build.MODEL.orEmpty().trim()
        val combined = if (model.startsWith(manufacturer, ignoreCase = true)) {
            model
        } else {
            "$manufacturer $model".trim()
        }
        return combined.ifEmpty { "Android Phone" }.take(80)
    }

    fun requiredHotspotPermissions(): Array<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(Manifest.permission.NEARBY_WIFI_DEVICES)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    fun hasHotspotPermission(): Boolean {
        return requiredHotspotPermissions().all { perm ->
            ContextCompat.checkSelfPermission(appContext, perm) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun hasDoNotDisturbAccess(): Boolean {
        return notificationManager?.isNotificationPolicyAccessGranted ?: false
    }

    fun openDoNotDisturbAccessSettings() {
        launchSettingsIntent(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
    }

    fun hasMediaControlAccess(): Boolean {
        return try {
            NotificationManagerCompat.getEnabledListenerPackages(appContext)
                .contains(appContext.packageName)
        } catch (_: Exception) {
            false
        }
    }

    fun openMediaControlAccessSettings() {
        launchSettingsIntent(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    }

    fun captureTelemetry(): DeviceTelemetrySnapshot {
        val wifiOn = try {
            wifiManager?.isWifiEnabled ?: false
        } catch (_: Exception) {
            false
        }

        val mobileDataOn = readMobileDataEnabled()
        val airplaneModeOn = readAirplaneModeOn()
        val networkType = readActiveNetworkType()
        val (batteryLevel, charging) = readBatteryInfo()
        val ringerMode = readRingerMode()
        val mediaVolume = readMediaVolumePercent()
        val locationSharing = getLocationSharingEnabled()
        val (hasLoc, lat, lng) = if (locationSharing && hasLocationPermission()) {
            val cached = cachedLocation
            if (cached != null) {
                Triple(true, cached.first, cached.second)
            } else {
                val lastKnown = readLastKnownCoarseLocation()
                if (lastKnown != null) {
                    cachedLocation = lastKnown.latitude to lastKnown.longitude
                    Triple(true, lastKnown.latitude, lastKnown.longitude)
                } else {
                    Triple(false, 0.0, 0.0)
                }
            }
        } else {
            Triple(false, 0.0, 0.0)
        }

        return DeviceTelemetrySnapshot(
            wifiEnabled = wifiOn,
            mobileDataEnabled = mobileDataOn,
            airplaneModeOn = airplaneModeOn,
            localHotspotActive = localHotspotReservation != null,
            hotspotSsid = currentHotspotSsid,
            hotspotPassphrase = currentHotspotPassphrase,
            flashlightOn = torchCurrentlyOn,
            ringerMode = ringerMode,
            mediaVolumePercent = mediaVolume,
            batteryLevel = batteryLevel,
            charging = charging,
            networkType = networkType,
            locationSharingEnabled = locationSharing,
            hasLocation = hasLoc,
            lastLatitude = lat,
            lastLongitude = lng
        )
    }

    suspend fun executeCommand(
        commandType: CommandType,
        payloadValue: Int
    ): CommandExecutionOutcome {
        return when (commandType) {
            CommandType.LOCAL_HOTSPOT_ON -> startLocalHotspot()
            CommandType.LOCAL_HOTSPOT_OFF -> stopLocalHotspot()
            CommandType.OPEN_HOTSPOT_SETTINGS -> openHotspotTetheringSettings()
            CommandType.OPEN_MOBILE_DATA_SETTINGS -> openMobileDataPanel()
            CommandType.OPEN_WIFI_SETTINGS -> openWifiPanel()
            CommandType.OPEN_AIRPLANE_MODE_SETTINGS -> openAirplaneModeSettings()
            CommandType.FLASHLIGHT_ON -> setFlashlight(true)
            CommandType.FLASHLIGHT_OFF -> setFlashlight(false)
            CommandType.RINGER_NORMAL -> setRingerMode(RingerModeValue.NORMAL)
            CommandType.RINGER_VIBRATE -> setRingerMode(RingerModeValue.VIBRATE)
            CommandType.RINGER_SILENT -> setRingerMode(RingerModeValue.SILENT)
            CommandType.SET_VOLUME -> setMediaVolumePercent(payloadValue)
            CommandType.RING_FIND -> triggerRingAndVibrate()
            CommandType.REQUEST_LOCATION -> requestApproximateLocation()
            CommandType.OPEN_YOUTUBE -> openYouTubeApp()
            CommandType.STOP_YOUTUBE -> stopYouTubePlayback()
            CommandType.SYNC_STATUS -> CommandExecutionOutcome(
                status = CommandStatus.EXECUTED,
                message = "Live telemetry refreshed."
            )
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun startLocalHotspot(): CommandExecutionOutcome {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return CommandExecutionOutcome(
                status = CommandStatus.FAILED,
                message = "Local-only hotspot requires Android 8.0 or newer."
            )
        }
        val wm = wifiManager ?: return CommandExecutionOutcome(
            status = CommandStatus.FAILED,
            message = "Wi-Fi hardware is unavailable on this device."
        )
        if (!hasHotspotPermission()) {
            val permLabel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                "Nearby Wi-Fi Devices"
            } else {
                "Location"
            }
            return CommandExecutionOutcome(
                status = CommandStatus.NEEDS_PERMISSION,
                message = "Grant $permLabel permission in the This Phone tab to start Local Hotspot."
            )
        }
        if (localHotspotReservation != null) {
            return CommandExecutionOutcome(
                status = CommandStatus.EXECUTED,
                message = "Local hotspot already active ($currentHotspotSsid)."
            )
        }

        val outcome = withTimeoutOrNull(10_000L) {
            suspendCancellableCoroutine { cont ->
                try {
                    wm.startLocalOnlyHotspot(
                        object : WifiManager.LocalOnlyHotspotCallback() {
                            override fun onStarted(reservation: WifiManager.LocalOnlyHotspotReservation) {
                                localHotspotReservation = reservation
                                val (ssid, pass) = extractHotspotCredentials(reservation)
                                currentHotspotSsid = ssid
                                currentHotspotPassphrase = pass
                                if (cont.isActive) {
                                    cont.resume(
                                        CommandExecutionOutcome(
                                            status = CommandStatus.EXECUTED,
                                            message = if (ssid.isNotBlank()) {
                                                "Local hotspot active: $ssid"
                                            } else {
                                                "Local hotspot started."
                                            }
                                        )
                                    )
                                }
                            }

                            override fun onStopped() {
                                clearHotspotState()
                            }

                            override fun onFailed(reason: Int) {
                                clearHotspotState()
                                val detail = when (reason) {
                                    ERROR_NO_CHANNEL -> "No Wi-Fi channel available (check Wi-Fi/hotspot hardware)."
                                    ERROR_INCOMPATIBLE_MODE -> buildIncompatibleHotspotMessage()
                                    ERROR_TETHERING_DISALLOWED -> "Hotspot is disallowed by device policy."
                                    else -> "Local hotspot failed to start (code $reason)."
                                }
                                if (cont.isActive) {
                                    cont.resume(
                                        CommandExecutionOutcome(
                                            status = CommandStatus.FAILED,
                                            message = detail
                                        )
                                    )
                                }
                            }
                        },
                        mainHandler
                    )
                } catch (se: SecurityException) {
                    if (cont.isActive) {
                        cont.resume(
                            CommandExecutionOutcome(
                                status = CommandStatus.NEEDS_PERMISSION,
                                message = "Missing Wi-Fi hotspot permission: ${se.localizedMessage ?: "denied"}"
                            )
                        )
                    }
                } catch (e: Exception) {
                    if (cont.isActive) {
                        cont.resume(
                            CommandExecutionOutcome(
                                status = CommandStatus.FAILED,
                                message = e.localizedMessage ?: "Could not start local hotspot."
                            )
                        )
                    }
                }
            }
        }

        return outcome ?: CommandExecutionOutcome(
            status = CommandStatus.FAILED,
            message = "Timed out starting local hotspot."
        )
    }

    private fun stopLocalHotspot(): CommandExecutionOutcome {
        val active = localHotspotReservation
        return if (active != null) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    active.close()
                }
            } catch (e: Exception) {
                Log.w(TAG, "Error closing local hotspot: ${e.message}")
            }
            clearHotspotState()
            CommandExecutionOutcome(
                status = CommandStatus.EXECUTED,
                message = "Local hotspot turned off."
            )
        } else {
            clearHotspotState()
            CommandExecutionOutcome(
                status = CommandStatus.EXECUTED,
                message = "Local hotspot is already off."
            )
        }
    }

    private fun clearHotspotState() {
        localHotspotReservation = null
        currentHotspotSsid = ""
        currentHotspotPassphrase = ""
    }

    private fun buildIncompatibleHotspotMessage(): String {
        if (readAirplaneModeOn()) {
            return "Turn off Airplane Mode on this phone before starting Local Hotspot."
        }
        val locationDisabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            locationManager?.isLocationEnabled == false
        if (locationDisabled) {
            return "Turn on device Location (GPS) in Quick Settings to start Local Hotspot."
        }
        return "Blocked by Android (Incompatible mode) — turn off Personal Hotspot or Wi-Fi Direct and keep LinkSwitch open on screen."
    }

    @Suppress("DEPRECATION")
    private fun extractHotspotCredentials(
        reservation: WifiManager.LocalOnlyHotspotReservation
    ): Pair<String, String> {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val cfg = reservation.softApConfiguration
                val ssid = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    cfg.wifiSsid?.toString()?.trim('"').orEmpty()
                } else {
                    cfg.ssid.orEmpty()
                }
                val pass = cfg.passphrase.orEmpty()
                ssid.take(64) to pass.take(64)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val cfg = reservation.wifiConfiguration
                cfg?.SSID.orEmpty().trim('"').take(64) to cfg?.preSharedKey.orEmpty().take(64)
            } else {
                "" to ""
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to read hotspot credentials: ${e.message}")
            "" to ""
        }
    }

    private fun openHotspotTetheringSettings(): CommandExecutionOutcome {
        val tetherIntent = Intent().apply {
            component = ComponentName(
                "com.android.settings",
                "com.android.settings.TetherSettings"
            )
        }
        val openedTether = launchSettingsIntent(tetherIntent)
        val opened = openedTether || launchSettingsIntent(Intent(Settings.ACTION_WIRELESS_SETTINGS))
        return if (opened) {
            CommandExecutionOutcome(
                status = CommandStatus.EXECUTED,
                message = "Opened Hotspot & Tethering settings for 1-tap toggle."
            )
        } else {
            CommandExecutionOutcome(
                status = CommandStatus.FAILED,
                message = "Unable to open Hotspot settings on this device."
            )
        }
    }

    private fun openMobileDataPanel(): CommandExecutionOutcome {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
        } else {
            Intent(Settings.ACTION_DATA_ROAMING_SETTINGS)
        }
        val opened = launchSettingsIntent(intent) ||
            launchSettingsIntent(Intent(Settings.ACTION_WIRELESS_SETTINGS))
        return if (opened) {
            CommandExecutionOutcome(
                status = CommandStatus.EXECUTED,
                message = "Opened Android Internet & Mobile Data panel for 1-tap toggle."
            )
        } else {
            CommandExecutionOutcome(
                status = CommandStatus.FAILED,
                message = "Unable to open Mobile Data settings panel."
            )
        }
    }

    private fun openWifiPanel(): CommandExecutionOutcome {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Intent(Settings.Panel.ACTION_WIFI)
        } else {
            Intent(Settings.ACTION_WIFI_SETTINGS)
        }
        val opened = launchSettingsIntent(intent) ||
            launchSettingsIntent(Intent(Settings.ACTION_WIFI_SETTINGS))
        return if (opened) {
            CommandExecutionOutcome(
                status = CommandStatus.EXECUTED,
                message = "Opened Android Wi-Fi quick panel."
            )
        } else {
            CommandExecutionOutcome(
                status = CommandStatus.FAILED,
                message = "Unable to open Wi-Fi panel."
            )
        }
    }

    private fun openAirplaneModeSettings(): CommandExecutionOutcome {
        val opened = launchSettingsIntent(Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS)) ||
            launchSettingsIntent(Intent(Settings.ACTION_WIRELESS_SETTINGS))
        return if (opened) {
            CommandExecutionOutcome(
                status = CommandStatus.EXECUTED,
                message = "Opened Android Airplane Mode settings for 1-tap toggle."
            )
        } else {
            CommandExecutionOutcome(
                status = CommandStatus.FAILED,
                message = "Unable to open Airplane Mode settings."
            )
        }
    }

    private fun setFlashlight(enabled: Boolean): CommandExecutionOutcome {
        val cm = cameraManager ?: return CommandExecutionOutcome(
            status = CommandStatus.FAILED,
            message = "Camera torch service unavailable."
        )
        return try {
            val cameraId = findFlashCameraId(cm) ?: return CommandExecutionOutcome(
                status = CommandStatus.FAILED,
                message = "No camera flash hardware found on this device."
            )
            cm.setTorchMode(cameraId, enabled)
            torchCurrentlyOn = enabled
            CommandExecutionOutcome(
                status = CommandStatus.EXECUTED,
                message = if (enabled) "Flashlight turned ON." else "Flashlight turned OFF."
            )
        } catch (e: Exception) {
            CommandExecutionOutcome(
                status = CommandStatus.FAILED,
                message = e.localizedMessage ?: "Flashlight toggle unavailable on this device."
            )
        }
    }

    private fun findFlashCameraId(cm: CameraManager): String? {
        val ids = cm.cameraIdList
        var fallback: String? = null
        for (id in ids) {
            val chars = cm.getCameraCharacteristics(id)
            val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            if (!hasFlash) continue
            val facing = chars.get(CameraCharacteristics.LENS_FACING)
            if (facing == CameraCharacteristics.LENS_FACING_BACK) return id
            if (fallback == null) fallback = id
        }
        return fallback
    }

    private fun setRingerMode(mode: RingerModeValue): CommandExecutionOutcome {
        val am = audioManager ?: return CommandExecutionOutcome(
            status = CommandStatus.FAILED,
            message = "Audio service unavailable."
        )
        if (mode == RingerModeValue.SILENT && !hasDoNotDisturbAccess()) {
            return CommandExecutionOutcome(
                status = CommandStatus.NEEDS_PERMISSION,
                message = "Grant Do Not Disturb Access in the This Phone tab to switch to Silent mode."
            )
        }
        return try {
            am.ringerMode = when (mode) {
                RingerModeValue.NORMAL -> AudioManager.RINGER_MODE_NORMAL
                RingerModeValue.VIBRATE -> AudioManager.RINGER_MODE_VIBRATE
                RingerModeValue.SILENT -> AudioManager.RINGER_MODE_SILENT
            }
            CommandExecutionOutcome(
                status = CommandStatus.EXECUTED,
                message = "Ringer set to ${mode.label}."
            )
        } catch (se: SecurityException) {
            CommandExecutionOutcome(
                status = CommandStatus.NEEDS_PERMISSION,
                message = "Grant Do Not Disturb Access to change ringer mode."
            )
        } catch (e: Exception) {
            CommandExecutionOutcome(
                status = CommandStatus.FAILED,
                message = e.localizedMessage ?: "Could not change ringer mode."
            )
        }
    }

    private fun setMediaVolumePercent(percent: Int): CommandExecutionOutcome {
        val am = audioManager ?: return CommandExecutionOutcome(
            status = CommandStatus.FAILED,
            message = "Audio service unavailable."
        )
        return try {
            val clamped = percent.coerceIn(0, 100)
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            val index = ((clamped / 100f) * max).roundToInt().coerceIn(0, max)
            am.setStreamVolume(AudioManager.STREAM_MUSIC, index, AudioManager.FLAG_SHOW_UI)
            CommandExecutionOutcome(
                status = CommandStatus.EXECUTED,
                message = "Media volume set to $clamped%."
            )
        } catch (e: Exception) {
            CommandExecutionOutcome(
                status = CommandStatus.FAILED,
                message = e.localizedMessage ?: "Could not set media volume."
            )
        }
    }

    private suspend fun triggerRingAndVibrate(): CommandExecutionOutcome {
        return try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)
                    ?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }

            if (vibrator?.hasVibrator() == true) {
                val pattern = longArrayOf(0, 350, 180, 350, 180, 500)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator.vibrate(VibrationEffect.createWaveform(pattern, -1))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator.vibrate(pattern, -1)
                }
            }

            val toneUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            val ringtone = RingtoneManager.getRingtone(appContext, toneUri)
            ringtone?.play()
            delay(1800L)
            if (ringtone?.isPlaying == true) {
                ringtone.stop()
            }

            CommandExecutionOutcome(
                status = CommandStatus.EXECUTED,
                message = "Played locate alert pulse on device."
            )
        } catch (e: Exception) {
            CommandExecutionOutcome(
                status = CommandStatus.FAILED,
                message = e.localizedMessage ?: "Could not trigger locate alert."
            )
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun requestApproximateLocation(): CommandExecutionOutcome {
        if (!getLocationSharingEnabled()) {
            return CommandExecutionOutcome(
                status = CommandStatus.NEEDS_PERMISSION,
                message = "Enable Share Approximate Location in the This Phone tab first."
            )
        }
        if (!hasLocationPermission()) {
            return CommandExecutionOutcome(
                status = CommandStatus.NEEDS_PERMISSION,
                message = "Grant Approximate Location permission in the This Phone tab first."
            )
        }
        val lm = locationManager ?: return CommandExecutionOutcome(
            status = CommandStatus.FAILED,
            message = "Location service is unavailable on this device."
        )

        var resolved: Location? = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val provider = chooseCoarseProvider(lm)
            if (provider != null) {
                resolved = withTimeoutOrNull(6_000L) {
                    suspendCancellableCoroutine { cont ->
                        val cancelSignal = CancellationSignal()
                        cont.invokeOnCancellation { cancelSignal.cancel() }
                        try {
                            lm.getCurrentLocation(
                                provider,
                                cancelSignal,
                                ContextCompat.getMainExecutor(appContext)
                            ) { loc ->
                                if (cont.isActive) {
                                    cont.resume(loc)
                                }
                            }
                        } catch (se: SecurityException) {
                            Log.w(TAG, "Location permission error: ${se.message}")
                            if (cont.isActive) cont.resume(null)
                        } catch (e: Exception) {
                            Log.w(TAG, "Current location lookup failed: ${e.message}")
                            if (cont.isActive) cont.resume(null)
                        }
                    }
                }
            }
        }

        if (resolved == null) {
            resolved = readLastKnownCoarseLocation()
        }

        val validLoc = resolved?.takeIf { isValidCoordinate(it.latitude, it.longitude) }
        return if (validLoc != null) {
            cachedLocation = validLoc.latitude to validLoc.longitude
            val formatted = String.format(
                Locale.US,
                "%.4f, %.4f",
                validLoc.latitude,
                validLoc.longitude
            )
            CommandExecutionOutcome(
                status = CommandStatus.EXECUTED,
                message = "Approximate location updated ($formatted)."
            )
        } else {
            CommandExecutionOutcome(
                status = CommandStatus.FAILED,
                message = "Location unavailable — ensure device Location is turned on."
            )
        }
    }

    private fun chooseCoarseProvider(lm: LocationManager): String? {
        val candidates = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(LocationManager.FUSED_PROVIDER)
            }
            add(LocationManager.NETWORK_PROVIDER)
            add(LocationManager.PASSIVE_PROVIDER)
        }
        return candidates.firstOrNull { provider ->
            try {
                lm.allProviders.contains(provider) && lm.isProviderEnabled(provider)
            } catch (_: Exception) {
                false
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun readLastKnownCoarseLocation(): Location? {
        if (!hasLocationPermission()) return null
        val lm = locationManager ?: return null
        val candidates = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(LocationManager.FUSED_PROVIDER)
            }
            add(LocationManager.NETWORK_PROVIDER)
            add(LocationManager.PASSIVE_PROVIDER)
        }
        var best: Location? = null
        for (provider in candidates) {
            val loc = try {
                if (lm.allProviders.contains(provider)) lm.getLastKnownLocation(provider) else null
            } catch (_: Exception) {
                null
            }
            if (loc != null && isValidCoordinate(loc.latitude, loc.longitude)) {
                if (best == null || loc.time > best.time) {
                    best = loc
                }
            }
        }
        return best
    }

    private fun isValidCoordinate(lat: Double, lng: Double): Boolean {
        return lat.isFinite() && lng.isFinite() &&
            lat in -90.0..90.0 && lng in -180.0..180.0
    }

    private fun launchSettingsIntent(intent: Intent): Boolean {
        return try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            appContext.startActivity(intent)
            true
        } catch (e: Exception) {
            Log.w(TAG, "Unable to launch intent ${intent.action}: ${e.message}")
            false
        }
    }

    private fun readMobileDataEnabled(): Boolean {
        val settingVal = try {
            Settings.Global.getInt(appContext.contentResolver, "mobile_data", -1)
        } catch (_: Exception) {
            -1
        }
        if (settingVal == 1) return true
        if (settingVal == 0) return false
        return readActiveNetworkType() == NetworkTypeValue.CELLULAR
    }

    private fun readAirplaneModeOn(): Boolean {
        return try {
            Settings.Global.getInt(
                appContext.contentResolver,
                Settings.Global.AIRPLANE_MODE_ON,
                0
            ) != 0
        } catch (_: Exception) {
            false
        }
    }

    private fun readActiveNetworkType(): NetworkTypeValue {
        return try {
            val cm = connectivityManager ?: return NetworkTypeValue.OFFLINE
            val active = cm.activeNetwork ?: return NetworkTypeValue.OFFLINE
            val caps = cm.getNetworkCapabilities(active) ?: return NetworkTypeValue.OFFLINE
            when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetworkTypeValue.WIFI
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetworkTypeValue.CELLULAR
                else -> NetworkTypeValue.OFFLINE
            }
        } catch (_: Exception) {
            NetworkTypeValue.OFFLINE
        }
    }

    private fun readBatteryInfo(): Pair<Int, Boolean> {
        return try {
            val batteryIntent = appContext.registerReceiver(
                null,
                IntentFilter(Intent.ACTION_BATTERY_CHANGED)
            )
            val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            val pct = if (level >= 0 && scale > 0) {
                ((level.toFloat() / scale.toFloat()) * 100f).roundToInt().coerceIn(0, 100)
            } else {
                100
            }
            val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
            pct to isCharging
        } catch (_: Exception) {
            100 to false
        }
    }

    private fun readRingerMode(): RingerModeValue {
        return when (audioManager?.ringerMode) {
            AudioManager.RINGER_MODE_VIBRATE -> RingerModeValue.VIBRATE
            AudioManager.RINGER_MODE_SILENT -> RingerModeValue.SILENT
            else -> RingerModeValue.NORMAL
        }
    }

    private fun readMediaVolumePercent(): Int {
        val am = audioManager ?: return 50
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val current = am.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, max)
        return ((current.toFloat() / max.toFloat()) * 100f).roundToInt().coerceIn(0, 100)
    }

    private fun openYouTubeApp(): CommandExecutionOutcome {
        val launchIntent = try {
            appContext.packageManager.getLaunchIntentForPackage(YOUTUBE_PACKAGE)
        } catch (_: Exception) {
            null
        }
        if (launchIntent != null && launchSettingsIntent(launchIntent)) {
            return CommandExecutionOutcome(
                status = CommandStatus.EXECUTED,
                message = "Opened YouTube app."
            )
        }

        val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com"))
        return if (launchSettingsIntent(webIntent)) {
            CommandExecutionOutcome(
                status = CommandStatus.EXECUTED,
                message = "Opened YouTube in browser."
            )
        } else {
            CommandExecutionOutcome(
                status = CommandStatus.FAILED,
                message = "Unable to open YouTube on this device."
            )
        }
    }

    private suspend fun stopYouTubePlayback(): CommandExecutionOutcome {
        var pausedViaSession = false
        var hadAnyActiveSession = false

        if (hasMediaControlAccess()) {
            try {
                val listenerComponent = ComponentName(appContext, LinkSwitchMediaControlService::class.java)
                val controllers = mediaSessionManager?.getActiveSessions(listenerComponent).orEmpty()
                val ytControllers = controllers.filter { ctrl ->
                    ctrl.packageName.contains("youtube", ignoreCase = true)
                }
                val targets = if (ytControllers.isNotEmpty()) {
                    ytControllers
                } else {
                    controllers.filter { ctrl ->
                        val state = ctrl.playbackState?.state
                        state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING
                    }
                }
                hadAnyActiveSession = targets.isNotEmpty()
                targets.forEach { ctrl ->
                    ctrl.transportControls.pause()
                    ctrl.transportControls.stop()
                    pausedViaSession = true
                }
            } catch (e: Exception) {
                Log.w(TAG, "MediaSessionManager pause failed: ${e.message}")
            }
        }

        var focusGranted = false
        val am = audioManager
        if (!pausedViaSession && am != null) {
            try {
                val downTime = SystemClock.uptimeMillis()
                am.dispatchMediaKeyEvent(KeyEvent(downTime, downTime, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE, 0))
                delay(40L)
                val upTime = SystemClock.uptimeMillis()
                am.dispatchMediaKeyEvent(KeyEvent(downTime, upTime, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE, 0))
            } catch (e: Exception) {
                Log.w(TAG, "Media pause key dispatch failed: ${e.message}")
            }

            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    val attrs = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                    val focusReq = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                        .setAudioAttributes(attrs)
                        .setOnAudioFocusChangeListener { }
                        .build()
                    val res = am.requestAudioFocus(focusReq)
                    focusGranted = (res == AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
                    if (focusGranted) {
                        delay(500L)
                        am.abandonAudioFocusRequest(focusReq)
                    }
                } else {
                    @Suppress("DEPRECATION")
                    val listener = AudioManager.OnAudioFocusChangeListener { }
                    @Suppress("DEPRECATION")
                    val res = am.requestAudioFocus(
                        listener,
                        AudioManager.STREAM_MUSIC,
                        AudioManager.AUDIOFOCUS_GAIN
                    )
                    focusGranted = (res == AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
                    if (focusGranted) {
                        delay(500L)
                        @Suppress("DEPRECATION")
                        am.abandonAudioFocus(listener)
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Audio focus pause failed: ${e.message}")
            }
        }

        // Best-effort return to Home screen (only works when Android permits activity launch)
        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
        }
        launchSettingsIntent(homeIntent)

        return when {
            pausedViaSession -> CommandExecutionOutcome(
                status = CommandStatus.EXECUTED,
                message = "Paused YouTube video playback."
            )
            hasMediaControlAccess() && !hadAnyActiveSession -> CommandExecutionOutcome(
                status = CommandStatus.EXECUTED,
                message = "No active YouTube video was playing."
            )
            focusGranted -> CommandExecutionOutcome(
                status = CommandStatus.EXECUTED,
                message = "Paused playback via AudioManager."
            )
            else -> CommandExecutionOutcome(
                status = CommandStatus.NEEDS_PERMISSION,
                message = "Allow Media Control Access in the This Phone tab so Android 15+ allows pausing YouTube from the background."
            )
        }
    }

    fun release() {
        try {
            cameraManager?.unregisterTorchCallback(torchCallback)
        } catch (_: Exception) {
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                localHotspotReservation?.close()
            } catch (_: Exception) {
            }
        }
        clearHotspotState()
    }

    private companion object {
        const val TAG = "DeviceControlManager"
        const val PREFS_NAME = "linkswitch_device_prefs"
        const val KEY_DEVICE_ID = "device_id"
        const val KEY_DEVICE_NAME = "device_name"
        const val KEY_RECEIVER_ACTIVE = "receiver_active"
        const val KEY_LOCATION_SHARING = "location_sharing_enabled"
        const val YOUTUBE_PACKAGE = "com.google.android.youtube"
    }
}

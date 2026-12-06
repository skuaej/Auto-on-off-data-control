package com.example

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.SettingsRemote
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.SettingsRemote
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.auth.authStateFlow
import com.example.auth.signOut
import com.example.data.LinkSwitchRepository
import com.example.hardware.DeviceControlManager
import com.example.hardware.LinkSwitchListenerService
import com.example.ui.screens.ActivityLogScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.ForceUpdateScreen
import com.example.ui.screens.OptionalUpdateDialog
import com.example.ui.screens.RemoteControlScreen
import com.example.ui.screens.ThisPhoneScreen
import com.example.ui.theme.LinkSwitchTheme
import com.example.update.AppUpdateChecker
import com.example.update.UpdateCheckState
import com.example.viewmodel.LinkSwitchViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            LinkSwitchTheme {
                AppNavigation()
            }
        }
    }
}

private enum class AppDestination(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    REMOTE(
        route = "remote",
        labelRes = R.string.tab_remote,
        selectedIcon = Icons.Rounded.SettingsRemote,
        unselectedIcon = Icons.Outlined.SettingsRemote
    ),
    THIS_PHONE(
        route = "this_phone",
        labelRes = R.string.tab_this_phone,
        selectedIcon = Icons.Rounded.Smartphone,
        unselectedIcon = Icons.Outlined.Smartphone
    ),
    ACTIVITY(
        route = "activity",
        labelRes = R.string.tab_activity,
        selectedIcon = Icons.Rounded.History,
        unselectedIcon = Icons.Outlined.History
    )
}

@Composable
fun AppNavigation() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val auth = Firebase.auth
    val currentUser by auth.authStateFlow()
        .collectAsStateWithLifecycle(initialValue = auth.currentUser)

    var updateState by remember { mutableStateOf<UpdateCheckState>(UpdateCheckState.Idle) }
    var lastCheckMs by remember { mutableLongStateOf(0L) }

    fun runUpdateCheck(manual: Boolean) {
        val now = System.currentTimeMillis()
        if (!manual && now - lastCheckMs < 30_000L) return
        lastCheckMs = now
        scope.launch {
            if (manual) {
                updateState = UpdateCheckState.Checking
            }
            val result = AppUpdateChecker.checkLatestRelease()
            result.onSuccess { info ->
                updateState = if (info != null) {
                    UpdateCheckState.UpdateAvailable(info = info, dismissed = false)
                } else {
                    UpdateCheckState.UpToDate(
                        currentVersionName = BuildConfig.VERSION_NAME,
                        currentVersionCode = BuildConfig.VERSION_CODE
                    )
                }
            }.onFailure { err ->
                if (manual) {
                    updateState = UpdateCheckState.Error(
                        err.localizedMessage ?: "Could not reach GitHub Releases."
                    )
                }
            }
        }
    }

    fun openDownloadUrl(url: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
        }
    }

    LaunchedEffect(Unit) {
        runUpdateCheck(manual = false)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                runUpdateCheck(manual = false)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val activeUpdate = updateState as? UpdateCheckState.UpdateAvailable
    if (activeUpdate != null && activeUpdate.info.isBlockingMandatory) {
        ForceUpdateScreen(
            info = activeUpdate.info,
            onDownloadUpdate = ::openDownloadUrl,
            onRecheck = { runUpdateCheck(manual = true) },
            onCloseApp = { (context as? Activity)?.finishAffinity() }
        )
        return
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(onAuthSuccess = { })
    } else {
        key(user.uid) {
            LinkSwitchAuthenticatedShell(
                currentUserId = user.uid,
                userEmail = user.email,
                updateState = updateState,
                onCheckForUpdates = { runUpdateCheck(manual = true) },
                onDownloadUpdate = ::openDownloadUrl
            )
        }
    }

    if (activeUpdate != null && !activeUpdate.dismissed && !activeUpdate.info.isBlockingMandatory) {
        OptionalUpdateDialog(
            info = activeUpdate.info,
            onDownloadUpdate = { url ->
                openDownloadUrl(url)
                updateState = activeUpdate.copy(dismissed = true)
            },
            onDismiss = {
                updateState = activeUpdate.copy(dismissed = true)
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LinkSwitchAuthenticatedShell(
    currentUserId: String,
    userEmail: String?,
    updateState: UpdateCheckState,
    onCheckForUpdates: () -> Unit,
    onDownloadUpdate: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: LinkSwitchViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                val repository = LinkSwitchRepository(db)
                val hardware = DeviceControlManager(app)
                LinkSwitchViewModel(repository, hardware, currentUserId)
            }
        }
    )

    val devicesState by viewModel.devicesState.collectAsStateWithLifecycle()
    val commandsState by viewModel.commandsState.collectAsStateWithLifecycle()
    val selectedTargetDeviceId by viewModel.selectedTargetDeviceId.collectAsStateWithLifecycle()
    val isSendingCommand by viewModel.isSendingCommand.collectAsStateWithLifecycle()
    val localDeviceName by viewModel.localDeviceName.collectAsStateWithLifecycle()
    val receiverActive by viewModel.receiverActive.collectAsStateWithLifecycle()
    val locationSharingEnabled by viewModel.locationSharingEnabled.collectAsStateWithLifecycle()
    val localTelemetry by viewModel.localTelemetry.collectAsStateWithLifecycle()
    val hasHotspotPermission by viewModel.hasHotspotPermission.collectAsStateWithLifecycle()
    val hasLocationPermission by viewModel.hasLocationPermission.collectAsStateWithLifecycle()
    val hasDndAccess by viewModel.hasDndAccess.collectAsStateWithLifecycle()
    val hasMediaControlAccess by viewModel.hasMediaControlAccess.collectAsStateWithLifecycle()

    var currentTabName by rememberSaveable { mutableStateOf(AppDestination.REMOTE.name) }
    val currentTab = AppDestination.entries.firstOrNull { it.name == currentTabName }
        ?: AppDestination.REMOTE

    val snackbarHostState = remember { SnackbarHostState() }

    val notificationPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        if (receiverActive) {
            LinkSwitchListenerService.start(context)
        }
    }

    LaunchedEffect(receiverActive) {
        if (receiverActive) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            LinkSwitchListenerService.start(context)
        } else {
            LinkSwitchListenerService.stop(context)
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.snackbarMessages.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    // Handle system back on secondary tabs by returning to Remote
    BackHandler(enabled = currentTab != AppDestination.REMOTE) {
        currentTabName = AppDestination.REMOTE.name
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavigationRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                CenterAlignedTopAppBar(
                    title = {
                        Text(
                            text = when (currentTab) {
                                AppDestination.REMOTE -> stringResource(R.string.app_name)
                                AppDestination.THIS_PHONE -> stringResource(R.string.tab_this_phone)
                                AppDestination.ACTIVITY -> stringResource(R.string.tab_activity)
                            },
                            style = MaterialTheme.typography.titleLarge
                        )
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onBackground
                    )
                )
            },
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useNavigationRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 3.dp
                    ) {
                        AppDestination.entries.forEach { dest ->
                            val selected = dest == currentTab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentTabName = dest.name },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = stringResource(dest.labelRes)
                                    )
                                },
                                label = { Text(stringResource(dest.labelRes)) },
                                modifier = Modifier.testTag("nav_tab_${dest.route}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavigationRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        AppDestination.entries.forEach { dest ->
                            val selected = dest == currentTab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTabName = dest.name },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = stringResource(dest.labelRes)
                                    )
                                },
                                label = { Text(stringResource(dest.labelRes)) },
                                modifier = Modifier.testTag("nav_rail_${dest.route}")
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    Box(
                        modifier = Modifier
                            .widthIn(max = 720.dp)
                            .fillMaxSize()
                    ) {
                        when (currentTab) {
                            AppDestination.REMOTE -> {
                                RemoteControlScreen(
                                    devicesState = devicesState,
                                    selectedDeviceId = selectedTargetDeviceId,
                                    localDeviceId = viewModel.localDeviceId,
                                    isSendingCommand = isSendingCommand,
                                    onSelectDevice = viewModel::selectTargetDevice,
                                    onSendCommand = viewModel::sendRemoteCommand,
                                    onRemoveDevice = viewModel::removePairedDevice,
                                    onShowMessage = { msg ->
                                        scope.launch { snackbarHostState.showSnackbar(msg) }
                                    },
                                    onRetrySync = { viewModel.syncLocalDeviceTelemetry(showToast = true) }
                                )
                            }

                            AppDestination.THIS_PHONE -> {
                                ThisPhoneScreen(
                                    localDeviceId = viewModel.localDeviceId,
                                    localDeviceName = localDeviceName,
                                    localModelName = viewModel.localModelName,
                                    receiverActive = receiverActive,
                                    locationSharingEnabled = locationSharingEnabled,
                                    telemetry = localTelemetry,
                                    hasHotspotPermission = hasHotspotPermission,
                                    hasLocationPermission = hasLocationPermission,
                                    hasDndAccess = hasDndAccess,
                                    hasMediaControlAccess = hasMediaControlAccess,
                                    requiredHotspotPermissions = viewModel.requiredHotspotPermissions(),
                                    updateState = updateState,
                                    onToggleReceiver = viewModel::toggleReceiverActive,
                                    onToggleLocationSharing = viewModel::toggleLocationSharing,
                                    onRenameDevice = viewModel::renameLocalDevice,
                                    onSyncNow = { viewModel.syncLocalDeviceTelemetry(showToast = true) },
                                    onRefreshPermissions = viewModel::refreshPermissionStates,
                                    onOpenDndSettings = viewModel::openDoNotDisturbSettings,
                                    onOpenMediaControlSettings = viewModel::openMediaControlSettings,
                                    onCheckForUpdates = onCheckForUpdates,
                                    onDownloadUpdate = onDownloadUpdate
                                )
                            }

                            AppDestination.ACTIVITY -> {
                                ActivityLogScreen(
                                    userEmail = userEmail,
                                    commandsState = commandsState,
                                    onClearCompleted = viewModel::clearCompletedCommands,
                                    onSignOut = {
                                        LinkSwitchListenerService.stop(context)
                                        signOut(
                                            credentialManager = credentialManager,
                                            scope = scope,
                                            beforeSignOut = { viewModel.prepareForSignOut() }
                                        )
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

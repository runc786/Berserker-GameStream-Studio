package com.aruncharak.gamestream

import android.Manifest
import android.accounts.Account
import android.accounts.AccountManager
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private lateinit var appPrefs: AppPrefs
    private lateinit var audioRouter: AudioRouter
    private lateinit var notificationManager: NotificationManager
    private var previousInterruptionFilter: Int = NotificationManager.INTERRUPTION_FILTER_ALL

    private var activeMicLabel by mutableStateOf("Built-in Mic")
    private var studioService: StreamStudioService? = null
    private var isServiceBound by mutableStateOf(false)
    private var serviceStatus by mutableStateOf("Offline")
    private var isServiceLive by mutableStateOf(false)
    private var isMicMuted by mutableStateOf(false)
    private var isOverlayOn by mutableStateOf(false)
    private var liveBitrateKbps by mutableIntStateOf(0)

    private var showFacecamState by mutableStateOf(false)
    private var useFrontCameraState by mutableStateOf(true)
    private var showControlsWhileLive by mutableStateOf(false)
    private var showStreamKeysState by mutableStateOf(false)
    private var blockNotificationsWhileLive by mutableStateOf(false)

    private val overlayActionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                OverlayService.ACTION_TOGGLE_CAM -> showFacecamState = !showFacecamState
                OverlayService.ACTION_FLIP_CAM -> useFrontCameraState = !useFrontCameraState
                OverlayService.ACTION_OVERLAY_CLOSED -> isOverlayOn = false
                OverlayService.ACTION_STOP_STREAM -> {
                    isServiceLive = false
                    liveBitrateKbps = 0
                    showControlsWhileLive = false
                    showStreamKeysState = false
                    serviceStatus = "Offline"
                    restoreNotifications()
                }
            }
        }
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val binder = service as StreamStudioService.LocalBinder
            val svc = binder.getService()
            studioService = svc
            isServiceBound = true
            isServiceLive = svc.isLive
            isMicMuted = svc.isMicMuted
            liveBitrateKbps = svc.currentBitrateKbps
            if (svc.isLive) {
                showStreamKeysState = false
            }
            svc.onStatusChanged = { msg ->
                runOnUiThread {
                    serviceStatus = msg
                    isServiceLive = svc.isLive
                    if (svc.isLive) {
                        showStreamKeysState = false
                    } else {
                        showControlsWhileLive = false
                        liveBitrateKbps = 0
                        restoreNotifications()
                    }
                }
            }
            svc.onMuteChanged = { muted ->
                runOnUiThread { isMicMuted = muted }
            }
            svc.onBitrateChanged = { kbps ->
                runOnUiThread { liveBitrateKbps = kbps }
            }
            svc.onStreamEndedUnexpectedly = { reason ->
                runOnUiThread {
                    isServiceLive = false
                    liveBitrateKbps = 0
                    showControlsWhileLive = false
                    serviceStatus = "ALERT: $reason"
                    restoreNotifications()
                }
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            studioService = null
            isServiceBound = false
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        CrashLogManager.install(applicationContext)
        appPrefs = AppPrefs(this)

        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        )

        notificationManager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        audioRouter = AudioRouter(this) { label ->
            activeMicLabel = label
            studioService?.reapplyMuteState()
        }

        val intent = Intent(this, StreamStudioService::class.java)
        bindService(intent, connection, BIND_AUTO_CREATE)

        val filter = IntentFilter().apply {
            addAction(OverlayService.ACTION_TOGGLE_CAM)
            addAction(OverlayService.ACTION_FLIP_CAM)
            addAction(OverlayService.ACTION_STOP_STREAM)
            addAction(OverlayService.ACTION_OVERLAY_CLOSED)
        }
        ContextCompat.registerReceiver(
            this,
            overlayActionReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                BerserkerHomeScreen(activeMicLabel = activeMicLabel)
            }
        }
    }

    private fun getInstalledVersionName(): String {
        return try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: "1.1.1"
        } catch (_: Exception) {
            "1.1.1"
        }
    }

    private fun copyTextToClipboard(label: String, text: String) {
        val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    private fun requiredRuntimePermissions(): Array<String> = buildList {
        add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            add(Manifest.permission.BLUETOOTH_CONNECT)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(Manifest.permission.POST_NOTIFICATIONS)
        }
    }.toTypedArray()

    private fun hasCoreStreamPermissions(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun enableStreamDnd() {
        if (!blockNotificationsWhileLive) return
        if (notificationManager.isNotificationPolicyAccessGranted) {
            previousInterruptionFilter = notificationManager.currentInterruptionFilter
            notificationManager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_NONE)
        }
    }

    private fun restoreNotifications() {
        if (notificationManager.isNotificationPolicyAccessGranted) {
            notificationManager.setInterruptionFilter(previousInterruptionFilter)
        }
    }

    override fun onStart() {
        super.onStart()
        audioRouter.start()
    }

    override fun onStop() {
        super.onStop()
        audioRouter.stop()
    }

    override fun onDestroy() {
        try {
            unregisterReceiver(overlayActionReceiver)
        } catch (_: Exception) {
        }
        if (isServiceBound) {
            unbindService(connection)
            isServiceBound = false
        }
        super.onDestroy()
    }

    @Composable
    private fun BerserkerHomeScreen(activeMicLabel: String) {
        val scope = rememberCoroutineScope()
        val scrollState = rememberScrollState()

        val initialPlatform = remember {
            StreamPlatform.entries.firstOrNull { it.name == appPrefs.selectedPlatformName }
                ?: StreamPlatform.TWITCH
        }
        val initialAudioMode = remember {
            AudioCaptureMode.entries.firstOrNull { it.name == appPrefs.audioCaptureMode }
                ?: AudioCaptureMode.MIX
        }

        var statusText by remember { mutableStateOf("Ready to stream") }
        var accessToken by remember { mutableStateOf<String?>(null) }
        var activeBroadcastId by remember { mutableStateOf<String?>(null) }
        var selectedAccount by remember { mutableStateOf<Account?>(null) }

        var selectedPlatform by remember { mutableStateOf(initialPlatform) }
        var customServerUrl by remember { mutableStateOf(appPrefs.getServerUrl(initialPlatform)) }
        var streamKey by remember { mutableStateOf(appPrefs.getStreamKey(initialPlatform)) }

        var streamMode by remember { mutableStateOf(appPrefs.streamMode) }
        var selectedAudioMode by remember { mutableStateOf(initialAudioMode) }
        var streamTitle by remember { mutableStateOf(appPrefs.streamTitle) }
        var pcRtspUrl by remember { mutableStateOf(appPrefs.pcRtspUrl) }

        var selectedRes by remember { mutableStateOf(appPrefs.selectedRes) }
        var selectedFps by remember { mutableIntStateOf(appPrefs.selectedFps) }
        var selectedBitrateMbps by remember { mutableIntStateOf(if (appPrefs.selectedRes == "1080p") 6 else 4) }
        var selectedPrivacy by remember { mutableStateOf(appPrefs.selectedPrivacy) }

        var pendingRtmpsUrl by remember { mutableStateOf<String?>(null) }

        var selectedMaskId by remember { mutableStateOf("none") }
        var selectedMaskBitmap by remember { mutableStateOf<Bitmap?>(null) }
        var maskScale by remember { mutableFloatStateOf(1.25f) }
        var maskOffsetY by remember { mutableFloatStateOf(-0.03f) }
        var calibrateTrigger by remember { mutableIntStateOf(0) }

        // About & Diagnostics dialog states
        var showAboutDialog by remember { mutableStateOf(false) }
        var updateStatusText by remember { mutableStateOf("Tap Check for Updates to check GitHub.") }
        var updateDownloadUrl by remember { mutableStateOf<String?>(null) }
        var isCheckingUpdate by remember { mutableStateOf(false) }
        var showCrashLogs by remember { mutableStateOf(false) }
        var crashLogsText by remember { mutableStateOf("") }

        val authClient = remember { Identity.getAuthorizationClient(this) }
        val mediaProjectionManager = remember {
            getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        }

        val canRevealKeys = showStreamKeysState && !isServiceLive
        val keyTransformation = if (canRevealKeys) {
            VisualTransformation.None
        } else {
            PasswordVisualTransformation('*')
        }

        fun fetchAndShowChannel(token: String) {
            scope.launch {
                val channelName = YouTubeLiveApi(token).getChannelName()
                statusText = if (!channelName.isNullOrBlank()) {
                    "Connected: $channelName"
                } else {
                    "Connected: ${selectedAccount?.name ?: "YouTube"}"
                }
            }
        }

        val corePermissionsLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) { results ->
            if (results[Manifest.permission.RECORD_AUDIO] == true) {
                statusText = "Permissions granted — ready to stream"
            } else {
                statusText = "Microphone permission is required to capture audio"
            }
        }

        LaunchedEffect(Unit) {
            val missing = requiredRuntimePermissions().filter {
                ContextCompat.checkSelfPermission(this@MainActivity, it) != PackageManager.PERMISSION_GRANTED
            }
            if (missing.isNotEmpty()) {
                corePermissionsLauncher.launch(missing.toTypedArray())
            }
        }

        val cameraPermissionLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) { results ->
            if (results[Manifest.permission.CAMERA] == true) {
                showFacecamState = true
            }
        }

        val authLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.StartIntentSenderForResult()
        ) { result ->
            try {
                val authResult = authClient.getAuthorizationResultFromIntent(result.data)
                val token = authResult.accessToken
                accessToken = token
                if (token != null) {
                    fetchAndShowChannel(token)
                } else {
                    statusText = "YouTube Connected!"
                }
            } catch (e: Exception) {
                statusText = "Auth cancelled: ${e.message}"
            }
        }

        fun connectYouTube(account: Account? = selectedAccount) {
            val builder = AuthorizationRequest.builder()
                .setRequestedScopes(listOf(Scope("https://www.googleapis.com/auth/youtube")))
            if (account != null) {
                builder.setAccount(account)
            }

            authClient.authorize(builder.build())
                .addOnSuccessListener { result ->
                    if (result.hasResolution()) {
                        val pendingIntent = result.pendingIntent ?: return@addOnSuccessListener
                        authLauncher.launch(
                            IntentSenderRequest.Builder(pendingIntent.intentSender).build()
                        )
                    } else {
                        val token = result.accessToken
                        accessToken = token
                        if (token != null) {
                            fetchAndShowChannel(token)
                        } else {
                            statusText = "YouTube Connected!"
                        }
                    }
                }
                .addOnFailureListener { e ->
                    statusText = "Sign-in failed: ${e.message}"
                }
        }

        val accountPickerLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) { result ->
            if (result.resultCode == RESULT_OK) {
                val accountName = result.data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME)
                if (accountName != null) {
                    val account = Account(accountName, "com.google")
                    selectedAccount = account
                    accessToken = null
                    statusText = "Selected: $accountName"
                    connectYouTube(account)
                }
            }
        }

        fun switchYouTubeAccount() {
            val intent = AccountManager.newChooseAccountIntent(
                selectedAccount,
                null,
                arrayOf("com.google"),
                null,
                null,
                null,
                null
            )
            accountPickerLauncher.launch(intent)
        }

        val screenCaptureLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) { result ->
            val data = result.data
            val rtmpsUrl = pendingRtmpsUrl
            val svc = studioService

            if (result.resultCode == RESULT_OK && data != null && rtmpsUrl != null && svc != null) {
                val width = if (selectedRes == "1080p") 1920 else 1280
                val height = if (selectedRes == "1080p") 1080 else 720
                showStreamKeysState = false
                enableStreamDnd()
                svc.startScreenBroadcast(
                    resultCode = result.resultCode,
                    data = data,
                    youtubeRtmpUrl = rtmpsUrl,
                    width = width,
                    height = height,
                    fps = selectedFps,
                    bitrateMbps = selectedBitrateMbps,
                    audioMode = selectedAudioMode
                )
                isServiceLive = svc.isLive
                showControlsWhileLive = false
                statusText = "Streaming (${selectedAudioMode.displayName}) to ${selectedPlatform.displayName}!"
            } else {
                statusText = "Screen capture permission cancelled"
            }
        }

        fun requestDndAccessIfNeeded() {
            if (!notificationManager.isNotificationPolicyAccessGranted) {
                startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                statusText = "Grant Do Not Disturb access to block popups/calls while live"
            }
        }

        fun launchStreamToUrl(rtmpUrl: String) {
            showStreamKeysState = false
            val svc = studioService ?: return
            if (streamMode == "PHONE_SCREEN") {
                pendingRtmpsUrl = rtmpUrl
                statusText = "Requesting screen capture..."
                screenCaptureLauncher.launch(
                    mediaProjectionManager.createScreenCaptureIntent()
                )
            } else {
                val width = if (selectedRes == "1080p") 1920 else 1280
                val height = if (selectedRes == "1080p") 1080 else 720
                enableStreamDnd()
                svc.startBroadcast(
                    pcLocalStreamUrl = pcRtspUrl,
                    youtubeRtmpUrl = rtmpUrl,
                    width = width,
                    height = height,
                    fps = selectedFps,
                    bitrateMbps = selectedBitrateMbps
                )
                isServiceLive = svc.isLive
                showControlsWhileLive = false
                statusText = "Streaming PC video to ${selectedPlatform.displayName}!"
            }
        }

        fun toggleFloatingOverlay() {
            if (!Settings.canDrawOverlays(this)) {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                startActivity(intent)
                statusText = "Grant 'Display over other apps', then tap again"
                return
            }

            val overlayIntent = Intent(this, OverlayService::class.java)
            if (!isOverlayOn) {
                startService(overlayIntent)
                isOverlayOn = true
            } else {
                stopService(overlayIntent)
                isOverlayOn = false
            }
        }

        fun endActiveStream() {
            studioService?.stopBroadcast()
            isServiceLive = false
            liveBitrateKbps = 0
            showControlsWhileLive = false
            showStreamKeysState = false
            restoreNotifications()
            val token = accessToken
            val bId = activeBroadcastId
            if (selectedPlatform == StreamPlatform.YOUTUBE && token != null && bId != null) {
                scope.launch {
                    try {
                        YouTubeLiveApi(token).endBroadcast(bId)
                        statusText = "Stream ended on YouTube"
                    } catch (e: Exception) {
                        statusText = "Stopped locally (${e.message})"
                    }
                }
            } else {
                statusText = "Stream stopped"
            }
        }

        val audioSummaryLabel = when {
            streamMode != "PHONE_SCREEN" -> if (isMicMuted) "MUTED" else activeMicLabel
            selectedAudioMode == AudioCaptureMode.GAME_ONLY -> "Game Audio Only (Mic OFF)"
            selectedAudioMode == AudioCaptureMode.MIX && isMicMuted -> "Game Audio ON • Mic MUTED"
            selectedAudioMode == AudioCaptureMode.MIX -> "Game Audio + $activeMicLabel"
            isMicMuted -> "MUTED"
            else -> activeMicLabel
        }

        val audioSummaryColor = when {
            selectedAudioMode == AudioCaptureMode.GAME_ONLY && streamMode == "PHONE_SCREEN" -> Color(0xFF00E5FF)
            isMicMuted -> Color(0xFFFFB74D)
            else -> Color(0xFF4CAF50)
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF101216))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Berserker Studio",
                        style = MaterialTheme.typography.headlineSmall,
                        color = Color.White
                    )
                    OutlinedButton(
                        onClick = {
                            crashLogsText = CrashLogManager.readLogs(this@MainActivity)
                            showAboutDialog = true
                        }
                    ) {
                        Text("About")
                    }
                }

                Text("Status: $statusText", color = Color(0xFFB0B8C4))
                Text("Encoder: $serviceStatus", color = if (isServiceLive) Color(0xFF4CAF50) else Color(0xFFFFB74D))
                if (isServiceLive && liveBitrateKbps > 0) {
                    Text(
                        "Auto Bitrate: ${"%.1f".format(liveBitrateKbps / 1000f)} Mbps (Max $selectedBitrateMbps Mbps)",
                        color = Color(0xFF00E5FF)
                    )
                }
                Text("Audio: $audioSummaryLabel", color = audioSummaryColor)

                Text("Platform", color = Color(0xFFB0B8C4), style = MaterialTheme.typography.labelLarge)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState())
                ) {
                    StreamPlatform.entries.forEach { platform ->
                        FilterChip(
                            selected = selectedPlatform == platform,
                            onClick = {
                                selectedPlatform = platform
                                appPrefs.selectedPlatformName = platform.name
                                customServerUrl = appPrefs.getServerUrl(platform)
                                streamKey = appPrefs.getStreamKey(platform)
                                showStreamKeysState = false
                            },
                            label = { Text(platform.displayName) }
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = streamMode == "PC_RTSP",
                        onClick = {
                            streamMode = "PC_RTSP"
                            appPrefs.streamMode = "PC_RTSP"
                        },
                        label = { Text("PC RTSP") }
                    )
                    FilterChip(
                        selected = streamMode == "PHONE_SCREEN",
                        onClick = {
                            streamMode = "PHONE_SCREEN"
                            appPrefs.streamMode = "PHONE_SCREEN"
                        },
                        label = { Text("Phone Screen") }
                    )
                }

                if (streamMode == "PHONE_SCREEN") {
                    Text("Audio Source", color = Color(0xFFB0B8C4), style = MaterialTheme.typography.labelLarge)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                    ) {
                        AudioCaptureMode.entries.forEach { mode ->
                            FilterChip(
                                selected = selectedAudioMode == mode,
                                onClick = {
                                    selectedAudioMode = mode
                                    appPrefs.audioCaptureMode = mode.name
                                    studioService?.setAudioCaptureMode(mode)
                                    statusText = "Audio mode set to: ${mode.displayName}"
                                },
                                label = { Text(mode.displayName) }
                            )
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = pcRtspUrl,
                        onValueChange = {
                            pcRtspUrl = it
                            appPrefs.pcRtspUrl = it
                        },
                        label = { Text("PC RTSP URL") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (selectedPlatform == StreamPlatform.YOUTUBE) {
                    OutlinedTextField(
                        value = streamTitle,
                        onValueChange = {
                            streamTitle = it
                            appPrefs.streamTitle = it
                        },
                        label = { Text("YouTube Stream Title") },
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = selectedPrivacy == "unlisted",
                            onClick = { selectedPrivacy = "unlisted"; appPrefs.selectedPrivacy = "unlisted" },
                            label = { Text("Unlisted") }
                        )
                        FilterChip(
                            selected = selectedPrivacy == "public",
                            onClick = { selectedPrivacy = "public"; appPrefs.selectedPrivacy = "public" },
                            label = { Text("Public") }
                        )
                        FilterChip(
                            selected = selectedPrivacy == "private",
                            onClick = { selectedPrivacy = "private"; appPrefs.selectedPrivacy = "private" },
                            label = { Text("Private") }
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { connectYouTube() },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (accessToken == null) "Connect YouTube" else "Reconnect")
                        }
                        OutlinedButton(
                            onClick = { switchYouTubeAccount() },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Switch Account")
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = customServerUrl,
                        onValueChange = {
                            customServerUrl = it
                            appPrefs.setServerUrl(selectedPlatform, it)
                        },
                        label = { Text("${selectedPlatform.displayName} Server URL (RTMP/RTMPS)") },
                        placeholder = { Text("rtmp:// or rtmps://...") },
                        visualTransformation = keyTransformation,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = streamKey,
                        onValueChange = {
                            streamKey = it
                            appPrefs.setStreamKey(selectedPlatform, it)
                        },
                        label = { Text("${selectedPlatform.displayName} Stream Key (Auto-Saved)") },
                        visualTransformation = keyTransformation,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedButton(
                        onClick = {
                            if (isServiceLive) {
                                showStreamKeysState = false
                                statusText = "Keys are locked while live to prevent leaks"
                            } else {
                                showStreamKeysState = !showStreamKeysState
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            when {
                                isServiceLive -> "Keys Locked While Live"
                                showStreamKeysState -> "Hide Keys (Mask with *)"
                                else -> "Show Keys"
                            }
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "Block Popups / Calls / Messages While Live",
                        color = Color(0xFFB0B8C4),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = blockNotificationsWhileLive,
                        onCheckedChange = { enabled ->
                            blockNotificationsWhileLive = enabled
                            if (enabled) requestDndAccessIfNeeded()
                        }
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = selectedRes == "1080p",
                        onClick = {
                            selectedRes = "1080p"
                            selectedBitrateMbps = 6
                            appPrefs.selectedRes = "1080p"
                        },
                        label = { Text("1080p (Auto)") }
                    )
                    FilterChip(
                        selected = selectedRes == "720p",
                        onClick = {
                            selectedRes = "720p"
                            selectedBitrateMbps = 4
                            appPrefs.selectedRes = "720p"
                        },
                        label = { Text("720p (Auto)") }
                    )
                    FilterChip(
                        selected = selectedFps == 60,
                        onClick = { selectedFps = 60; appPrefs.selectedFps = 60 },
                        label = { Text("60 FPS") }
                    )
                    FilterChip(
                        selected = selectedFps == 30,
                        onClick = { selectedFps = 30; appPrefs.selectedFps = 30 },
                        label = { Text("30 FPS") }
                    )
                }

                if (!isServiceLive) {
                    val canGoLive = if (selectedPlatform == StreamPlatform.YOUTUBE) {
                        accessToken != null
                    } else {
                        streamKey.isNotBlank() &&
                                (customServerUrl.isNotBlank() || selectedPlatform.defaultIngestUrl.isNotBlank())
                    }

                    Button(
                        onClick = {
                            showStreamKeysState = false
                            if (!hasCoreStreamPermissions()) {
                                corePermissionsLauncher.launch(requiredRuntimePermissions())
                                statusText = "Grant Microphone permission (required by Android for game audio too)"
                                return@Button
                            }
                            if (selectedPlatform == StreamPlatform.YOUTUBE) {
                                val token = accessToken
                                if (token == null || studioService == null) {
                                    statusText = "Connect YouTube first"
                                    return@Button
                                }
                                statusText = "Creating YouTube broadcast..."
                                scope.launch {
                                    try {
                                        val api = YouTubeLiveApi(token)
                                        val res = api.createAndBindBroadcast(
                                            title = streamTitle,
                                            description = "Playing live via Berserker Studio!",
                                            privacyStatus = selectedPrivacy,
                                            resolution = selectedRes,
                                            frameRate = "${selectedFps}fps"
                                        )
                                        activeBroadcastId = res.broadcastId
                                        launchStreamToUrl(res.rtmpsIngestUrl)
                                    } catch (e: Exception) {
                                        statusText = "Error: ${e.message}"
                                    }
                                }
                            } else {
                                val targetUrl = selectedPlatform.buildIngestUrl(customServerUrl, streamKey)
                                launchStreamToUrl(targetUrl)
                            }
                        },
                        enabled = canGoLive,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Go Live → ${selectedPlatform.displayName}")
                    }
                } else {
                    Button(
                        onClick = { endActiveStream() },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD32F2F)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("End Stream")
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            if (!showFacecamState) {
                                val perms = buildList {
                                    add(Manifest.permission.CAMERA)
                                    addAll(requiredRuntimePermissions())
                                }.toTypedArray()
                                cameraPermissionLauncher.launch(perms)
                            } else {
                                showFacecamState = false
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (showFacecamState) "Hide Cam" else "Show Cam")
                    }

                    OutlinedButton(
                        onClick = { useFrontCameraState = !useFrontCameraState },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (useFrontCameraState) "Back Cam" else "Front Cam")
                    }

                    OutlinedButton(
                        onClick = {
                            val svc = studioService
                            if (svc != null) {
                                isMicMuted = svc.toggleMute()
                            } else {
                                isMicMuted = !isMicMuted
                            }
                        },
                        enabled = !(streamMode == "PHONE_SCREEN" && selectedAudioMode == AudioCaptureMode.GAME_ONLY),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (isMicMuted) "Unmute Mic" else "Mute Mic")
                    }
                }

                Text("Cartoon Face Mask", color = Color(0xFFB0B8C4), style = MaterialTheme.typography.labelLarge)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState())
                ) {
                    FaceMaskManager.catalog.forEach { mask ->
                        FilterChip(
                            selected = selectedMaskId == mask.id,
                            onClick = {
                                if (mask.id == "none") {
                                    selectedMaskId = "none"
                                    selectedMaskBitmap = null
                                } else {
                                    selectedMaskId = mask.id
                                    selectedMaskBitmap = FaceMaskManager.loadBitmap(this@MainActivity, mask.id)
                                    statusText = "${mask.name} applied!"
                                }
                            },
                            label = { Text(mask.name) }
                        )
                    }
                }

                if (selectedMaskId != "none") {
                    Text(
                        "Mask Size: ${(maskScale * 100).toInt()}%",
                        color = Color(0xFFB0B8C4),
                        style = MaterialTheme.typography.labelMedium
                    )
                    Slider(
                        value = maskScale,
                        onValueChange = { maskScale = it },
                        valueRange = 0.7f..2.0f
                    )

                    Text(
                        "Mask Vertical Position",
                        color = Color(0xFFB0B8C4),
                        style = MaterialTheme.typography.labelMedium
                    )
                    Slider(
                        value = maskOffsetY,
                        onValueChange = { maskOffsetY = it },
                        valueRange = -0.25f..0.25f
                    )
                }

                OutlinedButton(
                    onClick = {
                        if (!showFacecamState) {
                            statusText = "Tap Show Cam first, then look at camera and tap Calibrate Face Lock"
                        } else {
                            calibrateTrigger++
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Calibrate Face Lock")
                }

                OutlinedButton(
                    onClick = { toggleFloatingOverlay() },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (isOverlayOn) "Hide Floating Overlay" else "Show Floating Overlay Over Apps")
                }

                if (isServiceLive && showControlsWhileLive) {
                    OutlinedButton(
                        onClick = { showControlsWhileLive = false },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Hide Controls (Show Black Privacy Shield)")
                    }
                }

                Spacer(modifier = Modifier.height(80.dp))
            }

            if (showFacecamState) {
                FacecamOverlay(
                    useFrontCamera = useFrontCameraState,
                    maskBitmap = selectedMaskBitmap,
                    maskScale = maskScale,
                    maskOffsetY = maskOffsetY,
                    calibrateTrigger = calibrateTrigger,
                    onCalibrationResult = { msg -> statusText = msg },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(12.dp)
                )
            }

            if (isServiceLive && !showControlsWhileLive) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Text(
                            text = "● LIVE — Privacy Shield Active",
                            color = Color(0xFF4CAF50),
                            style = MaterialTheme.typography.titleMedium
                        )
                        if (liveBitrateKbps > 0) {
                            Text(
                                text = "Auto Bitrate: ${"%.1f".format(liveBitrateKbps / 1000f)} Mbps",
                                color = Color(0xFF00E5FF),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Text(
                            text = "Berserker Studio is blacked out on stream.\nSwitch to your game now.",
                            color = Color(0xFF8A94A6),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        OutlinedButton(onClick = { showControlsWhileLive = true }) {
                            Text("Show Controls (Hidden on Stream)")
                        }
                        Button(
                            onClick = { endActiveStream() },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD32F2F))
                        ) {
                            Text("End Stream")
                        }
                    }
                }
            }

            if (showAboutDialog) {
                val installedVersion = remember { getInstalledVersionName() }
                AlertDialog(
                    onDismissRequest = { showAboutDialog = false },
                    title = { Text("About Berserker Studio") },
                    text = {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("Version: v$installedVersion")
                            Text("Developer: Arun Charak")
                            Text(
                                "Privacy-first mobile & PC screen streaming studio with dynamic auto-bitrate and face-mask tracking.",
                                color = Color(0xFFB0B8C4),
                                style = MaterialTheme.typography.bodySmall
                            )

                            HorizontalDivider()

                            Text("App Updates", style = MaterialTheme.typography.titleSmall)
                            Text(updateStatusText, color = Color(0xFF00E5FF), style = MaterialTheme.typography.bodySmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    enabled = !isCheckingUpdate,
                                    onClick = {
                                        isCheckingUpdate = true
                                        updateStatusText = "Checking GitHub for updates..."
                                        scope.launch {
                                            val res = UpdateChecker.checkForUpdate(installedVersion)
                                            updateStatusText = res.message
                                            updateDownloadUrl = if (res.isUpdateAvailable) res.releaseUrl else null
                                            isCheckingUpdate = false
                                        }
                                    }
                                ) {
                                    Text(if (isCheckingUpdate) "Checking..." else "Check for Updates")
                                }
                                if (updateDownloadUrl != null) {
                                    OutlinedButton(
                                        onClick = {
                                            val url = updateDownloadUrl ?: return@OutlinedButton
                                            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                        }
                                    ) {
                                        Text("Download")
                                    }
                                }
                            }

                            HorizontalDivider()

                            Text("Crash Logs (Bug Analysis)", style = MaterialTheme.typography.titleSmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        crashLogsText = CrashLogManager.readLogs(this@MainActivity)
                                        showCrashLogs = !showCrashLogs
                                    }
                                ) {
                                    Text(if (showCrashLogs) "Hide Logs" else "View Logs")
                                }
                                OutlinedButton(
                                    onClick = {
                                        val logs = CrashLogManager.readLogs(this@MainActivity)
                                        copyTextToClipboard("Berserker Crash Logs", logs)
                                        statusText = "Crash logs copied to clipboard"
                                    }
                                ) {
                                    Text("Copy")
                                }
                                OutlinedButton(
                                    onClick = {
                                        CrashLogManager.clearLogs(this@MainActivity)
                                        crashLogsText = "No crash logs recorded."
                                    }
                                ) {
                                    Text("Clear")
                                }
                            }

                            if (showCrashLogs) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 100.dp, max = 220.dp)
                                        .background(Color(0xFF0A0C0F))
                                        .padding(8.dp)
                                        .verticalScroll(rememberScrollState())
                                ) {
                                    Text(
                                        text = crashLogsText,
                                        color = Color(0xFFFFB74D),
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { showAboutDialog = false }) {
                            Text("Close")
                        }
                    }
                )
            }
        }
    }
}
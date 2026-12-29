package com.example.ui.screens

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.graphics.drawable.Icon as AndroidIcon
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Rational
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.annotation.RequiresApi
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.BrightnessHigh
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.content.ContextCompat
import androidx.core.graphics.toRect
import androidx.core.util.Consumer
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.ui.graphics.toAndroidRectF
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.R
import com.example.domain.model.VideoResizeMode
import com.example.domain.model.formatDuration
import com.example.player.PlayerUiSnapshot
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

private const val ACTION_PIP_CONTROL = "com.example.bplayer.PIP_CONTROL"
private const val EXTRA_PIP_ACTION = "extra_pip_action"
private const val PIP_PREV = 1
private const val PIP_TOGGLE = 2
private const val PIP_NEXT = 3

private enum class ActiveGestureHud {
    NONE,
    BRIGHTNESS,
    VOLUME,
    SEEK
}

internal fun Context.findComponentActivity(): ComponentActivity? {
    var ctx = this
    while (ctx is ContextWrapper) {
        if (ctx is ComponentActivity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

@Composable
fun rememberIsInPipMode(): Boolean {
    val context = LocalContext.current
    val activity = remember(context) { context.findComponentActivity() }
    var isInPip by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && activity != null) {
                activity.isInPictureInPictureMode
            } else {
                false
            }
        )
    }

    DisposableEffect(activity) {
        if (activity == null) return@DisposableEffect onDispose {}
        val listener = Consumer<PictureInPictureModeChangedInfo> { info ->
            isInPip = info.isInPictureInPictureMode
        }
        activity.addOnPictureInPictureModeChangedListener(listener)
        onDispose {
            activity.removeOnPictureInPictureModeChangedListener(listener)
        }
    }
    return isInPip
}

@OptIn(UnstableApi::class)
@Composable
fun VideoPlayerScreen(
    player: Player?,
    snapshot: PlayerUiSnapshot,
    resizeMode: VideoResizeMode,
    isLocked: Boolean,
    isLandscapeForced: Boolean,
    onBack: () -> Unit,
    onSwitchToAudioMode: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSeekBy: (Long) -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onCycleResizeMode: () -> Unit,
    onToggleLock: () -> Unit,
    onToggleOrientation: () -> Unit,
    onSetPlaybackSpeed: (Float) -> Unit,
    onSelectAudioTrack: (Int, Int) -> Unit,
    onSelectSubtitleTrack: (Int, Int) -> Unit,
    onDisableSubtitles: () -> Unit,
    onAttachExternalSubtitle: (Uri) -> Unit,
    onRetrySoftwareDecoder: () -> Unit,
    onPlayAudioOnlyFallback: () -> Unit,
    onClearError: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findComponentActivity() }
    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }
    val maxVolume = remember(audioManager) {
        audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    }
    val isInPipMode = rememberIsInPipMode()

    var showControls by remember { mutableStateOf(true) }
    var showTracksSheet by remember { mutableStateOf(false) }
    var showSpeedSheet by remember { mutableStateOf(false) }

    // Pinch-to-zoom state
    var zoomScale by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }

    // Gesture HUD states
    var activeGesture by remember { mutableStateOf(ActiveGestureHud.NONE) }
    var brightnessFraction by remember {
        val current = activity?.window?.attributes?.screenBrightness ?: -1f
        val init = if (current in 0f..1f) current else {
            runCatching {
                Settings.System.getInt(
                    context.contentResolver,
                    Settings.System.SCREEN_BRIGHTNESS
                ) / 255f
            }.getOrDefault(0.5f)
        }
        mutableFloatStateOf(init.coerceIn(0.05f, 1f))
    }
    var volumeFraction by remember {
        val cur = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        mutableFloatStateOf((cur.toFloat() / maxVolume.toFloat()).coerceIn(0f, 1f))
    }
    var seekPreviewDeltaMs by remember { mutableLongStateOf(0L) }
    var seekPreviewBaseMs by remember { mutableLongStateOf(0L) }
    var doubleTapBurstText by remember { mutableStateOf<String?>(null) }

    // External subtitle document picker
    val subtitlePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            onAttachExternalSubtitle(uri)
        }
    }

    // Immersive mode & orientation management
    DisposableEffect(activity, isLandscapeForced, isInPipMode) {
        if (activity != null && !isInPipMode) {
            val window = activity.window
            val insetsController = WindowCompat.getInsetsController(window, window.decorView)
            insetsController.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            insetsController.hide(WindowInsetsCompat.Type.systemBars())

            activity.requestedOrientation = if (isLandscapeForced) {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            } else {
                ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
        onDispose {
            if (activity != null) {
                val window = activity.window
                WindowCompat.getInsetsController(window, window.decorView)
                    .show(WindowInsetsCompat.Type.systemBars())
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                val lp = window.attributes
                lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                window.attributes = lp
            }
        }
    }

    // Auto-hide HUD controls while playing
    LaunchedEffect(showControls, snapshot.isPlaying, isLocked, showTracksSheet, showSpeedSheet) {
        if (showControls && snapshot.isPlaying && !isLocked && !showTracksSheet && !showSpeedSheet) {
            delay(3_500L)
            showControls = false
        }
    }

    // Auto-clear double tap burst
    LaunchedEffect(doubleTapBurstText) {
        if (doubleTapBurstText != null) {
            delay(650L)
            doubleTapBurstText = null
        }
    }

    // PiP RemoteActions BroadcastReceiver
    val latestTogglePlayPause by rememberUpdatedState(onTogglePlayPause)
    val latestSkipNext by rememberUpdatedState(onSkipNext)
    val latestSkipPrev by rememberUpdatedState(onSkipPrevious)

    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action != ACTION_PIP_CONTROL) return
                when (intent.getIntExtra(EXTRA_PIP_ACTION, 0)) {
                    PIP_PREV -> latestSkipPrev()
                    PIP_TOGGLE -> latestTogglePlayPause()
                    PIP_NEXT -> latestSkipNext()
                }
            }
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(ACTION_PIP_CONTROL),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    // PiP auto-enter eligibility (active playing video, not in audio-only mode)
    val shouldEnterPip = snapshot.isPlaying && !snapshot.isAudioOnlyMode && snapshot.hasActiveMedia
    val latestShouldEnterPip by rememberUpdatedState(shouldEnterPip)
    val latestIsPlaying by rememberUpdatedState(snapshot.isPlaying)
    val latestVideoSize by rememberUpdatedState(snapshot.videoSize)

    // Pre-Android 12 onUserLeaveHint PiP trigger
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S &&
        activity != null
    ) {
        DisposableEffect(activity) {
            val listener = Runnable {
                if (latestShouldEnterPip) {
                    val params = buildPipParams(
                        context = context,
                        isPlaying = latestIsPlaying,
                        videoSize = latestVideoSize,
                        sourceRect = null,
                        autoEnter = false
                    )
                    runCatching { activity.enterPictureInPictureMode(params) }
                }
            }
            activity.addOnUserLeaveHintListener(listener)
            onDispose {
                activity.removeOnUserLeaveHintListener(listener)
            }
        }
    }

    // Disable auto-enter PiP when leaving VideoPlayerScreen
    DisposableEffect(activity) {
        onDispose {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && activity != null) {
                runCatching {
                    activity.setPictureInPictureParams(
                        PictureInPictureParams.Builder()
                            .setAutoEnterEnabled(false)
                            .build()
                    )
                }
            }
        }
    }

    val pipModifier = Modifier.onGloballyPositioned { coordinates ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && activity != null) {
            val rect = coordinates.boundsInWindow().toAndroidRectF().toRect()
            val params = buildPipParams(
                context = context,
                isPlaying = snapshot.isPlaying,
                videoSize = snapshot.videoSize,
                sourceRect = if (rect.width() > 0 && rect.height() > 0) rect else null,
                autoEnter = shouldEnterPip
            )
            runCatching { activity.setPictureInPictureParams(params) }
        }
    }

    val touchSlop = LocalViewConfiguration.current.touchSlop
    val latestSnapshot by rememberUpdatedState(snapshot)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .then(pipModifier)
    ) {
        // Video Rendering Surface (Media3 PlayerView with SubtitleView support)
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                    setKeepContentOnPlayerReset(true)
                }
            },
            update = { view ->
                if (view.player !== player) {
                    view.player = player
                }
                view.keepScreenOn = snapshot.isPlaying
                view.resizeMode = when (resizeMode) {
                    VideoResizeMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                    VideoResizeMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    VideoResizeMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = zoomScale
                    scaleY = zoomScale
                    translationX = panOffset.x
                    translationY = panOffset.y
                }
        )

        // Gesture Detector Layer (disabled in PiP)
        if (!isInPipMode) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(isLocked) {
                        detectTapGestures(
                            onTap = {
                                showControls = !showControls
                            },
                            onDoubleTap = { offset ->
                                if (isLocked) return@detectTapGestures
                                val w = size.width.toFloat().coerceAtLeast(1f)
                                when {
                                    offset.x < w * 0.35f -> {
                                        onSeekBy(-10_000L)
                                        doubleTapBurstText = "« 10s"
                                    }
                                    offset.x > w * 0.65f -> {
                                        onSeekBy(10_000L)
                                        doubleTapBurstText = "10s »"
                                    }
                                    else -> {
                                        onTogglePlayPause()
                                    }
                                }
                            }
                        )
                    }
                    .pointerInput(isLocked) {
                        if (isLocked) return@pointerInput
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            var gestureMode = ActiveGestureHud.NONE
                            var isPinching = false
                            var totalDeltaX = 0f
                            var totalDeltaY = 0f
                            val startX = down.position.x
                            val startBrightness = brightnessFraction
                            val startVolume = volumeFraction
                            var pendingSeekTargetMs: Long? = null

                            while (true) {
                                val event = awaitPointerEvent()
                                val pressedCount = event.changes.count { it.pressed }
                                if (pressedCount == 0) break

                                if (pressedCount >= 2) {
                                    isPinching = true
                                    gestureMode = ActiveGestureHud.NONE
                                    activeGesture = ActiveGestureHud.NONE
                                    val zoomChange = event.calculateZoom()
                                    val panChange = event.calculatePan()
                                    val newScale = (zoomScale * zoomChange).coerceIn(1f, 3f)
                                    zoomScale = newScale
                                    panOffset = if (newScale > 1.02f) {
                                        val maxPanX = (size.width * (newScale - 1f)) / 2f
                                        val maxPanY = (size.height * (newScale - 1f)) / 2f
                                        Offset(
                                            x = (panOffset.x + panChange.x).coerceIn(-maxPanX, maxPanX),
                                            y = (panOffset.y + panChange.y).coerceIn(-maxPanY, maxPanY)
                                        )
                                    } else {
                                        Offset.Zero
                                    }
                                    event.changes.forEach { it.consume() }
                                } else if (!isPinching) {
                                    val change = event.changes.firstOrNull() ?: continue
                                    val delta = change.position - change.previousPosition
                                    if (delta == Offset.Zero) continue

                                    totalDeltaX += delta.x
                                    totalDeltaY += delta.y

                                    if (gestureMode == ActiveGestureHud.NONE) {
                                        if (abs(totalDeltaX) > touchSlop * 1.5f && abs(totalDeltaX) > abs(totalDeltaY)) {
                                            gestureMode = ActiveGestureHud.SEEK
                                            seekPreviewBaseMs = latestSnapshot.currentPositionMs
                                            seekPreviewDeltaMs = 0L
                                        } else if (abs(totalDeltaY) > touchSlop * 1.5f && abs(totalDeltaY) > abs(totalDeltaX)) {
                                            gestureMode = if (startX < size.width / 2f) {
                                                ActiveGestureHud.BRIGHTNESS
                                            } else {
                                                ActiveGestureHud.VOLUME
                                            }
                                        }
                                    }

                                    when (gestureMode) {
                                        ActiveGestureHud.BRIGHTNESS -> {
                                            if (change.positionChanged()) change.consume()
                                            activeGesture = ActiveGestureHud.BRIGHTNESS
                                            val h = size.height.toFloat().coerceAtLeast(1f)
                                            val updated = (startBrightness - totalDeltaY / (h * 0.65f))
                                                .coerceIn(0.02f, 1f)
                                            brightnessFraction = updated
                                            activity?.window?.let { win ->
                                                val lp = win.attributes
                                                lp.screenBrightness = updated
                                                win.attributes = lp
                                            }
                                        }

                                        ActiveGestureHud.VOLUME -> {
                                            if (change.positionChanged()) change.consume()
                                            activeGesture = ActiveGestureHud.VOLUME
                                            val h = size.height.toFloat().coerceAtLeast(1f)
                                            val updated = (startVolume - totalDeltaY / (h * 0.65f))
                                                .coerceIn(0f, 1f)
                                            volumeFraction = updated
                                            val targetVol = (updated * maxVolume).roundToInt()
                                                .coerceIn(0, maxVolume)
                                            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetVol, 0)
                                        }

                                        ActiveGestureHud.SEEK -> {
                                            if (change.positionChanged()) change.consume()
                                            activeGesture = ActiveGestureHud.SEEK
                                            val w = size.width.toFloat().coerceAtLeast(1f)
                                            // Full width swipe = 90 seconds scrub
                                            val deltaMs = ((totalDeltaX / w) * 90_000f).toLong()
                                            val dur = latestSnapshot.durationMs
                                            val clampedTarget = if (dur > 0L) {
                                                (seekPreviewBaseMs + deltaMs).coerceIn(0L, dur)
                                            } else {
                                                (seekPreviewBaseMs + deltaMs).coerceAtLeast(0L)
                                            }
                                            seekPreviewDeltaMs = clampedTarget - seekPreviewBaseMs
                                            pendingSeekTargetMs = clampedTarget
                                        }

                                        ActiveGestureHud.NONE -> Unit
                                    }
                                }
                            }

                            if (gestureMode == ActiveGestureHud.SEEK) {
                                pendingSeekTargetMs?.let { onSeekTo(it) }
                            }
                            activeGesture = ActiveGestureHud.NONE
                        }
                    }
            )
        }

        // Buffering Indicator
        if (snapshot.isBuffering && !isInPipMode) {
            CircularProgressIndicator(
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(48.dp)
            )
        }

        // Gesture Feedback Overlays
        if (!isInPipMode) {
            AnimatedVisibility(
                visible = activeGesture == ActiveGestureHud.BRIGHTNESS,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 28.dp)
            ) {
                VerticalMeterPill(
                    icon = Icons.Rounded.BrightnessHigh,
                    label = "${(brightnessFraction * 100).roundToInt()}%",
                    fraction = brightnessFraction,
                    accent = MaterialTheme.colorScheme.secondary
                )
            }

            AnimatedVisibility(
                visible = activeGesture == ActiveGestureHud.VOLUME,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 28.dp)
            ) {
                VerticalMeterPill(
                    icon = Icons.AutoMirrored.Rounded.VolumeUp,
                    label = "${(volumeFraction * 100).roundToInt()}%",
                    fraction = volumeFraction,
                    accent = MaterialTheme.colorScheme.primary
                )
            }

            AnimatedVisibility(
                visible = activeGesture == ActiveGestureHud.SEEK,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.Center)
            ) {
                val targetMs = (seekPreviewBaseMs + seekPreviewDeltaMs).coerceAtLeast(0L)
                val sign = if (seekPreviewDeltaMs >= 0) "+" else "-"
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color.Black.copy(alpha = 0.78f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "$sign${formatDuration(abs(seekPreviewDeltaMs))}",
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "${formatDuration(targetMs)} / ${formatDuration(snapshot.durationMs)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = doubleTapBurstText != null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.Center)
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = Color.Black.copy(alpha = 0.7f)
                ) {
                    Text(
                        text = doubleTapBurstText.orEmpty(),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                    )
                }
            }
        }

        // Friendly Error Recovery Card
        val err = snapshot.errorInfo
        if (err != null && !isInPipMode) {
            Surface(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp),
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.7f))
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = err.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                    Text(
                        text = err.detail,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (err.canRetrySoftware) {
                            Button(
                                onClick = onRetrySoftwareDecoder,
                                modifier = Modifier.testTag("retry_software_decoder_button")
                            ) {
                                Text("Retry Software")
                            }
                        }
                        if (err.canPlayAudioOnly) {
                            Button(
                                onClick = {
                                    onPlayAudioOnlyFallback()
                                    onSwitchToAudioMode()
                                },
                                modifier = Modifier.testTag("error_play_audio_only_button")
                            ) {
                                Text("Play Audio")
                            }
                        }
                        OutlinedButton(
                            onClick = onClearError,
                            modifier = Modifier.testTag("dismiss_error_button")
                        ) {
                            Text("Dismiss")
                        }
                    }
                }
            }
        }

        // Locked Controls Minimal Unlock Button
        if (isLocked && showControls && !isInPipMode) {
            Surface(
                onClick = onToggleLock,
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.72f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 20.dp)
                    .minimumInteractiveComponentSize()
                    .testTag("unlock_controls_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = "Unlock player controls",
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Unlock",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White
                    )
                }
            }
        }

        // Full HUD Controls (Hidden when locked or in PiP)
        AnimatedVisibility(
            visible = showControls && !isLocked && !isInPipMode,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Top Bar Scrim
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.82f), Color.Transparent)
                            )
                        )
                        .statusBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("video_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = Color.White
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = snapshot.currentTitle.ifBlank { "Video" },
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (snapshot.videoSize != VideoSize.UNKNOWN && snapshot.videoSize.height > 0) {
                            Text(
                                text = "${snapshot.videoSize.width}×${snapshot.videoSize.height} • ${snapshot.playbackSpeed}x",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    // Audio Mode Toggle (FR-04)
                    IconButton(
                        onClick = onSwitchToAudioMode,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("video_audio_mode_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Headphones,
                            contentDescription = stringResource(R.string.audio_mode_label),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }

                    // Audio & Subtitle Tracks (FR-07)
                    IconButton(
                        onClick = { showTracksSheet = true },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("video_tracks_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Subtitles,
                            contentDescription = stringResource(R.string.tracks_subtitles_label),
                            tint = Color.White
                        )
                    }

                    // PiP Button (FR-05)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && activity != null) {
                        IconButton(
                            onClick = {
                                val params = buildPipParams(
                                    context = context,
                                    isPlaying = snapshot.isPlaying,
                                    videoSize = snapshot.videoSize,
                                    sourceRect = null,
                                    autoEnter = shouldEnterPip
                                )
                                runCatching { activity.enterPictureInPictureMode(params) }
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("video_pip_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PictureInPictureAlt,
                                contentDescription = stringResource(R.string.pip_mode_label),
                                tint = Color.White
                            )
                        }
                    }
                }

                // Bottom Bar Scrim
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f))
                            )
                        )
                        .navigationBarsPadding()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // Scrubber Row
                    var scrubbingPos by remember { mutableStateOf<Float?>(null) }
                    val durationMs = snapshot.durationMs.coerceAtLeast(1L)
                    val displayPosMs = scrubbingPos?.toLong() ?: snapshot.currentPositionMs

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = formatDuration(displayPosMs),
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White
                        )
                        Slider(
                            value = displayPosMs.toFloat().coerceIn(0f, durationMs.toFloat()),
                            onValueChange = { scrubbingPos = it },
                            onValueChangeFinished = {
                                scrubbingPos?.let { onSeekTo(it.toLong()) }
                                scrubbingPos = null
                            },
                            valueRange = 0f..durationMs.toFloat(),
                            colors = SliderDefaults.colors(
                                thumbColor = MaterialTheme.colorScheme.primary,
                                activeTrackColor = MaterialTheme.colorScheme.primary,
                                inactiveTrackColor = Color.White.copy(alpha = 0.25f)
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("video_seek_slider")
                        )
                        Text(
                            text = formatDuration(snapshot.durationMs),
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.8f)
                        )
                    }

                    // Transport & Tool Controls Row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = onToggleLock,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("lock_controls_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.LockOpen,
                                    contentDescription = "Lock controls",
                                    tint = Color.White
                                )
                            }
                            IconButton(
                                onClick = onToggleOrientation,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("rotate_screen_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ScreenRotation,
                                    contentDescription = "Rotate screen",
                                    tint = if (isLandscapeForced) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        Color.White
                                    }
                                )
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            IconButton(
                                onClick = onSkipPrevious,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("video_prev_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SkipPrevious,
                                    contentDescription = "Previous",
                                    tint = Color.White,
                                    modifier = Modifier.size(30.dp)
                                )
                            }

                            IconButton(
                                onClick = { onSeekBy(-10_000L) },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("video_rewind_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.FastRewind,
                                    contentDescription = "Rewind 10 seconds",
                                    tint = Color.White
                                )
                            }

                            Surface(
                                onClick = onTogglePlayPause,
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .size(54.dp)
                                    .testTag("video_play_pause_button")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = if (snapshot.isPlaying) {
                                            Icons.Rounded.Pause
                                        } else {
                                            Icons.Rounded.PlayArrow
                                        },
                                        contentDescription = if (snapshot.isPlaying) "Pause" else "Play",
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(32.dp)
                                    )
                                }
                            }

                            IconButton(
                                onClick = { onSeekBy(10_000L) },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("video_forward_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.FastForward,
                                    contentDescription = "Forward 10 seconds",
                                    tint = Color.White
                                )
                            }

                            IconButton(
                                onClick = onSkipNext,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("video_next_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SkipNext,
                                    contentDescription = "Next",
                                    tint = Color.White,
                                    modifier = Modifier.size(30.dp)
                                )
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { showSpeedSheet = true },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("video_speed_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Speed,
                                    contentDescription = "Playback speed",
                                    tint = if (snapshot.playbackSpeed != 1.0f) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        Color.White
                                    }
                                )
                            }
                            IconButton(
                                onClick = {
                                    zoomScale = 1f
                                    panOffset = Offset.Zero
                                    onCycleResizeMode()
                                },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("video_aspect_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AspectRatio,
                                    contentDescription = "Aspect ratio ${resizeMode.label}",
                                    tint = Color.White
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showTracksSheet) {
        TracksAndSubtitlesBottomSheet(
            snapshot = snapshot,
            onSelectAudio = onSelectAudioTrack,
            onSelectSubtitle = onSelectSubtitleTrack,
            onDisableSubtitles = onDisableSubtitles,
            onLoadExternalSubtitle = {
                subtitlePicker.launch(
                    arrayOf(
                        "application/x-subrip",
                        "text/vtt",
                        "text/plain",
                        "application/octet-stream",
                        "*/*"
                    )
                )
            },
            onDismiss = { showTracksSheet = false }
        )
    }

    if (showSpeedSheet) {
        PlaybackSpeedBottomSheet(
            currentSpeed = snapshot.playbackSpeed,
            onSelectSpeed = {
                onSetPlaybackSpeed(it)
                showSpeedSheet = false
            },
            onDismiss = { showSpeedSheet = false }
        )
    }
}

@Composable
private fun VerticalMeterPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    fraction: Float,
    accent: Color
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color.Black.copy(alpha = 0.78f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(22.dp)
            )
            LinearProgressIndicator(
                progress = { fraction.coerceIn(0f, 1f) },
                modifier = Modifier
                    .width(56.dp)
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp)),
                color = accent,
                trackColor = Color.White.copy(alpha = 0.2f)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = Color.White
            )
        }
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TracksAndSubtitlesBottomSheet(
    snapshot: PlayerUiSnapshot,
    onSelectAudio: (Int, Int) -> Unit,
    onSelectSubtitle: (Int, Int) -> Unit,
    onDisableSubtitles: () -> Unit,
    onLoadExternalSubtitle: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Text(
                    text = stringResource(R.string.tracks_subtitles_label),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Audiotrack,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Audio Tracks",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            if (snapshot.audioTracks.isEmpty()) {
                item {
                    Text(
                        text = "Default audio stream",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 6.dp)
                    )
                }
            } else {
                items(snapshot.audioTracks) { track ->
                    TrackOptionRow(
                        label = track.label,
                        isSelected = track.isSelected,
                        onClick = { onSelectAudio(track.groupIndex, track.trackIndex) }
                    )
                }
            }

            item {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Subtitles,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Subtitles",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }

            item {
                TrackOptionRow(
                    label = stringResource(R.string.subtitles_off),
                    isSelected = snapshot.subtitlesDisabled,
                    onClick = onDisableSubtitles
                )
            }

            items(snapshot.subtitleTracks) { track ->
                TrackOptionRow(
                    label = track.label,
                    isSelected = track.isSelected,
                    onClick = { onSelectSubtitle(track.groupIndex, track.trackIndex) }
                )
            }

            item {
                Spacer(modifier = Modifier.height(6.dp))
                OutlinedButton(
                    onClick = onLoadExternalSubtitle,
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .testTag("load_external_subtitle_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FileOpen,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.load_external_subtitle))
                }
            }
        }
    }
}

@Composable
private fun TrackOptionRow(
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        },
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = if (isSelected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier.weight(1f)
            )
            if (isSelected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "Selected",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaybackSpeedBottomSheet(
    currentSpeed: Float,
    onSelectSpeed: (Float) -> Unit,
    onDismiss: () -> Unit
) {
    val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Playback Speed",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                speeds.forEach { spd ->
                    val selected = abs(currentSpeed - spd) < 0.05f
                    Surface(
                        onClick = { onSelectSpeed(spd) },
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = "${spd}x",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@RequiresApi(Build.VERSION_CODES.O)
private fun buildPipParams(
    context: Context,
    isPlaying: Boolean,
    videoSize: VideoSize,
    sourceRect: android.graphics.Rect?,
    autoEnter: Boolean
): PictureInPictureParams {
    val builder = PictureInPictureParams.Builder()

    // Clamp aspect ratio within Android's allowed [1:2.39 .. 2.39:1] bounds
    if (videoSize != VideoSize.UNKNOWN && videoSize.width > 0 && videoSize.height > 0) {
        val ratio = videoSize.width.toFloat() / videoSize.height.toFloat()
        val safeRational = when {
            ratio > 2.35f -> Rational(235, 100)
            ratio < (1f / 2.35f) -> Rational(100, 235)
            else -> Rational(videoSize.width, videoSize.height)
        }
        builder.setAspectRatio(safeRational)
    } else {
        builder.setAspectRatio(Rational(16, 9))
    }

    if (sourceRect != null) {
        builder.setSourceRectHint(sourceRect)
    }

    val prevIntent = PendingIntent.getBroadcast(
        context,
        PIP_PREV,
        Intent(ACTION_PIP_CONTROL).setPackage(context.packageName).putExtra(EXTRA_PIP_ACTION, PIP_PREV),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
    val toggleIntent = PendingIntent.getBroadcast(
        context,
        PIP_TOGGLE,
        Intent(ACTION_PIP_CONTROL).setPackage(context.packageName).putExtra(EXTRA_PIP_ACTION, PIP_TOGGLE),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
    val nextIntent = PendingIntent.getBroadcast(
        context,
        PIP_NEXT,
        Intent(ACTION_PIP_CONTROL).setPackage(context.packageName).putExtra(EXTRA_PIP_ACTION, PIP_NEXT),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    val actions = listOf(
        RemoteAction(
            AndroidIcon.createWithResource(context, android.R.drawable.ic_media_previous),
            "Previous",
            "Previous media item",
            prevIntent
        ),
        RemoteAction(
            AndroidIcon.createWithResource(
                context,
                if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
            ),
            if (isPlaying) "Pause" else "Play",
            if (isPlaying) "Pause playback" else "Resume playback",
            toggleIntent
        ),
        RemoteAction(
            AndroidIcon.createWithResource(context, android.R.drawable.ic_media_next),
            "Next",
            "Next media item",
            nextIntent
        )
    )
    builder.setActions(actions)

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        builder.setAutoEnterEnabled(autoEnter)
        builder.setSeamlessResizeEnabled(true)
    }

    return builder.build()
}

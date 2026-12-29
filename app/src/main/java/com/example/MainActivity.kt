package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.domain.model.MediaType
import com.example.domain.model.NetworkStreamEntry
import com.example.player.PlaybackService
import com.example.ui.components.MiniPlayerBar
import com.example.ui.components.SortBottomSheet
import com.example.ui.screens.AudioLibraryScreen
import com.example.ui.screens.AudioPlayerScreen
import com.example.ui.screens.FolderDetailScreen
import com.example.ui.screens.NetworkStreamScreen
import com.example.ui.screens.VideoPlayerScreen
import com.example.ui.screens.VideosScreen
import com.example.ui.theme.BPlayerTheme
import com.example.ui.viewmodel.LibraryViewModel
import com.example.ui.viewmodel.PlayerViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

private object BPlayerRoutes {
    const val VIDEOS = "videos"
    const val FOLDER_DETAIL = "folder/{folderId}"
    const val AUDIO = "audio"
    const val STREAM = "stream"
    const val VIDEO_PLAYER = "video_player"
    const val AUDIO_PLAYER = "audio_player"

    fun folderDetail(folderId: String): String {
        val encoded = URLEncoder.encode(folderId, StandardCharsets.UTF_8.name())
        return "folder/$encoded"
    }
}

private data class TopTab(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val tag: String
)

private val TOP_TABS = listOf(
    TopTab(
        route = BPlayerRoutes.VIDEOS,
        labelRes = R.string.nav_videos,
        selectedIcon = Icons.Rounded.VideoLibrary,
        unselectedIcon = Icons.Outlined.VideoLibrary,
        tag = "tab_videos"
    ),
    TopTab(
        route = BPlayerRoutes.AUDIO,
        labelRes = R.string.nav_audio,
        selectedIcon = Icons.Rounded.LibraryMusic,
        unselectedIcon = Icons.Outlined.LibraryMusic,
        tag = "tab_audio"
    ),
    TopTab(
        route = BPlayerRoutes.STREAM,
        labelRes = R.string.nav_stream,
        selectedIcon = Icons.Rounded.Public,
        unselectedIcon = Icons.Outlined.Public,
        tag = "tab_stream"
    )
)

class MainActivity : ComponentActivity() {

    private val incomingIntentFlow = MutableStateFlow<Intent?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        incomingIntentFlow.value = intent

        val container = (application as BPlayerApplication).container

        setContent {
            val libraryViewModel: LibraryViewModel = viewModel(
                factory = LibraryViewModel.Factory(
                    container.mediaStoreRepository,
                    container.preferencesRepository
                )
            )
            val playerViewModel: PlayerViewModel = viewModel(
                factory = PlayerViewModel.Factory(
                    container.playbackControllerManager,
                    container.mediaStoreRepository,
                    container.preferencesRepository
                )
            )

            val pendingIntent by incomingIntentFlow.collectAsStateWithLifecycle()

            BPlayerTheme {
                BPlayerAppRoot(
                    libraryViewModel = libraryViewModel,
                    playerViewModel = playerViewModel,
                    pendingIntent = pendingIntent,
                    onIntentConsumed = { incomingIntentFlow.value = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        incomingIntentFlow.value = intent
    }
}

@Composable
private fun BPlayerAppRoot(
    libraryViewModel: LibraryViewModel,
    playerViewModel: PlayerViewModel,
    pendingIntent: Intent?,
    onIntentConsumed: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val navController = rememberNavController()

    val libraryState by libraryViewModel.uiState.collectAsStateWithLifecycle()
    val player by playerViewModel.playerFlow.collectAsStateWithLifecycle()
    val playerSnapshot by playerViewModel.snapshot.collectAsStateWithLifecycle()
    val resizeMode by playerViewModel.resizeMode.collectAsStateWithLifecycle()
    val isLocked by playerViewModel.isLocked.collectAsStateWithLifecycle()
    val isLandscapeForced by playerViewModel.isLandscapeForced.collectAsStateWithLifecycle()

    var showSortSheet by remember { mutableStateOf(false) }

    val requiredStoragePermissions = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_AUDIO
            )
        } else {
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }

    val allRequestPermissions = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_AUDIO,
                Manifest.permission.POST_NOTIFICATIONS
            )
        } else {
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }

    fun checkStoragePermission(): Boolean {
        return requiredStoragePermissions.any { perm ->
            ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        libraryViewModel.onPermissionUpdated(checkStoragePermission())
    }

    // Request scoped permissions on first launch and refresh on resume
    LaunchedEffect(Unit) {
        val granted = checkStoragePermission()
        libraryViewModel.onPermissionUpdated(granted)
        if (!granted) {
            permissionLauncher.launch(allRequestPermissions)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                libraryViewModel.onPermissionUpdated(checkStoragePermission())
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Zero-permission SAF local file opener
    val openFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            libraryViewModel.resolveUri(uri) { meta ->
                val resumeMs = libraryState.resumePositions[uri.toString()] ?: 0L
                playerViewModel.playUri(
                    uri = meta.uri,
                    title = meta.title,
                    subtitle = meta.subtitle,
                    mediaType = meta.mediaType,
                    mimeType = meta.mimeType,
                    startPositionMs = if (meta.mediaType == MediaType.VIDEO) resumeMs else 0L
                )
                if (meta.mediaType == MediaType.AUDIO) {
                    navController.navigate(BPlayerRoutes.AUDIO_PLAYER) {
                        launchSingleTop = true
                    }
                } else {
                    navController.navigate(BPlayerRoutes.VIDEO_PLAYER) {
                        launchSingleTop = true
                    }
                }
            }
        }
    }

    // Handle ACTION_VIEW external intents or notification reopen
    LaunchedEffect(pendingIntent) {
        val intent = pendingIntent ?: return@LaunchedEffect
        val action = intent.action
        val dataUri = intent.data
        val openActive = intent.getBooleanExtra(PlaybackService.EXTRA_OPEN_ACTIVE_PLAYER, false)

        if (action == Intent.ACTION_VIEW && dataUri != null) {
            libraryViewModel.resolveUri(dataUri, intent.type) { meta ->
                if (meta.mediaType == MediaType.STREAM) {
                    libraryViewModel.addRecentStream(
                        NetworkStreamEntry(
                            url = meta.uri.toString(),
                            title = meta.title
                        )
                    )
                }
                playerViewModel.playUri(
                    uri = meta.uri,
                    title = meta.title,
                    subtitle = meta.subtitle,
                    mediaType = meta.mediaType,
                    mimeType = meta.mimeType
                )
                val dest = if (meta.mediaType == MediaType.AUDIO) {
                    BPlayerRoutes.AUDIO_PLAYER
                } else {
                    BPlayerRoutes.VIDEO_PLAYER
                }
                navController.navigate(dest) { launchSingleTop = true }
            }
        } else if (openActive && playerSnapshot.hasActiveMedia) {
            val dest = if (playerSnapshot.isAudioOnlyMode || playerSnapshot.currentMediaType == MediaType.AUDIO) {
                BPlayerRoutes.AUDIO_PLAYER
            } else {
                BPlayerRoutes.VIDEO_PLAYER
            }
            navController.navigate(dest) { launchSingleTop = true }
        }
        onIntentConsumed()
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    val isFullScreenPlayer = currentRoute == BPlayerRoutes.VIDEO_PLAYER ||
        currentRoute == BPlayerRoutes.AUDIO_PLAYER

    val openLocalFile = {
        openFileLauncher.launch(arrayOf("video/*", "audio/*"))
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                if (!isFullScreenPlayer && !useRail) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                    ) {
                        if (playerSnapshot.hasActiveMedia) {
                            MiniPlayerBar(
                                snapshot = playerSnapshot,
                                onBarClick = {
                                    val dest = if (playerSnapshot.isAudioOnlyMode ||
                                        playerSnapshot.currentMediaType == MediaType.AUDIO
                                    ) {
                                        BPlayerRoutes.AUDIO_PLAYER
                                    } else {
                                        BPlayerRoutes.VIDEO_PLAYER
                                    }
                                    navController.navigate(dest) { launchSingleTop = true }
                                },
                                onTogglePlayPause = { playerViewModel.togglePlayPause() },
                                onSkipNext = { playerViewModel.skipNext() },
                                onResumeVideoClick = {
                                    playerViewModel.setAudioOnlyMode(false)
                                    navController.navigate(BPlayerRoutes.VIDEO_PLAYER) {
                                        launchSingleTop = true
                                    }
                                }
                            )
                        }

                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface,
                            windowInsets = WindowInsets(0, 0, 0, 0)
                        ) {
                            TOP_TABS.forEach { tab ->
                                val selected = navBackStackEntry?.destination?.hierarchy?.any {
                                    it.route == tab.route ||
                                        (tab.route == BPlayerRoutes.VIDEOS &&
                                            it.route == BPlayerRoutes.FOLDER_DETAIL)
                                } == true
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = {
                                        navController.navigate(tab.route) {
                                            popUpTo(navController.graph.findStartDestination().id) {
                                                saveState = true
                                            }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = stringResource(tab.labelRes)
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = stringResource(tab.labelRes),
                                            style = MaterialTheme.typography.labelLarge
                                        )
                                    },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
                                    modifier = Modifier.testTag(tab.tag)
                                )
                            }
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
                if (!isFullScreenPlayer && useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        windowInsets = WindowInsets.safeDrawing,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        TOP_TABS.forEach { tab ->
                            val selected = navBackStackEntry?.destination?.hierarchy?.any {
                                it.route == tab.route ||
                                    (tab.route == BPlayerRoutes.VIDEOS &&
                                        it.route == BPlayerRoutes.FOLDER_DETAIL)
                            } == true
                            NavigationRailItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(tab.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes)
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer
                                ),
                                modifier = Modifier.testTag(tab.tag)
                            )
                        }
                    }
                }

                Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    val contentModifier = if (isFullScreenPlayer) {
                        Modifier.fillMaxSize()
                    } else {
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .statusBarsPadding()
                    }

                    Box(modifier = contentModifier) {
                        NavHost(
                            navController = navController,
                            startDestination = BPlayerRoutes.VIDEOS
                        ) {
                            composable(BPlayerRoutes.VIDEOS) {
                                VideosScreen(
                                    uiState = libraryState,
                                    onSearchChange = libraryViewModel::updateSearchQuery,
                                    onOpenSort = { showSortSheet = true },
                                    onOpenLocalFile = openLocalFile,
                                    onOpenNetworkStreamTab = {
                                        navController.navigate(BPlayerRoutes.STREAM) {
                                            launchSingleTop = true
                                        }
                                    },
                                    onRequestPermission = {
                                        permissionLauncher.launch(allRequestPermissions)
                                    },
                                    onRefresh = libraryViewModel::refreshLibrary,
                                    onFolderClick = { folder ->
                                        navController.navigate(BPlayerRoutes.folderDetail(folder.id))
                                    },
                                    onVideoClick = { idx, list, item ->
                                        val resumeMs = libraryState.resumePositions[item.uri.toString()] ?: 0L
                                        playerViewModel.playVideoFolder(
                                            videos = list,
                                            startIndex = idx,
                                            resumePositionMs = resumeMs
                                        )
                                        navController.navigate(BPlayerRoutes.VIDEO_PLAYER)
                                    }
                                )
                            }

                            composable(
                                route = BPlayerRoutes.FOLDER_DETAIL,
                                arguments = listOf(
                                    navArgument("folderId") { type = NavType.StringType }
                                )
                            ) { backStackEntry ->
                                val encodedId = backStackEntry.arguments?.getString("folderId").orEmpty()
                                val folderId = runCatching {
                                    URLDecoder.decode(encodedId, StandardCharsets.UTF_8.name())
                                }.getOrDefault(encodedId)

                                val folder = libraryState.folders.firstOrNull { it.id == folderId }
                                val videos = libraryViewModel.getVideosForFolder(folderId)

                                FolderDetailScreen(
                                    folderName = folder?.name ?: "Videos",
                                    videos = videos,
                                    resumePositions = libraryState.resumePositions,
                                    onBack = { navController.popBackStack() },
                                    onVideoClick = { idx, item ->
                                        val resumeMs = libraryState.resumePositions[item.uri.toString()] ?: 0L
                                        playerViewModel.playVideoFolder(
                                            videos = videos,
                                            startIndex = idx,
                                            resumePositionMs = resumeMs
                                        )
                                        navController.navigate(BPlayerRoutes.VIDEO_PLAYER)
                                    }
                                )
                            }

                            composable(BPlayerRoutes.AUDIO) {
                                AudioLibraryScreen(
                                    uiState = libraryState,
                                    activeUriString = playerSnapshot.currentUri?.toString(),
                                    isPlaying = playerSnapshot.isPlaying,
                                    onSearchChange = libraryViewModel::updateSearchQuery,
                                    onOpenSort = { showSortSheet = true },
                                    onOpenLocalFile = openLocalFile,
                                    onRequestPermission = {
                                        permissionLauncher.launch(allRequestPermissions)
                                    },
                                    onTrackClick = { idx, list ->
                                        playerViewModel.playAudioList(list, idx)
                                        navController.navigate(BPlayerRoutes.AUDIO_PLAYER)
                                    },
                                    onPlayAll = { list ->
                                        playerViewModel.playAudioList(list, 0)
                                        navController.navigate(BPlayerRoutes.AUDIO_PLAYER)
                                    },
                                    onShuffleAll = { list ->
                                        playerViewModel.playAudioList(list.shuffled(), 0)
                                        navController.navigate(BPlayerRoutes.AUDIO_PLAYER)
                                    }
                                )
                            }

                            composable(BPlayerRoutes.STREAM) {
                                NetworkStreamScreen(
                                    recentStreams = libraryState.recentStreams,
                                    onStartStream = { url, title, subUrl ->
                                        libraryViewModel.addRecentStream(
                                            NetworkStreamEntry(
                                                url = url,
                                                title = title,
                                                subtitleUrl = subUrl
                                            )
                                        )
                                        playerViewModel.playUri(
                                            uri = Uri.parse(url),
                                            title = title,
                                            subtitle = Uri.parse(url).host ?: "Network Stream",
                                            mediaType = MediaType.STREAM,
                                            subtitleUrl = subUrl
                                        )
                                        navController.navigate(BPlayerRoutes.VIDEO_PLAYER)
                                    },
                                    onDeleteRecent = libraryViewModel::removeRecentStream
                                )
                            }

                            composable(BPlayerRoutes.VIDEO_PLAYER) {
                                VideoPlayerScreen(
                                    player = player,
                                    snapshot = playerSnapshot,
                                    resizeMode = resizeMode,
                                    isLocked = isLocked,
                                    isLandscapeForced = isLandscapeForced,
                                    onBack = {
                                        playerViewModel.saveCurrentPositionNow()
                                        navController.popBackStack()
                                    },
                                    onSwitchToAudioMode = {
                                        playerViewModel.saveCurrentPositionNow()
                                        playerViewModel.setAudioOnlyMode(true)
                                        navController.navigate(BPlayerRoutes.AUDIO_PLAYER) {
                                            popUpTo(BPlayerRoutes.VIDEO_PLAYER) {
                                                inclusive = true
                                            }
                                        }
                                    },
                                    onTogglePlayPause = playerViewModel::togglePlayPause,
                                    onSeekTo = playerViewModel::seekTo,
                                    onSeekBy = playerViewModel::seekBy,
                                    onSkipNext = playerViewModel::skipNext,
                                    onSkipPrevious = playerViewModel::skipPrevious,
                                    onCycleResizeMode = playerViewModel::cycleResizeMode,
                                    onToggleLock = playerViewModel::toggleLock,
                                    onToggleOrientation = playerViewModel::toggleOrientationLock,
                                    onSetPlaybackSpeed = playerViewModel::setPlaybackSpeed,
                                    onSelectAudioTrack = playerViewModel::selectAudioTrack,
                                    onSelectSubtitleTrack = playerViewModel::selectSubtitleTrack,
                                    onDisableSubtitles = playerViewModel::disableSubtitles,
                                    onAttachExternalSubtitle = playerViewModel::attachExternalSubtitleUri,
                                    onRetrySoftwareDecoder = playerViewModel::retryWithSoftwareDecoder,
                                    onPlayAudioOnlyFallback = playerViewModel::playAudioTrackFallbackFromVideoError,
                                    onClearError = playerViewModel::clearError
                                )
                            }

                            composable(BPlayerRoutes.AUDIO_PLAYER) {
                                AudioPlayerScreen(
                                    snapshot = playerSnapshot,
                                    onCollapse = { navController.popBackStack() },
                                    onResumeVideo = {
                                        playerViewModel.setAudioOnlyMode(false)
                                        navController.navigate(BPlayerRoutes.VIDEO_PLAYER) {
                                            popUpTo(BPlayerRoutes.AUDIO_PLAYER) {
                                                inclusive = true
                                            }
                                        }
                                    },
                                    onTogglePlayPause = playerViewModel::togglePlayPause,
                                    onSeekTo = playerViewModel::seekTo,
                                    onSkipNext = playerViewModel::skipNext,
                                    onSkipPrevious = playerViewModel::skipPrevious,
                                    onToggleShuffle = playerViewModel::toggleShuffle,
                                    onCycleRepeat = playerViewModel::cycleRepeatMode,
                                    onSetSpeed = playerViewModel::setPlaybackSpeed,
                                    onJumpToQueueIndex = playerViewModel::jumpToQueueIndex,
                                    onRemoveFromQueue = playerViewModel::removeFromQueue
                                )
                            }
                        }
                    }

                    if (!isFullScreenPlayer && useRail && playerSnapshot.hasActiveMedia) {
                        MiniPlayerBar(
                            snapshot = playerSnapshot,
                            onBarClick = {
                                val dest = if (playerSnapshot.isAudioOnlyMode ||
                                    playerSnapshot.currentMediaType == MediaType.AUDIO
                                ) {
                                    BPlayerRoutes.AUDIO_PLAYER
                                } else {
                                    BPlayerRoutes.VIDEO_PLAYER
                                }
                                navController.navigate(dest) { launchSingleTop = true }
                            },
                            onTogglePlayPause = { playerViewModel.togglePlayPause() },
                            onSkipNext = { playerViewModel.skipNext() },
                            onResumeVideoClick = {
                                playerViewModel.setAudioOnlyMode(false)
                                navController.navigate(BPlayerRoutes.VIDEO_PLAYER) {
                                    launchSingleTop = true
                                }
                            },
                            modifier = Modifier.navigationBarsPadding()
                        )
                    }
                }
            }
        }
    }

    if (showSortSheet) {
        SortBottomSheet(
            currentOption = libraryState.sortOption,
            currentOrder = libraryState.sortOrder,
            onSelect = { opt, ord -> libraryViewModel.updateSort(opt, ord) },
            onDismiss = { showSortSheet = false }
        )
    }
}

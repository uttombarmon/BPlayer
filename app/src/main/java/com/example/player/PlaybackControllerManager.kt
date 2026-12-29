package com.example.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.mediacodec.MediaCodecRenderer
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.example.domain.model.AudioItem
import com.example.domain.model.MediaType
import com.example.domain.model.RepeatModeOption
import com.example.domain.model.SubtitleAttachment
import com.example.domain.model.TrackInfo
import com.example.domain.model.VideoItem
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale

data class PlaybackErrorInfo(
    val title: String,
    val detail: String,
    val canRetrySoftware: Boolean = false,
    val canPlayAudioOnly: Boolean = false
)

data class PlayerUiSnapshot(
    val isConnected: Boolean = false,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val playbackState: Int = Player.STATE_IDLE,
    val currentPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val bufferedPositionMs: Long = 0L,
    val currentTitle: String = "",
    val currentSubtitle: String = "",
    val currentUri: Uri? = null,
    val artworkUri: Uri? = null,
    val currentMediaType: MediaType = MediaType.VIDEO,
    val isAudioOnlyMode: Boolean = false,
    val usingSoftwareDecoder: Boolean = false,
    val shuffleEnabled: Boolean = false,
    val repeatMode: RepeatModeOption = RepeatModeOption.OFF,
    val playbackSpeed: Float = 1.0f,
    val videoSize: VideoSize = VideoSize.UNKNOWN,
    val audioTracks: List<TrackInfo> = emptyList(),
    val subtitleTracks: List<TrackInfo> = emptyList(),
    val subtitlesDisabled: Boolean = false,
    val queueItems: List<MediaItem> = emptyList(),
    val currentQueueIndex: Int = 0,
    val hasNext: Boolean = false,
    val hasPrevious: Boolean = false,
    val errorInfo: PlaybackErrorInfo? = null
) {
    val hasActiveMedia: Boolean get() = currentUri != null && queueItems.isNotEmpty()
}

class PlaybackControllerManager(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private var positionTickerJob: Job? = null

    private val _playerFlow = MutableStateFlow<Player?>(null)
    val playerFlow: StateFlow<Player?> = _playerFlow.asStateFlow()

    private val _snapshot = MutableStateFlow(PlayerUiSnapshot())
    val snapshot: StateFlow<PlayerUiSnapshot> = _snapshot.asStateFlow()

    private var pendingAction: ((MediaController) -> Unit)? = null
    private var autoRetriedSoftwareForCurrentItem = false

    private val playerListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            syncFromPlayer(player)
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) {
                startPositionTicker()
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            controller?.let { syncTracks(it, tracks) }
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            _snapshot.value = _snapshot.value.copy(videoSize = videoSize)
        }

        @OptIn(UnstableApi::class)
        override fun onPlayerError(error: PlaybackException) {
            val ctrl = controller
            val isVideoDecoderFailure = isVideoDecoderError(error)

            // Automatically retry once using software-first codec ordering
            if (isVideoDecoderFailure && !autoRetriedSoftwareForCurrentItem && ctrl != null) {
                autoRetriedSoftwareForCurrentItem = true
                val resumePos = ctrl.currentPosition.coerceAtLeast(0L)
                setDecoderMode(ctrl, preferSoftware = true)
                ctrl.seekTo(resumePos)
                ctrl.prepare()
                ctrl.play()
                return
            }

            _snapshot.value = _snapshot.value.copy(
                errorInfo = buildFriendlyError(error, ctrl),
                isPlaying = false,
                isBuffering = false
            )
        }
    }

    fun connect() {
        if (controller != null || controllerFuture != null) return
        val sessionToken = SessionToken(
            context,
            ComponentName(context, PlaybackService::class.java)
        )
        val future = MediaController.Builder(context, sessionToken).buildAsync()
        controllerFuture = future
        future.addListener(
            {
                runCatching { future.get() }
                    .onSuccess { mediaController ->
                        controller = mediaController
                        _playerFlow.value = mediaController
                        mediaController.addListener(playerListener)
                        syncFromPlayer(mediaController)
                        if (mediaController.isPlaying) {
                            startPositionTicker()
                        }
                        pendingAction?.let { action ->
                            pendingAction = null
                            action(mediaController)
                        }
                    }
                    .onFailure {
                        controllerFuture = null
                    }
            },
            ContextCompat.getMainExecutor(context)
        )
    }

    fun disconnect() {
        positionTickerJob?.cancel()
        positionTickerJob = null
        controller?.removeListener(playerListener)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        controller = null
        _playerFlow.value = null
    }

    private fun withController(action: (MediaController) -> Unit) {
        val current = controller
        if (current != null) {
            action(current)
        } else {
            pendingAction = action
            connect()
        }
    }

    private fun startPositionTicker() {
        if (positionTickerJob?.isActive == true) return
        positionTickerJob = scope.launch {
            while (isActive) {
                val player = controller ?: break
                val pos = player.currentPosition.coerceAtLeast(0L)
                val dur = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
                val buf = player.bufferedPosition.coerceAtLeast(0L)
                if (_snapshot.value.currentPositionMs != pos ||
                    _snapshot.value.durationMs != dur ||
                    _snapshot.value.bufferedPositionMs != buf
                ) {
                    _snapshot.value = _snapshot.value.copy(
                        currentPositionMs = pos,
                        durationMs = dur,
                        bufferedPositionMs = buf
                    )
                }
                if (!player.isPlaying) {
                    delay(500L)
                    if (controller?.isPlaying != true) break
                } else {
                    delay(250L)
                }
            }
        }
    }

    private fun setDecoderMode(ctrl: MediaController, preferSoftware: Boolean) {
        val args = Bundle().apply {
            putBoolean(PlaybackService.EXTRA_PREFER_SOFTWARE, preferSoftware)
        }
        ctrl.sendCustomCommand(
            SessionCommand(PlaybackService.COMMAND_SET_DECODER_MODE, Bundle.EMPTY),
            args
        )
        _snapshot.value = _snapshot.value.copy(usingSoftwareDecoder = preferSoftware)
    }

    fun retryWithSoftwareDecoder() {
        withController { ctrl ->
            autoRetriedSoftwareForCurrentItem = true
            setDecoderMode(ctrl, preferSoftware = true)
            // Re-enable video track in case it was disabled for audio-only fallback
            ctrl.trackSelectionParameters = ctrl.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false)
                .build()
            _snapshot.value = _snapshot.value.copy(errorInfo = null, isAudioOnlyMode = false)
            ctrl.prepare()
            ctrl.play()
        }
    }

    fun playAudioTrackFallbackFromVideoError() {
        withController { ctrl ->
            ctrl.trackSelectionParameters = ctrl.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)
                .build()
            _snapshot.value = _snapshot.value.copy(
                errorInfo = null,
                isAudioOnlyMode = true
            )
            ctrl.prepare()
            ctrl.play()
        }
    }

    fun playVideoQueue(
        videos: List<VideoItem>,
        startIndex: Int,
        startPositionMs: Long = 0L
    ) {
        if (videos.isEmpty()) return
        val safeIndex = startIndex.coerceIn(0, videos.lastIndex)
        val mediaItems = videos.map { video ->
            val extras = Bundle().apply {
                putString(EXTRA_MEDIA_TYPE, MediaType.VIDEO.name)
            }
            MediaItem.Builder()
                .setMediaId("video_${video.id}")
                .setUri(video.uri)
                // Omit explicit MIME type for local files so DefaultExtractorsFactory sniffs container bytes directly
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(video.title)
                        .setArtist(video.folderName)
                        .setArtworkUri(video.uri)
                        .setExtras(extras)
                        .build()
                )
                .build()
        }
        withController { player ->
            autoRetriedSoftwareForCurrentItem = false
            setDecoderMode(player, preferSoftware = false)
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false)
                .build()
            _snapshot.value = _snapshot.value.copy(
                isAudioOnlyMode = false,
                errorInfo = null
            )
            player.setMediaItems(mediaItems, safeIndex, startPositionMs.coerceAtLeast(0L))
            player.prepare()
            player.play()
            syncFromPlayer(player)
            startPositionTicker()
        }
    }

    fun playAudioQueue(
        tracks: List<AudioItem>,
        startIndex: Int
    ) {
        if (tracks.isEmpty()) return
        val safeIndex = startIndex.coerceIn(0, tracks.lastIndex)
        val mediaItems = tracks.map { audio ->
            val extras = Bundle().apply {
                putString(EXTRA_MEDIA_TYPE, MediaType.AUDIO.name)
            }
            MediaItem.Builder()
                .setMediaId("audio_${audio.id}")
                .setUri(audio.uri)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(audio.title)
                        .setArtist(audio.artist)
                        .setAlbumTitle(audio.album)
                        .setArtworkUri(audio.albumArtUri)
                        .setExtras(extras)
                        .build()
                )
                .build()
        }
        withController { player ->
            autoRetriedSoftwareForCurrentItem = false
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false)
                .build()
            _snapshot.value = _snapshot.value.copy(
                isAudioOnlyMode = true,
                errorInfo = null
            )
            player.setMediaItems(mediaItems, safeIndex, 0L)
            player.prepare()
            player.play()
            syncFromPlayer(player)
            startPositionTicker()
        }
    }

    fun playSingleMedia(
        uri: Uri,
        title: String,
        subtitle: String,
        mediaType: MediaType,
        mimeType: String? = null,
        subtitleAttachment: SubtitleAttachment? = null,
        startPositionMs: Long = 0L
    ) {
        val extras = Bundle().apply {
            putString(EXTRA_MEDIA_TYPE, mediaType.name)
        }
        val builder = MediaItem.Builder()
            .setMediaId("uri_$uri")
            .setUri(uri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(subtitle)
                    .setExtras(extras)
                    .build()
            )
        // Only hint adaptive streaming manifest MIME types; let local containers sniff bytes directly
        if (mediaType == MediaType.STREAM) {
            val lower = uri.toString().lowercase()
            when {
                lower.contains(".m3u8") -> builder.setMimeType(androidx.media3.common.MimeTypes.APPLICATION_M3U8)
                lower.contains(".mpd") -> builder.setMimeType(androidx.media3.common.MimeTypes.APPLICATION_MPD)
                lower.startsWith("rtsp://") -> builder.setMimeType(androidx.media3.common.MimeTypes.APPLICATION_RTSP)
                !mimeType.isNullOrBlank() && !mimeType.endsWith("/*") -> builder.setMimeType(mimeType)
            }
        }
        if (subtitleAttachment != null) {
            val subConfig = MediaItem.SubtitleConfiguration.Builder(subtitleAttachment.uri)
                .setMimeType(subtitleAttachment.mimeType)
                .setLabel(subtitleAttachment.label)
                .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                .build()
            builder.setSubtitleConfigurations(listOf(subConfig))
        }
        val item = builder.build()
        withController { player ->
            autoRetriedSoftwareForCurrentItem = false
            setDecoderMode(player, preferSoftware = false)
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false)
                .build()
            _snapshot.value = _snapshot.value.copy(
                isAudioOnlyMode = mediaType == MediaType.AUDIO,
                errorInfo = null
            )
            player.setMediaItem(item, startPositionMs.coerceAtLeast(0L))
            player.prepare()
            player.play()
            syncFromPlayer(player)
            startPositionTicker()
        }
    }

    fun attachExternalSubtitle(attachment: SubtitleAttachment) {
        withController { player ->
            val currentItem = player.currentMediaItem ?: return@withController
            val currentIndex = player.currentMediaItemIndex
            val currentPos = player.currentPosition.coerceAtLeast(0L)
            val wasPlaying = player.isPlaying

            val existingSubs = currentItem.localConfiguration?.subtitleConfigurations.orEmpty()
            val subConfig = MediaItem.SubtitleConfiguration.Builder(attachment.uri)
                .setMimeType(attachment.mimeType)
                .setLabel(attachment.label)
                .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                .build()

            val updatedItem = currentItem.buildUpon()
                .setSubtitleConfigurations(existingSubs + subConfig)
                .build()

            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .build()

            player.replaceMediaItem(currentIndex, updatedItem)
            player.seekTo(currentIndex, currentPos)
            player.prepare()
            if (wasPlaying) player.play()
            syncFromPlayer(player)
        }
    }

    fun togglePlayPause() {
        withController { player ->
            if (player.playbackState == Player.STATE_ENDED) {
                player.seekTo(0L)
                player.play()
            } else if (player.isPlaying) {
                player.pause()
            } else {
                player.play()
            }
        }
    }

    fun play() {
        withController { it.play() }
    }

    fun pause() {
        withController { it.pause() }
    }

    fun seekTo(positionMs: Long) {
        withController { player ->
            val maxDur = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: Long.MAX_VALUE
            val target = positionMs.coerceIn(0L, maxDur)
            player.seekTo(target)
            _snapshot.value = _snapshot.value.copy(currentPositionMs = target)
        }
    }

    fun seekBy(deltaMs: Long) {
        withController { player ->
            val maxDur = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: Long.MAX_VALUE
            val target = (player.currentPosition + deltaMs).coerceIn(0L, maxDur)
            player.seekTo(target)
            _snapshot.value = _snapshot.value.copy(currentPositionMs = target)
        }
    }

    fun skipNext() {
        withController { player ->
            if (player.hasNextMediaItem()) {
                autoRetriedSoftwareForCurrentItem = false
                setDecoderMode(player, preferSoftware = false)
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false)
                    .build()
                _snapshot.value = _snapshot.value.copy(errorInfo = null)
                player.seekToNextMediaItem()
            }
        }
    }

    fun skipPrevious() {
        withController { player ->
            if (player.currentPosition > 3_500L && player.isCurrentMediaItemSeekable) {
                player.seekTo(0L)
            } else if (player.hasPreviousMediaItem()) {
                autoRetriedSoftwareForCurrentItem = false
                setDecoderMode(player, preferSoftware = false)
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false)
                    .build()
                _snapshot.value = _snapshot.value.copy(errorInfo = null)
                player.seekToPreviousMediaItem()
            } else {
                player.seekTo(0L)
            }
        }
    }

    fun jumpToQueueIndex(index: Int) {
        withController { player ->
            if (index in 0 until player.mediaItemCount) {
                autoRetriedSoftwareForCurrentItem = false
                _snapshot.value = _snapshot.value.copy(errorInfo = null)
                player.seekTo(index, 0L)
                player.play()
            }
        }
    }

    fun removeFromQueue(index: Int) {
        withController { player ->
            if (index in 0 until player.mediaItemCount && player.mediaItemCount > 1) {
                player.removeMediaItem(index)
                syncFromPlayer(player)
            }
        }
    }

    fun toggleShuffle() {
        withController { player ->
            player.shuffleModeEnabled = !player.shuffleModeEnabled
            syncFromPlayer(player)
        }
    }

    fun cycleRepeatMode() {
        withController { player ->
            val nextMode = when (player.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
            player.repeatMode = nextMode
            syncFromPlayer(player)
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        withController { player ->
            player.setPlaybackSpeed(speed.coerceIn(0.25f, 3.0f))
            syncFromPlayer(player)
        }
    }

    fun setAudioOnlyMode(enabled: Boolean) {
        withController { player ->
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, enabled)
                .build()
        }
        _snapshot.value = _snapshot.value.copy(isAudioOnlyMode = enabled)
    }

    @OptIn(UnstableApi::class)
    fun selectAudioTrack(groupIndex: Int, trackIndex: Int) {
        withController { player ->
            val groups = player.currentTracks.groups
            val group = groups.getOrNull(groupIndex) ?: return@withController
            val override = TrackSelectionOverride(group.mediaTrackGroup, listOf(trackIndex))
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                .addOverride(override)
                .build()
        }
    }

    @OptIn(UnstableApi::class)
    fun selectSubtitleTrack(groupIndex: Int, trackIndex: Int) {
        withController { player ->
            val groups = player.currentTracks.groups
            val group = groups.getOrNull(groupIndex) ?: return@withController
            val override = TrackSelectionOverride(group.mediaTrackGroup, listOf(trackIndex))
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .addOverride(override)
                .build()
        }
    }

    fun disableSubtitles() {
        withController { player ->
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .build()
        }
    }

    fun clearError() {
        _snapshot.value = _snapshot.value.copy(errorInfo = null)
    }

    private fun syncFromPlayer(player: Player) {
        val current = player.currentMediaItem
        val metadata = current?.mediaMetadata
        val typeName = metadata?.extras?.getString(EXTRA_MEDIA_TYPE)
        val mediaType = runCatching {
            if (typeName != null) MediaType.valueOf(typeName) else MediaType.VIDEO
        }.getOrDefault(MediaType.VIDEO)

        val repeatOption = when (player.repeatMode) {
            Player.REPEAT_MODE_ONE -> RepeatModeOption.ONE
            Player.REPEAT_MODE_ALL -> RepeatModeOption.ALL
            else -> RepeatModeOption.OFF
        }

        val queue = (0 until player.mediaItemCount).map { idx -> player.getMediaItemAt(idx) }

        _snapshot.value = _snapshot.value.copy(
            isConnected = true,
            isPlaying = player.isPlaying,
            isBuffering = player.playbackState == Player.STATE_BUFFERING,
            playbackState = player.playbackState,
            currentPositionMs = player.currentPosition.coerceAtLeast(0L),
            durationMs = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L,
            bufferedPositionMs = player.bufferedPosition.coerceAtLeast(0L),
            currentTitle = metadata?.title?.toString()
                ?: current?.localConfiguration?.uri?.lastPathSegment
                ?: "",
            currentSubtitle = metadata?.artist?.toString()
                ?: metadata?.albumTitle?.toString()
                ?: "",
            currentUri = current?.localConfiguration?.uri,
            artworkUri = metadata?.artworkUri,
            currentMediaType = mediaType,
            shuffleEnabled = player.shuffleModeEnabled,
            repeatMode = repeatOption,
            playbackSpeed = player.playbackParameters.speed,
            videoSize = player.videoSize,
            queueItems = queue,
            currentQueueIndex = player.currentMediaItemIndex.coerceAtLeast(0),
            hasNext = player.hasNextMediaItem(),
            hasPrevious = player.hasPreviousMediaItem()
        )
        syncTracks(player, player.currentTracks)
    }

    private fun syncTracks(player: Player, tracks: Tracks) {
        val audioList = mutableListOf<TrackInfo>()
        val subList = mutableListOf<TrackInfo>()
        val textDisabled = player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)

        tracks.groups.forEachIndexed { groupIdx, group ->
            when (group.type) {
                C.TRACK_TYPE_AUDIO -> {
                    for (i in 0 until group.length) {
                        val format = group.getTrackFormat(i)
                        val lang = format.language?.let { Locale.forLanguageTag(it).displayLanguage }
                            ?.takeIf { it.isNotBlank() && it != "und" }
                        val labelPart = format.label?.takeIf { it.isNotBlank() }
                        val ch = if (format.channelCount > 0) "${format.channelCount}ch" else null
                        val title = listOfNotNull(labelPart, lang, ch)
                            .distinct()
                            .joinToString(" • ")
                            .ifBlank { "Audio Track ${audioList.size + 1}" }
                        audioList.add(
                            TrackInfo(
                                groupIndex = groupIdx,
                                trackIndex = i,
                                label = title,
                                language = format.language,
                                mimeType = format.sampleMimeType,
                                isSelected = group.isTrackSelected(i),
                                isSupported = group.isTrackSupported(i)
                            )
                        )
                    }
                }

                C.TRACK_TYPE_TEXT -> {
                    for (i in 0 until group.length) {
                        val format = group.getTrackFormat(i)
                        val lang = format.language?.let { Locale.forLanguageTag(it).displayLanguage }
                            ?.takeIf { it.isNotBlank() && it != "und" }
                        val labelPart = format.label?.takeIf { it.isNotBlank() }
                        val title = listOfNotNull(labelPart, lang)
                            .distinct()
                            .joinToString(" • ")
                            .ifBlank { "Subtitle ${subList.size + 1}" }
                        subList.add(
                            TrackInfo(
                                groupIndex = groupIdx,
                                trackIndex = i,
                                label = title,
                                language = format.language,
                                mimeType = format.sampleMimeType,
                                isSelected = !textDisabled && group.isTrackSelected(i),
                                isSupported = group.isTrackSupported(i)
                            )
                        )
                    }
                }
            }
        }

        _snapshot.value = _snapshot.value.copy(
            audioTracks = audioList,
            subtitleTracks = subList,
            subtitlesDisabled = textDisabled || subList.none { it.isSelected }
        )
    }

    @OptIn(UnstableApi::class)
    private fun isVideoDecoderError(error: PlaybackException): Boolean {
        if (error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
            error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED ||
            error.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES ||
            error.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED
        ) {
            return true
        }
        val cause = error.cause
        return cause is MediaCodecRenderer.DecoderInitializationException ||
            (error is ExoPlaybackException && error.type == ExoPlaybackException.TYPE_RENDERER)
    }

    @OptIn(UnstableApi::class)
    private fun buildFriendlyError(error: PlaybackException, player: Player?): PlaybackErrorInfo {
        val hasAudio = player?.currentTracks?.groups?.any { it.type == C.TRACK_TYPE_AUDIO } == true
        val videoTrack = player?.currentTracks?.groups
            ?.firstOrNull { it.type == C.TRACK_TYPE_VIDEO }
            ?.let { group -> if (group.length > 0) group.getTrackFormat(0) else null }

        val codecDesc = when (videoTrack?.sampleMimeType?.lowercase()) {
            "video/av01" -> "AV1"
            "video/hevc" -> "HEVC (H.265)"
            "video/avc" -> "H.264"
            "video/x-vnd.on2.vp9" -> "VP9"
            "video/x-vnd.on2.vp8" -> "VP8"
            "video/mp4v-es" -> "MPEG-4"
            else -> videoTrack?.sampleMimeType?.substringAfter('/')?.uppercase(Locale.US)
        }
        val resDesc = if (videoTrack != null && videoTrack.width > 0 && videoTrack.height > 0) {
            "${videoTrack.width}×${videoTrack.height}"
        } else {
            null
        }

        return when {
            isVideoDecoderError(error) -> {
                val spec = listOfNotNull(codecDesc, resDesc).joinToString(" • ")
                val detail = if (spec.isNotBlank()) {
                    "This device's decoder cannot render $spec video frames. You can retry with the software decoder or play the audio stream."
                } else {
                    "This video stream exceeds the device's hardware decoder capabilities."
                }
                PlaybackErrorInfo(
                    title = "Video Decoder Limit Reached",
                    detail = detail,
                    canRetrySoftware = !autoRetriedSoftwareForCurrentItem,
                    canPlayAudioOnly = hasAudio
                )
            }

            error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> {
                PlaybackErrorInfo(
                    title = "Network Stream Unavailable",
                    detail = "Could not connect to the stream URL. Check your internet connection or verify the link is active."
                )
            }

            else -> {
                PlaybackErrorInfo(
                    title = "Unable to Play Media",
                    detail = error.localizedMessage?.take(140)
                        ?: "Unsupported container or corrupted media file.",
                    canPlayAudioOnly = hasAudio
                )
            }
        }
    }

    companion object {
        const val EXTRA_MEDIA_TYPE = "extra_media_type"
    }
}

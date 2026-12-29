package com.example.ui.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.media3.common.Player
import com.example.data.MediaStoreRepository
import com.example.data.PreferencesRepository
import com.example.domain.model.AudioItem
import com.example.domain.model.MediaType
import com.example.domain.model.SubtitleAttachment
import com.example.domain.model.VideoItem
import com.example.domain.model.VideoResizeMode
import com.example.player.PlaybackControllerManager
import com.example.player.PlayerUiSnapshot
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class PlayerViewModel(
    private val controllerManager: PlaybackControllerManager,
    private val mediaStoreRepository: MediaStoreRepository,
    private val preferencesRepository: PreferencesRepository
) : ViewModel() {

    val playerFlow: StateFlow<Player?> = controllerManager.playerFlow
    val snapshot: StateFlow<PlayerUiSnapshot> = controllerManager.snapshot

    private val _resizeMode = MutableStateFlow(VideoResizeMode.FIT)
    val resizeMode: StateFlow<VideoResizeMode> = _resizeMode.asStateFlow()

    private val _isLocked = MutableStateFlow(false)
    val isLocked: StateFlow<Boolean> = _isLocked.asStateFlow()

    private val _isLandscapeForced = MutableStateFlow(false)
    val isLandscapeForced: StateFlow<Boolean> = _isLandscapeForced.asStateFlow()

    init {
        controllerManager.connect()
        viewModelScope.launch {
            while (isActive) {
                delay(4_000L)
                persistCurrentPositionIfVideo()
            }
        }
    }

    fun playVideoFolder(
        videos: List<VideoItem>,
        startIndex: Int,
        resumePositionMs: Long = 0L
    ) {
        _isLocked.value = false
        controllerManager.playVideoQueue(videos, startIndex, resumePositionMs)
    }

    fun playAudioList(
        tracks: List<AudioItem>,
        startIndex: Int
    ) {
        controllerManager.playAudioQueue(tracks, startIndex)
    }

    fun playUri(
        uri: Uri,
        title: String,
        subtitle: String,
        mediaType: MediaType,
        mimeType: String? = null,
        subtitleUrl: String? = null,
        startPositionMs: Long = 0L
    ) {
        _isLocked.value = false
        val subAttachment = subtitleUrl?.takeIf { it.isNotBlank() }?.let { raw ->
            SubtitleAttachment(
                uri = Uri.parse(raw),
                label = raw.substringAfterLast('/').ifBlank { "External Subtitle" },
                mimeType = mediaStoreRepository.detectSubtitleMimeType(raw)
            )
        }
        controllerManager.playSingleMedia(
            uri = uri,
            title = title,
            subtitle = subtitle,
            mediaType = mediaType,
            mimeType = mimeType,
            subtitleAttachment = subAttachment,
            startPositionMs = startPositionMs
        )
    }

    fun attachExternalSubtitleUri(uri: Uri) {
        val fileName = mediaStoreRepository.getFileName(uri)
        val mime = mediaStoreRepository.detectSubtitleMimeType(fileName)
        controllerManager.attachExternalSubtitle(
            SubtitleAttachment(
                uri = uri,
                label = fileName,
                mimeType = mime
            )
        )
    }

    fun togglePlayPause() = controllerManager.togglePlayPause()
    fun play() = controllerManager.play()
    fun pause() = controllerManager.pause()
    fun seekTo(positionMs: Long) = controllerManager.seekTo(positionMs)
    fun seekBy(deltaMs: Long) = controllerManager.seekBy(deltaMs)
    fun skipNext() = controllerManager.skipNext()
    fun skipPrevious() = controllerManager.skipPrevious()
    fun jumpToQueueIndex(index: Int) = controllerManager.jumpToQueueIndex(index)
    fun removeFromQueue(index: Int) = controllerManager.removeFromQueue(index)
    fun toggleShuffle() = controllerManager.toggleShuffle()
    fun cycleRepeatMode() = controllerManager.cycleRepeatMode()
    fun setPlaybackSpeed(speed: Float) = controllerManager.setPlaybackSpeed(speed)
    fun setAudioOnlyMode(enabled: Boolean) = controllerManager.setAudioOnlyMode(enabled)
    fun selectAudioTrack(groupIndex: Int, trackIndex: Int) =
        controllerManager.selectAudioTrack(groupIndex, trackIndex)
    fun selectSubtitleTrack(groupIndex: Int, trackIndex: Int) =
        controllerManager.selectSubtitleTrack(groupIndex, trackIndex)
    fun disableSubtitles() = controllerManager.disableSubtitles()
    fun retryWithSoftwareDecoder() = controllerManager.retryWithSoftwareDecoder()
    fun playAudioTrackFallbackFromVideoError() = controllerManager.playAudioTrackFallbackFromVideoError()
    fun clearError() = controllerManager.clearError()

    fun cycleResizeMode() {
        val modes = VideoResizeMode.entries
        val next = modes[(_resizeMode.value.ordinal + 1) % modes.size]
        _resizeMode.value = next
    }

    fun setResizeMode(mode: VideoResizeMode) {
        _resizeMode.value = mode
    }

    fun toggleLock() {
        _isLocked.value = !_isLocked.value
    }

    fun toggleOrientationLock() {
        _isLandscapeForced.value = !_isLandscapeForced.value
    }

    fun saveCurrentPositionNow() {
        viewModelScope.launch {
            persistCurrentPositionIfVideo()
        }
    }

    private suspend fun persistCurrentPositionIfVideo() {
        val state = snapshot.value
        val uri = state.currentUri ?: return
        if (state.currentMediaType == MediaType.VIDEO && state.durationMs > 10_000L) {
            preferencesRepository.saveResumePosition(
                uriString = uri.toString(),
                positionMs = state.currentPositionMs,
                durationMs = state.durationMs
            )
        }
    }

    override fun onCleared() {
        saveCurrentPositionNow()
        super.onCleared()
    }

    class Factory(
        private val controllerManager: PlaybackControllerManager,
        private val mediaStoreRepository: MediaStoreRepository,
        private val preferencesRepository: PreferencesRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return PlayerViewModel(
                controllerManager = controllerManager,
                mediaStoreRepository = mediaStoreRepository,
                preferencesRepository = preferencesRepository
            ) as T
        }
    }
}

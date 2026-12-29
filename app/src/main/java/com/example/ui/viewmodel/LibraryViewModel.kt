package com.example.ui.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.MediaStoreRepository
import com.example.data.PreferencesRepository
import com.example.data.ResolvedMediaMetadata
import com.example.domain.model.AudioItem
import com.example.domain.model.NetworkStreamEntry
import com.example.domain.model.SortOption
import com.example.domain.model.SortOrder
import com.example.domain.model.VideoFolder
import com.example.domain.model.VideoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class LibraryUiState(
    val isLoading: Boolean = false,
    val hasMediaPermission: Boolean = false,
    val searchQuery: String = "",
    val sortOption: SortOption = SortOption.DATE,
    val sortOrder: SortOrder = SortOrder.DESCENDING,
    val folders: List<VideoFolder> = emptyList(),
    val allVideos: List<VideoItem> = emptyList(),
    val audioItems: List<AudioItem> = emptyList(),
    val recentStreams: List<NetworkStreamEntry> = emptyList(),
    val resumePositions: Map<String, Long> = emptyMap()
)

class LibraryViewModel(
    private val mediaStoreRepository: MediaStoreRepository,
    private val preferencesRepository: PreferencesRepository
) : ViewModel() {

    private val _hasPermission = MutableStateFlow(false)
    private val _isLoading = MutableStateFlow(false)
    private val _searchQuery = MutableStateFlow("")
    private val _rawFolders = MutableStateFlow<List<VideoFolder>>(emptyList())
    private val _rawAudio = MutableStateFlow<List<AudioItem>>(emptyList())

    val uiState: StateFlow<LibraryUiState> = combine(
        _hasPermission,
        _isLoading,
        _searchQuery,
        preferencesRepository.sortOption,
        preferencesRepository.sortOrder,
        _rawFolders,
        _rawAudio,
        preferencesRepository.recentStreams,
        preferencesRepository.resumePositions
    ) { values ->
        val hasPerm = values[0] as Boolean
        val loading = values[1] as Boolean
        val query = values[2] as String
        val sortOpt = values[3] as SortOption
        val sortOrd = values[4] as SortOrder
        @Suppress("UNCHECKED_CAST")
        val rawFolders = values[5] as List<VideoFolder>
        @Suppress("UNCHECKED_CAST")
        val rawAudio = values[6] as List<AudioItem>
        @Suppress("UNCHECKED_CAST")
        val streams = values[7] as List<NetworkStreamEntry>
        @Suppress("UNCHECKED_CAST")
        val resumes = values[8] as Map<String, Long>

        val filteredFolders = filterAndSortFolders(rawFolders, query, sortOpt, sortOrd)
        val filteredVideos = sortVideos(
            filteredFolders.flatMap { it.videos },
            sortOpt,
            sortOrd
        )
        val filteredAudio = filterAndSortAudio(rawAudio, query, sortOpt, sortOrd)

        LibraryUiState(
            isLoading = loading,
            hasMediaPermission = hasPerm,
            searchQuery = query,
            sortOption = sortOpt,
            sortOrder = sortOrd,
            folders = filteredFolders,
            allVideos = filteredVideos,
            audioItems = filteredAudio,
            recentStreams = streams,
            resumePositions = resumes
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = LibraryUiState()
        )

    init {
        viewModelScope.launch {
            mediaStoreRepository.observeMediaStoreChanges().collect {
                if (_hasPermission.value) {
                    refreshLibrary()
                }
            }
        }
    }

    fun onPermissionUpdated(granted: Boolean) {
        val changed = _hasPermission.value != granted
        _hasPermission.value = granted
        if (granted && (changed || _rawFolders.value.isEmpty())) {
            refreshLibrary()
        }
    }

    fun refreshLibrary() {
        viewModelScope.launch {
            if (_rawFolders.value.isEmpty() && _rawAudio.value.isEmpty()) {
                _isLoading.value = true
            }
            coroutineScope {
                val foldersDeferred = async { mediaStoreRepository.loadVideoFolders() }
                val audioDeferred = async { mediaStoreRepository.loadAudioLibrary() }
                _rawFolders.value = foldersDeferred.await()
                _rawAudio.value = audioDeferred.await()
            }
            _isLoading.value = false
        }
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun updateSort(option: SortOption, order: SortOrder) {
        viewModelScope.launch {
            preferencesRepository.setSort(option, order)
        }
    }

    fun addRecentStream(entry: NetworkStreamEntry) {
        viewModelScope.launch {
            preferencesRepository.addRecentStream(entry)
        }
    }

    fun removeRecentStream(url: String) {
        viewModelScope.launch {
            preferencesRepository.removeRecentStream(url)
        }
    }

    fun resolveUri(
        uri: Uri,
        explicitMimeType: String? = null,
        onResult: (ResolvedMediaMetadata) -> Unit
    ) {
        viewModelScope.launch {
            val resolved = mediaStoreRepository.resolveUriInfo(uri, explicitMimeType)
            onResult(resolved)
        }
    }

    fun getVideosForFolder(folderId: String): List<VideoItem> {
        val state = uiState.value
        val folder = _rawFolders.value.firstOrNull { it.id == folderId } ?: return emptyList()
        return sortVideos(
            folder.videos.filter {
                state.searchQuery.isBlank() ||
                    it.title.contains(state.searchQuery, ignoreCase = true) ||
                    it.displayName.contains(state.searchQuery, ignoreCase = true)
            },
            state.sortOption,
            state.sortOrder
        )
    }

    private fun filterAndSortFolders(
        folders: List<VideoFolder>,
        query: String,
        option: SortOption,
        order: SortOrder
    ): List<VideoFolder> {
        val q = query.trim()
        val mapped = folders.mapNotNull { folder ->
            val matchingVideos = if (q.isBlank()) {
                folder.videos
            } else if (folder.name.contains(q, ignoreCase = true)) {
                folder.videos
            } else {
                folder.videos.filter {
                    it.title.contains(q, ignoreCase = true) ||
                        it.displayName.contains(q, ignoreCase = true)
                }
            }
            if (matchingVideos.isEmpty()) {
                null
            } else {
                folder.copy(videos = sortVideos(matchingVideos, option, order))
            }
        }
        val sorted = when (option) {
            SortOption.NAME -> mapped.sortedBy { it.name.lowercase() }
            SortOption.DATE -> mapped.sortedBy { f -> f.videos.maxOfOrNull { it.dateAddedSec } ?: 0L }
            SortOption.SIZE -> mapped.sortedBy { it.totalSizeBytes }
            SortOption.DURATION -> mapped.sortedBy { it.totalDurationMs }
        }
        return if (order == SortOrder.ASCENDING) sorted else sorted.reversed()
    }

    private fun sortVideos(
        videos: List<VideoItem>,
        option: SortOption,
        order: SortOrder
    ): List<VideoItem> {
        val sorted = when (option) {
            SortOption.NAME -> videos.sortedBy { it.title.lowercase() }
            SortOption.DATE -> videos.sortedBy { it.dateAddedSec }
            SortOption.SIZE -> videos.sortedBy { it.sizeBytes }
            SortOption.DURATION -> videos.sortedBy { it.durationMs }
        }
        return if (order == SortOrder.ASCENDING) sorted else sorted.reversed()
    }

    private fun filterAndSortAudio(
        items: List<AudioItem>,
        query: String,
        option: SortOption,
        order: SortOrder
    ): List<AudioItem> {
        val q = query.trim()
        val filtered = if (q.isBlank()) {
            items
        } else {
            items.filter {
                it.title.contains(q, ignoreCase = true) ||
                    it.artist.contains(q, ignoreCase = true) ||
                    it.album.contains(q, ignoreCase = true)
            }
        }
        val sorted = when (option) {
            SortOption.NAME -> filtered.sortedBy { it.title.lowercase() }
            SortOption.DATE -> filtered.sortedBy { it.dateAddedSec }
            SortOption.SIZE -> filtered.sortedBy { it.sizeBytes }
            SortOption.DURATION -> filtered.sortedBy { it.durationMs }
        }
        return if (order == SortOrder.ASCENDING) sorted else sorted.reversed()
    }

    class Factory(
        private val mediaStoreRepository: MediaStoreRepository,
        private val preferencesRepository: PreferencesRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return LibraryViewModel(mediaStoreRepository, preferencesRepository) as T
        }
    }
}

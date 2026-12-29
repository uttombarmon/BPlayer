package com.example.domain.model

import android.net.Uri
import java.util.Locale

enum class MediaType {
    VIDEO,
    AUDIO,
    STREAM
}

enum class SortOption(val label: String) {
    NAME("Name"),
    DATE("Date"),
    SIZE("Size"),
    DURATION("Duration")
}

enum class SortOrder {
    ASCENDING,
    DESCENDING
}

enum class VideoResizeMode(val label: String) {
    FIT("Fit"),
    ZOOM("Crop"),
    FILL("Stretch")
}

enum class RepeatModeOption(val label: String) {
    OFF("Off"),
    ONE("Repeat One"),
    ALL("Repeat All")
}

data class VideoItem(
    val id: Long,
    val uri: Uri,
    val title: String,
    val displayName: String,
    val folderId: String,
    val folderName: String,
    val folderPath: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val dateAddedSec: Long,
    val mimeType: String,
    val width: Int,
    val height: Int
) {
    val resolutionLabel: String
        get() = when {
            height >= 2160 || width >= 3840 -> "4K"
            height >= 1440 || width >= 2560 -> "2K"
            height >= 1080 || width >= 1920 -> "1080p"
            height >= 720 || width >= 1280 -> "720p"
            height > 0 -> "${height}p"
            else -> extensionLabel
        }

    val extensionLabel: String
        get() = displayName.substringAfterLast('.', "").uppercase(Locale.US).ifBlank { "VIDEO" }
}

data class VideoFolder(
    val id: String,
    val name: String,
    val path: String,
    val videos: List<VideoItem>
) {
    val videoCount: Int get() = videos.size
    val totalDurationMs: Long get() = videos.sumOf { it.durationMs }
    val totalSizeBytes: Long get() = videos.sumOf { it.sizeBytes }
    val thumbnailUri: Uri? get() = videos.firstOrNull()?.uri
}

data class AudioItem(
    val id: Long,
    val uri: Uri,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long,
    val albumArtUri: Uri?,
    val durationMs: Long,
    val sizeBytes: Long,
    val dateAddedSec: Long,
    val mimeType: String,
    val displayName: String
) {
    val formatLabel: String
        get() = displayName.substringAfterLast('.', "").uppercase(Locale.US).ifBlank {
            when {
                mimeType.contains("flac", ignoreCase = true) -> "FLAC"
                mimeType.contains("aac", ignoreCase = true) || mimeType.contains("mp4", ignoreCase = true) -> "AAC"
                mimeType.contains("ogg", ignoreCase = true) -> "OGG"
                mimeType.contains("wav", ignoreCase = true) -> "WAV"
                else -> "MP3"
            }
        }
}

data class NetworkStreamEntry(
    val url: String,
    val title: String,
    val subtitleUrl: String? = null,
    val addedAtMs: Long = System.currentTimeMillis()
) {
    val protocolLabel: String
        get() = when {
            url.contains(".m3u8", ignoreCase = true) -> "HLS"
            url.contains(".mpd", ignoreCase = true) -> "DASH"
            url.startsWith("rtsp://", ignoreCase = true) -> "RTSP"
            url.startsWith("https://", ignoreCase = true) -> "HTTPS"
            else -> "HTTP"
        }
}

data class TrackInfo(
    val groupIndex: Int,
    val trackIndex: Int,
    val label: String,
    val language: String?,
    val mimeType: String?,
    val isSelected: Boolean,
    val isSupported: Boolean
)

data class SubtitleAttachment(
    val uri: Uri,
    val label: String,
    val mimeType: String
)

fun formatDuration(durationMs: Long): String {
    if (durationMs <= 0L) return "00:00"
    val totalSeconds = durationMs / 1000L
    val seconds = totalSeconds % 60L
    val minutes = (totalSeconds / 60L) % 60L
    val hours = totalSeconds / 3600L
    return if (hours > 0) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}

fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    return when {
        bytes >= gb -> String.format(Locale.US, "%.2f GB", bytes / gb)
        bytes >= mb -> String.format(Locale.US, "%.1f MB", bytes / mb)
        bytes >= kb -> String.format(Locale.US, "%.0f KB", bytes / kb)
        else -> "$bytes B"
    }
}

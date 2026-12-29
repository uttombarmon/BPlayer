package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.NetworkStreamEntry
import com.example.domain.model.SortOption
import com.example.domain.model.SortOrder
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.bplayerDataStore: DataStore<Preferences> by preferencesDataStore(name = "bplayer_prefs")

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val SORT_OPTION = stringPreferencesKey("sort_option")
        val SORT_ORDER = stringPreferencesKey("sort_order")
        val RECENT_STREAMS = stringPreferencesKey("recent_streams")
        val RESUME_POSITIONS = stringPreferencesKey("resume_positions")
    }

    val sortOption: Flow<SortOption> = context.bplayerDataStore.data.map { prefs ->
        val raw = prefs[Keys.SORT_OPTION] ?: SortOption.DATE.name
        runCatching { SortOption.valueOf(raw) }.getOrDefault(SortOption.DATE)
    }

    val sortOrder: Flow<SortOrder> = context.bplayerDataStore.data.map { prefs ->
        val raw = prefs[Keys.SORT_ORDER] ?: SortOrder.DESCENDING.name
        runCatching { SortOrder.valueOf(raw) }.getOrDefault(SortOrder.DESCENDING)
    }

    val recentStreams: Flow<List<NetworkStreamEntry>> = context.bplayerDataStore.data.map { prefs ->
        val raw = prefs[Keys.RECENT_STREAMS].orEmpty()
        decodeStreams(raw)
    }

    val resumePositions: Flow<Map<String, Long>> = context.bplayerDataStore.data.map { prefs ->
        val raw = prefs[Keys.RESUME_POSITIONS].orEmpty()
        decodePositions(raw)
    }

    suspend fun setSort(option: SortOption, order: SortOrder) {
        context.bplayerDataStore.edit { prefs ->
            prefs[Keys.SORT_OPTION] = option.name
            prefs[Keys.SORT_ORDER] = order.name
        }
    }

    suspend fun addRecentStream(entry: NetworkStreamEntry) {
        context.bplayerDataStore.edit { prefs ->
            val current = decodeStreams(prefs[Keys.RECENT_STREAMS].orEmpty())
                .filterNot { it.url == entry.url }
            val updated = (listOf(entry) + current).take(15)
            prefs[Keys.RECENT_STREAMS] = encodeStreams(updated)
        }
    }

    suspend fun removeRecentStream(url: String) {
        context.bplayerDataStore.edit { prefs ->
            val updated = decodeStreams(prefs[Keys.RECENT_STREAMS].orEmpty())
                .filterNot { it.url == url }
            prefs[Keys.RECENT_STREAMS] = encodeStreams(updated)
        }
    }

    suspend fun saveResumePosition(uriString: String, positionMs: Long, durationMs: Long) {
        if (durationMs <= 0L) return
        context.bplayerDataStore.edit { prefs ->
            val map = decodePositions(prefs[Keys.RESUME_POSITIONS].orEmpty()).toMutableMap()
            // Clear resume if watched past 95% or under 3 seconds
            if (positionMs < 3_000L || positionMs > (durationMs * 0.95).toLong()) {
                map.remove(uriString)
            } else {
                map[uriString] = positionMs
                if (map.size > 80) {
                    val firstKey = map.keys.firstOrNull()
                    if (firstKey != null) map.remove(firstKey)
                }
            }
            prefs[Keys.RESUME_POSITIONS] = encodePositions(map)
        }
    }

    private fun encodeStreams(list: List<NetworkStreamEntry>): String {
        return list.joinToString("\n") { item ->
            val safeUrl = item.url.replace("\t", " ").replace("\n", "")
            val safeTitle = item.title.replace("\t", " ").replace("\n", "")
            val safeSub = (item.subtitleUrl ?: "").replace("\t", " ").replace("\n", "")
            "$safeUrl\t$safeTitle\t$safeSub\t${item.addedAtMs}"
        }
    }

    private fun decodeStreams(raw: String): List<NetworkStreamEntry> {
        if (raw.isBlank()) return emptyList()
        return raw.lineSequence()
            .filter { it.isNotBlank() }
            .mapNotNull { line ->
                val parts = line.split("\t")
                if (parts.isEmpty() || parts[0].isBlank()) return@mapNotNull null
                NetworkStreamEntry(
                    url = parts[0],
                    title = parts.getOrNull(1)?.takeIf { it.isNotBlank() } ?: parts[0],
                    subtitleUrl = parts.getOrNull(2)?.takeIf { it.isNotBlank() },
                    addedAtMs = parts.getOrNull(3)?.toLongOrNull() ?: 0L
                )
            }
            .toList()
    }

    private fun encodePositions(map: Map<String, Long>): String {
        return map.entries.joinToString("\n") { "${it.key}\t${it.value}" }
    }

    private fun decodePositions(raw: String): Map<String, Long> {
        if (raw.isBlank()) return emptyMap()
        val result = LinkedHashMap<String, Long>()
        raw.lineSequence()
            .filter { it.isNotBlank() }
            .forEach { line ->
                val idx = line.lastIndexOf('\t')
                if (idx > 0) {
                    val key = line.substring(0, idx)
                    val pos = line.substring(idx + 1).toLongOrNull()
                    if (pos != null) result[key] = pos
                }
            }
        return result
    }
}

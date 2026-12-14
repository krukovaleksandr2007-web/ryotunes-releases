/*
 * Copyright (C) 2026 Kingkor Roy Tirtho and Spotube Contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package org.spotube.spotube.modules.lyrics

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import org.spotube.plugin_interfaces.plugin_apis.lyrics.LyricsLine
import org.spotube.plugin_interfaces.plugin_apis.metadata.artist.MetadataArtist
import org.spotube.plugin_interfaces.plugin_apis.metadata.track.MetadataTrack
import org.spotube.spotube.core.audioplayer.crossfade.NowPlayingDisplay
import org.spotube.spotube.core.audioplayer.isUsableArtistCredit
import org.spotube.spotube.modules.saved_tracks.favoriteKey
import org.spotube.spotube.core.audioplayer.AudioPlayerInterface
import org.spotube.spotube.core.audioplayer.QueueEntry
import org.spotube.spotube.modules.plugin.PluginManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import org.spotube.spotube.modules.settings.SettingsRepository
import org.spotube.spotube.core.ui.component.musicFailure
import org.spotube.spotube.core.i18n.getString
import kotlinx.serialization.Serializable
import kotlin.time.Duration.Companion.milliseconds

@Serializable
enum class LyricType {
    STATIC,
    SYNCED
}

data class LyricsUiState(
    val mode: LyricType = LyricType.SYNCED,
    val syncedLyrics: List<LyricsLine>? = null,
    val plainLyrics: String? = null,
    val isLoading: Boolean = false,
    val error: String? = null,
    val currentIndex: Int = -1,
    val trackTitle: String = "",
    val trackArtists: String = "",
    val coverUrl: String = "",
    val trackKey: String? = null,
    val importedLyrics: String? = null,
    val timing: LyricsTiming = LyricsTiming())

class LyricsViewModel(
    private val pluginManager: PluginManager,
    private val audioPlayer: AudioPlayerInterface,
    private val nowPlaying: NowPlayingDisplay,
    private val settings: SettingsRepository) : ViewModel() {

    private val _uiState = MutableStateFlow(LyricsUiState())

    private val currentTrackId = MutableStateFlow<String?>(null)
    private var lyricsJob: Job? = null
    private val timingFlow = combine(currentTrackId, settings.userSettings) { key, preferences ->
        preferences.lyricsTimingByTrack[key] ?: LyricsTiming()
    }.distinctUntilChanged()

    // Only re-emits when the active line changes, not on every position tick.
    private val currentIndexFlow = combine(
        _uiState.map { it.syncedLyrics }.distinctUntilChanged(),
        nowPlaying.position,
        timingFlow,
    ) { lyrics, position, timing -> activeLineIndex(lyrics, timing.textPosition(position.inWholeMilliseconds)) }
        .distinctUntilChanged()

    val uiState: StateFlow<LyricsUiState> =
        combine(_uiState, currentIndexFlow, timingFlow, settings.localLyrics) { state, index, timing, imported ->
        val text = imported[state.trackKey]?.takeIf { state.syncedLyrics.isNullOrEmpty() && state.plainLyrics.isNullOrBlank() }
        state.copy(currentIndex = index, timing = timing, importedLyrics = text,
            plainLyrics = text ?: state.plainLyrics, error = if (text == null) state.error else null)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LyricsUiState())

    fun adjustTiming(speedDelta: Int = 0, offsetDelta: Int = 0, reset: Boolean = false) {
        val key = currentTrackId.value ?: return
        viewModelScope.launch {
            settings.editSettings { prefs ->
                val all = prefs.lyricsTimingByTrack
                val adjusted = if (reset) LyricsTiming() else
                    (all[key] ?: LyricsTiming()).adjusted(speedDelta, offsetDelta)
                val updated = if (adjusted == LyricsTiming()) all - key else
                    ((all - key) + (key to adjusted)).entries.toList().takeLast(300).associate { it.key to it.value }
                prefs.copy(lyricsTimingByTrack = updated)
            }
        }
    }

    internal fun importPlainLyrics(key: String, content: String, onSaved: (Boolean) -> Unit) {
        val text = normalizeImportedLyrics(content)
        if (key != currentTrackId.value || text == null) {
            onSaved(false)
            return
        }
        viewModelScope.launch {
            try {
                settings.saveLocalLyrics(key, text)
                onSaved(true)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                onSaved(false)
            }
        }
    }

    /** Updates only an existing locally entered text for the track captured by the editor. */
    internal fun editPlainLyrics(key: String, content: String, onSaved: (Boolean) -> Unit) {
        viewModelScope.launch {
            try {
                onSaved(settings.updateLocalLyrics(key, content))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                onSaved(false)
            }
        }
    }

    fun setMode(mode: LyricType) {
        _uiState.update { it.copy(mode = mode) }
    }

    init {
        viewModelScope.launch {
            combine(nowPlaying.entry.map { it?.favoriteKey() to it?.lyricsMetadata() }.distinctUntilChanged(),
                pluginManager.selectedLyricsPlugin) { song, plugin -> song to plugin }
                .collect { (song, plugin) ->
                    val (key, track) = song
                    lyricsJob?.cancel()
                    currentTrackId.value = key
                    _uiState.update { old ->
                        old.copy(syncedLyrics = null, plainLyrics = null, error = null,
                            trackKey = key,
                            isLoading = track != null && plugin != null,
                            trackTitle = track?.title.orEmpty(),
                            trackArtists = track?.artists.orEmpty().joinToString(", ") { it.name },
                            coverUrl = (track?.album?.thumbnails ?: track?.thumbnails)
                                ?.firstOrNull()?.url.orEmpty())
                    }
                    if (track != null && plugin != null) {
                        lyricsJob = viewModelScope.launch {
                            try {
                                val lyrics = plugin.use { lyricsAPI.getLyrics(track) }
                                val synced = lyrics?.syncedLyrics.orEmpty().sortedBy { it.time }
                                    .takeIf { lines -> lines.any { it.text.isNotBlank() } }
                                if (currentTrackId.value == track.id) _uiState.update {
                                    it.copy(syncedLyrics = synced, plainLyrics = lyrics?.plainLyrics,
                                        isLoading = false)
                                }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (e: Exception) {
                                val message = getString(musicFailure(e).text)
                                if (currentTrackId.value == track.id) _uiState.update {
                                    it.copy(isLoading = false, error = message)
                                }
                            }
                        }
                    }
                }
        }
    }

    fun seekToLine(line: LyricsLine) {
        viewModelScope.launch {
            audioPlayer.seekTo(uiState.value.timing.audioPosition(line.time).milliseconds)
        }
    }

    private fun activeLineIndex(lyrics: List<LyricsLine>?, positionMillis: Long): Int {
        if (lyrics.isNullOrEmpty()) return -1
        val index = lyrics.indexOfLast { it.time <= positionMillis }
        return index
    }
}


/** Resolve lyrics by title/credits/duration for saved audio, without handing file paths to plugins. */
internal fun QueueEntry.lyricsMetadata(): MetadataTrack? = when (this) {
    is QueueEntry.StreamingTrack -> track
    is QueueEntry.LocalTrack -> {
        val knownArtists = artists.filter(::isUsableArtistCredit)
            .filterNot { it.equals("<unknown>", ignoreCase = true) }
        val key = favoriteKey()
        if (key == null || name.isBlank() || knownArtists.isEmpty()) null
        else MetadataTrack(key, name, duration, null, null,
            knownArtists.map { MetadataArtist.Basic("", it, emptyList(), null) },
            null, null, null, null, null, null)
    }
}

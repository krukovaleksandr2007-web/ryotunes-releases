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

package org.spotube.spotube.core.audioplayer

import co.touchlab.kermit.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.spotube.plugin_interfaces.plugin_apis.metadata.track.MetadataTrack
import org.spotube.spotube.core.audioplayer.analysis.entriesByMediaUrl
import org.spotube.spotube.core.audioplayer.crossfade.naturalNextIndex
import org.spotube.spotube.core.server.CacheManager
import org.spotube.spotube.core.server.StreamingUrlRepository
import org.spotube.spotube.modules.settings.UserSettingsSource
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * Prepares the one track that plays after the current one (Koin, created at start).
 *
 * Once the current track is actually playing, the next streamed track's source is matched and its
 * stream URL resolved in the background ([StreamingUrlRepository.preResolveStreamInfo]), which is
 * where a track change used to wait. Only that one track is touched and no audio bytes are
 * downloaded (this player has no cache to buffer into, and the proxy's music cache only commits
 * whole files; `TrackAnalysisService` still fetches the next track when its settings ask for it).
 * Nothing here marks a track as played or changes the queue.
 *
 * The work is dropped the moment its target stops being the next track: a skip, a queue edit,
 * shuffle or repeat changing the order, a pause or a rebuffer. If it fails, nothing is shown and
 * the track simply resolves when the player asks for it, as before.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class NextTrackPreloader(
    private val audioPlayer: AudioPlayerInterface,
    private val queue: AudioPlayerQueue,
    private val streamingUrlRepository: StreamingUrlRepository,
    private val cacheManager: CacheManager,
    private val settings: UserSettingsSource,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)) {
    private val log = Logger.withTag("NextTrackPreloader")

    init {
        scope.launch {
            combine(
                audioPlayer.currentMediaItemFlow,
                audioPlayer.playlistFlow,
                audioPlayer.loopStateFlow,
                audioPlayer.playerStateFlow,
                queue.queueFlow) { current, playlist, loop, state, entries ->
                // Only while the current track plays: skipping, pausing or rebuffering cancels the work.
                if (state != PlayerState.PLAYING) return@combine null
                val index = naturalNextIndex(playlist, current, loop) ?: return@combine null
                val next = playlist.getOrNull(index) ?: return@combine null
                // A downloaded track plays from its file: nothing to resolve over the network.
                if (!next.url.startsWith("http")) return@combine null
                val entry = entriesByMediaUrl(playlist, entries)[next.url] as? QueueEntry.StreamingTrack
                    ?: return@combine null
                entry.track
            }.distinctUntilChanged { old, new -> old?.id == new?.id }
                .collectLatest { track -> if (track != null) preload(track) }
        }
    }

    private suspend fun preload(track: MetadataTrack) {
        // Skipping through tracks must not start a lookup for each one.
        delay(START_DELAY)
        // Already stored completely: the proxy serves it without resolving anything.
        if (settings.userSettings.value.enableMusicCaching && cacheManager.findCachedEntry(track.id) != null) {
            log.d { "[Preload ${track.id}] already in the music cache" }
            return
        }
        val started = TimeSource.Monotonic.markNow()
        try {
            val info = withTimeoutOrNull(TIMEOUT) { streamingUrlRepository.preResolveStreamInfo(track) }
            log.i {
                "[Preload ${track.id}] " + if (info != null) "stream ready in ${started.elapsedNow().inWholeMilliseconds} ms"
                else "no stream after ${started.elapsedNow().inWholeMilliseconds} ms; it resolves when played"
            }
        } catch (e: CancellationException) {
            log.d { "[Preload ${track.id}] dropped: no longer the next track" }
            throw e
        } catch (e: Exception) {
            log.d { "[Preload ${track.id}] failed (${e::class.simpleName}); it resolves when played" }
        }
    }

    private companion object {
        val START_DELAY = 1500.milliseconds
        val TIMEOUT = 25.seconds
    }
}

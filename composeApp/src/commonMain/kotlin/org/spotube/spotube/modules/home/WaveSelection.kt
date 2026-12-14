package org.spotube.spotube.modules.home

import okio.ByteString.Companion.encodeUtf8
import org.spotube.plugin_interfaces.plugin_apis.audio.AudioSource
import org.spotube.plugin_interfaces.plugin_apis.metadata.artist.MetadataArtist
import org.spotube.plugin_interfaces.plugin_apis.metadata.track.MetadataTrack
import kotlin.random.Random
import org.spotube.spotube.core.audioplayer.isUsableArtistCredit

internal val waveSeeds = listOf("русские песни хиты", "русский поп", "русский хип-хоп", "indie hits", "electronic music hits")

internal fun waveTracks(
    sourceId: String, candidates: List<AudioSource>, lastFirst: String?, random: Random = Random.Default,
): List<Pair<MetadataTrack, AudioSource.Basic>> {
    val result = candidates.asSequence().filter { it.id.isNotBlank() && it.title.isNotBlank() }
        .distinctBy { it.id }.take(60).toList().shuffled(random).take(18).map { source ->
            val hint = when (source) {
                is AudioSource.Basic -> source
                is AudioSource.Streamed -> source.toBasic()
            }
            val key = "wave-" + ("$sourceId:${source.id}").encodeUtf8().sha256().hex().take(24)
            val artists = source.artist?.takeIf(::isUsableArtistCredit)?.let {
                listOf(MetadataArtist.Basic(id = "", name = it, thumbnails = emptyList(), externalUri = null))
            }.orEmpty()
            MetadataTrack(
                id = key, title = source.title, durationMs = 0, trackNumber = null, discNumber = null,
                artists = artists, album = null, thumbnails = source.thumbnails, explicit = null,
                popularity = null, isrcCode = null, externalUri = source.externalUri,
            ) to hint
        }
    return if (result.size > 1 && result.first().first.id == lastFirst) result.drop(1) + result.first() else result
}

package org.spotube.spotube.core.ui.component

import io.ktor.client.plugins.ResponseException
import org.spotube.spotube.core.audioplayer.TrackPlaybackFailure
import org.jetbrains.compose.resources.StringResource
import spotube.composeapp.generated.resources.*

internal enum class MusicFailure(val text: StringResource) {
    Network(Res.string.ryo_failure_offline),
    Timeout(Res.string.ryo_failure_timeout),
    SignIn(Res.string.ryo_failure_sign_in),
    Unavailable(Res.string.ryo_failure_catalog),
    NotFound(Res.string.ryo_failure_not_found),
    MissingFile(Res.string.ryo_failure_file_missing),
    Playback(Res.string.ryo_failure_playback),
}

internal fun musicFailure(error: Throwable, fallback: MusicFailure = MusicFailure.Unavailable): MusicFailure {
    when ((error as? TrackPlaybackFailure)?.statusCode) {
        401 -> return MusicFailure.SignIn
        404, 410 -> return MusicFailure.NotFound
        408, 504 -> return MusicFailure.Timeout
    }
    var current: Throwable? = error
    repeat(8) {
        val cause = current ?: return fallback
        if (cause is ResponseException) return when (cause.response.status.value) {
            401 -> MusicFailure.SignIn
            404, 410 -> MusicFailure.NotFound
            408, 504 -> MusicFailure.Timeout
            else -> fallback
        }
        val type = cause::class.simpleName.orEmpty()
        if (type.contains("Timeout", ignoreCase = true)) return MusicFailure.Timeout
        if (type in setOf("UnknownHostException", "ConnectException", "NoRouteToHostException",
                "UnresolvedAddressException", "NetworkUnreachableException")) return MusicFailure.Network
        if (type == "FileNotFoundException") return MusicFailure.MissingFile
        current = cause.cause
    }
    return fallback
}

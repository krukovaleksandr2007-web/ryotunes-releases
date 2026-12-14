package org.spotube.spotube.core.webview

import io.ktor.http.URLProtocol
import io.ktor.http.Url

/** Direct only the bundled Spotify catalog's account-home shortcut to the real sign-in form. */
internal fun spotifyLoginStart(url: String, trustedSpotifyCatalog: Boolean): String {
    if (!trustedSpotifyCatalog) return url
    val target = runCatching { Url(url) }.getOrNull() ?: return url
    return if (
        target.protocol == URLProtocol.HTTPS && target.host.equals("accounts.spotify.com", ignoreCase = true) &&
        target.port == URLProtocol.HTTPS.defaultPort && target.user == null && target.password == null &&
        (target.encodedPath.isEmpty() || target.encodedPath == "/") &&
        target.parameters.isEmpty() && target.fragment.isEmpty()
    ) "https://accounts.spotify.com/login" else url
}

package org.spotube.spotube.core.webview

import kotlin.test.Test
import kotlin.test.assertEquals

class SpotifyLoginStartTest {
    @Test
    fun bundledSpotifyOpensSignInInsteadOfTheAccountFrontPage() {
        assertEquals("https://accounts.spotify.com/login", spotifyLoginStart("https://accounts.spotify.com/", true))
        assertEquals("https://accounts.spotify.com/login", spotifyLoginStart("https://accounts.spotify.com", true))
    }

    @Test
    fun neverRewritesOtherPluginDomainsOrOAuthRedirects() {
        val root = "https://accounts.spotify.com/"
        assertEquals(root, spotifyLoginStart(root, false))
        for (url in listOf(
            "https://accounts.spotify.com/authorize?code_challenge=value",
            "https://accounts.spotify.com/?state=session",
            "http://accounts.spotify.com/",
            "https://accounts.spotify.com:444/",
            "https://accounts.spotify.com.invalid/",
            "https://test@accounts.spotify.com/",
            "https://www.spotify.com/why-not-available/",
        )) assertEquals(url, spotifyLoginStart(url, true))
    }
}

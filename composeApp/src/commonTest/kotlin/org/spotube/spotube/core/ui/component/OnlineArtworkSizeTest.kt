package org.spotube.spotube.core.ui.component

import kotlin.test.Test
import kotlin.test.assertEquals

class OnlineArtworkSizeTest {
    @Test
    fun requestsSharperArtworkFromKnownHosts() {
        assertEquals("https://lh3.googleusercontent.com/cover=w1024-h1024-l90-rj",
            expandedArtworkUrl("https://lh3.googleusercontent.com/cover=w120-h120-l90-rj", 1024))
        assertEquals("https://i.ytimg.com/vi/abcdefghijk/maxresdefault.jpg",
            expandedArtworkUrl("https://i.ytimg.com/vi/abcdefghijk/hqdefault.jpg", 1024))
    }

    @Test
    fun keepsAlreadyLargeAndDoesNotTouchSignedOrUnknownUrls() {
        listOf(
            "https://lh3.googleusercontent.com/cover=w1000-h1000-l90-rj",
            "https://lh3.googleusercontent.com/cover=w120-h120-l90-rj?sig=example",
            "https://lh3.googleusercontent.com.example.org/cover=w120-h120-l90-rj",
            "https://i.scdn.co/image/cover",
        ).forEach { assertEquals(it, expandedArtworkUrl(it, 768)) }
    }
}

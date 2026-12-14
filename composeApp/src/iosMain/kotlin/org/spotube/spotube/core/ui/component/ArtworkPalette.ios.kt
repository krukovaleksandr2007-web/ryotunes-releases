package org.spotube.spotube.core.ui.component

import coil3.Image
import coil3.PlatformContext
import coil3.request.ImageRequest

internal actual fun ImageRequest.Builder.readableArtwork(): ImageRequest.Builder = this
internal actual fun Image.artworkPixels(): IntArray? = null

internal actual fun readPlayerCover(context: PlatformContext, location: String): ByteArray? = null

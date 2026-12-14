package org.spotube.spotube.core.audioplayer.analysis

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import org.spotube.spotube.core.audioplayer.PlayerState

class TransitionPrefetchPolicyTest {
    @Test
    fun neverDownloadsAheadDuringStartupOrBuffering() {
        assertFalse(shouldWarmTransitionAudio(3.seconds, 12.seconds, PlayerState.PLAYING))
        assertFalse(shouldWarmTransitionAudio(60.seconds, 75.seconds, PlayerState.BUFFERING))
        assertFalse(shouldWarmTransitionAudio(60.seconds, 75.seconds, PlayerState.PAUSED))
    }

    @Test
    fun warmsTheNextTrackOncePlaybackIsStable() {
        assertFalse(shouldWarmTransitionAudio(9.seconds, 150.seconds, PlayerState.PLAYING))
        assertTrue(shouldWarmTransitionAudio(20.seconds, Duration.ZERO, PlayerState.PLAYING))
        assertTrue(shouldWarmTransitionAudio(10.seconds, 25.seconds, PlayerState.PLAYING))
    }
}

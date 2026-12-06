package com.hippo.ehviewer.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnimatedPlaybackControlTest {
    @Test
    fun normalReaderMode_restoresDefaultLoopWhenInactive() {
        val action = resolveAnimatedPlaybackAction(
            playbackControlled = false,
            playbackActive = false,
            playbackRunning = true,
            gifPreparation = GifPlaybackPreparation.NotNeeded,
        )
        assertEquals(AnimatedPlaybackAction.RESTORE_DEFAULT_LOOP, action)
    }

    @Test
    fun controlledMode_holdsStoppedWhileOffscreen() {
        val action = resolveAnimatedPlaybackAction(
            playbackControlled = true,
            playbackActive = false,
            playbackRunning = true,
            gifPreparation = GifPlaybackPreparation.NotNeeded,
        )
        assertEquals(AnimatedPlaybackAction.HOLD_STOPPED, action)
    }

    @Test
    fun controlledMode_holdsStoppedWhileGifMovieIsLoading() {
        val action = resolveAnimatedPlaybackAction(
            playbackControlled = true,
            playbackActive = true,
            playbackRunning = true,
            gifPreparation = GifPlaybackPreparation.Loading,
        )
        assertEquals(AnimatedPlaybackAction.HOLD_STOPPED, action)
    }

    @Test
    fun controlledMode_holdsStoppedWhenPausedOrBackgrounded() {
        val action = resolveAnimatedPlaybackAction(
            playbackControlled = true,
            playbackActive = true,
            playbackRunning = false,
            gifPreparation = GifPlaybackPreparation.Ready(speedGif = null),
        )
        assertEquals(AnimatedPlaybackAction.HOLD_STOPPED, action)
    }

    @Test
    fun controlledMode_startsOnceWhenActiveAndReady() {
        assertEquals(
            AnimatedPlaybackAction.START_CONTROLLED,
            resolveAnimatedPlaybackAction(
                playbackControlled = true,
                playbackActive = true,
                playbackRunning = true,
                gifPreparation = GifPlaybackPreparation.NotNeeded,
            ),
        )
        assertEquals(
            AnimatedPlaybackAction.START_CONTROLLED,
            resolveAnimatedPlaybackAction(
                playbackControlled = true,
                playbackActive = true,
                playbackRunning = true,
                gifPreparation = GifPlaybackPreparation.Ready(speedGif = null),
            ),
        )
    }

    @Test
    fun activePlaybackPages_startsNextPageImmediatelyOnDragAndAvoidsSettleFlicker() {
        // 静止时仅激活当前主视口页
        assertEquals(
            setOf(2),
            resolveActivePlaybackPages(
                currentIndex = 2,
                dominantIndex = 2,
                isScrolling = false,
                visibleItems = listOf(2 to 2000),
            ),
        )
        // 手指刚开始下滑露出下一页 10px：原页与下一页同时激活，实现“一拉即播”
        assertEquals(
            setOf(2, 3),
            resolveActivePlaybackPages(
                currentIndex = 2,
                dominantIndex = 2,
                isScrolling = true,
                visibleItems = listOf(2 to 1990, 3 to 10),
            ),
        )
        // 松手落定瞬间（currentIndex 尚未异步更新，dominantIndex 已切至 3）：直接返回 {3}，避免第 3 页闪断重播
        assertEquals(
            setOf(3),
            resolveActivePlaybackPages(
                currentIndex = 2,
                dominantIndex = 3,
                isScrolling = false,
                visibleItems = listOf(3 to 2000),
            ),
        )
    }

    @Test
    fun scrollSettleDecision_continuesWithoutRestartOnNormalPageChange() {
        val decision = resolveScrollSettleDecision(
            previousIndex = 2,
            settledIndex = 3,
            settledAfterDrag = true,
            alreadyStarted = true,
            alreadyCompleted = false,
        )
        assertTrue(decision.updateCurrentIndex)
        assertFalse(decision.restartPlayback)
    }

    @Test
    fun scrollSettleDecision_restartsIfShortClipFinishedDuringDrag() {
        val decision = resolveScrollSettleDecision(
            previousIndex = 2,
            settledIndex = 3,
            settledAfterDrag = true,
            alreadyStarted = true,
            alreadyCompleted = true,
        )
        assertTrue(decision.updateCurrentIndex)
        assertTrue(decision.restartPlayback)
    }

    @Test
    fun scrollSettleDecision_snapBackToSamePageRestartsWhenCompletedAndContinuesWhenRunning() {
        // 下拉一半反悔回弹回原页，且原页仍在播放：无缝续播不打断
        val stillRunning = resolveScrollSettleDecision(
            previousIndex = 2,
            settledIndex = 2,
            settledAfterDrag = true,
            alreadyStarted = true,
            alreadyCompleted = false,
        )
        assertFalse(stillRunning.updateCurrentIndex)
        assertFalse(stillRunning.restartPlayback)

        // 下拉一半反悔回弹回原页，原页已播完停在末帧：立即重播，避免卡死不动
        val finishedDuringPull = resolveScrollSettleDecision(
            previousIndex = 2,
            settledIndex = 2,
            settledAfterDrag = true,
            alreadyStarted = true,
            alreadyCompleted = true,
        )
        assertFalse(finishedDuringPull.updateCurrentIndex)
        assertTrue(finishedDuringPull.restartPlayback)
    }
}

package com.screenrecorder.app.recorder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoProfileCalculatorTest {

    @Test
    fun portrait1080pPreservesAspectRatioAndAlignsTo16() {
        val (width, height) = VideoProfileCalculator.calculateTargetDimensions(
            screenWidth = 1080,
            screenHeight = 2400,
            targetShortSide = 1080
        )
        assertEquals(0, width % 16)
        assertEquals(0, height % 16)
        assertEquals(1072, width)
        assertEquals(2400, height)
    }

    @Test
    fun portrait720pScalesDownCorrectly() {
        val (width, height) = VideoProfileCalculator.calculateTargetDimensions(
            screenWidth = 1080,
            screenHeight = 2400,
            targetShortSide = 720
        )
        assertEquals(0, width % 16)
        assertEquals(0, height % 16)
        assertEquals(720, width)
        assertEquals(1600, height)
    }

    @Test
    fun landscape720pKeepsLandscapeOrientation() {
        val (width, height) = VideoProfileCalculator.calculateTargetDimensions(
            screenWidth = 2400,
            screenHeight = 1080,
            targetShortSide = 720
        )
        assertTrue(width > height)
        assertEquals(1600, width)
        assertEquals(720, height)
    }

    @Test
    fun doesNotUpscaleSmallScreen() {
        val (width, height) = VideoProfileCalculator.calculateTargetDimensions(
            screenWidth = 720,
            screenHeight = 1280,
            targetShortSide = 1080
        )
        assertEquals(720, width)
        assertEquals(1280, height)
    }
}

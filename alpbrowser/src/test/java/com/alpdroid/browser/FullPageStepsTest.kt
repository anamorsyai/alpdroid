package com.alpdroid.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A whole-page screenshot scrolls one viewport at a time. It used to stop after 40 of them whatever the page height,
 * so on a short viewport a tall page came out with its bottom missing and nothing said so — evidence that looks like
 * the whole page and is not. The step count now decides whether the capture is possible at all.
 */
class FullPageStepsTest {
    @Test
    fun `a page that fits the capture budget counts its screenfuls`() {
        assertEquals(20, requiredSteps(7_200.0, 360.0))
    }

    @Test
    fun `a tall page on a short viewport needs more screenfuls than the budget allows`() {
        // 20 000 CSS px at 360 CSS px per step: 56 screenfuls, over the 40 a capture may take, so the capture fails
        // with a message instead of returning a picture with the bottom cut off.
        assertTrue(requiredSteps(20_000.0, 360.0) > 40)
    }

    @Test
    fun `the count rounds up and never drops below one`() {
        assertEquals(2, requiredSteps(361.0, 360.0))
        assertEquals(1, requiredSteps(0.0, 360.0))
        assertEquals(Int.MAX_VALUE, requiredSteps(1_000.0, 0.0))
    }
}

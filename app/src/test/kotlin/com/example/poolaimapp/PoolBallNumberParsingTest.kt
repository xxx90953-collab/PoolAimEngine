package com.example.poolaimapp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PoolBallNumberParsingTest {
    @Test
    fun readsTwoDigitEightBallNumbers() {
        assertEquals(10, PoolBallVisualRecognizer.parseBallNumber("10", PoolGameMode.EIGHT_BALL))
        assertEquals(11, PoolBallVisualRecognizer.parseBallNumber("11", PoolGameMode.EIGHT_BALL))
        assertEquals(12, PoolBallVisualRecognizer.parseBallNumber("12", PoolGameMode.EIGHT_BALL))
        assertEquals(13, PoolBallVisualRecognizer.parseBallNumber("13", PoolGameMode.EIGHT_BALL))
        assertEquals(14, PoolBallVisualRecognizer.parseBallNumber("14", PoolGameMode.EIGHT_BALL))
        assertEquals(15, PoolBallVisualRecognizer.parseBallNumber("15", PoolGameMode.EIGHT_BALL))
    }

    @Test
    fun rejectsNumbersOutsideNineBallRange() {
        assertNull(PoolBallVisualRecognizer.parseBallNumber("15", PoolGameMode.NINE_BALL))
    }

    @Test
    fun rejectsNumbersOutsideEightBallRange() {
        assertNull(PoolBallVisualRecognizer.parseBallNumber("16", PoolGameMode.EIGHT_BALL))
        assertEquals(8, PoolBallVisualRecognizer.parseBallNumber("8", PoolGameMode.EIGHT_BALL))
    }
}

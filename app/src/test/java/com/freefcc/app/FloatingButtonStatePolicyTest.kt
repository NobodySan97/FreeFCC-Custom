package com.freefcc.app

import org.junit.Assert.assertEquals
import org.junit.Test

class FloatingButtonStatePolicyTest {

    @Test
    fun armedAutoModeWithoutWriteOrAuReadbackIsNotGreen() {
        val state = FloatingButtonStatePolicy.resolveVisualState(
            cellularActive = false,
            autoMode = AutoFccMode.HOME_POINT_TEXT,
            hasWriteEvidence = false,
            observedCountry = null
        )
        assertEquals(FloatingFccVisualState.AUTO_ARMED, state)
    }

    @Test
    fun writeEvidenceTurnsOverlayGreenEvenWithAutoMode() {
        val state = FloatingButtonStatePolicy.resolveVisualState(
            cellularActive = false,
            autoMode = AutoFccMode.HOME_POINT_TEXT,
            hasWriteEvidence = true,
            observedCountry = null
        )
        assertEquals(FloatingFccVisualState.FCC_APPLIED, state)
    }

    @Test
    fun observedAuTurnsOverlayGreenWithoutAutoMode() {
        val state = FloatingButtonStatePolicy.resolveVisualState(
            cellularActive = false,
            autoMode = null,
            hasWriteEvidence = false,
            observedCountry = "AU"
        )
        assertEquals(FloatingFccVisualState.FCC_APPLIED, state)
    }

    @Test
    fun standardObservedCountryWithArmedAutoRemainsArmedNotApplied() {
        val state = FloatingButtonStatePolicy.resolveVisualState(
            cellularActive = false,
            autoMode = AutoFccMode.PERIODIC_10S,
            hasWriteEvidence = false,
            observedCountry = "DE"
        )
        assertEquals(FloatingFccVisualState.AUTO_ARMED, state)
    }

    @Test
    fun cellularSessionTakesPrecedenceOverEverything() {
        val state = FloatingButtonStatePolicy.resolveVisualState(
            cellularActive = true,
            autoMode = AutoFccMode.HOME_POINT_TEXT,
            hasWriteEvidence = true,
            observedCountry = "AU"
        )
        assertEquals(FloatingFccVisualState.CELLULAR_4G, state)
    }

    @Test
    fun noAutoNoEvidenceIsIdle() {
        val state = FloatingButtonStatePolicy.resolveVisualState(
            cellularActive = false,
            autoMode = null,
            hasWriteEvidence = false,
            observedCountry = null
        )
        assertEquals(FloatingFccVisualState.IDLE, state)
    }
}

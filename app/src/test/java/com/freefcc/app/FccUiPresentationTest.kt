package com.freefcc.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FccUiPresentationTest {
    @Test
    fun successfulWritePresentationKeepsPhysicalStateUnknown() {
        val presentation = fccUiPresentation(writeEvidence = true)

        assertEquals("FCC FRAMES SENT", presentation.badgeTitle)
        assertEquals(FCC_FRAMES_SENT_UNVERIFIED, presentation.detail)
        assertEquals(PhysicalFccState.UNKNOWN, presentation.physicalState)
        assertFalse(presentation.badgeTitle.contains("ENABLED"))
        assertFalse(presentation.badgeTitle.contains("ACTIVE"))
        assertFalse(presentation.badgeTitle.contains("VERIFIED"))
        assertTrue(presentation.detail.contains("unverified"))
        assertTrue(presentation.detail.contains("01.00.0900"))
        assertTrue(presentation.detail.contains("DJI Fly"))
    }

    @Test
    fun missingWriteEvidenceDoesNotClaimDefaultOrCeMode() {
        val presentation = fccUiPresentation(writeEvidence = false)

        assertEquals("RF MODE UNKNOWN", presentation.badgeTitle)
        assertEquals("No write evidence in this app session", presentation.detail)
        assertEquals(PhysicalFccState.UNKNOWN, presentation.physicalState)
        assertFalse(presentation.badgeTitle.contains("DEFAULT"))
        assertFalse(presentation.badgeTitle.contains("CE"))
    }
}

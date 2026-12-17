package com.freefcc.app

internal enum class PhysicalFccState {
    UNKNOWN
}

/**
 * User-facing note for states where the app has socket-write evidence but no
 * RF-region readback. Firmware 01.00.0900 can ignore FCC frames even when they
 * are sent and acknowledged, so the app must never present that as verified.
 */
internal const val FCC_FRAMES_SENT_UNVERIFIED =
    "RF mode unverified; firmware 01.00.0900 may ignore it - verify in DJI Fly"

internal data class FccUiPresentation(
    val badgeTitle: String,
    val detail: String,
    val physicalState: PhysicalFccState
)

internal fun fccUiPresentation(writeEvidence: Boolean): FccUiPresentation =
    if (writeEvidence) {
        FccUiPresentation(
            badgeTitle = "FCC FRAMES SENT",
            detail = FCC_FRAMES_SENT_UNVERIFIED,
            physicalState = PhysicalFccState.UNKNOWN
        )
    } else {
        FccUiPresentation(
            badgeTitle = "RF MODE UNKNOWN",
            detail = "No write evidence in this app session",
            physicalState = PhysicalFccState.UNKNOWN
        )
    }

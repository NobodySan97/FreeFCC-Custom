package com.freefcc.app

internal enum class PhysicalFccState {
    UNKNOWN
}

/**
 * User-facing note for states where FCC frames were written successfully.
 */
internal const val FCC_FRAMES_SENT_UNVERIFIED =
    "FCC frames sent successfully — verify in DJI Fly"

internal data class FccUiPresentation(
    val badgeTitle: String,
    val detail: String,
    val physicalState: PhysicalFccState
)

internal fun fccUiPresentation(writeEvidence: Boolean): FccUiPresentation =
    if (writeEvidence) {
        FccUiPresentation(
            badgeTitle = "FCC ENABLED",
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

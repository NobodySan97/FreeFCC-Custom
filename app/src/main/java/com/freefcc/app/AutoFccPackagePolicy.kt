package com.freefcc.app

internal enum class AutoFccPackageAction {
    NONE,
    PAUSE_FOR_VITYA,
    RESUME_FOR_STOCK_FLY
}

/** Keeps standalone Auto FCC mutually exclusive with the embedded Vitya controller. */
internal object AutoFccPackagePolicy {
    const val STOCK_FLY_PACKAGE = "dji.go.v5"
    const val VITYA_PACKAGE = "dji.go.v6"

    fun action(previousPackage: String?, currentPackage: String): AutoFccPackageAction {
        if (previousPackage == currentPackage) return AutoFccPackageAction.NONE
        return when {
            currentPackage == VITYA_PACKAGE -> AutoFccPackageAction.PAUSE_FOR_VITYA
            currentPackage == STOCK_FLY_PACKAGE && previousPackage == VITYA_PACKAGE ->
                AutoFccPackageAction.RESUME_FOR_STOCK_FLY
            else -> AutoFccPackageAction.NONE
        }
    }

    /**
     * Covers direct re-entry into Vitya after manually re-arming standalone Auto FCC
     * without switching through stock DJI Fly in between.
     */
    fun shouldPauseRunningStandalone(currentPackage: String, isStandaloneRunning: Boolean): Boolean =
        currentPackage == VITYA_PACKAGE && isStandaloneRunning
}

package com.folio.files.util

import android.app.Activity
import android.os.Build
import android.view.Display
import android.view.View
import kotlin.math.roundToInt

/**
 * Adapts Folio to any device refresh rate (60 / 90 / 120 / 144 Hz LTPO) using official
 * Android display-mode, Android 14 touch-boost, and Android 15 frame-rate category APIs.
 */
object HighRefreshRateHelper {

    /**
     * Requests the highest available refresh rate matching the display's current physical
     * resolution (preserving native screen resolution on WQHD+/LTPO phones like Magic5 Pro).
     * Returns the detected max refresh rate in Hz (e.g. 120).
     */
    fun enableAdaptiveHighRefreshRate(activity: Activity): Int {
        val window = activity.window ?: return 60
        val display = resolveDisplay(activity) ?: return 60

        val currentMode = display.mode
        val supported = display.supportedModes.orEmpty()
        val bestMode = supported
            .filter {
                it.physicalWidth == currentMode.physicalWidth &&
                    it.physicalHeight == currentMode.physicalHeight
            }
            .maxByOrNull { it.refreshRate }
            ?: currentMode

        val params = window.attributes
        if (bestMode.refreshRate > 60.5f) {
            if (params.preferredDisplayModeId != bestMode.modeId ||
                params.preferredRefreshRate != bestMode.refreshRate
            ) {
                params.preferredDisplayModeId = bestMode.modeId
                params.preferredRefreshRate = bestMode.refreshRate
                window.attributes = params
            }
        }

        // Android 14+ (API 34): boost LTPO panels immediately on finger touch
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            runCatching { window.setFrameRateBoostOnTouchEnabled(true) }
        }

        // Android 15+ (API 35): hint SurfaceFlinger that this scrollable app prefers high frame rate
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            runCatching {
                window.decorView.requestedFrameRate = View.REQUESTED_FRAME_RATE_CATEGORY_HIGH
            }
        }

        return display.refreshRate.roundToInt().coerceAtLeast(60)
    }

    fun getCurrentRefreshRateHz(activity: Activity): Int {
        val display = resolveDisplay(activity) ?: return 60
        return display.refreshRate.roundToInt().coerceAtLeast(60)
    }

    fun getMaxSupportedRefreshRateHz(activity: Activity): Int {
        val display = resolveDisplay(activity) ?: return 60
        val currentMode = display.mode
        val maxRate = display.supportedModes
            .orEmpty()
            .filter {
                it.physicalWidth == currentMode.physicalWidth &&
                    it.physicalHeight == currentMode.physicalHeight
            }
            .maxOfOrNull { it.refreshRate }
            ?: display.refreshRate
        return maxRate.roundToInt().coerceAtLeast(60)
    }

    @Suppress("DEPRECATION")
    private fun resolveDisplay(activity: Activity): Display? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            activity.display
        } else {
            activity.windowManager?.defaultDisplay
        }
    }
}

package com.hyperboost.engine.core

/**
 * Picks the closest panel mode at or above the requested gaming refresh rate.
 * If the panel has no mode at/above the target, uses its highest reported mode.
 * This controls display refresh only; it cannot force an app to render the same FPS.
 */
object RefreshRatePolicy {
    fun preferredGlobalRate(supportedRates: List<Int>, requestedHz: Int = 120): Int {
        val valid = supportedRates.distinct().filter { it in 24..240 }.sorted()
        return valid.firstOrNull { it == requestedHz }
            ?: valid.firstOrNull { it > requestedHz }
            ?: valid.lastOrNull()
            ?: 60
    }
}

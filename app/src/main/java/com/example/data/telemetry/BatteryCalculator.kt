package com.example.data.telemetry

import com.example.data.local.entity.BatterySnapshotEntity
import com.example.model.BatteryEstimateSource
import com.example.model.BatteryTelemetry
import kotlin.math.abs

data class BatteryTimeEstimate(val seconds: Long, val source: BatteryEstimateSource)

object BatteryCalculator {

    /**
     * Calculates power in Watts given voltage in mV and current in mA.
     * P (Watts) = (V (mV) / 1000.0) * (abs(I (mA)) / 1000.0)
     */
    fun calculatePowerWatts(voltageMv: Int?, currentMa: Int?): Double? {
        if (voltageMv == null || currentMa == null || voltageMv <= 0) return null
        val power = (voltageMv.toDouble() / 1000.0) * (abs(currentMa).toDouble() / 1000.0)
        return if (power > 0.0 && power < 200.0) power else null
    }

    /**
     * Calculates the simple battery rate from snapshots.
     * This is useful for telemetry display, but should not be used by itself
     * as a real-world runtime estimate because idle and active usage differ.
     */
    fun calculateRatePerHourFromSnapshots(snapshots: List<BatterySnapshotEntity>): Double? {
        if (snapshots.size < 2) return null
        val newest = snapshots.first()
        val oldest = snapshots.last()

        val timeDiffMs = newest.timestamp - oldest.timestamp
        if (timeDiffMs < 60_000L) return null

        val hours = timeDiffMs.toDouble() / 3_600_000.0
        if (hours <= 0.0) return null

        val percentDiff = newest.percentage - oldest.percentage
        val rate = percentDiff / hours
        return if (rate >= -100.0 && rate <= 150.0) rate else null
    }

    /**
     * Estimates active-use discharge rate from historical snapshots.
     *
     * Only uses periods where the screen was on and the battery was discharging.
     * This intentionally returns null when there is not enough representative
     * history instead of falling back to an instantaneous current reading.
     */
    fun calculateActiveDischargeRatePerHour(
        snapshots: List<BatterySnapshotEntity>,
        minimumMinutes: Long = 15L
    ): Double? {
        if (snapshots.size < 3) return null

        val activeIntervals = snapshots.sortedBy { it.timestamp }.zipWithNext().filter { (before, after) ->
            before.isActiveDischarge() && after.isActiveDischarge() &&
                after.timestamp - before.timestamp in 1L..120_000L &&
                after.percentage <= before.percentage
        }
        if (activeIntervals.size < 2) return null

        val elapsedMs = activeIntervals.sumOf { (before, after) -> after.timestamp - before.timestamp }
        if (elapsedMs < minimumMinutes * 60_000L) return null

        val percentDrop = activeIntervals.sumOf { (before, after) -> before.percentage - after.percentage }
        val rate = percentDrop / (elapsedMs / 3_600_000.0)
        return rate.takeIf { it in 0.1..30.0 }
    }

    private fun BatterySnapshotEntity.isActiveDischarge(): Boolean =
        isScreenOn && status == "DISCHARGING" && plugType == "UNPLUGGED"

    /**
     * Calculates estimated remaining time in seconds.
     * Discharging estimates use representative active-use history only.
     * Charging prefers Android's official estimate, then historical charge rate.
     */
    fun calculateTimeEstimate(
        telemetry: BatteryTelemetry,
        configuredCapacityMah: Int,
        recentRatePerHour: Double?,
        activeDischargeRatePerHour: Double? = null
    ): BatteryTimeEstimate? {
        if (telemetry.isCharging) {
            telemetry.computedChargeTimeRemainingMs?.let { ms ->
                if (ms > 0) return BatteryTimeEstimate((ms / 1000).coerceAtLeast(1), BatteryEstimateSource.ANDROID)
            }
        }

        val percentage = telemetry.percentage
        if (percentage <= 0 || percentage >= 100 && telemetry.isCharging) return null
        if (telemetry.isPluggedIn && !telemetry.isCharging) return null

        if (telemetry.isCharging) {
            val remainingPercent = 100 - percentage
            if (recentRatePerHour != null && recentRatePerHour > 0.5) {
                val hours = remainingPercent / recentRatePerHour
                return BatteryTimeEstimate(
                    (hours * 3600.0).toLong().coerceIn(60, 86400),
                    BatteryEstimateSource.CHARGING_SESSION
                )
            }

            val currentMa = (telemetry.currentNowMa ?: telemetry.currentAverageMa)?.let { abs(it) }
            if (currentMa != null && currentMa > 50) {
                val capacityNeededMah = configuredCapacityMah * (remainingPercent / 100.0)
                val hours = capacityNeededMah / currentMa.toDouble()
                return BatteryTimeEstimate(
                    (hours * 3600.0).toLong().coerceIn(60, 86400),
                    BatteryEstimateSource.CHARGING_CURRENT
                )
            }
            return null
        }

        // Do not present an idle/current-draw estimate as the user's expected runtime.
        val rate = activeDischargeRatePerHour ?: return null
        if (rate <= 0.2) return null

        val hours = percentage / rate
        return BatteryTimeEstimate(
            (hours * 3600.0).toLong().coerceIn(300, 345600),
            BatteryEstimateSource.SCREEN_ON_HISTORY
        )
    }

    /**
     * Formats remaining time cleanly without misleading precision.
     */
    fun formatEstimatedDuration(seconds: Long?): String {
        if (seconds == null || seconds <= 0) return "Calculating..."
        val minutes = seconds / 60
        val hours = minutes / 60
        val days = hours / 24

        return when {
            days > 0 -> {
                val remHours = hours % 24
                if (remHours > 0) "${days}d ${remHours}h" else "${days}d"
            }
            hours > 0 -> {
                val remMinutes = minutes % 60
                "${hours}h ${remMinutes}m"
            }
            minutes > 0 -> "${minutes}m"
            else -> "< 1m"
        }
    }

    /** Converts Android's signed battery current from microamps to milliamps. */
    fun normalizeCurrentToMa(rawMicroamps: Int): Int? {
        if (rawMicroamps == Int.MIN_VALUE) return null
        return (rawMicroamps / 1000).takeIf { abs(it) <= 20_000 }
    }
}

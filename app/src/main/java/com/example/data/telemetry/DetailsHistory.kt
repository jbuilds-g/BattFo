package com.example.data.telemetry

import com.example.data.local.entity.BatterySnapshotEntity
import com.example.model.BatteryStatus
import com.example.model.PlugType

internal data class RecordedDrain(
    val percentageLost: Long,
    val observedMillis: Long
) {
    val percentagePointsPerHour: Double
        get() = percentageLost * 3_600_000.0 / observedMillis
}

internal data class DetailsHistory(
    val peakTemperature: BatterySnapshotEntity? = null,
    val screenOnDrain: RecordedDrain? = null,
    val screenOffDrain: RecordedDrain? = null
)

/** Summarizes the snapshots in the chronological order provided by the history DAO. */
internal fun summarizeDetailsHistory(snapshots: List<BatterySnapshotEntity>, now: Long): DetailsHistory {
    val recent = snapshots.filter { it.timestamp in now - 24 * 3_600_000L..now }
    val peak = recent.asSequence()
        .filter { it.timestamp >= now - 3_600_000L && it.temperatureC?.isFinite() == true }
        .maxWithOrNull(compareBy({ it.temperatureC }, { it.timestamp }))
    var screenOnMillis = 0L
    var screenOffMillis = 0L
    var screenOnLoss = 0L
    var screenOffLoss = 0L

    for ((before, after) in recent.zipWithNext()) {
        if (!before.isUnpluggedDischarge() || !after.isUnpluggedDischarge() ||
            before.isScreenOn != after.isScreenOn || after.continuesObservation == false ||
            after.percentage > before.percentage
        ) continue

        val duration = after.timestamp - before.timestamp
        // Screen-off background records may be 15 minutes apart. Longer intervals need an explicit continuity marker.
        val allowedGap = if (!before.isScreenOn && after.continuesObservation == true) 16 * 60_000L else 120_000L
        if (duration !in 1L..allowedGap) continue

        val loss = before.percentage - after.percentage
        if (before.isScreenOn) {
            screenOnMillis += duration
            screenOnLoss += loss
        } else {
            screenOffMillis += duration
            screenOffLoss += loss
        }
    }

    return DetailsHistory(
        peakTemperature = peak,
        screenOnDrain = recordedDrain(screenOnLoss, screenOnMillis),
        screenOffDrain = recordedDrain(screenOffLoss, screenOffMillis)
    )
}

private fun BatterySnapshotEntity.isUnpluggedDischarge(): Boolean =
    plugType == PlugType.UNPLUGGED.name && status == BatteryStatus.DISCHARGING.name

private fun recordedDrain(loss: Long, observedMillis: Long): RecordedDrain? =
    if (observedMillis >= 15 * 60_000L) RecordedDrain(loss, observedMillis) else null

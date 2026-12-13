package com.example.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.data.local.entity.BatterySnapshotEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface BatterySnapshotDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(snapshot: BatterySnapshotEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(snapshots: List<BatterySnapshotEntity>)

    @Query("SELECT * FROM battery_snapshots ORDER BY timestamp DESC LIMIT 1")
    fun getLatestSnapshot(): Flow<BatterySnapshotEntity?>

    @Query("SELECT * FROM battery_snapshots WHERE fullChargeCapacityMah > 0 AND percentage = 100 AND status = 'FULL' ORDER BY timestamp DESC, id DESC LIMIT 1")
    fun observeLatestFullCharge(): Flow<BatterySnapshotEntity?>

    @Query("SELECT * FROM battery_snapshots WHERE timestamp >= CAST(strftime('%s', 'now') AS INTEGER) * 1000 - :durationMs ORDER BY timestamp ASC")
    fun getSnapshotsInRange(durationMs: Long): Flow<List<BatterySnapshotEntity>>

    @Query("SELECT * FROM battery_snapshots ORDER BY timestamp ASC")
    suspend fun getAllSnapshotsList(): List<BatterySnapshotEntity>

    @Query("SELECT * FROM battery_snapshots ORDER BY timestamp DESC LIMIT :limit")
    suspend fun getRecentSnapshots(limit: Int): List<BatterySnapshotEntity>

    @Query("SELECT MAX(timestamp) FROM battery_snapshots WHERE timestamp >= :start AND timestamp < :end AND status = 'CHARGING'")
    suspend fun lastChargingTime(start: Long, end: Long): Long?

    @Query("DELETE FROM battery_snapshots WHERE timestamp < :cutoffTimestamp")
    suspend fun deleteOlderThan(cutoffTimestamp: Long): Int

    @Query("DELETE FROM battery_snapshots")
    suspend fun deleteAll(): Int

    @Query("SELECT COUNT(*) FROM battery_snapshots")
    suspend fun getCount(): Int
}

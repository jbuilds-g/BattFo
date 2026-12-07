package com.example.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "charging_sessions",
    indices = [Index(value = ["startTime"])]
)
data class ChargingSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val startTime: Long = System.currentTimeMillis(),
    val endTime: Long? = null,
    val startPercentage: Int,
    val endPercentage: Int,
    val plugType: String,
    val peakCurrentMa: Int = 0,
    val avgCurrentMa: Int = 0,
    val peakWattage: Double = 0.0,
    val avgWattage: Double = 0.0,
    val maxTemperatureC: Float = 0f,
    val isCompleted: Boolean = false,
    @ColumnInfo(defaultValue = "0") val currentSampleCount: Long = 0,
    @ColumnInfo(defaultValue = "0") val currentTotalMa: Long = 0,
    @ColumnInfo(defaultValue = "0") val powerSampleCount: Long = 0,
    @ColumnInfo(defaultValue = "0") val powerTotalWatts: Double = 0.0,
    val lastSampleTime: Long? = null
)

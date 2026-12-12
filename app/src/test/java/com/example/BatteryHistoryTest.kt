package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.BattFoDatabase
import com.example.data.local.SettingsPreferences
import com.example.data.local.entity.BatterySnapshotEntity
import com.example.data.repository.BatteryRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BatteryHistoryTest {
    @Test
    fun malformedBackupPreservesHistoryAndValidBackupStillRestores() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val preferences = SettingsPreferences(context)
        preferences.updateSettings(preferences.settings.value.copy(dataRetentionDays = -1))
        val repository = BatteryRepository(context)
        val snapshots = BattFoDatabase.getInstance(context).batterySnapshotDao()
        val snapshot = BatterySnapshotEntity(
            timestamp = System.currentTimeMillis(),
            percentage = 75,
            status = "DISCHARGING",
            plugType = "UNPLUGGED",
            voltageMv = null,
            temperatureC = null,
            currentNowMa = null,
            currentAverageMa = null,
            powerWatts = null,
            isScreenOn = true
        )
        snapshots.insert(snapshot)
        val backup = repository.createBackupJson()
        val malformed = JSONObject(backup).apply {
            getJSONObject("batteryHistory").put("chargingSessions", "invalid")
        }
        assertFalse(repository.restoreBackupJson(malformed.toString()))
        assertEquals(75, snapshots.getAllSnapshotsList().single().percentage)
        val file = kotlin.io.path.createTempFile(context.cacheDir.toPath(), suffix = ".battfo").toFile()
        try {
            file.writeText(backup)
            repository.clearAllHistory()
            snapshots.insert(snapshot.copy(percentage = 42))
            val preview = repository.readBackup(Uri.fromFile(file))
            assertNotNull(preview)
            assertEquals(75, preview!!.snapshots.single().percentage)
            assertEquals(42, snapshots.getAllSnapshotsList().single().percentage)

            file.writeText(malformed.toString())
            assertEquals(null, repository.readBackup(Uri.fromFile(file)))
            assertEquals(42, snapshots.getAllSnapshotsList().single().percentage)

            assertTrue(repository.restoreBackup(preview))
            assertEquals(75, snapshots.getAllSnapshotsList().single().percentage)
        } finally {
            file.delete()
        }

        snapshots.insert(snapshot.copy(timestamp = snapshot.timestamp - 2 * 24 * 60 * 60 * 1000L))
        repository.preferences.updateSettings(repository.preferences.settings.value.copy(dataRetentionDays = 1))
        withTimeout(5_000) {
            while (snapshots.getCount() != 1) delay(20)
        }
        assertEquals(snapshot.timestamp, snapshots.getAllSnapshotsList().single().timestamp)
    }

    @Test
    fun upgradingV1PreservesChargingHistory() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "migration-test.db"
        val file = context.getDatabasePath(name)
        file.parentFile?.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL("""CREATE TABLE battery_snapshots (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, timestamp INTEGER NOT NULL,
                percentage INTEGER NOT NULL, status TEXT NOT NULL, plugType TEXT NOT NULL,
                voltageMv INTEGER, temperatureC REAL, currentNowMa INTEGER,
                currentAverageMa INTEGER, powerWatts REAL, isScreenOn INTEGER NOT NULL
            )""")
            db.execSQL("CREATE INDEX index_battery_snapshots_timestamp ON battery_snapshots(timestamp)")
            db.execSQL("""CREATE TABLE charging_sessions (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, startTime INTEGER NOT NULL,
                endTime INTEGER, startPercentage INTEGER NOT NULL, endPercentage INTEGER NOT NULL,
                plugType TEXT NOT NULL, peakCurrentMa INTEGER NOT NULL, avgCurrentMa INTEGER NOT NULL,
                peakWattage REAL NOT NULL, avgWattage REAL NOT NULL, maxTemperatureC REAL NOT NULL,
                isCompleted INTEGER NOT NULL
            )""")
            db.execSQL("CREATE INDEX index_charging_sessions_startTime ON charging_sessions(startTime)")
            db.execSQL("INSERT INTO charging_sessions VALUES (1, 1, 60001, 20, 80, 'AC', 2500, 1000, 10, 4, 30, 1)")
            db.version = 1
        }
        val database = Room.databaseBuilder(context, BattFoDatabase::class.java, name)
            .addMigrations(BattFoDatabase.migration1To2)
            .build()
        try {
            val migrated = database.chargingSessionDao().getAllSessionsList().single()
            assertEquals(80, migrated.endPercentage)
            assertEquals(1000, migrated.avgCurrentMa)
            assertEquals(4.0, migrated.avgWattage, 0.0)
            assertEquals(0L, migrated.currentSampleCount)
        } finally {
            database.close()
            context.deleteDatabase(name)
        }
    }
}

package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.data.local.dao.BatterySnapshotDao
import com.example.data.local.dao.ChargingSessionDao
import com.example.data.local.entity.BatterySnapshotEntity
import com.example.data.local.entity.ChargingSessionEntity

@Database(
    entities = [BatterySnapshotEntity::class, ChargingSessionEntity::class],
    version = 3,
    exportSchema = false
)
abstract class BattFoDatabase : RoomDatabase() {
    abstract fun batterySnapshotDao(): BatterySnapshotDao
    abstract fun chargingSessionDao(): ChargingSessionDao

    companion object {
        @Volatile
        private var INSTANCE: BattFoDatabase? = null

        internal val migration1To2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE charging_sessions ADD COLUMN currentSampleCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE charging_sessions ADD COLUMN currentTotalMa INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE charging_sessions ADD COLUMN powerSampleCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE charging_sessions ADD COLUMN powerTotalWatts REAL NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE charging_sessions ADD COLUMN lastSampleTime INTEGER")
            }
        }

        internal val migration2To3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE battery_snapshots ADD COLUMN fullChargeCapacityMah INTEGER")
                db.execSQL("ALTER TABLE battery_snapshots ADD COLUMN continuesObservation INTEGER")
            }
        }

        fun getInstance(context: Context): BattFoDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    BattFoDatabase::class.java,
                    "battfo_battery.db"
                )
                    .addMigrations(migration1To2, migration2To3)
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}

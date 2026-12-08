package com.example

import android.app.Application
import com.example.data.repository.BatteryRepository

class BattFoApplication : Application() {
    val widgetUpdates by lazy { com.example.widget.BatteryWidgetUpdates(this) }

    override fun onCreate() {
        super.onCreate()
        widgetUpdates.restore()
    }

    val batteryRepository: BatteryRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        BatteryRepository(applicationContext)
    }
}

package com.example

import android.os.Bundle
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import com.example.data.monitoring.BatteryMonitoringService
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import com.example.ui.BattFoApp
import com.example.ui.theme.BattFoTheme
import com.example.ui.viewmodel.BatteryViewModel

class MainActivity : ComponentActivity() {
    private val viewModel: BatteryViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                viewModel.settings.map { it.backgroundMonitoringEnabled }.distinctUntilChanged().collect { enabled ->
                    if (enabled) {
                        val intent = Intent(this@MainActivity, BatteryMonitoringService::class.java)
                        ContextCompat.startForegroundService(this@MainActivity, intent)
                    }
                }
            }
        }

        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()

            BattFoTheme(
                themeMode = settings.themeMode,
                dynamicColor = settings.useDynamicColor,
                amoledMode = settings.amoledMode
            ) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    BattFoApp(viewModel = viewModel)
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.repository.setActivityVisible(true)
    }

    override fun onStop() {
        viewModel.repository.setActivityVisible(false)
        super.onStop()
    }
}

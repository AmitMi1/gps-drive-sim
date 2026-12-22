package io.github.amitmi1.gpsdrivesim

import android.graphics.Color
import android.location.LocationManager
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import io.github.amitmi1.gpsdrivesim.route.AppSettings
import io.github.amitmi1.gpsdrivesim.route.RouteStore
import io.github.amitmi1.gpsdrivesim.service.FusedMockPublisher
import io.github.amitmi1.gpsdrivesim.service.MockLocationPublisher
import io.github.amitmi1.gpsdrivesim.service.SimControls
import io.github.amitmi1.gpsdrivesim.service.SimPhase
import io.github.amitmi1.gpsdrivesim.service.SimRepository
import io.github.amitmi1.gpsdrivesim.ui.MainScreen
import io.github.amitmi1.gpsdrivesim.ui.theme.GpsDriveSimTheme

class MainActivity : ComponentActivity() {
    /**
     * A new process with no drive running means any test providers or fused mock mode still on
     * were left by a run that was killed (force stop, crash, system kill): without this the phone
     * keeps reporting the last simulated location until it restarts.
     */
    private fun clearLeftoverMockLocation() {
        val phase = SimRepository.state.value.phase
        if (phase == SimPhase.Running || phase == SimPhase.Arrived || phase == SimPhase.Holding) return
        MockLocationPublisher(getSystemService(LocationManager::class.java)).clearLeftovers()
        FusedMockPublisher(applicationContext).clearLeftovers()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        RouteStore.init(applicationContext)
        val settings = AppSettings(applicationContext)
        SimControls.init(settings)
        clearLeftoverMockLocation()
        setContent {
            var theme by remember { mutableStateOf(settings.themeChoice) }
            val dark = theme.isDark()
            // The status bar sits over the map, which is always light: dark icons there. The
            // navigation bar sits over the sheet, which follows the chosen theme.
            LaunchedEffect(dark) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
                    navigationBarStyle = if (dark) {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    },
                )
            }
            GpsDriveSimTheme(dark = dark) {
                MainScreen(theme = theme, onThemeChange = { theme = it; settings.themeChoice = it })
            }
        }
    }
}

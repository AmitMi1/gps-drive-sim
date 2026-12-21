package io.github.amitmi1.gpsdrivesim

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.amitmi1.gpsdrivesim.route.AppSettings
import io.github.amitmi1.gpsdrivesim.route.RouteStore
import io.github.amitmi1.gpsdrivesim.service.SimControls
import io.github.amitmi1.gpsdrivesim.ui.MainScreen
import io.github.amitmi1.gpsdrivesim.ui.theme.GpsDriveSimTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        RouteStore.init(applicationContext)
        SimControls.init(AppSettings(applicationContext))
        setContent { GpsDriveSimTheme { MainScreen() } }
    }
}

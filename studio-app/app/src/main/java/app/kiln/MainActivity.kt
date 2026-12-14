package app.kiln

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.kiln.ui.AppShell
import app.kiln.ui.theme.StudioTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as KilnApp
        setContent {
            val settings by app.settings.collectAsStateWithLifecycle()
            StudioTheme(settings) {
                AppShell(app = app, settings = settings)
            }
        }
    }
}

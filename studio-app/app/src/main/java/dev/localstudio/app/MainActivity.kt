package dev.localstudio.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.localstudio.app.data.SettingsRepository
import dev.localstudio.app.ui.AppShell
import dev.localstudio.app.ui.theme.StudioTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val repo = SettingsRepository(applicationContext)
        // One small DataStore read so the first frame already has the right
        // theme and start screen (no flash of defaults). DataStore files are tiny.
        val initial = runBlocking { repo.snapshot.first() }
        setContent {
            val settings by repo.snapshot.collectAsStateWithLifecycle(initialValue = initial)
            StudioTheme(settings) {
                AppShell(settings = settings, repository = repo)
            }
        }
    }
}

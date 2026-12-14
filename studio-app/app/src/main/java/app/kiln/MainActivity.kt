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
        // The ongoing "writing a reply" notification needs this on Android 13+. Declining is fine:
        // the work still runs in the background, only the notification is hidden.
        if (android.os.Build.VERSION.SDK_INT >= 33 && savedInstanceState == null &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        setContent {
            val settings by app.settings.collectAsStateWithLifecycle()
            StudioTheme(settings) {
                AppShell(app = app, settings = settings)
            }
        }
    }
}

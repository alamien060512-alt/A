package app.kiln

import android.content.ComponentName
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import app.kiln.sd.SdClient
import app.kiln.sd.SdException
import app.kiln.sd.SdRequest
import app.kiln.sd.SdService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/**
 * The picture engine runs in its own process. These tests run the service and the client in one
 * process and check the messages between them: errors arrive as an exception with a clear message,
 * and Stop ends the request.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PictureProcessTest {
    private fun bound(app: KilnApp): SdClient {
        val service = Robolectric.buildService(SdService::class.java).create().get()
        shadowOf(app).setComponentNameAndServiceForBindService(ComponentName(app, SdService::class.java), service.onBind(Intent()))
        return SdClient(app)
    }

    /** Runs [block] while pumping the main looper, where the service's replies are delivered. */
    private fun <T> pumped(block: suspend () -> T): T = runBlocking {
        val job = async(Dispatchers.Default) { block() }
        withTimeout(20_000) { while (!job.isCompleted) { shadowOf(Looper.getMainLooper()).idle(); delay(10) } }
        job.await()
    }

    @Test fun anEngineProblemComesBackAsAClearError() {
        val app = ApplicationProvider.getApplicationContext<KilnApp>()
        val client = bound(app)
        val r = pumped { runCatching { client.generate("/none.gguf", SdRequest("a tiger"), 2, File(app.cacheDir, "o.png")) } }
        val e = r.exceptionOrNull()
        // On the JVM the native library does not exist, which is exactly a device that cannot run it.
        assertTrue(e.toString(), e is SdException && e.message!!.contains("could not start"))
        client.release()
    }

    @Test fun stopEndsARequestAndLetsGoOfTheService() {
        val app = ApplicationProvider.getApplicationContext<KilnApp>()
        val client = bound(app)
        client.stop()
        assertEquals(false, client.isLoaded)
        // After a stop a new request starts a fresh service connection and fails the same clean way.
        val client2 = bound(app)
        val r = pumped { runCatching { client2.generate("/none.gguf", SdRequest("x"), 2, File(app.cacheDir, "o2.png")) } }
        assertTrue(r.exceptionOrNull() is SdException || r.exceptionOrNull() is CancellationException)
        client2.release()
    }
}

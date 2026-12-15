package app.kiln.ui

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import app.kiln.KilnApp
import app.kiln.chat.LiveReply
import app.kiln.core.chat.ProcessingLocation
import app.kiln.core.settings.Settings
import app.kiln.data.ConversationEntity
import app.kiln.data.MessageEntity
import app.kiln.ui.screens.ChatScreen
import app.kiln.ui.theme.StudioTheme
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Renders real screens on the JVM and writes PNGs to build/screens for inspection. */
abstract class ScreenshotBase {
    // Robolectric keeps one JVM for both classes: close this test's database so the
    // next test's fresh app instance never waits on the previous one's SQLite lock.
    @org.junit.After fun closeDb() { ApplicationProvider.getApplicationContext<KilnApp>().db.close() }

    @get:Rule val compose = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    protected fun save(name: String) {
        compose.waitForIdle()
        val view = compose.activity.window.decorView.rootView
        val bmp = Bitmap.createBitmap(view.width.coerceAtLeast(1), view.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        view.draw(android.graphics.Canvas(bmp))
        val dir = File("build/screens").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Opens the seeded chat; [theme] is "dark" or "light". */
    protected fun openChat(theme: String, prefix: String, drawer: Boolean) {
        val app = ApplicationProvider.getApplicationContext<KilnApp>()
        runBlocking {
            app.settingsRepo.set(Settings.theme, theme)
            val dao = app.db.chat()
            dao.upsert(ConversationEntity("c1", "Explain coroutines", 1, 2, activeLeafId = "a3"))
            dao.upsert(MessageEntity("u1", "c1", null, "user", "Explain Kotlin coroutines briefly", 10))
            dao.upsert(MessageEntity("a1", "c1", "u1", "assistant", "**Coroutines** are lightweight threads.\n\n```kotlin\nlaunch { delay(100) }\n```\n- cheap\n- structured", 11,
                location = "Local", modelLabel = "Qwen2.5 Coder 1.5B", generatedTokens = 42, tokensPerSecond = 11.5, finishReason = "endoftext"))
            dao.upsert(MessageEntity("u2", "c1", "a1", "user", "Draw a logo for a bakery and make a budget table", 12))
            dao.upsert(MessageEntity("a3", "c1", "u2", "assistant", "Here you go:\n\n```svg\n<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"512\" height=\"512\" viewBox=\"0 0 512 512\"><defs><linearGradient id=\"g\" x1=\"0\" y1=\"0\" x2=\"1\" y2=\"1\"><stop offset=\"0\" stop-color=\"#f59e0b\"/><stop offset=\"1\" stop-color=\"#ef4444\"/></linearGradient></defs><rect width=\"512\" height=\"512\" rx=\"96\" fill=\"url(#g)\"/><circle cx=\"256\" cy=\"230\" r=\"110\" fill=\"#fff\" opacity=\"0.9\"/><rect x=\"196\" y=\"300\" width=\"120\" height=\"70\" rx=\"14\" fill=\"#7c2d12\"/><text x=\"256\" y=\"450\" font-family=\"sans-serif\" font-size=\"54\" font-weight=\"700\" text-anchor=\"middle\" fill=\"#fff\">Golden</text></svg>\n```\n\n| Item | Cost |\n|---|---|\n| Flour | 120 |\n| Rent | 1200 |\n", 13,
                location = "Local", modelLabel = "Qwen2.5 Coder 1.5B", generatedTokens = 300, tokensPerSecond = 12.0, finishReason = "endoftext"))
        }
        compose.setContent {
            val s = app.settings.value
            StudioTheme(s) { androidx.compose.material3.Surface { AppShell(app, s) } }
        }
        // The app opens on a fresh chat: the welcome page.
        compose.waitUntil(30_000) { compose.onAllNodesWithText("Hi, I'm Kiln", substring = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithText("Developed by imhungry1480").fetchSemanticsNodes().isNotEmpty().let { check(it) { "developer name missing on the welcome page" } }
        Thread.sleep(300); compose.waitForIdle()
        save("$prefix-welcome")
        // Same path a user takes: open the menu on small screens, then pick the chat in the sidebar.
        if (drawer) { compose.onNodeWithContentDescription("Open menu").performClick(); compose.waitForIdle() }
        compose.waitUntil(30_000) { compose.onAllNodesWithText("Explain coroutines").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Explain coroutines").performClick()
        compose.waitForIdle()
        Thread.sleep(500); compose.waitForIdle()
        save("$prefix-chat")
        // A reply in the middle of streaming, injected exactly as ChatService publishes it.
        val field = app.chat.javaClass.getDeclaredField("_live").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val live = field.get(app.chat) as kotlinx.coroutines.flow.MutableStateFlow<LiveReply?>
        live.value = LiveReply("c1", "a2", "Streaming **reply** so far:\n\n```kotlin\nfun main() {\n    println(\"hi\")", ProcessingLocation.Local, "12.0 tok/s")
        Thread.sleep(300); compose.waitForIdle()
        save("$prefix-chat-streaming")
        compose.onNodeWithText("Streaming", substring = true).assertExists()
        // The picture-making screen (shimmer placeholder + step text), which must not crash while it animates.
        live.value = LiveReply("c1", "a4", "", ProcessingLocation.Local, "Creating image — on this device, step 1 of 2…")
        Thread.sleep(400); compose.waitForIdle()
        save("$prefix-picture-live")
        compose.onNodeWithText("Creating your picture", substring = true).assertExists()
        live.value = LiveReply("c1", "a5", "", ProcessingLocation.Local, "Generating on device")   // the thinking dots
        Thread.sleep(300); compose.waitForIdle()
        save("$prefix-thinking")
        live.value = null
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w1280dp-h800dp-xhdpi")
class ScreenshotWideTest : ScreenshotBase() {
    @Test fun chat() = openChat("dark", "wide", drawer = false)
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w420dp-h900dp-port-xhdpi")
class ScreenshotNarrowTest : ScreenshotBase() {
    @Test fun chat() = openChat("light", "narrow", drawer = true)
}

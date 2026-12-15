package app.kiln.sd

import android.app.Service
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

/**
 * Runs the picture engine in its own process (`:sd`). A native crash or the system running out of
 * memory there ends only this process; the app stays up and shows an error. When the app lets go
 * of the service the process exits, which returns all of its memory (the model is about 2 GB).
 */
class SdService : Service() {
    private val engine = SdEngine()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val messenger = Messenger(Handler(Looper.getMainLooper()) { msg -> if (msg.what == SdIpc.GENERATE) generate(msg); true })

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    private fun reply(to: Messenger?, what: Int, arg1: Int = 0, arg2: Int = 0, data: Bundle? = null) {
        try { to?.send(Message.obtain(null, what, arg1, arg2).also { if (data != null) it.data = data }) } catch (_: RemoteException) { }
    }

    private fun generate(msg: Message) {
        val to = msg.replyTo
        val b = msg.data
        scope.launch {
            try {
                val request = SdRequest(b.getString(SdIpc.PROMPT).orEmpty(), b.getString(SdIpc.NEGATIVE).orEmpty(), b.getInt(SdIpc.WIDTH), b.getInt(SdIpc.HEIGHT),
                    b.getInt(SdIpc.STEPS), b.getFloat(SdIpc.CFG), b.getLong(SdIpc.SEED))
                val pic = engine.generate(b.getString(SdIpc.MODEL).orEmpty(), request, b.getInt(SdIpc.THREADS)) { step, steps -> reply(to, SdIpc.PROGRESS, step, steps) }
                val out = File(b.getString(SdIpc.OUT).orEmpty())
                out.parentFile?.mkdirs()
                out.outputStream().use { pic.toBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
                reply(to, SdIpc.DONE, data = Bundle().apply { putString(SdIpc.PATH, out.path) })
            } catch (e: Throwable) {
                reply(to, SdIpc.ERROR, data = Bundle().apply { putString(SdIpc.TEXT, e.message ?: e.javaClass.simpleName) })
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        // Letting go of the service ends the process, so the model's memory is returned at once,
        // even in the middle of a picture (that is how Stop works).
        android.os.Process.killProcess(android.os.Process.myPid())
    }
}

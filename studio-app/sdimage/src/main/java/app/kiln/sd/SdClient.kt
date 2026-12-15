package app.kiln.sd

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * The app's side of the picture process. One picture at a time. [stop] and [release] unbind the
 * service, which ends its process: instant, and every byte of the model's memory comes back.
 */
class SdClient(private val context: Context) {
    private val lock = Mutex()
    private val pending = AtomicReference<CancellableContinuation<File>?>(null)
    @Volatile private var onStep: ((Int, Int) -> Unit)? = null
    @Volatile private var service: Messenger? = null
    @Volatile private var connection: ServiceConnection? = null
    @Volatile private var stopping = false

    private val reply = Messenger(Handler(Looper.getMainLooper()) { msg ->
        when (msg.what) {
            SdIpc.PROGRESS -> onStep?.invoke(msg.arg1, msg.arg2)
            SdIpc.DONE -> finish { it.resume(File(msg.data.getString(SdIpc.PATH).orEmpty())) }
            SdIpc.ERROR -> finish { it.resumeWithException(SdException(msg.data.getString(SdIpc.TEXT).orEmpty().ifBlank { "No picture was made." })) }
        }
        true
    })

    val isLoaded: Boolean get() = service != null

    private fun finish(block: (CancellableContinuation<File>) -> Unit) { pending.getAndSet(null)?.let { if (it.isActive) block(it) } }

    private suspend fun connect() {
        if (service != null) return
        val connected = withTimeoutOrNull(20_000) {
            suspendCancellableCoroutine { cont ->
                val c = object : ServiceConnection {
                    override fun onServiceConnected(name: ComponentName?, binder: IBinder?) { service = Messenger(binder); if (cont.isActive) cont.resume(Unit) }
                    override fun onServiceDisconnected(name: ComponentName?) = died()
                    override fun onBindingDied(name: ComponentName?) = died()
                    override fun onNullBinding(name: ComponentName?) = died()
                }
                connection = c
                if (!context.bindService(Intent(context, SdService::class.java), c, Context.BIND_AUTO_CREATE)) {
                    connection = null
                    if (cont.isActive) cont.resumeWithException(SdException("The picture engine could not start on this device."))
                }
                cont.invokeOnCancellation { release() }
            }
        }
        if (connected == null) { release(); throw SdException("The picture engine did not start. Try again.") }
    }

    /** The picture process ended without being asked to. */
    private fun died() {
        val wasStopping = stopping
        service = null
        connection?.let { runCatching { context.unbindService(it) } }
        connection = null
        finish {
            if (wasStopping) it.resumeWithException(CancellationException("Stopped"))
            else it.resumeWithException(SdException("The picture maker closed unexpectedly, most likely because the tablet ran low on memory. Close other apps, or set Settings › Multimodal › Picture quality to Fast, and try again."))
        }
    }

    /** Makes one picture with the model at [modelPath] and returns the PNG written to [out]. */
    suspend fun generate(modelPath: String, request: SdRequest, threads: Int, out: File, onStep: (step: Int, steps: Int) -> Unit = { _, _ -> }): File = lock.withLock {
        stopping = false
        connect()
        this.onStep = onStep
        try {
            suspendCancellableCoroutine { cont ->
                pending.set(cont)
                cont.invokeOnCancellation { pending.compareAndSet(cont, null); stop() }
                val data = Bundle().apply {
                    putString(SdIpc.MODEL, modelPath); putString(SdIpc.PROMPT, request.prompt); putString(SdIpc.NEGATIVE, request.negative)
                    putInt(SdIpc.WIDTH, request.width); putInt(SdIpc.HEIGHT, request.height); putInt(SdIpc.STEPS, request.steps); putFloat(SdIpc.CFG, request.cfg)
                    putLong(SdIpc.SEED, if (request.seed >= 0) request.seed else (0L..Int.MAX_VALUE.toLong()).random()); putInt(SdIpc.THREADS, threads); putString(SdIpc.OUT, out.path)
                }
                try { service!!.send(Message.obtain(null, SdIpc.GENERATE).also { it.replyTo = reply; it.data = data }) }
                catch (e: RemoteException) { died() }
            }
        } finally { this.onStep = null }
    }

    /** Ends the picture being made, and the picture process with it. */
    fun stop() { stopping = true; release() }

    /** Lets go of the service; its process exits and its memory (the model) is returned. */
    fun release() {
        val c = connection
        service = null; connection = null
        if (c != null) runCatching { context.unbindService(c) }
        finish { it.resumeWithException(if (stopping) CancellationException("Stopped") else SdException("The picture maker was closed.")) }
    }
}

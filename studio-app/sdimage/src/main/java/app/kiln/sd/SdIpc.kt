package app.kiln.sd

/** Messages between the app and the picture process (see [SdService] and [SdClient]). */
internal object SdIpc {
    const val GENERATE = 1   // app -> service: data holds the request; replyTo is where answers go
    const val PROGRESS = 2   // service -> app: arg1 = step, arg2 = steps
    const val DONE = 3       // service -> app: data "path" = the finished PNG
    const val ERROR = 4      // service -> app: data "text"

    const val MODEL = "model"; const val PROMPT = "prompt"; const val NEGATIVE = "negative"; const val WIDTH = "w"; const val HEIGHT = "h"
    const val STEPS = "steps"; const val CFG = "cfg"; const val SEED = "seed"; const val THREADS = "threads"; const val OUT = "out"
    const val PATH = "path"; const val TEXT = "text"
}

package app.kiln.core.text

/**
 * Streams text while watching for stop sequences. Text that could be the start
 * of a stop sequence is held back until it is clear either way, so a stop
 * sequence is never shown to the user.
 */
class StopSequenceFilter(stops: List<String>) {
    private val stops = stops.filter { it.isNotEmpty() }
    private val buffer = StringBuilder()
    var stopped = false
        private set

    /** Returns text safe to display now. After a stop is found, returns "" forever. */
    fun push(text: String): String {
        if (stopped) return ""
        buffer.append(text)
        if (stops.isEmpty()) return drain(buffer.length)

        val hit = stops.mapNotNull { s -> buffer.indexOf(s).takeIf { it >= 0 } }.minOrNull()
        if (hit != null) {
            stopped = true
            val out = buffer.substring(0, hit)
            buffer.clear()
            return out
        }
        // Hold back the longest suffix that is a prefix of any stop sequence.
        var hold = 0
        for (s in stops) {
            for (k in minOf(s.length - 1, buffer.length) downTo 1) {
                if (buffer.endsWith(s.substring(0, k))) { hold = maxOf(hold, k); break }
            }
        }
        return drain(buffer.length - hold)
    }

    /** End of stream: release anything held back. */
    fun finish(): String = if (stopped) "" else drain(buffer.length)

    private fun drain(n: Int): String {
        val out = buffer.substring(0, n)
        buffer.delete(0, n)
        return out
    }
}

package app.kiln.core.web

import org.json.JSONArray
import org.json.JSONObject

/**
 * Reads the JSON a small language model writes, which is often almost JSON: a missing or extra comma,
 * a comment, single quotes, an unquoted key, a missing colon, or text cut off by the length limit.
 * It keeps everything it could read instead of rejecting the whole thing.
 */
object LenientJson {
    /** The first `{...}` object in [text] (ignoring any chat around it), or null if there is none. */
    fun parseObject(text: String): JSONObject? {
        val start = text.indexOf('{')
        if (start < 0) return null
        return runCatching { Reader(text, start).value() as? JSONObject }.getOrNull()
    }

    private class Reader(val s: String, var i: Int) {
        var guard = 0
        private fun tick() { if (++guard > 400_000) error("too long") }

        fun ws() {
            while (i < s.length) {
                val c = s[i]
                when {
                    c.isWhitespace() -> i++
                    c == '/' && s.startsWith("//", i) -> { while (i < s.length && s[i] != '\n') i++ }
                    c == '/' && s.startsWith("/*", i) -> { val e = s.indexOf("*/", i + 2); i = if (e < 0) s.length else e + 2 }
                    else -> return
                }
            }
        }

        fun value(): Any? {
            ws(); tick()
            if (i >= s.length) return null
            return when (s[i]) {
                '{' -> obj()
                '[' -> arr()
                '"', '\'' -> str(s[i])
                else -> literal()
            }
        }

        fun obj(): JSONObject {
            i++
            val o = JSONObject()
            while (true) {
                tick(); ws()
                if (i >= s.length) return o          // cut off: keep what we have
                when (s[i]) {
                    '}' -> { i++; return o }
                    ',' -> { i++; continue }
                    ']' -> { return o }              // a stray bracket: let the parent deal with it
                }
                val key = if (s[i] == '"' || s[i] == '\'') str(s[i]) else bare()
                ws()
                if (i < s.length && s[i] == ':') i++
                ws()
                if (i >= s.length) return o
                val before = i
                val v = value()
                if (key.isNotEmpty()) o.put(key, v ?: JSONObject.NULL)
                if (i == before) i++                  // never stall
            }
        }

        fun arr(): JSONArray {
            i++
            val a = JSONArray()
            while (true) {
                tick(); ws()
                if (i >= s.length) return a
                when (s[i]) {
                    ']' -> { i++; return a }
                    ',' -> { i++; continue }
                    '}' -> return a
                }
                val before = i
                val v = value()
                if (v != null) a.put(v)
                if (i == before) i++
            }
        }

        fun str(q: Char): String {
            i++
            val sb = StringBuilder()
            while (i < s.length) {
                val c = s[i++]
                when {
                    c == '\\' && i < s.length -> when (val e = s[i++]) {
                        'n' -> sb.append('\n'); 't' -> sb.append('\t'); 'r' -> {}; 'b', 'f' -> {}
                        'u' -> { val h = s.substring(i, minOf(i + 4, s.length)); sb.append(h.toIntOrNull(16)?.toChar() ?: '?'); i += h.length }
                        else -> sb.append(e)
                    }
                    c == q -> return sb.toString()
                    else -> sb.append(c)
                }
            }
            return sb.toString()                      // cut off inside a string
        }

        fun bare(): String {
            val st = i
            while (i < s.length && (s[i].isLetterOrDigit() || s[i] == '_' || s[i] == '-')) i++
            return s.substring(st, i)
        }

        fun literal(): Any? {
            val st = i
            while (i < s.length && s[i] !in ",}] \n\r\t") i++
            val t = s.substring(st, i)
            return when {
                t.isEmpty() -> null
                t == "true" -> true
                t == "false" -> false
                t == "null" -> JSONObject.NULL
                t.toLongOrNull() != null -> t.toLong()
                t.toDoubleOrNull() != null -> t.toDouble()
                else -> t
            }
        }
    }
}

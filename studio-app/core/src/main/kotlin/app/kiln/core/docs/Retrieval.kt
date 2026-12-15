package app.kiln.core.docs

import kotlin.math.ln

data class Chunk(val index: Int, val label: String, val text: String)

/**
 * Splits documents into overlapping chunks and ranks them with BM25, so a question about a
 * long document sends only the relevant passages to the model (with their location for
 * citations) instead of truncating the document.
 */
object Retrieval {
    fun chunks(doc: DocText, size: Int = 1200, overlap: Int = 200): List<Chunk> {
        val out = ArrayList<Chunk>()
        for (s in doc.sections) {
            val t = s.text.trim()
            if (t.isEmpty()) continue
            var start = 0
            while (start < t.length) {
                var end = minOf(t.length, start + size)
                if (end < t.length) { val nl = t.lastIndexOf('\n', end); val sp = t.lastIndexOf(' ', end); val cut = maxOf(nl, sp); if (cut > start + size / 2) end = cut }
                out += Chunk(out.size, s.label, t.substring(start, end).trim())
                if (end >= t.length) break
                start = maxOf(end - overlap, start + 1)
            }
        }
        return out
    }

    private val stop = setOf("the", "a", "an", "and", "or", "of", "to", "in", "is", "are", "was", "what", "which", "who", "how", "does", "do", "for", "on", "with", "this", "that", "it", "be", "as", "by", "at", "from", "about")
    fun terms(s: String) = Regex("[\\p{L}\\p{N}]+").findAll(s.lowercase()).map { it.value }.filter { it.length > 1 && it !in stop }.toList()

    fun rank(chunks: List<Chunk>, query: String, k: Int = 6): List<Chunk> {
        val q = terms(query).distinct()
        if (q.isEmpty() || chunks.isEmpty()) return chunks.take(k)
        val docs = chunks.map { terms(it.text) }
        val avg = docs.sumOf { it.size }.toDouble() / docs.size
        val df = q.associateWith { t -> docs.count { t in it } }
        val k1 = 1.5; val b = 0.75
        val scored = chunks.mapIndexed { i, c ->
            val tf = docs[i].groupingBy { it }.eachCount()
            val score = q.sumOf { t ->
                val f = tf[t] ?: 0
                if (f == 0) 0.0 else {
                    val idf = ln(1 + (chunks.size - df.getValue(t) + 0.5) / (df.getValue(t) + 0.5))
                    idf * f * (k1 + 1) / (f + k1 * (1 - b + b * docs[i].size / avg))
                }
            }
            c to score
        }
        return scored.filter { it.second > 0 }.sortedByDescending { it.second }.take(k).map { it.first }.sortedBy { it.index }
            .ifEmpty { chunks.take(k) }
    }

    /** Context block for the prompt; each passage is numbered for citations. */
    fun context(chunks: List<Chunk>): String = chunks.joinToString("\n\n") { "[${it.index + 1}] (${it.label})\n${it.text}" }

    fun prompt(docTitle: String, question: String, passages: List<Chunk>, whole: Boolean): String = buildString {
        appendLine(if (whole) "Here is the document \"$docTitle\"." else "Here are the passages of \"$docTitle\" most relevant to the question, numbered.")
        appendLine("Answer from this text only. Cite passages like [3]. If the answer is not in the text, say so.")
        appendLine()
        appendLine(context(passages))
        appendLine()
        append("Question: ").append(question)
    }
}

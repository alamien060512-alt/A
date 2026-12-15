package app.kiln.core.workspace

/** One line of a diff: ' ' unchanged, '-' removed, '+' added. */
data class DiffLine(val op: Char, val text: String, val oldLine: Int?, val newLine: Int?)

/**
 * Line diff (LCS based) used to show every change the agent proposes before it is
 * written, and in the Git panel. Inputs over [MaxCells] cells fall back to
 * "replace everything", which is still correct, just less compact.
 */
object LineDiff {
    private const val MaxCells = 4_000_000L

    fun diff(old: String, new: String): List<DiffLine> {
        val a = if (old.isEmpty()) emptyList() else old.split('\n')
        val b = if (new.isEmpty()) emptyList() else new.split('\n')
        // Trim common prefix/suffix first: most edits are local.
        var pre = 0
        while (pre < a.size && pre < b.size && a[pre] == b[pre]) pre++
        var suf = 0
        while (suf < a.size - pre && suf < b.size - pre && a[a.size - 1 - suf] == b[b.size - 1 - suf]) suf++
        val out = ArrayList<DiffLine>()
        for (i in 0 until pre) out += DiffLine(' ', a[i], i + 1, i + 1)
        val am = a.subList(pre, a.size - suf); val bm = b.subList(pre, b.size - suf)
        if (am.size.toLong() * bm.size > MaxCells) {
            am.forEachIndexed { i, t -> out += DiffLine('-', t, pre + i + 1, null) }
            bm.forEachIndexed { j, t -> out += DiffLine('+', t, null, pre + j + 1) }
        } else {
            val n = am.size; val m = bm.size
            val lcs = Array(n + 1) { IntArray(m + 1) }
            for (i in n - 1 downTo 0) for (j in m - 1 downTo 0)
                lcs[i][j] = if (am[i] == bm[j]) lcs[i + 1][j + 1] + 1 else maxOf(lcs[i + 1][j], lcs[i][j + 1])
            var i = 0; var j = 0
            while (i < n || j < m) {
                when {
                    i < n && j < m && am[i] == bm[j] -> { out += DiffLine(' ', am[i], pre + i + 1, pre + j + 1); i++; j++ }
                    // Removals first on ties, like `diff -u`.
                    i < n && (j == m || lcs[i + 1][j] >= lcs[i][j + 1]) -> { out += DiffLine('-', am[i], pre + i + 1, null); i++ }
                    else -> { out += DiffLine('+', bm[j], null, pre + j + 1); j++ }
                }
            }
        }
        for (k in 0 until suf) {
            val ai = a.size - suf + k; val bi = b.size - suf + k
            out += DiffLine(' ', a[ai], ai + 1, bi + 1)
        }
        return out
    }

    /** Only changed lines plus [context] lines around them; null entries mark skipped runs. */
    fun hunks(lines: List<DiffLine>, context: Int = 3): List<DiffLine?> {
        val keep = BooleanArray(lines.size)
        lines.forEachIndexed { i, l -> if (l.op != ' ') for (k in maxOf(0, i - context)..minOf(lines.size - 1, i + context)) keep[k] = true }
        val out = ArrayList<DiffLine?>()
        var skipped = false
        lines.forEachIndexed { i, l -> if (keep[i]) { out += l; skipped = false } else if (!skipped) { out += null; skipped = true } }
        return out
    }

    fun stats(lines: List<DiffLine>): Pair<Int, Int> = lines.count { it.op == '+' } to lines.count { it.op == '-' }
}

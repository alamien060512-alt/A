package app.kiln.core.chat

/**
 * Conversation branching. Messages form a tree (an edit or a regeneration
 * adds a sibling); the visible thread is the path from the root to the active leaf.
 */
class MessageTree<T>(items: List<T>, private val id: (T) -> String, private val parent: (T) -> String?, private val time: (T) -> Long) {
    private val byId = items.associateBy(id)
    private val children: Map<String?, List<T>> = items.groupBy(parent).mapValues { (_, v) -> v.sortedBy(time) }

    fun get(messageId: String): T? = byId[messageId]

    /** Path root..leaf. An unknown leaf falls back to the newest leaf. */
    fun thread(leafId: String?): List<T> {
        var cur = leafId?.let(byId::get) ?: newestLeaf() ?: return emptyList()
        val out = ArrayList<T>()
        val seen = HashSet<String>()
        while (seen.add(id(cur))) {
            out += cur
            cur = parent(cur)?.let(byId::get) ?: break
        }
        return out.reversed()
    }

    fun siblings(messageId: String): List<T> = byId[messageId]?.let { children[parent(it)] } ?: emptyList()

    /** The most recent leaf under [messageId] (itself if it has no children). */
    fun latestLeafUnder(messageId: String): String {
        var cur = messageId
        while (true) cur = id(children[cur]?.maxByOrNull(time) ?: return cur)
    }

    private fun newestLeaf(): T? = byId.values.filter { children[id(it)].isNullOrEmpty() }.maxByOrNull(time)
}

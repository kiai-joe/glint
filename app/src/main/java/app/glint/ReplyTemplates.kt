package app.glint

/** Pure helpers for the canned replies shown above the reply box. */
object ReplyTemplates {
    const val MAX = 5

    /** One trimmed line: line breaks and tabs from imports are folded into spaces. */
    fun cleanLine(value: String): String =
        value.replace('\r', ' ').replace('\n', ' ').replace('\t', ' ').trim()

    /** Non-empty replies in order, at most [MAX]. */
    fun clean(values: List<String>): List<String> =
        values.asSequence().map(::cleanLine).filter { it.isNotEmpty() }.take(MAX).toList()

    /** Moves the reply at [from] to [to], leaving the list unchanged for invalid or same positions. */
    fun move(values: List<String>, from: Int, to: Int): List<String> {
        if (from !in values.indices || to !in values.indices || from == to) return values.toList()
        val out = values.toMutableList()
        out.add(to, out.removeAt(from))
        return out
    }

    fun canAdd(values: List<String>): Boolean = values.size < MAX

    /** Adds an empty slot for a new reply while there is room. */
    fun add(values: List<String>): List<String> =
        if (canAdd(values)) values + "" else values.toList()

    /** Removes one reply, but always keeps at least one row in the editor. */
    fun remove(values: List<String>, index: Int): List<String> {
        if (index !in values.indices || values.size <= 1) return values.toList()
        return values.filterIndexed { i, _ -> i != index }
    }
}

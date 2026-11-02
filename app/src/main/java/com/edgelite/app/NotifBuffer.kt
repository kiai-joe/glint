package com.edgelite.app

import android.app.PendingIntent

object NotifBuffer {
    data class Row(
        val key: String,
        val pkg: String,
        val title: String,
        val text: String,
        val at: Long,
        val pi: PendingIntent?
    )

    private val buf = LinkedHashMap<String, MutableList<Row>>()

    @Synchronized
    fun push(row: Row) {
        val list = buf.getOrPut(row.pkg) { mutableListOf() }
        list.removeAll { it.key == row.key }
        list.add(0, row)
        if (list.size > 12) list.removeAt(list.size - 1)
    }

    @Synchronized
    fun rows(pkg: String): List<Row> = buf[pkg]?.toList() ?: emptyList()

    @Synchronized
    fun drop(row: Row) {
        buf[row.pkg]?.removeAll { it.key == row.key }
    }

    @Synchronized
    fun clear(pkg: String) {
        buf.remove(pkg)
    }
}

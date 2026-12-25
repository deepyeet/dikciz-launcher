package org.fossify.home.dikciz.drawer

/**
 * PL-4.6: where an arrow key takes the marked row. Grid cells
 * form visual rows of [columns]; headers and full-width rows
 * break them. Pure.
 */
internal object DrawerMarkNavigation {
    enum class Move { Up, Down, Previous, Next }

    /** New marked position, or [current] when there is nowhere to go. */
    fun target(
        items: List<DrawerItem>,
        columns: Int,
        current: Int,
        move: Move,
    ): Int {
        val rows = rows(items, columns.coerceAtLeast(1))
        val flat = rows.flatten()
        if (flat.isEmpty()) return current
        val index = flat.indexOf(current)
        if (index < 0) {
            return if (move == Move.Down || move == Move.Next) flat.first() else current
        }
        return when (move) {
            Move.Previous -> flat[(index - 1).coerceAtLeast(0)]
            Move.Next -> flat[(index + 1).coerceAtMost(flat.lastIndex)]
            Move.Up, Move.Down -> {
                val row = rows.indexOfFirst { current in it }
                val column = rows[row].indexOf(current)
                val next = rows.getOrNull(row + if (move == Move.Down) 1 else -1)
                    ?: return current
                next[column.coerceAtMost(next.lastIndex)]
            }
        }
    }

    private fun rows(items: List<DrawerItem>, columns: Int): List<List<Int>> {
        val rows = mutableListOf<MutableList<Int>>()
        var open: MutableList<Int>? = null
        items.forEachIndexed { position, item ->
            if (item is DrawerItem.AppEntry && item.grid) {
                val row = open?.takeIf { it.size < columns }
                    ?: mutableListOf<Int>().also {
                        rows.add(it)
                        open = it
                    }
                row.add(position)
            } else {
                open = null
                if (item.actionable) rows.add(mutableListOf(position))
            }
        }
        return rows
    }
}

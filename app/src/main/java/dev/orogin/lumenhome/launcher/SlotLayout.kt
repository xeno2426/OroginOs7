package dev.orogin.lumenhome.launcher

/** Slots 0..19 are the grid, 20..23 the dock. */
class SlotLayout(text: String = "") {
    private val slots = arrayOfNulls<String>(SIZE)

    init {
        text.lineSequence().forEach { line ->
            val slot = line.substringBefore(' ').toIntOrNull()
            val app = line.substringAfter(' ', "")
            if (slot != null && slot in 0 until SIZE && app.isNotEmpty()) slots[slot] = app
        }
    }

    operator fun get(slot: Int): String? = slots[slot]

    fun add(app: String): Boolean {
        if (app in slots) return false
        val free = (0 until GRID).firstOrNull { slots[it] == null } ?: return false
        slots[free] = app
        return true
    }

    fun move(from: Int, to: Int) {
        val other = slots[to]
        slots[to] = slots[from]
        slots[from] = other
    }

    fun remove(slot: Int) {
        slots[slot] = null
    }

    fun removePackage(name: String) {
        for (i in 0 until SIZE) if (slots[i]?.startsWith("$name/") == true) slots[i] = null
    }

    fun encode(): String =
        slots.indices.filter { slots[it] != null }.joinToString("\n") { "$it ${slots[it]}" }

    companion object {
        const val COLUMNS = 4
        const val ROWS = 5
        const val GRID = COLUMNS * ROWS
        const val SIZE = GRID + COLUMNS
    }
}

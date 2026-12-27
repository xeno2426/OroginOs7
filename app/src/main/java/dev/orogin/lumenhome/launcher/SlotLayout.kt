package dev.orogin.lumenhome.launcher

/** Slots 0..19 are the grid, 20..23 the dock. A folder is several apps joined by '|'. */
class SlotLayout(text: String = "") {
    private val slots = arrayOfNulls<String>(SIZE)

    init {
        text.lineSequence().forEach { line ->
            val slot = line.substringBefore(' ').toIntOrNull()
            val value = line.substringAfter(' ', "")
            if (slot != null && slot in 0 until SIZE && value.isNotEmpty()) slots[slot] = value
        }
    }

    operator fun get(slot: Int): String? = slots[slot]

    /** Puts an app from the drawer on [slot], moving it if it is already on home. */
    fun place(app: String, slot: Int) {
        if (app in apps(slot) || apps(slot).size >= 9) return
        for (i in 0 until SIZE) if (app in apps(i)) put(i, apps(i) - app)
        put(slot, apps(slot) + app)
    }
    fun apps(slot: Int): List<String> = slots[slot]?.split('|') ?: emptyList()

    private fun put(slot: Int, apps: List<String>) {
        slots[slot] = apps.joinToString("|").ifEmpty { null }
    }

    fun add(app: String): Boolean {
        if ((0 until SIZE).any { app in apps(it) }) return false
        val free = (0 until GRID).firstOrNull { slots[it] == null } ?: return false
        slots[free] = app
        return true
    }

    /** One app dropped on an app or folder joins it; otherwise the two slots swap. */
    fun move(from: Int, to: Int) {
        if (from == to) return
        val dragged = apps(from)
        val target = apps(to)
        if (dragged.size == 1 && target.isNotEmpty() && target.size < 9) {
            put(to, target + dragged)
            slots[from] = null
        } else {
            val other = slots[to]
            slots[to] = slots[from]
            slots[from] = other
        }
    }

    fun takeOut(slot: Int, app: String) {
        val free = (0 until GRID).firstOrNull { slots[it] == null } ?: return
        slots[free] = app
        put(slot, apps(slot) - app)
    }

    fun remove(slot: Int) {
        slots[slot] = null
    }

    fun removePackage(name: String) {
        for (i in 0 until SIZE) put(i, apps(i).filterNot { it.startsWith("$name/") })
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

package dev.orogin.lumenhome.launcher

class Card(val type: String, val w: Int, val h: Int)

/** Slots 0..19 are the grid, 20..23 the dock. Folders join apps with '|'; cards are "#type#w#h". */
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

    fun widget(slot: Int): Card? {
        val parts = slots[slot]?.takeIf { it.startsWith("#") }?.split('#') ?: return null
        return Card(parts[1], parts[2].toInt(), parts[3].toInt())
    }

    fun apps(slot: Int): List<String> =
        slots[slot]?.takeIf { !it.startsWith("#") }?.split('|') ?: emptyList()

    /** The slot holding whatever covers [slot]. */
    private fun anchor(slot: Int): Int = (0 until GRID).firstOrNull {
        val card = widget(it)
        card != null && slot < GRID &&
            slot % COLUMNS in it % COLUMNS until it % COLUMNS + card.w &&
            slot / COLUMNS in it / COLUMNS until it / COLUMNS + card.h
    } ?: slot

    fun fits(slot: Int, w: Int, h: Int, ignore: Int = -1): Boolean {
        if (slot >= GRID || slot % COLUMNS + w > COLUMNS || slot / COLUMNS + h > ROWS) return false
        return (0 until h).all { row ->
            (0 until w).all { col ->
                val owner = anchor(slot + row * COLUMNS + col)
                owner == ignore || slots[owner] == null
            }
        }
    }

    private fun freeSlot(w: Int = 1, h: Int = 1) = (0 until GRID).firstOrNull { fits(it, w, h) }

    private fun put(slot: Int, apps: List<String>) {
        slots[slot] = apps.joinToString("|").ifEmpty { null }
    }

    fun add(app: String): Boolean {
        if ((0 until SIZE).any { app in apps(it) }) return false
        val free = freeSlot() ?: return false
        slots[free] = app
        return true
    }

    fun addWidget(type: String): Boolean {
        val free = freeSlot(2, 1) ?: return false
        slots[free] = "#$type#2#1"
        return true
    }

    fun placeWidget(type: String, target: Int, w: Int = 2, h: Int = 1): Boolean {
        if (!fits(target, w, h)) return false
        slots[target] = "#$type#$w#$h"
        return true
    }

    fun setBounds(from: Int, to: Int, w: Int, h: Int) {
        val card = widget(from) ?: return
        if (!fits(to, w, h, from)) return
        slots[from] = null
        slots[to] = "#${card.type}#$w#$h"
    }

    fun resize(slot: Int): Boolean {
        val card = widget(slot) ?: return false
        val sizes = listOf(2 to 1, 2 to 2, 4 to 2)
        val current = sizes.indexOf(card.w to card.h)
        for (step in 1 until sizes.size) {
            val (w, h) = sizes[(current + step) % sizes.size]
            if (fits(slot, w, h, slot)) {
                slots[slot] = "#${card.type}#$w#$h"
                return true
            }
        }
        return false
    }

    fun move(from: Int, target: Int) {
        val card = widget(from)
        if (card != null) {
            if (target != from && fits(target, card.w, card.h, from)) {
                slots[target] = slots[from]
                slots[from] = null
            }
            return
        }
        val to = anchor(target)
        if (from == to || widget(to) != null) return
        val dragged = apps(from)
        val existing = apps(to)
        if (dragged.size == 1 && existing.isNotEmpty() && existing.size < 9) {
            put(to, existing + dragged)
            slots[from] = null
        } else {
            val other = slots[to]
            slots[to] = slots[from]
            slots[from] = other
        }
    }

    fun place(app: String, target: Int) {
        val slot = anchor(target)
        if (widget(slot) != null || app in apps(slot) || apps(slot).size >= 9) return
        for (i in 0 until SIZE) if (app in apps(i)) put(i, apps(i) - app)
        put(slot, apps(slot) + app)
    }

    fun takeOut(slot: Int, app: String) {
        val free = freeSlot() ?: return
        slots[free] = app
        put(slot, apps(slot) - app)
    }

    fun remove(slot: Int) {
        slots[slot] = null
    }

    fun removePackage(name: String) {
        for (i in 0 until SIZE) if (widget(i) == null) put(i, apps(i).filterNot { it.startsWith("$name/") })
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

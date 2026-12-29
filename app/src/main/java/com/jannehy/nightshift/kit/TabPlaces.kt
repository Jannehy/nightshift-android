package com.jannehy.nightshift.kit

/**
 * Where the tabs stand in the bar and how far each one's capsule reaches to
 * either side, in pixels. [type]: the names' size, less than 1 where there is
 * no room for them otherwise.
 */
internal class TabPlaces(val middles: List<Float>, val halves: List<Float>, val type: Float)

/**
 * How far a capsule ends before the next tab's name, in dp: 1 behind its edge, as measured on an iPhone. The
 * capsule is round there already, so the letters themselves stay a good 2 dp clear of it.
 */
private const val CLEAR = -1f

/** Beside a symbol the capsule has its full width: this much stays free there. The widest symbol of the bar. */
private const val BESIDE_SYMBOL = 2f
private const val SYMBOL = 26f

/** The least it reaches past its own name, and the most; what a short name counts as. */
private const val PAST_LEAST = 9f
private const val PAST_MOST = 21f
private const val SHORT = 36f

/**
 * iOS' places – [wish], the capsules' widths, and [parts], the middles from
 * the first tab's to the last one's – where they keep every capsule clear of
 * its neighbours' names. Apple lets the two overlap where the names are long
 * or the phone is narrow; here the room between the names is shared out
 * evenly then: every capsule reaches equally far past its own name and ends
 * at the next one's edge ([CLEAR]). [end]: how far the outer ones stay from the
 * bar's ends.
 */
internal fun tabPlaces(names: List<Float>, wish: List<Float>, parts: List<Float>, width: Float, end: Float, dp: Float): TabPlaces {
    val count = names.size
    if (count < 2) return TabPlaces(names.map { width / 2 }, wish.map { minOf(it, width - 2 * end) / 2 }, 1f)
    val taken = names.map { maxOf(it, (SYMBOL + 2 * (BESIDE_SYMBOL - CLEAR)) * dp) }
    val firstAt = end + wish.first() / 2
    val lastAt = width - end - wish.last() / 2
    val middles = parts.map { firstAt + (lastAt - firstAt) * it }
    val halves = middles.mapIndexed { i, at -> minOf(wish[i] / 2, at - end, width - end - at) }
    val clear = (1 until count).all { i ->
        val apart = middles[i] - middles[i - 1]
        apart - halves[i] - taken[i - 1] / 2 >= CLEAR * dp && apart - halves[i - 1] - taken[i] / 2 >= CLEAR * dp
    }
    if (clear) return TabPlaces(middles, halves, 1f)

    val room = width - 2 * end - (count - 1) * CLEAR * dp
    fun past(widths: List<Float>) = (room - widths.sum()) / (count + 1)
    var type = 1f
    var slots = taken.map { maxOf(it, SHORT * dp) }
    if (past(slots) < PAST_LEAST * dp) slots = taken
    if (past(slots) < PAST_LEAST * dp) {
        type = ((room - (count + 1) * PAST_LEAST * dp) / names.sum()).coerceIn(0.75f, 1f)
        slots = names.map { it * type }
    }
    val past = past(slots).coerceIn(0f, PAST_MOST * dp)
    val gap = (width - 2 * end - 2 * past - slots.sum()) / (count - 1)
    var at = end + past
    return TabPlaces(slots.map { slot -> (at + slot / 2).also { at += slot + gap } }, slots.map { it / 2 + past }, type)
}

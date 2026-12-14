package app.snackshot.logmeal

import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * One item LogMeal segmented, in shares of the photo: [cx], [cy] are its box center (0..1 from the
 * top left), [area] the share of the photo its box covers.
 */
internal data class SegmentedItem(
    val position: Int,
    val name: String,
    val prob: Double,
    val cx: Double,
    val cy: Double,
    val area: Double,
    val isDrink: Boolean,
)

/**
 * Which segmented items make up the meal in the photo. Measured on pilot photos (December 2026):
 * taking the most probable item anywhere let a corner item win by 0.01 (fries at the edge over a
 * cola can in the middle), and a plate of egg, bacon and salad became "fried egg" alone.
 *
 * 1. The **main item** scores probability × √area × centrality, so a large item in the middle
 *    beats a small one at the edge with about the same probability.
 * 2. **Plate items** are the other items that are large enough ([MIN_AREA]), not at the very edge
 *    ([EDGE]), likely enough ([MIN_PROB]), and not a drink unless the main item is one: they are
 *    on the plate and are logged with it. Specks and items at the border are left out, because
 *    LogMeal gives every item a full standard portion (a 2 % corner speck became 503 g).
 */
internal object PlateSelection {
    const val MIN_AREA = 0.05
    const val EDGE = 0.05
    const val MIN_PROB = 0.3

    /** The main item first, then the plate items by size; empty when nothing was recognized. */
    fun select(items: List<SegmentedItem>): List<SegmentedItem> {
        val main = items.maxByOrNull(::score) ?: return emptyList()
        val others = items.filter { it !== main && it.isOnPlate() && (!it.isDrink || main.isDrink) }
            .sortedByDescending { it.area }
        return listOf(main) + others
    }

    fun score(item: SegmentedItem): Double = item.prob * sqrt(item.area.coerceAtLeast(0.0)) * centrality(item)

    /** 1 in the middle of the photo, falling to 0.2 in a corner. */
    private fun centrality(item: SegmentedItem): Double {
        val distance = hypot(item.cx - 0.5, item.cy - 0.5) / MAX_DISTANCE
        return (1.0 - distance).coerceAtLeast(0.2)
    }

    private fun SegmentedItem.isOnPlate() = area >= MIN_AREA && prob >= MIN_PROB && cx in EDGE..(1 - EDGE) && cy in EDGE..(1 - EDGE)

    private val MAX_DISTANCE = hypot(0.5, 0.5)
}

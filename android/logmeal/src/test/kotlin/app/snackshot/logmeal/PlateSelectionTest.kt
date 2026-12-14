package app.snackshot.logmeal

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class PlateSelectionTest {
    private fun item(name: String, prob: Double, cx: Double, cy: Double, area: Double, drink: Boolean = false, position: Int = 1) =
        SegmentedItem(position, name, prob, cx, cy, area, drink)

    @Test
    fun `size and position count, not only probability`() {
        val big = item("boiled potatoes", 0.41, 0.56, 0.35, 0.61)
        val small = item("potatoes with garlic", 0.76, 0.30, 0.56, 0.11, position = 2)

        assertEquals(big, PlateSelection.select(listOf(small, big)).first())
    }

    @Test
    fun `specks, the edge of the photo and drinks beside a meal are left out`() {
        val main = item("fried egg", 0.76, 0.59, 0.44, 0.28)
        val bacon = item("bacon", 0.55, 0.80, 0.16, 0.11, position = 2)
        val speck = item("ratatouille", 0.46, 0.06, 0.08, 0.02, position = 3)
        val edge = item("bread", 0.60, 0.98, 0.50, 0.20, position = 4)
        val water = item("water", 0.63, 0.63, 0.30, 0.09, drink = true, position = 5)
        val unsure = item("onion", 0.20, 0.50, 0.60, 0.10, position = 6)

        assertEquals(listOf(main, bacon), PlateSelection.select(listOf(speck, main, edge, water, bacon, unsure)))
    }

    @Test
    fun `nothing found means nothing selected`() {
        assertEquals(emptyList<SegmentedItem>(), PlateSelection.select(emptyList()))
    }
}

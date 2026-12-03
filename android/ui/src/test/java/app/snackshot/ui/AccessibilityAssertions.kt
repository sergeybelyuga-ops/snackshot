package app.snackshot.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.unit.Density
import org.junit.Assert.fail

/** Material's minimum touch target (doc 10 §5.1). */
private const val MIN_TOUCH_DP = 48f

/**
 * Every clickable node on screen has something TalkBack can read (its own or merged text,
 * content description, or state) and touch bounds of at least 48 × 48 dp. Collects all problems
 * so one run lists them all.
 */
fun SemanticsNodeInteractionsProvider.assertActionsAccessible(screen: String) {
    val nodes = onAllNodes(hasClickAction()).fetchSemanticsNodes(atLeastOneRootRequired = false)
    val problems = nodes.mapNotNull { node -> problem(node) }
    if (problems.isNotEmpty()) fail("$screen:\n" + problems.joinToString("\n") { "  - $it" })
}

private fun problem(node: SemanticsNode): String? {
    val config = node.config
    val text = config.getOrNull(SemanticsProperties.Text)?.joinToString(" ").orEmpty()
    val description = config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ").orEmpty()
    val clickLabel = config.getOrNull(SemanticsActions.OnClick)?.label.orEmpty()
    val state = config.getOrNull(SemanticsProperties.StateDescription).orEmpty()
    val label = listOf(text, description, clickLabel, state).firstOrNull { it.isNotBlank() }
    val density: Density = node.layoutInfo.density
    val bounds = node.touchBoundsInRoot
    val width = with(density) { bounds.width.toDp().value }
    val height = with(density) { bounds.height.toDp().value }
    val name = label ?: "<no label>"
    // Scrolled out of view: checked when the walk scrolls to it.
    if (bounds.width <= 0f || bounds.height <= 0f) return null
    return when {
        label == null -> "a clickable element without a label at $bounds"
        width < MIN_TOUCH_DP - 0.5f || height < MIN_TOUCH_DP - 0.5f -> "\"$name\" touch target is ${width.toInt()} × ${height.toInt()} dp"
        else -> null
    }
}

package app.snackshot.ui.home

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.snackshot.domain.settings.EntryMethod
import app.snackshot.ui.R
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** The ways to log a meal, in carousel order (doc 10 §4.4): Take a photo, Search food, Gallery, Manual add. */
enum class EntryAction(@StringRes val label: Int, @DrawableRes val icon: Int, val method: EntryMethod) {
    TAKE_PHOTO(R.string.home_entry_photo, R.drawable.ic_photo_camera, EntryMethod.TAKE_PHOTO),
    SEARCH_FOOD(R.string.home_entry_search, R.drawable.ic_search, EntryMethod.SEARCH_FOOD),
    GALLERY(R.string.home_entry_gallery, R.drawable.ic_photo_library, EntryMethod.GALLERY),
    MANUAL_ADD(R.string.home_entry_manual, R.drawable.ic_edit_note, EntryMethod.MANUAL_ADD),
    ;

    companion object {
        fun of(method: EntryMethod): EntryAction = entries.first { it.method == method }
    }
}

/** A hold-and-slide gesture in progress: where it started, where the finger is, what it points at. */
private data class Joystick(val base: Offset, val finger: Offset, val start: Int, val offset: Int)

/**
 * The meal-entry carousel (doc 10 §4.4), in the thumb zone: the current action in front, the
 * others stacked behind it. It starts on [default], the action chosen last (F-35). A tap on the front
 * action starts it.
 *
 * Holding it (or sliding from it) fans the actions out on an arc to the left of the finger, where
 * the finger doesn't cover them, and puts a joystick ring under the finger: the previous action
 * above it, the current one up-left, then the next ones to the left and down-left. Sliding toward an action
 * (up for the previous, down for the next) points at it; lifting the finger there chooses it: it
 * becomes the front one, is remembered through [onChoose], and starts at once. Lifting the finger
 * in the dead zone, back where the hold started, changes nothing. TalkBack users get "Switch to …" actions, which
 * are remembered the same way; a double tap then starts the action.
 */
@Composable
fun EntryDock(
    enabled: Boolean,
    busy: Boolean,
    onAction: (EntryAction) -> Unit,
    modifier: Modifier = Modifier,
    default: EntryAction = EntryAction.TAKE_PHOTO,
    onChoose: (EntryAction) -> Unit = {},
) {
    val actions = EntryAction.entries
    val n = actions.size
    var index by rememberSaveable(default) { mutableIntStateOf(default.ordinal) }
    val choose by rememberUpdatedState { i: Int ->
        index = i
        onChoose(actions[i])
    }
    var joystick by remember { mutableStateOf<Joystick?>(null) }
    // Keeps the arc in place while it folds back into the stack.
    var shown by remember { mutableStateOf<Joystick?>(null) }
    joystick?.let { shown = it }
    val fan by animateFloatAsState(
        targetValue = if (joystick != null) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = 420f),
        label = "fan",
    )

    val current = actions[index]
    val active by rememberUpdatedState(enabled && !busy)
    val launch by rememberUpdatedState { onAction(actions[index]) }
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val deadZone = with(density) { DEAD_ZONE.toPx() }
    val center = with(density) { Offset(DOCK_WIDTH.toPx() / 2, DOCK_HEIGHT.toPx() / 2) }
    val button = with(density) { Rect(center, BUTTON.toPx() / 2 + 8.dp.toPx()) }

    val label = stringResource(current.label)
    val toPrevious = stringResource(R.string.home_entry_switch_to, stringResource(actions[(index - 1 + n) % n].label))
    val toNext = stringResource(R.string.home_entry_switch_to, stringResource(actions[(index + 1) % n].label))
    val hint = stringResource(R.string.home_entry_hint)

    Box(
        modifier = modifier
            .width(DOCK_WIDTH)
            .height(DOCK_HEIGHT)
            .alpha(if (enabled) 1f else 0.6f)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (!active || !button.contains(down.position)) return@awaitEachGesture
                    down.consume()
                    var last = down.position
                    var outcome = Outcome.HOLD
                    withTimeoutOrNull(HOLD_MS) {
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                            if (change == null) {
                                outcome = Outcome.CANCEL
                                return@withTimeoutOrNull
                            }
                            last = change.position
                            if (!change.pressed) {
                                outcome = Outcome.TAP
                                return@withTimeoutOrNull
                            }
                            if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                                outcome = Outcome.SLIDE
                                return@withTimeoutOrNull
                            }
                        }
                    }
                    when (outcome) {
                        Outcome.TAP -> launch()
                        Outcome.CANCEL -> Unit
                        Outcome.HOLD, Outcome.SLIDE -> {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            var stick = Joystick(down.position, last, index, pointAt(last - down.position, deadZone))
                            joystick = stick
                            while (true) {
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break
                                change.consume()
                                val offset = pointAt(change.position - down.position, deadZone)
                                if (offset != stick.offset) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                stick = stick.copy(finger = change.position, offset = offset)
                                joystick = stick
                            }
                            joystick = null
                            // Lifted in the dead zone, under the ring's center: nothing was chosen.
                            if (!inDeadZone(stick.finger - down.position, deadZone)) {
                                choose((stick.start + stick.offset + n) % n)
                                if (active) launch()
                            }
                        }
                    }
                }
            },
    ) {
        val stick = shown
        val opacity = fan.coerceIn(0f, 1f)
        if (stick != null && opacity > 0f) JoystickRing(stick, opacity)

        val open = joystick
        actions.forEachIndexed { i, action ->
            val stackRel = relative(i, index, n)
            val arcRel = relative(i, stick?.start ?: index, n)
            val front = stackRel == 0
            val pointed = if (open != null) arcRel == open.offset else front
            // At rest: one card; the others wait hidden right behind it, and its folded corner says there are more.
            val rest = center
            val fanned = if (stick != null) with(density) { stick.base + arcSlot(arcRel, ARC_RADIUS.toPx()) } else rest
            val t = fan.coerceAtLeast(0f)
            val at = rest + (fanned - rest) * t
            val scale = mix(if (front) 1f else STACK_SCALE, if (pointed) 1f else ARC_SCALE, t)

            Placed(at, BUTTON, BUTTON, anchorEnd = false, modifier = Modifier.zIndex(if (front) 2f else 1f)) {
                DockAction(
                    action = action,
                    highlighted = pointed,
                    busy = busy && front && open == null,
                    fold = if (front) 1f - t else 0f,
                    modifier = Modifier
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                        }
                        .then(
                            if (front) {
                                Modifier.semantics {
                                    contentDescription = "$label. $hint"
                                    role = Role.Button
                                    if (!(enabled && !busy)) disabled()
                                    onClick {
                                        if (active) launch()
                                        active
                                    }
                                    customActions = listOf(
                                        CustomAccessibilityAction(toPrevious) {
                                            choose((index - 1 + n) % n)
                                            true
                                        },
                                        CustomAccessibilityAction(toNext) {
                                            choose((index + 1) % n)
                                            true
                                        },
                                    )
                                }
                            } else {
                                Modifier.clearAndSetSemantics { }
                            },
                        ),
                )
            }
            // The pointed action's name, to the left of its card.
            if (stick != null && pointed && opacity > 0f) {
                val labelAt = with(density) { Offset(at.x - BUTTON.toPx() / 2 - 8.dp.toPx(), at.y) }
                Placed(labelAt, LABEL_WIDTH, LABEL_HEIGHT, anchorEnd = true, modifier = Modifier.zIndex(3f)) {
                    ActionLabel(stringResource(action.label), opacity)
                }
            }
        }
    }
}

private enum class Outcome { TAP, HOLD, SLIDE, CANCEL }

/** -1 for the action before [index], 0 for it, 1, 2… for the ones after. */
private fun relative(i: Int, index: Int, n: Int) = (i - index + n + 1) % n - 1

private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t

/** The direction of the action at [rel] from the finger, in degrees counterclockwise from the right. */
private fun arcAngle(rel: Int) = ARC_START_DEG + (rel + 1) * ARC_STEP_DEG

/**
 * Where the action at [rel] sits on the arc around the finger: the previous one above it, the
 * current one up-left, the next ones left and down-left, clear of the navigation bar.
 */
private fun arcSlot(rel: Int, radius: Float): Offset {
    val angle = Math.toRadians(arcAngle(rel))
    return Offset((radius * cos(angle)).toFloat(), (-radius * sin(angle)).toFloat())
}

private fun inDeadZone(d: Offset, deadZone: Float) = d.getDistance() < deadZone

/** What a slide of [d] points at: the action whose direction is closest, or the current one inside the dead zone. */
private fun pointAt(d: Offset, deadZone: Float): Int {
    if (d.getDistance() < deadZone) return 0
    val toward = Math.toDegrees(atan2(-d.y, d.x).toDouble())
    return (-1..EntryAction.entries.size - 2).minBy { rel ->
        val diff = abs(toward - arcAngle(rel)) % 360.0
        minOf(diff, 360.0 - diff)
    }
}

/** The ring that stays where the hold started, and the knob that follows the finger inside it. */
@Composable
private fun JoystickRing(stick: Joystick, opacity: Float) {
    val density = LocalDensity.current
    val knobTravel = with(density) { (JOY_RING - JOY_KNOB).toPx() / 2 }
    val primary = MaterialTheme.colorScheme.primary
    Placed(stick.base, JOY_RING, JOY_RING, anchorEnd = false) {
        Box(
            Modifier
                .size(JOY_RING)
                .graphicsLayer {
                    alpha = opacity
                    scaleX = 0.6f + 0.4f * opacity
                    scaleY = 0.6f + 0.4f * opacity
                }
                .clip(CircleShape)
                .background(primary.copy(alpha = 0.12f))
                .border(2.dp, primary.copy(alpha = 0.7f), CircleShape)
                .clearAndSetSemantics { },
        )
    }
    val delta = (stick.finger - stick.base).let { d ->
        val length = d.getDistance()
        if (length > knobTravel) d * (knobTravel / length) else d
    }
    Placed(stick.base + delta, JOY_KNOB, JOY_KNOB, anchorEnd = false) {
        Box(
            Modifier
                .size(JOY_KNOB)
                .alpha(opacity)
                .clip(CircleShape)
                .background(primary.copy(alpha = 0.45f))
                .clearAndSetSemantics { },
        )
    }
}

/**
 * One action card: primary when it is the front (or pointed-at) one, a tonal card otherwise. [fold]
 * (0..1) turns down its bottom-right corner like a page, the sign that more actions lie behind it.
 */
@Composable
private fun DockAction(action: EntryAction, highlighted: Boolean, busy: Boolean, fold: Float, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val container by animateColorAsState(if (highlighted) scheme.primary else scheme.surfaceContainerHighest, tween(120), label = "card")
    val content by animateColorAsState(if (highlighted) scheme.onPrimary else scheme.onSurfaceVariant, tween(120), label = "icon")
    val foldSize = with(LocalDensity.current) { FOLD.toPx() } * fold.coerceIn(0f, 1f)
    val flap = scheme.primaryContainer
    val crease = scheme.onPrimaryContainer.copy(alpha = 0.35f)
    Surface(
        shape = FoldedCornerShape(with(LocalDensity.current) { 18.dp.toPx() }, foldSize),
        color = container,
        contentColor = content,
        shadowElevation = if (highlighted) 6.dp else 3.dp,
        modifier = modifier.size(BUTTON),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.drawWithContent {
                drawContent()
                if (foldSize > 0.5f) {
                    // The turned-down flap: a triangle on the cut corner, lighter, with its crease along the cut.
                    val w = size.width
                    val h = size.height
                    val flapPath = Path().apply {
                        moveTo(w - foldSize, h)
                        lineTo(w - foldSize, h - foldSize)
                        lineTo(w, h - foldSize)
                        close()
                    }
                    drawPath(flapPath, flap)
                    drawLine(crease, Offset(w - foldSize, h), Offset(w, h - foldSize), 1.dp.toPx())
                }
            },
        ) {
            if (busy) {
                CircularProgressIndicator(Modifier.size(28.dp), color = content, strokeWidth = 3.dp)
            } else {
                Icon(painterResource(action.icon), contentDescription = null, modifier = Modifier.size(28.dp))
            }
        }
    }
}

/** The pointed action's name in a small inverse pill, right-aligned in its slot. */
@Composable
private fun ActionLabel(text: String, opacity: Float) {
    Box(Modifier.size(LABEL_WIDTH, LABEL_HEIGHT), contentAlignment = Alignment.CenterEnd) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.inverseSurface,
            contentColor = MaterialTheme.colorScheme.inverseOnSurface,
            shadowElevation = 4.dp,
            modifier = Modifier.alpha(opacity).clearAndSetSemantics { },
        ) {
            Text(
                text,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
    }
}

/**
 * Places [content] of a fixed size at [at] in the dock's coordinates, centered on it, or with its
 * right edge on it when [anchorEnd]. Takes no space itself, so it may draw outside the dock.
 */
@Composable
private fun Placed(at: Offset, width: Dp, height: Dp, anchorEnd: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(
        modifier.layout { measurable, _ ->
            val w = width.roundToPx()
            val h = height.roundToPx()
            val placeable = measurable.measure(Constraints(maxWidth = w, maxHeight = h))
            layout(0, 0) {
                val x = if (anchorEnd) at.x.roundToInt() - w else at.x.roundToInt() - w / 2
                placeable.place(x, at.y.roundToInt() - h / 2)
            }
        },
    ) { content() }
}

internal val DOCK_WIDTH = 64.dp
internal val DOCK_HEIGHT = 104.dp
private val BUTTON = 60.dp
private val JOY_RING = 88.dp
private val JOY_KNOB = 40.dp

/** The cards behind the front one are smaller, so they stay hidden until the arc opens. */
private const val STACK_SCALE = 0.82f

/** The folded corner of the front card at rest. */
private val FOLD = 16.dp

/** A rounded card whose bottom-right corner is cut by [fold] px, the place of the turned-down flap. */
private class FoldedCornerShape(private val radius: Float, private val fold: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        if (fold <= 0.5f) {
            return Outline.Rounded(RoundRect(0f, 0f, size.width, size.height, CornerRadius(radius)))
        }
        val r = radius.coerceAtMost(minOf(size.width, size.height) / 2)
        val path = Path().apply {
            moveTo(r, 0f)
            lineTo(size.width - r, 0f)
            arcTo(Rect(size.width - 2 * r, 0f, size.width, 2 * r), -90f, 90f, false)
            lineTo(size.width, size.height - fold)
            lineTo(size.width - fold, size.height)
            lineTo(r, size.height)
            arcTo(Rect(0f, size.height - 2 * r, 2 * r, size.height), 90f, 90f, false)
            lineTo(0f, r)
            arcTo(Rect(0f, 0f, 2 * r, 2 * r), 180f, 90f, false)
            close()
        }
        return Outline.Generic(path)
    }
}

/** The fanned-out arc: its radius around the finger, the previous action's direction (straight up), the angle between actions, the side cards' size. */
private val ARC_RADIUS = 100.dp
private const val ARC_START_DEG = 90.0
private const val ARC_STEP_DEG = 40.0
private const val ARC_SCALE = 0.86f

/** A slide shorter than this keeps the action it started from. */
private val DEAD_ZONE = 28.dp
private val LABEL_WIDTH = 200.dp
private val LABEL_HEIGHT = 40.dp

/** How long a press waits before it becomes a hold. */
private const val HOLD_MS = 250L

package app.hishab

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * A line that can be slid: to the left it goes away, to the right it happens once more. What will happen is written
 * behind it, and it only counts once it is far enough, which can be felt. Both are also on the page of the entry.
 */
@Composable
internal fun Slide(modifier: Modifier = Modifier, onAway: () -> Unit, onAgain: (() -> Unit)?, content: @Composable () -> Unit) {
    val feel = LocalFeel.current
    val scope = rememberCoroutineScope()
    val x = remember { Animatable(0f) }
    var far by remember { mutableStateOf(false) }
    val away by rememberUpdatedState(onAway)
    val again by rememberUpdatedState(onAgain)
    val c = colors
    Box(
        modifier.semantics { customActions = listOfNotNull(CustomAccessibilityAction("Delete") { away(); true }, again?.let { a -> CustomAccessibilityAction("Do it again") { a(); true } }) }
            .pointerInput(Unit) {
                val enough = 104.dp.toPx()
                fun stop(act: Boolean) {
                    val side = x.value
                    val go = act && far
                    far = false
                    scope.launch {
                        if (go && side < 0) { x.animateTo(-size.width.toFloat(), tween(170, easing = Settle)); away(); x.snapTo(0f) }
                        else { if (go) again?.invoke(); x.animateTo(0f, spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow)) }
                    }
                }
                detectHorizontalDragGestures(onDragEnd = { stop(true) }, onDragCancel = { stop(false) }) { change, by ->
                    change.consume()
                    val to = (x.value + by).let { if (again == null) it.coerceAtMost(0f) else it }
                    // Past the point where it counts, it gets heavier.
                    scope.launch { x.snapTo(if (abs(to) > enough && abs(to) > abs(x.value)) x.value + by * 0.45f else to) }
                    if ((abs(to) >= enough) != far) { far = !far; if (far) feel.stop() else feel.tick() }
                }
            },
    ) {
        val left = x.value < 0
        if (x.value != 0f) Row(
            Modifier.matchParentSize().background(if (!far) c.soft else if (left) c.bad else c.accent).padding(horizontal = Side).clearAndSetSemantics {},
            if (left) Arrangement.End else Arrangement.Start, Alignment.CenterVertically,
        ) {
            val ink = if (!far) c.text else if (left) c.ground else c.onAccent
            Picture(if (left) R.drawable.ic_trash else R.drawable.ic_repeat, ink, Modifier.padding(end = 8.dp), size = 20.dp)
            Text(if (left) "Remove" else "Once more", color = ink, style = Type.strong)
        }
        Box(Modifier.offset { IntOffset(x.value.roundToInt(), 0) }.background(c.ground)) { content() }
    }
}

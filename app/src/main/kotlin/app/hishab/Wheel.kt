package app.hishab

import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import kotlin.math.abs
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.hishab.core.Category
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** One kind of spending on the wheel, in degrees clockwise from its start. */
private class Slice(val from: Float, val to: Float) { val mid = (from + to) / 2 }

/** As big as its share, but never too thin to touch. */
private fun slices(parts: List<Long>): List<Slice> {
    val all = parts.sum().toFloat().coerceAtLeast(1f)
    val raw = parts.map { maxOf(19f, it / all * 360f) }
    var at = 0f
    return raw.map { r -> val wide = r / raw.sum() * 360f; Slice(at, at + wide).also { at += wide } }
}

/** So many pegs stand around the rim, as at the fair. The pointer hits every one of them. */
private const val PEGS = 30
private const val APART = 360f / PEGS

/** Rolls on for a good while, like at the fair, and creeps past the last pegs. */
private val Rolling = exponentialDecay<Float>(frictionMultiplier = 0.32f, absVelocityThreshold = 14f)

/**
 * Where the month went. Turn it, spin it, or touch a part: the one at the top is the one it tells about.
 * [say] gives the sum and the share of a part.
 */
@Composable
internal fun Wheel(parts: List<Pair<Category?, Long>>, picked: Int, size: Dp, say: (Int) -> Pair<String, String>, /** Gives itself a spin when it first appears. */ eager: Boolean = false, onPick: (Int) -> Unit) {
    val feel = LocalFeel.current
    val scope = rememberCoroutineScope()
    val c = colors
    val some = remember(parts) { slices(parts.map { it.second }) }
    val turn = remember { Animatable(-some[picked].mid) }
    var held by remember { mutableStateOf(false) }
    // While it spins only the wheel itself follows along. The page below waits for where it stops.
    var passing by remember(parts) { mutableIntStateOf(-1) }
    var way by remember { mutableFloatStateOf(0f) }
    val shown = if (passing in parts.indices) passing else picked
    val (amount, share) = say(shown)
    val now by rememberUpdatedState(picked)
    val pick by rememberUpdatedState(onPick)
    LaunchedEffect(picked, held, some) {
        if (held) return@LaunchedEffect
        // The short way round.
        val rest = -some[picked.coerceIn(some.indices)].mid
        turn.animateTo(rest + 360f * ((turn.value - rest) / 360f).roundToInt(), spring(0.62f, Spring.StiffnessMediumLow))
    }
    fun top(angle: Float) = (((-angle % 360f) + 360f) % 360f).let { p -> some.indexOfFirst { p >= it.from && p < it.to }.coerceAtLeast(0) }
    fun choose(i: Int) { if (i != now) { feel.tick(); pick(i) } }
    /** Which gap between two pegs is at the pointer. It changes when a peg goes by. */
    fun gap(angle: Float) = floor(-angle / APART).toInt()
    /** Spins on by itself: a tick for every peg that goes by, slower and slower. */
    suspend fun spin(fast: Float) {
        held = true
        var ticked = 0L; var at = gap(turn.value)
        way = if (fast > 0) 1f else -1f
        passing = top(turn.value)
        turn.animateDecay(fast, Rolling) {
            // At full speed the ticks would run into one long buzz.
            val peg = gap(value)
            if (peg != at) { at = peg; android.os.SystemClock.uptimeMillis().let { if (it - ticked > 38) { ticked = it; feel.peg(velocity) } } }
            val i = top(value)
            if (i != passing) { passing = i; feel.tick() }
        }
        // Caught by a finger it never gets here with a direction.
        if (way != 0f) { way = 0f; feel.stop(); val end = passing; if (end >= 0 && end != now) pick(end); passing = -1; held = false }
    }
    if (eager) LaunchedEffect(Unit) { delay(420); if (!held) spin(-820f) }
    val icons = parts.map { painterResource(it.first.icon) }
    val paints = parts.map { ownColor(it.first.icon) }
    Box(Modifier.size(size), Alignment.Center) {
        Canvas(
            Modifier.fillMaxSize()
                .semantics {
                    contentDescription = "What it went on"
                    stateDescription = "${parts[shown].first?.label ?: "No kind yet"}, $amount, $share"
                    progressBarRangeInfo = ProgressBarRangeInfo(picked.toFloat(), 0f..parts.lastIndex.coerceAtLeast(1).toFloat(), (parts.size - 2).coerceAtLeast(0))
                    setProgress { pick(it.roundToInt().coerceIn(parts.indices)); true }
                }
                .pointerInput(some) {
                    val middle = Offset(this.size.width / 2f, this.size.height / 2f)
                    fun angle(p: Offset) = (atan2(p.y - middle.y, p.x - middle.x) * 180 / PI).toFloat()
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        // A finger on it stops it, as it would.
                        val caught = way != 0f
                        if (caught) { way = 0f; scope.launch { turn.stop() } }
                        // The middle and the corners still scroll the page.
                        if ((down.position - middle).getDistance() !in middle.x * 0.56f..middle.x * 1.04f) return@awaitEachGesture
                        var last = angle(down.position)
                        val started = awaitTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
                        if (started == null) {
                            if (caught) { choose(top(turn.value)); passing = -1; held = false }
                            else if (currentEvent.changes.none { it.pressed || it.isConsumed }) choose(top(turn.value - (last + 90f)))
                            return@awaitEachGesture
                        }
                        held = true; passing = -1
                        var angleNow = turn.value
                        var speed = 0f
                        var time = started.uptimeMillis
                        drag(started.id) { change ->
                            var by = angle(change.position) - last
                            if (by > 180f) by -= 360f
                            if (by < -180f) by += 360f
                            last = angle(change.position)
                            angleNow += by
                            val gone = (change.uptimeMillis - time).coerceAtLeast(1)
                            speed = speed * 0.55f + by / gone * 1000f * 0.45f
                            time = change.uptimeMillis
                            change.consume()
                            if (gap(angleNow) != gap(angleNow - by)) feel.peg(speed)
                            scope.launch { turn.snapTo(angleNow) }
                            choose(top(angleNow))
                        }
                        // Let go while it turns and it spins on, a tick for every part that passes the pointer.
                        if (abs(speed) > 90f && currentEvent.changes.all { it.uptimeMillis - time < 60 }) scope.launch { spin((speed * 1.6f).coerceIn(-3600f, 3600f)) }
                        else held = false
                    }
                },
        ) {
            val r = this.size.minDimension / 2
            val middle = Offset(r, r)
            drawCircle(c.disc, r)
            some.forEachIndexed { i, s ->
                val on = i == shown
                // The colour the section has everywhere. The one on top is told by its size and the pointer.
                val (ground, ink) = paints[i]
                val outer = r * if (on) 0.98f else 0.925f
                val inner = r * 0.633f
                val gap = if (some.size > 1) 1.3f else 0f
                val thick = outer - inner
                val at = inner + thick / 2
                drawArc(ground, turn.value + s.from + gap - 90f, s.to - s.from - 2 * gap, false, middle - Offset(at, at), Size(2 * at, 2 * at), style = Stroke(thick))
                val a = (turn.value + s.mid) * PI / 180
                val spot = middle + Offset((sin(a) * r * 0.78f).toFloat(), (-cos(a) * r * 0.78f).toFloat())
                val small = 21.dp.toPx()
                translate(spot.x - small / 2, spot.y - small / 2) { with(icons[i]) { draw(Size(small, small), colorFilter = ColorFilter.tint(ink)) } }
            }
            // The pegs, between the wheel and its rim.
            repeat(PEGS) { n ->
                val a = (turn.value + n * APART) * PI / 180
                drawCircle(c.discDim, r * 0.011f, middle + Offset((sin(a) * r * 0.966f).toFloat(), (-cos(a) * r * 0.966f).toFloat()), alpha = 0.7f)
            }
            // The pointer. The pegs push it aside while the wheel spins.
            val since = (((-turn.value % APART) + APART) % APART).let { if (way > 0) APART - it else it }
            val push = if (way == 0f) 0f else (1 - since / (APART * 0.7f)).coerceIn(0f, 1f) * 20f * way
            rotate(push, Offset(r, -7.dp.toPx())) { drawPath(Path().apply { moveTo(r - 12.dp.toPx(), -7.dp.toPx()); lineTo(r + 12.dp.toPx(), -7.dp.toPx()); lineTo(r, 7.dp.toPx()); close() }, c.onHero) }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(parts[shown].first?.label ?: "No kind yet", color = c.onDisc, style = Type.strong, maxLines = 1)
            Text(amount, color = c.onDisc, style = Type.number.copy(fontSize = Type.number.fontSize * when { amount.length <= 6 -> 1.12f; amount.length <= 9 -> 0.8f; else -> 0.6f }), maxLines = 1)
            Text(share, color = c.discDim, style = Type.small, maxLines = 1)
        }
    }
}

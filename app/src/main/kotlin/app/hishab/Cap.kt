package app.hishab

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.hishab.core.Currencies
import app.hishab.core.Money
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The edge of a bottle cap: twenty-one crimps around a circle. */
private fun crimped(middle: Offset, r: Float) = Path().apply {
    for (i in 0..252) {
        val a = i / 252f * 2 * PI
        val far = r * (0.945f + 0.055f * cos(21 * a).toFloat())
        val x = middle.x + (sin(a) * far).toFloat(); val y = middle.y - (cos(a) * far).toFloat()
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

private fun star(middle: Offset, r: Float) = Path().apply {
    for (i in 0 until 10) {
        val a = i / 10f * 2 * PI; val far = if (i % 2 == 0) r else r * 0.45f
        val x = middle.x + (sin(a) * far).toFloat(); val y = middle.y - (cos(a) * far).toFloat()
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

/** One cap seen from the side, as it lies on a stack. */
private fun DrawScope.lying(at: Offset, size: Size, color: Color, dark: Color) {
    drawRoundRect(color, at, size, CornerRadius(size.height * 0.36f))
    val teeth = 9
    for (i in 1 until teeth) drawLine(dark, Offset(at.x + size.width * i / teeth, at.y + size.height * 0.5f), Offset(at.x + size.width * i / teeth, at.y + size.height * 0.88f), size.height * 0.1f)
}

/**
 * Stacks of bottle caps pile up, and one is tossed over them. It has a star on it, or the sign of the money that was chosen:
 * picking another one tosses it again, and it lands with the new sign up. Touching it does the same.
 */
@Composable
internal fun CapToss(money: Money, modifier: Modifier = Modifier, size: Dp = 128.dp) {
    val feel = LocalFeel.current
    val c = colors; val shades = LocalBase.current.shades
    var face by remember { mutableStateOf(money) }
    var tosses by remember { mutableIntStateOf(0) }
    // Where it is: 0 lies still, 1 is as high as it goes. And how far it has turned.
    val high = remember { Animatable(1.6f) }
    val turned = remember { Animatable(-540f) }
    val piled = remember { Animatable(0f) }
    LaunchedEffect(Unit) { piled.animateTo(1f, tween(1500, easing = LinearEasing)) }
    LaunchedEffect(money.code, tosses) {
        val first = tosses == 0 && face.code == money.code
        if (first) delay(250)
        coroutineScope {
            launch {
                if (!first) high.animateTo(1f, tween(300, easing = LinearOutSlowInEasing))
                high.animateTo(0f, tween(if (first) 460 else 330, easing = FastOutLinearInEasing))
                feel.peg(1500f); feel.tick()
                high.animateTo(0.16f, tween(110, easing = LinearOutSlowInEasing)); high.animateTo(0f, tween(120, easing = FastOutLinearInEasing))
                feel.peg(300f)
            }
            launch {
                turned.snapTo(if (first) -540f else 0f)
                turned.animateTo(if (first) 0f else 720f, tween(if (first) 620 else 660, easing = LinearEasing)) { if (value % 360f in 90f..270f) face = money }
                face = money
                turned.snapTo(0f)
            }
        }
    }
    val dark = lerp(c.touch, c.onHero, 0.4f)
    Box(modifier.clearAndSetSemantics {}, Alignment.Center) {
        val stacks = remember { listOf(3, 5, 2, 4, 6, 3, 5) }
        Canvas(Modifier.fillMaxSize()) {
            val wide = this.size.width / (stacks.size + 0.6f); val thick = wide * 0.235f
            stacks.forEachIndexed { x, n ->
                repeat(n) { i ->
                    // Each one falls when it is its turn: from the left to the right, from the bottom up.
                    val begins = (i * 0.11f + x * 0.045f).coerceAtMost(0.8f)
                    val part = ((piled.value - begins) / 0.2f).coerceIn(0f, 1f)
                    if (part <= 0f) return@repeat
                    val rest = this.size.height - thick * (i + 1) * 1.06f
                    // Not quite straight, as if by hand.
                    val lean = ((x * 7 + i * 5) % 5 - 2) * wide * 0.018f
                    val (color, _) = shades[(x * 3 + i) % shades.size]
                    lying(Offset(wide * (x + 0.36f) + lean, rest - (1 - part * part) * rest * 0.9f), Size(wide * 0.88f, thick), color, lerp(color, Color.Black, 0.28f))
                }
            }
        }
        Box(
            Modifier.align(Alignment.TopCenter).offset(y = 16.dp).size(size)
                .graphicsLayer { translationY = -high.value * size.toPx() * 0.72f; rotationX = turned.value; cameraDistance = 14f * density }
                .pointerInput(Unit) { detectTapGestures { tosses++ } },
            Alignment.Center,
        ) {
            val away = turned.value.let { ((it % 360f) + 360f) % 360f in 90f..270f }
            Canvas(Modifier.fillMaxSize()) {
                val r = this.size.minDimension / 2; val middle = Offset(r, r)
                drawPath(crimped(middle, r), dark)
                if (away) { drawCircle(c.field, r * 0.8f, middle); drawCircle(c.line, r * 0.62f, middle, style = Stroke(r * 0.035f)) }
                else {
                    drawPath(crimped(middle, r * 0.965f), c.touch)
                    drawCircle(dark, r * 0.79f, middle, style = Stroke(r * 0.03f))
                    if (face.code == Currencies.CAPS) drawPath(star(middle, r * 0.46f), c.onTouch)
                }
            }
            if (!away && face.code != Currencies.CAPS) Text(face.symbol, color = c.onTouch, style = Type.total.copy(fontSize = when (face.symbol.length) { 1 -> 58; 2 -> 44; 3 -> 34; else -> 25 }.sp, letterSpacing = (-0.5).sp), maxLines = 1, softWrap = false)
        }
    }
}


/** A really small cap, for next to the name. It turns once when [turn] says so. */
@Composable
internal fun SmallCap(size: Dp, turn: Boolean, onTurned: () -> Unit) {
    val c = colors; val turned = remember { Animatable(0f) }
    LaunchedEffect(turn) { if (turn) { turned.animateTo(360f, tween(320, easing = LinearOutSlowInEasing)); onTurned() } else turned.snapTo(0f) }
    Canvas(Modifier.size(size).graphicsLayer { rotationY = turned.value; cameraDistance = 14f * density }.clearAndSetSemantics {}) {
        val r = this.size.minDimension / 2; val middle = Offset(r, r)
        drawPath(crimped(middle, r), c.touch); drawPath(star(middle, r * 0.5f), c.onTouch)
    }
}

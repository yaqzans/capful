package app.hishab

import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.hishab.core.Account
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** Space between the edge of the screen and everything on it. */
internal val Side = 20.dp

/** False on a narrow phone, or with very big letters. Then the words matter more than the pictures. */
@Composable
internal fun roomy(): Boolean = LocalConfiguration.current.let { it.screenWidthDp / it.fontScale >= 300 }

/** Shown in place of amounts when someone else can see the phone. */
internal const val HIDDEN = "•••••"

internal fun Modifier.lineBelow(color: Color, inset: Dp = 0.dp) = drawBehind {
    val y = size.height - 0.5.dp.toPx()
    drawLine(color, Offset(inset.toPx(), y), Offset(size.width - if (inset > 0.dp) Side.toPx() else 0f, y), 1.dp.toPx())
}

internal fun Modifier.lineAbove(color: Color) = drawBehind { drawLine(color, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx()) }

/** A part of a page: its name, maybe something to do about it, and rows under it. */
@Composable
internal fun Section(title: String, modifier: Modifier = Modifier, side: String? = null, action: Pair<String, () -> Unit>? = null, content: @Composable ColumnScope.() -> Unit) {
    Card(modifier.padding(top = 10.dp)) {
        Row(Modifier.padding(start = Side - 5.dp, end = if (action != null) 6.dp else Side, top = 10.dp).heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(5.dp, 18.dp).background(colors.touch, CircleShape))
            Text(title, Modifier.weight(1f).padding(start = 9.dp).semantics { heading() }, style = Type.card)
            if (side != null) Text(side, color = colors.dim, style = Type.small)
            if (action != null) TextLink(action.first, onClick = action.second)
        }
        content()
        Box(Modifier.height(14.dp))
    }
}

/** Words that do something. */
@Composable
internal fun TextLink(label: String, modifier: Modifier = Modifier, color: Color = colors.accent, onClick: () -> Unit) =
    Box(modifier.tap(onClick = onClick).heightIn(min = 44.dp).padding(horizontal = 12.dp), Alignment.Center) { Text(label, color = color, style = Type.small.copy(fontWeight = Type.strong.fontWeight), maxLines = 1) }

/** One row: picture, words, amount, and a thin line under it unless it is the [last]. */
@Composable
internal fun Item(
    picture: @Composable () -> Unit, title: String, detail: String = "", amount: String = "", modifier: Modifier = Modifier,
    color: Color = colors.text, arrow: Boolean = false, last: Boolean = false, under: String? = null, onClick: (() -> Unit)? = null, label: String? = null, tick: Boolean = false,
) {
    val page = colors
    // Straight on the page a row is a light key of its own. On a card it is a line among others.
    if (!LocalOnCard.current) return OnCard {
        Item(picture, title, detail, amount, modifier.padding(horizontal = 9.dp, vertical = 2.dp).clip(ControlShape).background(colors.ground), color.takeIf { it != page.text } ?: colors.text, arrow, true, under, onClick, label, tick)
    }
    val line = colors.line
    Row(
        (if (onClick != null) modifier.press(label = label, onClick = onClick) else modifier).then(if (last) Modifier else Modifier.lineBelow(line, Side + 52.dp))
            .fillMaxWidth().heightIn(min = 62.dp).padding(Side, 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        picture()
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            // Without an amount beside it there is room to say it all.
            val lines = if (!roomy()) 6 else if (amount.isEmpty()) 3 else 1
            Text(title, style = Type.strong, maxLines = lines, overflow = TextOverflow.Ellipsis)
            if (detail.isNotEmpty()) Text(detail, color = colors.dim, style = Type.small, maxLines = lines, overflow = TextOverflow.Ellipsis)
        }
        if (amount.isNotEmpty()) Column(horizontalAlignment = Alignment.End) {
            Text(amount, color = color, style = Type.strong, maxLines = 1)
            if (under != null) Text(under, color = colors.dim, style = Type.small, maxLines = 1)
        }
        if (arrow) Picture(R.drawable.ic_right, colors.dim, Modifier.padding(start = 6.dp), 18.dp)
        if (tick) Picture(R.drawable.ic_check, colors.accent, Modifier.padding(start = 6.dp))
    }
}

/** A quiet row at the end of a list. */
@Composable
internal fun Another(label: String, icon: Int = R.drawable.ic_plus, onClick: () -> Unit) {
    Row(Modifier.press(onClick = onClick).fillMaxWidth().height(52.dp).padding(horizontal = Side), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp), Alignment.Center) { Picture(icon, colors.accent, size = 20.dp) }
        Text(label, Modifier.padding(start = 12.dp), colors.accent, style = Type.small.copy(fontWeight = Type.strong.fontWeight))
    }
}

/** The one thing worth interrupting for: a question or a tip, with what can be done about it. */
@Composable
internal fun Notice(icon: Int, title: String, modifier: Modifier = Modifier, detail: String? = null, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit = {}) {
    OnCard {
    Column(
        modifier.padding(start = Side, end = Side, top = 18.dp).then(if (onClick != null) Modifier.tap(give = 0.015f, onClick = onClick) else Modifier).fillMaxWidth()
            .background(colors.ground, BlockShape).padding(15.dp, 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Tile(icon, size = 36.dp, ground = colors.touch, color = colors.onTouch)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(title, style = Type.strong)
                if (detail != null) Text(detail, Modifier.padding(top = 2.dp), colors.dim, style = Type.small)
            }
            if (onClick != null) Picture(R.drawable.ic_right, colors.dim, Modifier.padding(start = 6.dp), 18.dp)
        }
        content()
    }
    }
}

/** A small button. The [strong] one is what most people want. */
@Composable
internal fun Small(label: String, strong: Boolean = false, modifier: Modifier = Modifier, ground: Color = colors.soft, onClick: () -> Unit) {
    Box(modifier.tap(onClick = onClick).background(if (strong) colors.accent else ground, ControlShape).heightIn(min = 42.dp).padding(horizontal = 16.dp, vertical = 6.dp), Alignment.Center) {
        Text(label, color = if (strong) colors.onAccent else colors.text, style = Type.small.copy(fontWeight = Type.strong.fontWeight), maxLines = if (roomy()) 1 else 3)
    }
}

/** Shows a choice and changes it. With [more] it opens other choices. */
@Composable
internal fun Chip(label: String, icon: Int? = null, on: Boolean = false, more: Boolean = false, ground: Color = colors.soft, onClick: () -> Unit) {
    Row(
        Modifier.semantics { selected = on }.tap(onClick = onClick).height(42.dp).background(if (on) colors.touch else ground, ControlShape).padding(start = 12.dp, end = if (more) 8.dp else 12.dp),
        Arrangement.spacedBy(7.dp), Alignment.CenterVertically,
    ) {
        val ink = if (on) colors.onTouch else colors.text
        if (icon != null) Picture(icon, if (on) ink else colors.accent, size = 18.dp)
        Text(label, color = ink, style = Type.small, maxLines = 1)
        if (more) Picture(R.drawable.ic_down, if (on) ink else colors.dim, size = 16.dp)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Chips(modifier: Modifier = Modifier, center: Boolean = false, content: @Composable () -> Unit) =
    FlowRow(modifier, Arrangement.spacedBy(8.dp, if (center) Alignment.CenterHorizontally else Alignment.Start), Arrangement.spacedBy(8.dp)) { content() }

/** Every place as a button, with what is in it. */
@Composable
internal fun PlaceChips(accounts: List<Account>, current: Long?, center: Boolean = false, ground: Color = colors.soft, onPick: (Account) -> Unit) =
    Chips(center = center) { accounts.forEach { a -> Chip(a.name, a.type.icon, a.id == current, ground = ground) { onPick(a) } } }

/** A few words side by side. The marker slides to the chosen one. */
@Composable
internal fun Segments(labels: List<String>, current: Int, modifier: Modifier = Modifier, onPick: (Int) -> Unit) {
    val at by animateFloatAsState(current.toFloat(), tween(220, easing = Settle), label = "segment")
    val (marker, ground) = colors.touch to colors.soft
    Row(
        modifier.height(46.dp).background(ground, ControlShape).padding(3.dp).drawBehind {
            val width = size.width / labels.size
            drawRoundRect(marker, Offset(width * at, 0f), Size(width, size.height), CornerRadius(9.5.dp.toPx()))
        },
    ) {
        labels.forEachIndexed { i, label ->
            val on = i == current
            Box(Modifier.weight(1f).fillMaxHeight().semantics { selected = on }.tap(give = 0f) { onPick(i) }, Alignment.Center) {
                Text(label, color = if (on) colors.onTouch else colors.text, style = Type.small.copy(fontWeight = Type.strong.fontWeight), maxLines = 1)
            }
        }
    }
}

/** A screen over the others: a way back, its name, and whatever belongs under it. */
@Composable
internal fun Page(title: String?, hint: String? = null, onClose: () -> Unit, corner: @Composable () -> Unit = {}, /** More for the coloured top. */ top: @Composable ColumnScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(onBack = onClose)
    Column(Modifier.fillMaxSize().background(colors.ground).navigationBarsPadding()) {
        // The same coloured top as the three main pages.
        Column(Modifier.fillMaxWidth().background(colors.hero).statusBarsPadding().padding(bottom = if (title != null) 16.dp else 0.dp)) {
            Row(Modifier.fillMaxWidth().padding(8.dp, 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(R.drawable.ic_back, "Back", color = colors.onHero, onClick = onClose)
                Box(Modifier.weight(1f))
                corner()
            }
            if (title != null) Text(title, Modifier.padding(start = Side, end = Side).semantics { heading() }, colors.onHero, style = Type.title)
            if (hint != null) Text(hint, Modifier.padding(start = Side, end = Side, top = 4.dp), colors.heroDim)
            top()
        }
        Box(Modifier.height(if (title != null) 8.dp else 14.dp))
        content()
    }
}

@Composable
internal fun OnOff(on: Boolean, name: String, onSwitch: (Boolean) -> Unit) = Switch(
    on, onSwitch, Modifier.padding(start = 6.dp).semantics { contentDescription = name },
    colors = SwitchDefaults.colors(
        checkedTrackColor = colors.touch, checkedThumbColor = colors.onTouch, checkedBorderColor = colors.touch,
        uncheckedTrackColor = colors.soft, uncheckedThumbColor = colors.dim, uncheckedBorderColor = colors.line,
    ),
)

// ---- Graphs ----

/** Runs from 0 to 1 once, when it first appears. */
@Composable
internal fun drawnOnce(key: Any? = Unit, millis: Int = 700): Float {
    val drawn = remember(key) { Animatable(0f) }
    LaunchedEffect(key) { drawn.animateTo(1f, tween(millis, easing = Settle)) }
    return drawn.value
}

/** The total over time. Draws itself from left to right. */
@Composable
internal fun LineGraph(values: List<Long>, color: Color, modifier: Modifier) {
    val drawn = drawnOnce(millis = 800)
    Canvas(modifier) {
        val low = values.min()
        val span = (values.max() - low).toFloat().coerceAtLeast(1f)
        val edge = 4.dp.toPx()
        fun at(i: Int) = Offset((size.width - edge) * i / (values.size - 1), edge + (size.height - 2 * edge) * (1 - (values[i] - low) / span))
        val line = Path().apply { values.indices.forEach { i -> at(i).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) } } }
        val fill = Path().apply {
            addPath(line)
            lineTo(at(values.lastIndex).x, size.height)
            lineTo(0f, size.height)
            close()
        }
        clipRect(right = size.width * drawn) {
            drawPath(fill, color.copy(alpha = 0.1f))
            drawPath(line, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        drawCircle(color, 3.5.dp.toPx() * ((drawn - 0.8f) / 0.2f).coerceIn(0f, 1f), at(values.lastIndex))
    }
}

/** Parts of a whole, side by side in shades of one colour. */
@Composable
internal fun PartsBar(parts: List<Long>, modifier: Modifier = Modifier) {
    val drawn = drawnOnce()
    val shades = colors.shades.map { it.first }
    Canvas(modifier.fillMaxWidth().height(14.dp).clip(CircleShape)) {
        val total = parts.sum().toFloat().coerceAtLeast(1f)
        val gap = 2.dp.toPx()
        var x = 0f
        parts.forEachIndexed { i, part ->
            val wide = size.width * drawn * part / total
            drawRect(shades[minOf(i, shades.lastIndex)], Offset(x, 0f), Size((wide - if (i < parts.lastIndex) gap else 0f).coerceAtLeast(1f), size.height))
            x += wide
        }
    }
}

/** A bar for each thing. Touch or drag to pick one. */
@Composable
internal fun Bars(values: List<Long>, picked: Int, says: String, modifier: Modifier = Modifier, slots: Int = values.size, fill: Float = 0.66f, /** On the coloured top, where other colours can be seen. */ onTop: Boolean = false, onPick: (Int) -> Unit) {
    val drawn = drawnOnce(values.size)
    val feel = LocalFeel.current
    val (plain, strong, faint) = if (onTop) Triple(colors.heroBar, colors.touch, colors.heroSoon) else Triple(colors.accent.copy(alpha = 0.32f), colors.accent, colors.line)
    fun pick(x: Float, width: Int) {
        val at = (x / width * slots).toInt().coerceIn(0, values.lastIndex)
        if (at != picked) { feel.tick(); onPick(at) }
    }
    Canvas(
        modifier.fillMaxWidth().semantics { contentDescription = says }
            .pointerInput(slots, values.size, picked) { detectTapGestures { pick(it.x, size.width) } }
            .pointerInput(slots, values.size) { detectHorizontalDragGestures { change, _ -> pick(change.position.x, size.width) } },
    ) {
        val slot = size.width / slots
        val wide = minOf(slot * fill, 40.dp.toPx())
        val most = values.max().coerceAtLeast(1).toFloat()
        val round = CornerRadius(minOf(wide / 2, 4.dp.toPx()))
        repeat(slots) { i ->
            val amount = values.getOrNull(i) ?: 0
            val tall = if (amount == 0L) 3.dp.toPx() else (size.height * (if (onTop) kotlin.math.sqrt(amount / most) else amount / most) * drawn).coerceAtLeast(5.dp.toPx())
            drawRoundRect(if (i == picked) strong else if (amount == 0L) faint else plain, Offset(slot * i + (slot - wide) / 2, size.height - tall), Size(wide, tall), round)
        }
    }
}

/** How big something is next to the biggest, as a thin bar. */
@Composable
internal fun Share(part: Float, modifier: Modifier = Modifier, color: Color = colors.accent) {
    val drawn = drawnOnce()
    val ground = colors.soft
    Canvas(modifier.fillMaxWidth().height(8.dp).clip(CircleShape)) {
        drawRect(ground)
        drawRect(color, size = Size(size.width * part.coerceIn(0f, 1f) * drawn, size.height))
    }
}

// ---- Days ----

internal fun HomeState.sayDay(day: LocalDate): String = when (day) {
    today -> "Today"
    today.plusDays(1) -> "Tomorrow"
    today.minusDays(1) -> "Yesterday"
    else -> day.format(DateTimeFormatter.ofPattern(if (day.year == today.year) "d MMMM" else "d MMMM yyyy"))
}

/** A normal calendar. [allowed] greys out the days that make no sense. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PickDay(current: LocalDate, allowed: (LocalDate) -> Boolean, onClose: () -> Unit, onPick: (LocalDate) -> Unit) {
    val day = 24L * 60 * 60 * 1000
    val picker = rememberDatePickerState(
        current.toEpochDay() * day,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = allowed(LocalDate.ofEpochDay(utcTimeMillis / day))
        },
    )
    val look = DatePickerDefaults.colors(containerColor = colors.ground)
    DatePickerDialog(
        onClose, colors = look, dismissButton = { TextButton(onClose) { Text("Cancel", style = Type.strong) } },
        confirmButton = { TextButton({ picker.selectedDateMillis?.let { onPick(LocalDate.ofEpochDay(it / day)) } }) { Text("OK", style = Type.strong) } },
    ) { DatePicker(
        picker, colors = look, title = null, showModeToggle = false,
        headline = { Text(picker.selectedDateMillis?.let { LocalDate.ofEpochDay(it / day).format(java.time.format.DateTimeFormatter.ofPattern("d MMMM yyyy", java.util.Locale.ENGLISH)) } ?: "Pick a day", Modifier.padding(start = 24.dp, end = 24.dp, top = 22.dp, bottom = 14.dp), style = Type.title, maxLines = 1) },
    ) }
}

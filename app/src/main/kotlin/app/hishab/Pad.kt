package app.hishab

import androidx.compose.ui.graphics.lerp
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.hishab.core.Money

/** A key that is being pressed by nobody, in the tour. */
internal val LocalLit = compositionLocalOf<Char?> { null }

/** Number keys that are always on screen, so the phone's keyboard is never needed for an amount. */
@Composable
fun Pad(text: String, money: Money, modifier: Modifier = Modifier, onChange: (String) -> Unit) {
    val focus = LocalFocusManager.current
    fun change(to: String) {
        // The letters may still be open from typing a name, and would cover half of these keys.
        focus.clearFocus()
        onChange(to)
    }
    Column(modifier.fillMaxWidth()) {
        for (row in listOf("123", "456", "789")) {
            Row(Modifier.weight(1f)) { row.forEach { key -> Key(Modifier.weight(1f), { change(money.press(text, key)) }, lit = LocalLit.current == key) { Text(key.toString(), style = Type.key) } } }
        }
        Row(Modifier.weight(1f)) {
            if (money.digits > 0) Key(Modifier.weight(0.5f), { change(money.press(text, money.decimal)) }, grey = true) { Text(money.decimal.toString(), style = Type.key) }
            Key(Modifier.weight(if (money.digits > 0) 0.5f else 1f).semantics { contentDescription = "Add another amount" }, { change(money.press(text, '+')) }, grey = true) { Text("+", style = Type.key, color = colors.onHero) }
            Key(Modifier.weight(1f), { change(money.press(text, '0')) }, lit = LocalLit.current == '0') { Text("0", style = Type.key) }
            Key(Modifier.weight(1f).semantics { contentDescription = "Erase" }, { change(text.dropLast(1)) }, { change("") }, strong = true) { Picture(R.drawable.ic_erase, colors.onTouch, size = 26.dp) }
        }
    }
}

@Composable
private fun Key(modifier: Modifier, onClick: () -> Unit, onLong: (() -> Unit)? = null, grey: Boolean = false, strong: Boolean = false, lit: Boolean = false, face: @Composable () -> Unit) {
    // Cream for the numbers, grey for the rest, with a darker edge below: keys, and not numbers floating on a page.
    val c = colors
    val (cap, below) = if (strong) c.touch to lerp(c.touch, c.text, 0.35f) else if (grey) c.hero to lerp(c.hero, Color.Black, 0.28f) else c.field to c.line
    Box(modifier.fillMaxSize().padding(3.dp).tap(give = 0.07f, onLong = onLong, longLabel = if (onLong != null) "Empty it" else null, big = strong, onClick = onClick).background(below, ControlShape).padding(top = if (lit) 3.dp else 0.dp, bottom = if (lit) 0.dp else 3.dp).background(if (lit) lerp(cap, c.touch, 0.35f) else cap, ControlShape), Alignment.Center) { CompositionLocalProvider(LocalContentColor provides if (strong) c.onTouch else if (grey) c.onHero else c.text) { face() } }
}

/** A number with its symbol smaller beside it. Shrinks until it fits on one line. */
@Composable
fun Amount(number: String, money: Money, modifier: Modifier = Modifier, style: TextStyle = Type.number, color: Color = colors.text, symbol: Color = colors.dim, /** The longest number it will show, when it changes often. */ room: Int = 0) {
    val length = maxOf(number.length, room) + (money.symbol.length + 1) / 2
    val wanted = style.fontSize * when {
        length <= 9 -> 1f
        length <= 12 -> 0.82f
        length <= 16 -> 0.62f
        else -> 0.48f
    }
    // A digit is a bit over half as wide as it is high. Narrow phones and big letters leave room for less.
    val screen = LocalConfiguration.current
    val size = minOf(wanted.value, (screen.screenWidthDp - 72) / (length * 0.62f * screen.fontScale)).sp
    Row(modifier, Arrangement.spacedBy(if (money.symbolAfter) 7.dp else 3.dp)) {
        val mark = @Composable { m: Modifier ->
            Text(money.symbol, m, symbol, style = style.copy(fontSize = size * 0.5f, letterSpacing = 0.sp), maxLines = 1)
        }
        if (!money.symbolAfter) mark(Modifier.alignByBaseline())
        Text(number, Modifier.alignByBaseline(), color, style = style.copy(fontSize = size), maxLines = 1)
        if (money.symbolAfter) mark(Modifier.alignByBaseline())
    }
}

private val typing = Type.number.copy(fontSize = 60.sp, lineHeight = 72.sp, letterSpacing = (-1.8).sp)

/** The amount being typed. Grey until there is one. */
@Composable
fun TypedAmount(text: String, money: Money, modifier: Modifier = Modifier) {
    val parts = money.parts(text) ?: return Amount(money.typed(text), money, modifier.alpha(if (text.isEmpty()) 0.35f else 1f), typing)
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(parts, color = colors.dim, style = Type.small, maxLines = 1, overflow = TextOverflow.StartEllipsis)
        Amount(money.typed(text), money, style = typing)
    }
}

@Composable
fun BigButton(label: String, modifier: Modifier = Modifier, enabled: Boolean = true, quiet: Boolean = false, /** One of the colours of the blocks, with its ink. */ paint: Pair<Color, Color>? = null, onClick: () -> Unit) {
    Box(
        modifier.fillMaxWidth().tap(enabled, big = true, onClick = onClick).height(54.dp).background(paint?.first ?: if (!enabled || quiet) colors.soft else colors.touch, ControlShape).padding(horizontal = 10.dp),
        Alignment.Center,
    ) { Text(label, color = paint?.second ?: if (!enabled) colors.dim else if (quiet) colors.text else colors.onTouch, style = Type.strong, maxLines = 1, softWrap = false, autoSize = TextAutoSize.StepBased(11.sp, Type.strong.fontSize, 0.5.sp)) }
}

@Composable
fun IconButton(icon: Int, label: String, modifier: Modifier = Modifier, color: Color = colors.text, onClick: () -> Unit) {
    Box(modifier.size(48.dp).tap(give = 0.08f, onClick = onClick).semantics { contentDescription = label }, Alignment.Center) { Picture(icon, color) }
}

@Composable
fun NameField(value: String, placeholder: String, modifier: Modifier = Modifier, icon: Int? = null, long: Int = 24, onDone: (() -> Unit)? = null, onChange: (String) -> Unit) {
    val focus = LocalFocusManager.current
    BasicTextField(
        value, { onChange(it.take(long)) }, modifier.fillMaxWidth(), singleLine = true,
        textStyle = Type.body.copy(color = colors.text), cursorBrush = SolidColor(colors.accent),
        keyboardOptions = KeyboardOptions(if (icon == null) KeyboardCapitalization.Words else KeyboardCapitalization.None, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focus.clearFocus(); onDone?.invoke() }),
        decorationBox = { field ->
            Row(Modifier.background(colors.soft, ControlShape).height(50.dp).padding(horizontal = 14.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                if (icon != null) Picture(icon, colors.dim, size = 20.dp)
                Box(Modifier.weight(1f), Alignment.CenterStart) {
                    if (value.isEmpty()) Text(placeholder, color = colors.dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    field()
                }
                if (icon != null && value.isNotEmpty()) Box(Modifier.size(32.dp).tap { onChange("") }.semantics { contentDescription = "Clear" }, Alignment.Center) { Picture(R.drawable.ic_close, colors.dim, size = 18.dp) }
            }
        },
    )
}

/** A small phone. Things get closer together there, so that the amount being typed always stays in view. */
@Composable
internal fun short() = LocalConfiguration.current.screenHeightDp < 700

/** One question, one number, one button. Setup and every correction look like this. */
@Composable
fun AskAmount(
    question: String,
    money: Money,
    text: String,
    onText: (String) -> Unit,
    button: String,
    onDone: () -> Unit,
    onBack: (() -> Unit)?,
    hint: String? = null,
    enabled: Boolean = true,
    corner: @Composable () -> Unit = {},
    extra: @Composable ColumnScope.() -> Unit = {},
) {
    val focus = LocalFocusManager.current
    Column(Modifier.fillMaxSize().background(colors.ground).pointerInput(Unit) { detectTapGestures { focus.clearFocus() } }.systemBarsPadding().padding(start = Side, end = Side, top = 6.dp, bottom = 12.dp)) {
        Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) IconButton(R.drawable.ic_back, "Back", Modifier.offset(x = (-12).dp), onClick = onBack)
            Box(Modifier.weight(1f))
            corner()
        }
        Text(question, Modifier.padding(top = if (short()) 4.dp else 12.dp), style = Type.title)
        if (hint != null) Text(hint, Modifier.padding(top = 6.dp), colors.dim)
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), Arrangement.Center, Alignment.CenterHorizontally) {
            TypedAmount(text, money)
            extra()
        }
        Pad(text, money, Modifier.height(if (short()) 192.dp else 272.dp), onText)
        BigButton(button, Modifier.padding(top = 12.dp), enabled, onClick = onDone)
    }
}

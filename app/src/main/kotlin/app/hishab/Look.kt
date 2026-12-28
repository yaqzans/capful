package app.hishab

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.lerp
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.hishab.core.AccountType
import app.hishab.core.Category
import app.hishab.core.Currencies
import app.hishab.core.Entry
import app.hishab.core.Kind
import app.hishab.core.Money
import app.hishab.core.Parser
import kotlin.math.abs

/** Light by day and dark in the evening, unless the owner wants one of them all day. */
enum class Look(val label: String) {
    AUTO("By itself"), LIGHT("Light"), DARK("Dark");

    fun night(hour: Int): Boolean = this == DARK || this == AUTO && (hour >= 19 || hour < 6)
}

/** Every colour has one job. [touch] is only for what the finger should go to. */
class Colors(
    val ground: Color, /** The text box, and tips. Lighter than the ground. */ val field: Color, /** Icon tiles and quiet buttons. */ val soft: Color,
    val line: Color, val text: Color, val dim: Color,
    val accent: Color, val onAccent: Color, val touch: Color, val onTouch: Color, val good: Color, val bad: Color,
    /** The top of each section: the part to play with. */
    val hero: Color, val heroDeep: Color, val heroArea: Color, val heroLine: Color, val heroBar: Color, val heroSoon: Color, val onHero: Color, val heroDim: Color,
    /** The wheel, and what is written in the middle of it. */
    val disc: Color, val onDisc: Color, val discDim: Color,
    /** Each with the ink that can be read on it. */
    val blocks: List<Pair<Color, Color>>, val kinds: List<Pair<Color, Color>>,
)

/** Halfway between two palettes, for the moment one flows into the other. */
private fun Colors.toward(o: Colors, t: Float): Colors {
    fun m(a: Color, b: Color) = lerp(a, b, t)
    fun m(a: List<Pair<Color, Color>>, b: List<Pair<Color, Color>>) = b.indices.map { i -> a.getOrElse(i) { b[i] }.let { m(it.first, b[i].first) to m(it.second, b[i].second) } }
    return Colors(
        m(ground, o.ground), m(field, o.field), m(soft, o.soft), m(line, o.line), m(text, o.text), m(dim, o.dim), m(accent, o.accent), m(onAccent, o.onAccent), m(touch, o.touch), m(onTouch, o.onTouch), m(good, o.good), m(bad, o.bad),
        m(hero, o.hero), m(heroDeep, o.heroDeep), m(heroArea, o.heroArea), m(heroLine, o.heroLine), m(heroBar, o.heroBar), m(heroSoon, o.heroSoon), m(onHero, o.onHero), m(heroDim, o.heroDim), m(disc, o.disc), m(onDisc, o.onDisc), m(discDim, o.discDim),
        m(blocks, o.blocks), m(kinds, o.kinds),
    )
}

private fun c(hex: Int) = Color(0xFF000000 or hex.toLong())

internal fun colors(
    ground: Int, field: Int, soft: Int, line: Int, text: Int, dim: Int, accent: Int, onAccent: Int, touch: Int, onTouch: Int, good: Int, bad: Int,
    hero: Int, heroDeep: Int, heroArea: Int, heroLine: Int, heroBar: Int, heroSoon: Int, onHero: Int, heroDim: Int, disc: Int, onDisc: Int, discDim: Int,
    blocks: List<Pair<Int, Int>>, kinds: List<Pair<Int, Int>>,
) = Colors(
    c(ground), c(field), c(soft), c(line), c(text), c(dim), c(accent), c(onAccent), c(touch), c(onTouch), c(good), c(bad),
    c(hero), c(heroDeep), c(heroArea), c(heroLine), c(heroBar), c(heroSoon), c(onHero), c(heroDim), c(disc), c(onDisc), c(discDim),
    blocks.map { (a, b) -> c(a) to c(b) }, kinds.map { (a, b) -> c(a) to c(b) },
)

private val LocalColors = staticCompositionLocalOf { Theme.SADDLE.colors }

val colors: Colors @Composable get() = LocalColors.current

@OptIn(ExperimentalTextApi::class)
private fun weight(of: FontWeight) = Font(R.font.instrument, of, variationSettings = FontVariation.Settings(FontVariation.weight(of.weight)))
private val letters = FontFamily(weight(FontWeight.Medium), weight(FontWeight.SemiBold), weight(FontWeight.Bold))

private fun type(size: Int, weight: FontWeight, line: Int = size * 5 / 4, spacing: Float = 0f) =
    TextStyle(fontFamily = letters, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp, letterSpacing = spacing.sp, fontFeatureSettings = "tnum")

object Type {
    val total = type(56, FontWeight.Medium, line = 60, spacing = -2.4f)
    val title = type(30, FontWeight.Medium, line = 35, spacing = -0.9f)
    val number = type(36, FontWeight.Medium, spacing = -1.2f)
    val key = type(26, FontWeight.Medium)
    val glance = type(24, FontWeight.Medium, line = 29, spacing = -0.7f)
    val card = type(19, FontWeight.SemiBold, line = 24, spacing = -0.3f)
    val strong = type(16, FontWeight.SemiBold, line = 21)
    val body = type(16, FontWeight.Medium, line = 22)
    /** Nothing is smaller than this. */
    val small = type(14, FontWeight.Medium, line = 19)
}

val ControlShape = RoundedCornerShape(14.dp)
val TileShape = RoundedCornerShape(12.dp)
val BlockShape = RoundedCornerShape(20.dp)

/** Things settle quickly and gently. All of it stops when the phone's own animations are off. */
val Settle = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)

@Composable
fun HishabTheme(theme: Theme = Theme.SADDLE, feel: Feel = Feel.None, content: @Composable () -> Unit) {
    // Another palette flows over the old one instead of snapping.
    var before by remember { mutableStateOf(theme) }
    var after by remember { mutableStateOf(theme) }
    val way = remember { Animatable(1f) }
    LaunchedEffect(theme) { if (theme != after) { before = after; after = theme; way.snapTo(0f); way.animateTo(1f, tween(420, easing = Settle)) } }
    val c = if (way.value >= 1f && after == theme) theme.colors else if (after != theme) after.colors else before.colors.toward(after.colors, way.value)
    val scheme = (if (theme.night) darkColorScheme() else lightColorScheme()).copy(primary = c.accent, onPrimary = c.onAccent, background = c.ground, surface = c.ground, onSurface = c.text, onSurfaceVariant = c.dim, surfaceVariant = c.soft, outline = c.line, outlineVariant = c.line, surfaceContainerHigh = c.ground)
    MaterialTheme(scheme) {
        CompositionLocalProvider(LocalColors provides c, LocalFeel provides feel, LocalTextStyle provides Type.body, LocalContentColor provides c.text, content = content)
    }
}

val Category?.icon: Int
    get() = when (this?.base) {
        Category.FOOD -> R.drawable.ic_food
        Category.TRANSPORT -> R.drawable.ic_transport
        Category.SHOPPING -> R.drawable.ic_shopping
        Category.BILLS -> R.drawable.ic_bills
        Category.HEALTH -> R.drawable.ic_health
        Category.FUN -> R.drawable.ic_fun
        Category.GIVING -> R.drawable.ic_giving
        Category.OTHER, null -> R.drawable.ic_other
        else -> SIGNS[this?.sign] ?: R.drawable.ic_own_tag
    }

/** Pictures to choose from for sections of one's own. */
internal val SIGNS: Map<String, Int> = linkedMapOf(
    "baby" to R.drawable.ic_own_baby,
    "basket" to R.drawable.ic_own_basket,
    "bike" to R.drawable.ic_own_bike,
    "boat" to R.drawable.ic_own_boat,
    "book" to R.drawable.ic_own_book,
    "briefcase" to R.drawable.ic_own_briefcase,
    "cake" to R.drawable.ic_own_cake,
    "camera" to R.drawable.ic_own_camera,
    "car" to R.drawable.ic_own_car,
    "cup" to R.drawable.ic_own_cup,
    "dumbbell" to R.drawable.ic_own_dumbbell,
    "fork" to R.drawable.ic_own_fork,
    "game" to R.drawable.ic_own_game,
    "gift" to R.drawable.ic_own_gift,
    "glass" to R.drawable.ic_own_glass,
    "heart" to R.drawable.ic_own_heart,
    "house" to R.drawable.ic_own_house,
    "laptop" to R.drawable.ic_own_laptop,
    "music" to R.drawable.ic_own_music,
    "palette" to R.drawable.ic_own_palette,
    "paw" to R.drawable.ic_own_paw,
    "people" to R.drawable.ic_own_people,
    "phone" to R.drawable.ic_own_phone,
    "plane" to R.drawable.ic_own_plane,
    "plant" to R.drawable.ic_own_plant,
    "ring" to R.drawable.ic_own_ring,
    "school" to R.drawable.ic_own_school,
    "scissors" to R.drawable.ic_own_scissors,
    "shield" to R.drawable.ic_own_shield,
    "shirt" to R.drawable.ic_own_shirt,
    "smoke" to R.drawable.ic_own_smoke,
    "star" to R.drawable.ic_own_star,
    "tag" to R.drawable.ic_own_tag,
    "tools" to R.drawable.ic_own_tools,
    "wash" to R.drawable.ic_own_wash,
    "wrench" to R.drawable.ic_own_wrench,
    "phone" to R.drawable.ic_own_phone, "repeat" to R.drawable.ic_repeat, "bank" to R.drawable.ic_bank,
)

val AccountType.icon: Int
    @DrawableRes get() = when (this) {
        AccountType.CASH -> R.drawable.ic_cash
        AccountType.BANK -> R.drawable.ic_bank
        AccountType.SAVINGS -> R.drawable.ic_savings
        AccountType.WALLET -> R.drawable.ic_wallet
        AccountType.CREDIT -> R.drawable.ic_card
        AccountType.HELD -> R.drawable.ic_lock
        AccountType.THING -> R.drawable.ic_thing
    }

val Entry.icon: Int
    @DrawableRes get() = when (kind) {
        Kind.EXPENSE -> category.icon
        Kind.INCOME, Kind.REPAY, Kind.HELD_IN, Kind.BORROW -> R.drawable.ic_money_in
        Kind.LEND, Kind.OLD_LOAN, Kind.OLD_DEBT, Kind.HELD_OUT, Kind.GIVE_UP, Kind.PAY_BACK -> R.drawable.ic_lend
        Kind.TRANSFER -> R.drawable.ic_swap
        Kind.CORRECTION, Kind.OPENING -> R.drawable.ic_pencil
    }

@Composable
fun Picture(@DrawableRes icon: Int, color: Color = colors.text, modifier: Modifier = Modifier, size: Dp = 22.dp) =
    Icon(painterResource(icon), null, modifier.size(size), tint = color)

/** The square at the start of a row. */
@Composable
fun Tile(@DrawableRes icon: Int, modifier: Modifier = Modifier, size: Dp = 40.dp, ground: Color = colors.soft, color: Color = colors.accent) =
    Box(modifier.size(size).background(ground, TileShape), Alignment.Center) { Picture(icon, color, size = size * 0.52f) }

/** A person: the first letter of their name, round so it never looks like a kind of spending. */
@Composable
fun Initial(name: String, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    Box(modifier.size(size).background(colors.soft, CircleShape), Alignment.Center) {
        Text(name.trim().take(1).uppercase(), color = colors.accent, style = Type.strong.copy(fontSize = (size.value * 0.4f).sp))
    }
}

/** What stands for an entry: the person it is about, or its kind. */
@Composable
fun Mark(e: Entry, size: Dp = 40.dp) = if (e.person != null && e.person != Parser.FRIENDS) Initial(e.person!!, size = size) else Tile(e.icon, size = size)

/** The mark of a currency: its symbol, or the bottle cap. */
@Composable
fun Coin(money: Money, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    if (money.code == Currencies.CAPS) Tile(R.drawable.ic_cap, modifier, size)
    else Box(modifier.size(size).background(colors.soft, TileShape), Alignment.Center) {
        val room = size.value * if (money.symbol.length > 2) 0.3f else 0.42f
        Text(money.symbol, color = colors.accent, style = Type.strong.copy(fontSize = room.sp, lineHeight = room.sp), maxLines = 1)
    }
}

@OptIn(ExperimentalFoundationApi::class)
/** Like clickable, but the thing itself gives a little under the finger, and ticks. */
fun Modifier.tap(enabled: Boolean = true, label: String? = null, give: Float = 0.03f, onLong: (() -> Unit)? = null, longLabel: String? = null, onClick: () -> Unit): Modifier = composed {
    val touches = remember { MutableInteractionSource() }
    val pressed by touches.collectIsPressedAsState()
    val feel = LocalFeel.current
    val press by animateFloatAsState(if (pressed) 1f else 0f, if (pressed) tween(60) else spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow), label = "press")
    graphicsLayer {
        scaleX = 1f - give * press
        scaleY = scaleX
        alpha = 1f - 0.35f * press.coerceIn(0f, 1f)
    }.combinedClickable(touches, null, enabled, label, Role.Button, onLongClickLabel = longLabel, onLongClick = onLong?.let { { feel.stop(); it() } }) { feel.tick(); onClick() }
}

/** For rows across the whole screen, which look odd when they shrink. */
fun Modifier.press(enabled: Boolean = true, label: String? = null, onClick: () -> Unit): Modifier = composed {
    val touches = remember { MutableInteractionSource() }
    val pressed by touches.collectIsPressedAsState()
    val feel = LocalFeel.current
    val shade by animateFloatAsState(if (pressed) 1f else 0f, tween(if (pressed) 40 else 220), label = "press")
    val ground = colors.soft
    drawBehind { if (shade > 0f) drawRect(ground, alpha = shade) }.clickable(touches, null, enabled, label, Role.Button) { feel.tick(); onClick() }
}

/** Runs from the old amount to the new one, in whole units so the digits don't flicker. */
@Composable
fun rolling(target: Long, one: Long): Long {
    val progress = remember { Animatable(1f) }
    var from by remember { mutableLongStateOf(target) }
    var to by remember { mutableLongStateOf(target) }
    val shown = if (progress.value >= 1f) to else (from + ((to - from) * progress.value.toDouble()).toLong()).let { it - it % one }
    LaunchedEffect(target) {
        if (target == to) return@LaunchedEffect
        from = shown
        progress.snapTo(0f)
        to = target
        progress.animateTo(1f, tween(if (abs(to - from) < one) 0 else 620, easing = Settle))
    }
    return shown
}

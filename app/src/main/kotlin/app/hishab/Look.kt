package app.hishab

import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import android.content.res.Configuration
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
import androidx.compose.ui.graphics.colorspace.ColorSpaces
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
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt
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
    /** The look this is a part of (its page, a card, its top). What is worked out below is the same for all of them. */
    private val of: Colors? = null,
    /** Shades, places and calm ones that are given already: halfway between two looks. */
    private val mixed: Triple<List<Pair<Color, Color>>, List<Pair<Color, Color>>, List<Pair<Color, Color>>>? = null,
) {
    /** Everything a tile, a block or a chip can lie on. Nothing filled may come close to any of these. */
    val grounds: List<Color> get() = listOf(hero, ground, soft, this.field)

    /**
     * Enough colours for every section to have one of its own: the palette, and darker and lighter ones of each. Every one is
     * well clear of everything it can lie on, can be written on, and the ones furthest apart come first. Of two that are
     * equally far, the one with more colour in it: grey on grey is what nobody can tell apart.
     */
    val shades: List<Pair<Color, Color>> by lazy {
        (mixed?.first ?: of?.shades)?.let { return@lazy it }
        val all = tones(near = true)
        val out = all.take(1).toMutableList()
        while (out.size < minOf(16, all.size)) out += all.filter { it !in out }.maxByOrNull { c -> out.minOf { away(it.first, c.first) } * (1 + 1.2f * colour(c.first)) * (if (c.first in own) 1.3f else 1f) } ?: break
        out.ifEmpty { kinds }
    }

    /**
     * For the blocks of places: their own ones that stand out from the page, and then the palette, darker or lighter, whatever is
     * furthest from everything before it. Blocks are big, so the neighbours of the palette are not for them.
     */
    val places: List<Pair<Color, Color>> by lazy {
        (mixed?.second ?: of?.places)?.let { return@lazy it }
        val left = tones(near = false).toMutableList()
        buildList {
            addAll(blocks.filter { away(it.first, hero) >= 0.115f })
            repeat(minOf(10 - size, left.size)) { left.maxByOrNull { s -> minOf(away(s.first, hero), minOf { away(it.first, s.first) }) }?.let { add(it); left.remove(it) } }
        }
    }

    /** For big buttons and figures side by side, on the page or on a card. Never the strong colour: that is for what the finger holds. */
    val calm: List<Pair<Color, Color>> by lazy {
        (mixed?.third ?: of?.calm)?.let { return@lazy it }
        val all = tones(near = false).filter { away(it.first, touch) > 0.12f }
        val out = blocks.filter { b -> b.first != touch && grounds.all { clear(b.first, it) } }.take(3).toMutableList()
        while (out.size < 3) out += all.filter { it !in out }.maxByOrNull { c -> (out.map { away(it.first, c.first) } + grounds.map { away(it, c.first) }).min() } ?: break
        out.ifEmpty { kinds.take(3) }
    }

    private val own: List<Color> by lazy { (listOf(touch) + kinds.map { it.first } + blocks.map { it.first }).distinct() }

    /** Every colour that can be used for a filled thing, with the ink for it. */
    private fun tones(near: Boolean): List<Pair<Color, Color>> {
        fun apart(a: Color, b: Color) = (maxOf(a.luminance(), b.luminance()) + 0.05f) / (minOf(a.luminance(), b.luminance()) + 0.05f)
        val inks = listOf(text, field, onHero, hero, onTouch).let { all -> listOf(all.minBy { it.luminance() }, all.maxBy { it.luminance() }) }
        // The palette alone is too small for that many. Its neighbours on the colour wheel belong to it: next to orange a brick red, an ochre and a mustard.
        val from = own + if (near) own.filter { colour(it) > 0.05f }.flatMap { c -> listOf(-14f, 18f, 34f).map { c.turned(it) } } else emptyList()
        return (from + from.flatMap { c -> inks.flatMap { ink -> listOf(0.2f, 0.38f, 0.55f).map { lerp(c, ink, it) } } }).distinct()
            .filter { c -> c == touch || grounds.all { clear(c, it) } }
            .mapNotNull { c -> inks.maxBy { apart(it, c) }.let { ink -> if (apart(ink, c) >= 4.5f) c to ink else null } }
    }
}

/** Halfway between two palettes, for the moment one flows into the other. */
internal fun Colors.toward(o: Colors, t: Float): Colors {
    fun m(a: Color, b: Color) = lerp(a, b, t)
    fun m(a: List<Pair<Color, Color>>, b: List<Pair<Color, Color>>) = b.indices.map { i -> a.getOrElse(i) { b[i] }.let { m(it.first, b[i].first) to m(it.second, b[i].second) } }
    return Colors(
        m(ground, o.ground), m(field, o.field), m(soft, o.soft), m(line, o.line), m(text, o.text), m(dim, o.dim), m(accent, o.accent), m(onAccent, o.onAccent), m(touch, o.touch), m(onTouch, o.onTouch), m(good, o.good), m(bad, o.bad),
        m(hero, o.hero), m(heroDeep, o.heroDeep), m(heroArea, o.heroArea), m(heroLine, o.heroLine), m(heroBar, o.heroBar), m(heroSoon, o.heroSoon), m(onHero, o.onHero), m(heroDim, o.heroDim), m(disc, o.disc), m(onDisc, o.onDisc), m(discDim, o.discDim),
        m(blocks, o.blocks), m(kinds, o.kinds), mixed = Triple(m(shades, o.shades), m(places, o.places), m(calm, o.calm)),
    )
}

private fun c(hex: Int) = Color(0xFF000000 or hex.toLong())

internal fun colors(
    ground: Int, field: Int, soft: Int, line: Int, text: Int, dim: Int, accent: Int, onAccent: Int, touch: Int, onTouch: Int, good: Int, bad: Int,
    hero: Int, heroDeep: Int, heroArea: Int, heroLine: Int, heroBar: Int, heroSoon: Int, onHero: Int, heroDim: Int, disc: Int, onDisc: Int, discDim: Int,
    blocks: List<Pair<Int, Int>>, kinds: List<Pair<Int, Int>>,
): Colors {
    val back = c(hero); val light = back.luminance() > 0.2f; val front = c(onHero)
    // At night every layer has to be a clear step lighter than the one behind it: the page, a card on it, a button on that.
    val page = c(ground); val night = page.luminance() < 0.3f
    val card = if (night) c(field).from(page, 0.075f, Color.White) else c(field)
    val button = if (night) c(soft).from(card, 0.07f, Color.White) else c(soft)
    return Colors(
        page, card, button, if (night) c(line).from(card, 0.1f, Color.White) else c(line), c(text), if (night) c(dim).readableOn(lerp(button, c(text), 0.07f), c(text)) else c(dim), c(accent), c(onAccent), c(touch), c(onTouch), c(good), c(bad),
        // What lies on the coloured top is pushed until it can be told from it: lighter for the area of the month, darker for the strip under it.
        back, c(heroDeep).from(back, 0.075f, if (light) front else Color.Black), c(heroArea).from(back, 0.09f, if (back.luminance() > 0.55f) front else if (light) Color.White else front), c(heroLine), c(heroBar), c(heroSoon).from(back, 0.125f, if (light) front else Color.White), front, c(heroDim), c(disc), c(onDisc), c(discDim),
        blocks.map { (a, b) -> c(a) to c(b) }, kinds.map { (a, b) -> c(a) to c(b) },
    )
}

/** Lightness, and how much colour there is in two directions, as the eye sees it. */
private fun Color.seen(): FloatArray = convert(ColorSpaces.Oklab).let { floatArrayOf(it.red, it.green, it.blue) }

/** How far apart two colours look. Below 0.1 they run into each other, whatever the numbers in them say. */
internal fun away(a: Color, b: Color): Float { val x = a.seen(); val y = b.seen(); return sqrt((0..2).sumOf { ((x[it] - y[it]) * (x[it] - y[it])).toDouble() }).toFloat() }
/** The same lightness, a little further round the colour wheel, and a little calmer. */
private fun Color.turned(degrees: Float): Color = seen().let { (l, a, b) ->
    val r = degrees * PI.toFloat() / 180
    Color(l, 0.85f * (a * cos(r) - b * sin(r)), 0.85f * (a * sin(r) + b * cos(r)), 1f, ColorSpaces.Oklab).convert(ColorSpaces.Srgb).let { Color(it.red.coerceIn(0f, 1f), it.green.coerceIn(0f, 1f), it.blue.coerceIn(0f, 1f)) }
}
internal fun colour(c: Color): Float = c.seen().let { hypot(it[1], it[2]) }

/** Whether [c] can lie on [ground]: clearly lighter or darker, or a little closer when it is another colour altogether. */
internal fun clear(c: Color, ground: Color): Boolean {
    val d = away(c, ground)
    return d >= 0.15f || d >= 0.1f && c.seen().let { x -> ground.seen().let { y -> hypot(x[1] - y[1], x[2] - y[2]) } } >= 0.085f
}

/** Quiet words, moved towards the loud ones until they can be read on [ground]. */
private fun Color.readableOn(ground: Color, to: Color): Color = (0..20).map { lerp(this, to, it / 20f) }.first { c -> c == to || (maxOf(c.luminance(), ground.luminance()) + 0.05f) / (minOf(c.luminance(), ground.luminance()) + 0.05f) >= 4.7f }

/** This colour, moved towards [to] until it is at least [least] away from [ground]. On the wrong side of the ground it starts at the ground. */
private fun Color.from(ground: Color, least: Float, to: Color): Color {
    if (away(this, ground) >= least) return this
    val start = if ((luminance() > ground.luminance()) == (to.luminance() > ground.luminance())) this else ground
    return (1..50).map { lerp(start, to, it / 50f) }.firstOrNull { away(it, ground) >= least } ?: to
}

/** The thin edge around what the finger holds: the light one of the palette, dimmed towards what is behind it. White was far too white. */
val Colors.edge: Color get() = lerp(listOf(field, onTouch, heroLine, text, onHero).maxBy { it.luminance() }, hero, 0.38f)

internal val LocalColors = staticCompositionLocalOf { Theme.SADDLE.colors }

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
    /** Nothing is smaller than this, before [Sizing]. */
    val small = type(14, FontWeight.Medium, line = 19)
}

val ControlShape = RoundedCornerShape(14.dp)
val TileShape = RoundedCornerShape(12.dp)
val BlockShape = RoundedCornerShape(20.dp)

/** Things settle quickly and gently. All of it stops when the phone's own animations are off. */
val Settle = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)

/** How big everything is: letters, buttons and the space between them together. The phone's own letter size comes on top. */
enum class Sizing(val label: String, val by: Float) { SMALL("Small", 0.8f), NORMAL("Normal", 0.88f), LARGE("Large", 1f) }

/** Draws [content] as if the screen had more room, so nothing has to know about it. */
@Composable
private fun Sized(sizing: Sizing, content: @Composable () -> Unit) {
    val real = LocalDensity.current
    val screen = LocalConfiguration.current
    // A tablet is held further away.
    val by = sizing.by * if (minOf(screen.screenWidthDp, screen.screenHeightDp) >= 580) 1.3f else 1f
    val roomier = remember(screen, by) {
        Configuration(screen).apply { screenWidthDp = (screen.screenWidthDp / by).toInt(); screenHeightDp = (screen.screenHeightDp / by).toInt() }
    }
    // Fingers don't shrink along: what is drawn smaller still answers as far around it as before.
    val touch = LocalViewConfiguration.current
    val finger = remember(touch, by) { object : ViewConfiguration by touch { override val minimumTouchTargetSize = touch.minimumTouchTargetSize / by } }
    CompositionLocalProvider(LocalDensity provides Density(real.density * by, real.fontScale), LocalConfiguration provides roomier, LocalViewConfiguration provides finger, content = content)
}

@Composable
fun HishabTheme(theme: Theme = Theme.SADDLE, feel: Feel = Feel.None, sizing: Sizing = Sizing.NORMAL, content: @Composable () -> Unit) {
    // Another palette flows over the old one instead of snapping.
    var before by remember { mutableStateOf(theme) }
    var after by remember { mutableStateOf(theme) }
    val way = remember { Animatable(1f) }
    LaunchedEffect(theme) { if (theme != after) { before = after; after = theme; way.snapTo(0f); way.animateTo(1f, tween(420, easing = Settle)) } }
    val c = if (way.value >= 1f && after == theme) theme.colors else if (after != theme) after.colors else before.colors.toward(after.colors, way.value)
    val scheme = (if (theme.night) darkColorScheme() else lightColorScheme()).copy(primary = c.accent, onPrimary = c.onAccent, background = c.ground, surface = c.ground, onSurface = c.text, onSurfaceVariant = c.dim, surfaceVariant = c.soft, outline = c.line, outlineVariant = c.line, surfaceContainerHigh = c.ground)
    MaterialTheme(scheme) {
        // English only, so everything runs from the left, also on a phone in Arabic or Urdu. Graphs and sliders count on it.
        CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr, LocalBase provides c, LocalColors provides remember(c) { c.page() }, LocalFeel provides feel, LocalTextStyle provides Type.body, LocalContentColor provides c.text) { Sized(sizing, content) }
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
    @DrawableRes get() = if (heldMoves.isNotEmpty() && toAccount != null) R.drawable.ic_swap else when (kind) {
        Kind.EXPENSE -> category.icon
        Kind.INCOME, Kind.REPAY, Kind.HELD_IN, Kind.BORROW -> R.drawable.ic_money_in
        Kind.LEND, Kind.OLD_LOAN, Kind.OLD_DEBT, Kind.HELD_OUT, Kind.GIVE_UP, Kind.PAY_BACK -> R.drawable.ic_lend
        Kind.TRANSFER, Kind.HELD_MOVE -> R.drawable.ic_swap
        Kind.CORRECTION, Kind.OPENING -> R.drawable.ic_pencil
    }

@Composable
fun Picture(@DrawableRes icon: Int, color: Color = colors.text, modifier: Modifier = Modifier, size: Dp = 22.dp) =
    Icon(painterResource(icon), null, modifier.size(size), tint = color)

/** The square at the start of a row. */
@Composable
fun Tile(@DrawableRes icon: Int, modifier: Modifier = Modifier, size: Dp = 40.dp, ground: Color? = null, color: Color? = null, /** Its place in a list where no two should look alike. */ nth: Int? = null) {
    // In the colours of the theme, not in grey: the lower half of a page is mostly lists.
    val (own, ink) = if (nth != null) LocalBase.current.shades.let { it[nth % it.size] } else ownColor(icon)
    Box(modifier.size(size).background(ground ?: own, TileShape), Alignment.Center) { Picture(icon, color ?: ink, size = size * 0.52f) }
}

/** A person: the first letter of their name, round so it never looks like a kind of spending. */
@Composable
fun Initial(name: String, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    val (ground, ink) = ownColor(name.trim().lowercase().hashCode())
    Box(modifier.size(size).background(ground, CircleShape), Alignment.Center) {
        // Of two Johns one is J and the other JB.
        val letters = name.trim().split(" ").filter { it.isNotEmpty() }.let { all -> all.take(1) + all.drop(1).takeLast(1) }.joinToString("") { it.take(1) }.uppercase()
        Text(letters, color = ink, style = Type.strong.copy(fontSize = (size.value * if (letters.length > 1) 0.34f else 0.4f).sp), maxLines = 1, softWrap = false)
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
fun Modifier.tap(enabled: Boolean = true, label: String? = null, give: Float = 0.03f, onLong: (() -> Unit)? = null, longLabel: String? = null, /** A big button sounds deeper than a key. */ big: Boolean = false, onClick: () -> Unit): Modifier = composed {
    val touches = remember { MutableInteractionSource() }
    val pressed by touches.collectIsPressedAsState()
    val feel = LocalFeel.current
    val press by animateFloatAsState(if (pressed) 1f else 0f, if (pressed) tween(60) else spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow), label = "press")
    graphicsLayer {
        scaleX = 1f - give * press
        scaleY = scaleX
        alpha = 1f - 0.35f * press.coerceIn(0f, 1f)
    }.combinedClickable(touches, null, enabled, label, Role.Button, onLongClickLabel = longLabel, onLongClick = onLong?.let { { feel.stop(); it() } }) { feel.key(big); onClick() }
}

/** For rows across the whole screen, which look odd when they shrink. */
fun Modifier.press(enabled: Boolean = true, label: String? = null, onClick: () -> Unit): Modifier = composed {
    val touches = remember { MutableInteractionSource() }
    val pressed by touches.collectIsPressedAsState()
    val feel = LocalFeel.current
    val shade by animateFloatAsState(if (pressed) 1f else 0f, tween(if (pressed) 40 else 220), label = "press")
    val ground = colors.soft
    drawBehind { if (shade > 0f) drawRect(ground, alpha = shade) }.clickable(touches, null, enabled, label, Role.Button) { feel.key(); onClick() }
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

/** A slider with a handle to hold: the strong colour with a light edge, on a full track. */
@Composable
fun Handle(value: Float, onChange: (Float) -> Unit, modifier: Modifier = Modifier, range: ClosedFloatingPointRange<Float> = 0f..1f) {
    val c = colors
    val change by rememberUpdatedState(onChange)
    val part = ((value - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)
    BoxWithConstraints(
        modifier.semantics { progressBarRangeInfo = ProgressBarRangeInfo(value, range); setProgress { change(it.coerceIn(range)); true } }
            .pointerInput(range) {
                fun at(x: Float) = range.start + ((x - 17.dp.toPx()) / (size.width - 34.dp.toPx())).coerceIn(0f, 1f) * (range.endInclusive - range.start)
                detectTapGestures { change(at(it.x)) }
            }
            .pointerInput(range) {
                fun at(x: Float) = range.start + ((x - 17.dp.toPx()) / (size.width - 34.dp.toPx())).coerceIn(0f, 1f) * (range.endInclusive - range.start)
                detectHorizontalDragGestures { p, _ -> p.consume(); change(at(p.position.x)) }
            },
        Alignment.CenterStart,
    ) {
        val room = maxWidth - 34.dp
        Box(Modifier.fillMaxWidth().height(14.dp).background(c.soft, CircleShape))
        Box(Modifier.width(17.dp + room * part).height(14.dp).background(c.accent, CircleShape))
        Row(Modifier.offset(x = room * part).size(34.dp, 44.dp).background(c.edge, RoundedCornerShape(15.dp)).padding(1.5.dp).background(c.touch, RoundedCornerShape(13.5.dp)), Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            repeat(2) { Box(Modifier.size(2.dp, 15.dp).background(c.onTouch, CircleShape)) }
        }
    }
}

/** One of the theme's own colours, always the same one for the same thing. With the ink that can be read on it. */
@Composable
fun ownColor(of: Int): Pair<Color, Color> {
    val all = LocalBase.current.shades; val sections = LocalSectionIcons.current
    // A section has the colour of its place in the list, so no two are alike. Everything else shares what is left.
    val at = sections.indexOf(of).takeIf { it >= 0 } ?: (sections.size + (of and 0xFFFF) % maxOf(1, all.size - sections.size))
    return all[at % all.size]
}

/** The pictures of the sections, in their order. */
val LocalSectionIcons = staticCompositionLocalOf { emptyList<Int>() }

/** The same palette as seen on the coloured top. Everything put there takes its colours from here by itself. */
private fun Colors.top(): Colors {
    // Green and red have to be readable on it, and the night has lighter ones.
    val like = if (hero.luminance() < 0.2f) Theme.HEARTH_NIGHT.colors else this
    return Colors(
        // Chips, quiet buttons and fields lie in front, so they are lighter than what is behind them.
        hero, if (hero.luminance() > 0.2f) lerp(hero, field, 0.85f) else onHero.copy(alpha = 0.17f).compositeOver(hero), if (hero.luminance() > 0.2f) lerp(hero, field, 0.85f) else onHero.copy(alpha = 0.17f).compositeOver(hero),
        onHero.copy(alpha = 0.18f).compositeOver(hero), onHero, heroDim, onHero, hero, touch, onTouch, like.good, like.bad,
        hero, heroDeep, heroArea, heroLine, heroBar, heroSoon, onHero, heroDim, disc, onDisc, discDim, blocks, kinds, this,
    )
}

private fun Colors.with(ground: Color, field: Color, soft: Color, line: Color, good: Color = this.good, bad: Color = this.bad) = Colors(
    ground, field, soft, line, text, dim, accent, onAccent, touch, onTouch, good, bad,
    hero, heroDeep, heroArea, heroLine, heroBar, heroSoon, onHero, heroDim, disc, onDisc, discDim, blocks, kinds, this,
)

internal val Colors.night: Boolean get() = ground.luminance() < 0.3f

/** The page: the darker case that the light keys and cards sit in. What is in front is always lighter than what is behind it. */
internal fun Colors.page(): Colors = if (night) this else with(soft, field, field, lerp(soft, text, 0.16f), lerp(good, text, 0.3f), lerp(bad, text, 0.25f))

/** On a card, which lies on the page. */
internal fun Colors.raised(): Colors = if (night) onHero.copy(alpha = 0.13f).compositeOver(hero).let { g -> with(g, lerp(g, onHero, 0.1f), lerp(g, onHero, 0.14f), lerp(g, onHero, 0.18f)) } else card()
private fun Colors.card(): Colors = if (night) with(field, soft, lerp(soft, text, 0.05f), line) else with(field, ground, soft, line)

/** The palette itself, before it was made into a page or a card. */
internal val LocalBase = staticCompositionLocalOf { Theme.SADDLE.colors }

/** Whether this is on a card already. Rows that are not become keys of their own. */
val LocalOnCard = staticCompositionLocalOf { false }

/** Everything in [content] takes its colours as on the coloured top. */
@Composable
fun OnTop(content: @Composable () -> Unit) {
    val top = LocalBase.current.let { c -> remember(c) { c.top() } }
    CompositionLocalProvider(LocalColors provides top, LocalContentColor provides top.text, content = content)
}

/** Everything in [content] takes its colours as on a card. */
@Composable
fun OnCard(content: @Composable () -> Unit) {
    // At night a card on the coloured top would be as dark as the top itself, so there it is as light as a chip.
    val base = LocalBase.current; val raised = LocalColors.current.ground == base.hero
    val card = remember(base, raised) { if (raised) base.raised() else base.card() }
    CompositionLocalProvider(LocalColors provides card, LocalContentColor provides card.text, LocalOnCard provides true, content = content)
}

/** Puts [content] on a light card. The lower half of a page is made of these. */
@Composable
fun Card(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = OnCard {
    Column(modifier.fillMaxWidth().padding(horizontal = 9.dp).clip(BlockShape).background(colors.ground), content = content)
}

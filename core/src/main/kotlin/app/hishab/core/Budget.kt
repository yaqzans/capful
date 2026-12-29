package app.hishab.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * A budget nobody has to make. The owner picks one thing: how much to keep each month. What comes in, less that, is what can be
 * spent. It is shared out the way they already spend, with a little less on what can be skipped and nothing less on bills,
 * health and giving. It compares only with their own past, and it never blames.
 */
class Budget(
    private val book: Book, entries: List<Entry>, bills: List<Bill>, months: List<MonthView>, private val today: LocalDate, zone: ZoneId,
    /** How much to keep each month. Null when there is no budget yet: then this is only what one would look like. */
    val keep: Long?,
    /** What comes in each month, when the owner said so. Otherwise it is worked out. */
    private val said: Long? = null,
    /** What the owner wants to spend on one kind, whatever the rest does. */
    private val limits: (Category) -> Long? = { null },
) {
    enum class State { FINE, FAST, OVER }

    /** One kind of spending: what it usually costs, what it may cost, and where it stands. */
    data class Part(
        val kind: Category, val usual: Long, val plan: Long, val spent: Long,
        /** About how much of it would be gone by today. The same as [spent] for what comes all at once, like rent. */
        val byNow: Long,
        /** The owner set this one by hand. */
        val own: Boolean = false,
    ) {
        val left: Long get() = plan - spent
        val state: State get() = if (kind.base == Category.GIVING || kind.base == Category.HEALTH) State.FINE // Nobody should think twice about these.
            else if (spent * 100 > plan * 102) State.OVER else if (spent > byNow + plan / 8) State.FAST else State.FINE
    }

    /** Something that can be done, in one sentence. */
    data class Advice(val kind: Category, val title: String, val what: String)

    private val money = book.money
    private val now = months.lastOrNull()
    private val dated = entries.map { Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate() to it }
    private val first: LocalDate? = dated.filter { it.second.spending > 0 || it.second.kind == Kind.INCOME }.minOfOrNull { it.first }
    private val span: Long = first?.let { today.toEpochDay() - it.toEpochDay() + 1 } ?: 0

    /** Up to three whole months. The one somebody started in only counts when it is nearly whole. */
    private val whole = months.dropLast(1).filter { m -> first != null && m.month.atDay(1).plusDays(6) >= first }.takeLast(3)

    /** Days until there is enough to go by. */
    val wait: Int = if (whole.isNotEmpty()) 0 else (DAYS - span).coerceAtLeast(0).toInt()
    val ready: Boolean get() = wait == 0 && usual.isNotEmpty()

    private val daysInMonth = today.lengthOfMonth()
    /** Today counts: there is still something to spend. */
    val daysLeft: Int = daysInMonth - today.dayOfMonth + 1

    /** What each kind usually comes to in a month. */
    private val usual: Map<Category, Long> = run {
        fun kind(c: Category?) = c ?: Category.OTHER
        val known = if (whole.isNotEmpty()) whole.flatMap { it.kinds }.groupBy({ kind(it.first) }, { it.second }).mapValues { it.value.sum() / whole.size }
        else dated.filter { it.second.spending > 0 }.groupBy({ kind(Months.kindOf(it.second)) }, { it.second.spending }).mapValues { (k, all) -> if (steady(k)) all.sum() * 30 / maxOf(span, 1) else all.sum() * 30 / maxOf(span, 30) }
        val due = bills.groupBy { kind(it.category) }.mapValues { (_, some) -> some.sumOf { it.perMonth } }
        // Bills that are written down are certain, whatever the months before say.
        (known.keys + due.keys).associateWith { maxOf(known[it] ?: 0, due[it] ?: 0) }.filterValues { it > 0 }
    }
    private val usually = usual.values.sum()

    /** What comes in each month, or null when nothing ever did. */
    val income: Long? = said ?: whole.map { it.income }.filter { it > 0 }.takeIf { it.isNotEmpty() }?.let { all -> all.sorted()[all.size / 2] } ?: now?.income?.takeIf { it > 0 }

    /** Without an income to go by, keeping something means spending that much less than usual. */
    val coming: Long = income ?: usually

    /** What stays at the end of a month now. Below zero when more goes out than comes in. */
    val keptNow: Long = coming - usually

    /** The most that can be kept without giving up anything that is needed. */
    val most: Long = (coming - usual.entries.sumOf { (k, u) -> limits(k) ?: (u - u * flex(k) / 100) }).coerceAtLeast(0).let(::down)

    /** Less than halfway to the most: something that can be kept up. */
    val easy: Long = down(keptNow.coerceIn(0, most) + (most - keptNow.coerceIn(0, most)) * 2 / 5)

    /** What it looks like when [keep] is kept. */
    fun parts(keep: Long): List<Part> {
        val cut = usually - usual.keys.sumOf { k -> limits(k)?.let { usual.getValue(k) - it } ?: 0 } - (coming - keep)
        val give = usual.entries.sumOf { (k, u) -> if (limits(k) != null) 0 else u * flex(k) / 100 }
        val part = if (give <= 0) 0.0 else (cut.toDouble() / give).coerceIn(0.0, 1.0)
        val spent = now?.kinds.orEmpty().groupBy({ it.first ?: Category.OTHER }, { it.second }).mapValues { it.value.sum() }
        return (usual.keys + spent.keys).map { k ->
            val u = usual[k] ?: 0
            val plan = limits(k) ?: (u - u * flex(k) / 100 * part).toLong().let { if (part > 0 && flex(k) > 0) down(it) else up(it) }
            val gone = spent[k] ?: 0
            Part(k, u, plan, gone, if (steady(k)) plan * today.dayOfMonth / daysInMonth else gone, limits(k) != null)
        }.sortedWith(compareBy({ !steady(it.kind) }, { -maxOf(it.plan, it.spent) }))
    }

    val parts: List<Part> by lazy { parts(keep ?: easy) }

    /** Everything that may be spent this month. */
    val toSpend: Long get() = (coming - (keep ?: easy)).coerceAtLeast(0)

    /** Rent and the like that hasn't gone yet is not there to be spent. */
    private val waiting: Long by lazy { parts.filter { !steady(it.kind) && it.kind.base == Category.BILLS }.sumOf { it.left.coerceAtLeast(0) } }
    val left: Long by lazy { toSpend - parts.sumOf { it.spent } - waiting }
    val aDay: Long by lazy { (left / daysLeft).coerceAtLeast(0).let { if (it >= 10 * money.one) it / money.one * money.one else it } }

    /** How far below the even pace it is. Below zero is above it. */
    val spare: Long by lazy { parts.sumOf { if (steady(it.kind)) it.byNow - it.spent else minOf(0, it.left) } }

    /**
     * What will be left at the end. The days to come cost what they usually do; food and travel, which go a bit every day, halfway
     * between that and how it goes now. A dentist or a birthday that is over does not come again.
     */
    val keeping: Long by lazy {
        val rest = daysInMonth - today.dayOfMonth
        coming - parts.sumOf { p ->
            val usually = p.usual * rest / daysInMonth
            p.spent + when {
                !steady(p.kind) -> p.left.coerceAtLeast(0)
                today.dayOfMonth >= 5 && (p.kind.base == Category.FOOD || p.kind.base == Category.TRANSPORT) -> (usually + p.spent * rest / today.dayOfMonth) / 2
                else -> usually
            }
        }
    }

    private val little = maxOf(toSpend / 50, money.one)
    val good: Boolean by lazy { left >= 0 && (spare >= -little || keeping >= (keep ?: easy)) }

    /** How it is going, in one sentence. */
    val verdict: String by lazy {
        when {
            left < 0 -> "${f(-left)} over for this month"
            spare < -little -> if (good) "A bit fast so far, but it still fits" else "${f(-spare)} more than planned by now"
            spare > little * 3 -> "On budget, with ${f(spare)} to spare"
            else -> "Right on budget"
        }
    }

    /** What can be done about what goes too fast, the most useful first. Never more than three things. */
    val advice: List<Advice> by lazy {
        // Over here and there, but it fits as a whole: that is one thing to say, not one for each.
        val over = parts.filter { it.state == State.OVER && it.plan > 0 }.sortedByDescending { it.spent - it.plan }
        if (good && over.size > 1) return@lazy listOf(Advice(over[0].kind, "It still fits", over.map { it.kind.label }.let { it.dropLast(1).joinToString(", ") + " and " + it.last() } + " went over, and the rest has room for it. Nothing to do."))
        val month = dated.filter { it.first.year == today.year && it.first.month == today.month && it.first <= today }.map { it.second }
        parts.filter { it.state != State.FINE && it.plan > 0 }.map { p ->
            // At this pace, how much too much it would be on the last day.
            val end = if (steady(p.kind)) maxOf(p.spent, p.spent * daysInMonth / today.dayOfMonth) else p.spent
            p to end - p.plan
        }.sortedByDescending { it.second }.take(3).map { (p, over) ->
            val name = p.kind.label
            val often = month.filter { it.kind == Kind.EXPENSE && (it.category ?: Category.OTHER) == p.kind && it.note.isNotBlank() && it.spending > 0 }
                .groupBy { Parser.keyOf(it.note) }.filter { it.key.isNotEmpty() && it.value.size >= 3 }.values.maxByOrNull { all -> all.sumOf { it.spending } }
            val each = often?.let { all -> all.sumOf { it.spending } / all.size } ?: 0
            // As often as it would still happen this month.
            val more = often?.let { it.size * (daysInMonth - today.dayOfMonth) / today.dayOfMonth } ?: 0
            val fewer = if (each > 0) ((over + each - 1) / each).toInt() else 0
            val helper = parts.filter { it != p && steady(it.kind) && it.state == State.FINE }.maxByOrNull { it.byNow - it.spent }?.takeIf { it.byNow - it.spent >= p.spent - p.plan }
            val title = if (p.state == State.OVER) "$name is ${f(p.spent - p.plan)} over" else "$name goes a bit fast"
            Advice(p.kind, title, when {
                p.state == State.OVER && helper != null -> "${helper.kind.label} has ${f(helper.byNow - helper.spent)} to spare, so that covers it. Nothing to worry about."
                p.state == State.OVER && good -> "The rest of the budget has room for it, so this month still fits."
                fewer in 1..more && each > 0 -> "${often!!.last().note.replaceFirstChar { it.uppercase() }} is about ${f(each)} each time. Skip ${if (fewer == 1) "one" else "$fewer"} of them this month and it fits."
                p.state == State.OVER && daysLeft > 1 -> "Try to spend nothing more on it for the last $daysLeft days, or take it from something else."
                p.state == State.OVER -> "The month is almost over. Tomorrow it starts fresh."
                p.left / daysLeft < money.one -> "Only ${f(p.left)} is left for the last $daysLeft days."
                else -> "${f(p.left)} is left for $daysLeft days. That's ${f(p.left / daysLeft)} a day."
            })
        }
    }

    fun part(kind: Category?): Part? = parts.find { it.kind == (kind ?: Category.OTHER) }

    private fun f(minor: Long) = money.format(if (minor >= 10 * money.one) (minor + money.one / 2) / money.one * money.one else minor)

    /** Round numbers are easier to keep to. */
    private fun step(minor: Long) = money.one * when { minor >= 100_000 * money.one -> 1_000; minor >= 10_000 * money.one -> 100; minor >= 1_000 * money.one -> 50; minor >= 100 * money.one -> 10; minor >= 20 * money.one -> 5; else -> 1 }
    private fun down(minor: Long) = step(minor).let { if (minor < it) minor else minor / it * it }
    private fun up(minor: Long) = (minor + money.one - 1) / money.one * money.one

    companion object {
        /** Two weeks say enough to begin with. */
        const val DAYS = 14L

        /** Goes a bit every day. The others come all at once, and then being halfway through the month says nothing. */
        fun steady(kind: Category) = kind.base != Category.BILLS && kind.base != Category.HEALTH && kind.base != Category.GIVING

        /** How much less, in percent, can be spent on it without missing anything that is needed. */
        fun flex(kind: Category): Long = when (kind.base) {
            Category.BILLS, Category.HEALTH, Category.GIVING -> 0
            Category.FOOD, Category.TRANSPORT -> 15
            Category.SHOPPING -> 50
            Category.FUN -> 40
            else -> 30
        }
    }
}

package app.hishab

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import app.hishab.core.Category
import app.hishab.core.Habits
import app.hishab.core.Insight
import app.hishab.core.MonthView
import app.hishab.core.Months
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Where the money goes, and what is worth knowing about it. */
@Composable
internal fun InsightsTab(state: HomeState, actions: Actions, open: (Over) -> Unit, onLook: (Looking) -> Unit) {
    val months = state.months.takeLast(6)
    var picked by rememberSaveable { mutableStateOf(0) } // Months back from now.
    val at = (months.lastIndex - picked).coerceAtLeast(0)
    val m = months[at]
    val before = months.getOrNull(at - 1)
    val money = state.book.money
    val hidden = state.settings.hidden
    fun f(minor: Long) = if (hidden) HIDDEN else money.format(minor)
    val current = at == months.lastIndex
    val name = m.month.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
    var kind by rememberSaveable(m.month) { mutableStateOf(0) }
    val on = kind.coerceIn(0, m.kinds.lastIndex.coerceAtLeast(0))
    var empty by rememberSaveable { mutableStateOf(0) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item("wheel") {
            Column(Modifier.fillMaxWidth().background(colors.hero).statusBarsPadding().padding(top = 14.dp, bottom = 20.dp)) {
                Text("Where it went", Modifier.padding(horizontal = Side).semantics { heading() }, colors.onHero, style = Type.title)
                Text(
                    if (m.kinds.isEmpty()) "Nothing spent in $name yet" else "${f(m.spent)} in $name" + if (m.kinds.size > 1) ". Give it a spin." else "",
                    Modifier.padding(horizontal = Side), colors.heroDim, style = Type.small,
                )
                // Nothing yet: the wheel is there all the same, with everything that can be on it, to play with.
                if (m.kinds.isEmpty()) {
                    val room = (LocalConfiguration.current.screenWidthDp - 2 * 44).coerceIn(200, 304)
                    val all = state.book.kinds
                    Box(Modifier.fillMaxWidth().padding(top = 26.dp), Alignment.Center) { Wheel(all.map { it to 1L }, empty.coerceIn(all.indices), room.dp, { money.plain(0) to "so far" }) { empty = it } }
                    Text("Turn it to see what goes where", Modifier.fillMaxWidth().padding(start = Side, end = Side, top = 16.dp), colors.onHero, style = Type.strong, textAlign = TextAlign.Center)
                }
                if (m.kinds.isNotEmpty()) {
                    val (what, amount) = m.kinds[on]
                    val room = (LocalConfiguration.current.screenWidthDp - 2 * 44).coerceIn(200, 304)
                    Box(Modifier.fillMaxWidth().padding(top = 26.dp), Alignment.Center) {
                        Wheel(m.kinds, on, room.dp, { i -> m.kinds[i].second.let { a -> (if (hidden) "•••" else money.plain(a)) to "${(a * 100 + m.spent / 2) / m.spent.coerceAtLeast(1)}% of it" } }) { kind = it }
                    }
                    Text(kindCompared(m, before, current, what, ::f), Modifier.fillMaxWidth().padding(start = Side, end = Side, top = 16.dp), colors.onHero, style = Type.strong, textAlign = TextAlign.Center)
                }
            }
        }
        if (m.kinds.isEmpty()) item("goes") {
            val k = state.book.kinds[empty.coerceIn(state.book.kinds.indices)]
            Section("What goes in ${k.label.lowercase()}", action = "Your sections" to { open(Over.Sections) }) {
                val some = k.examples(state)
                some.forEach { w -> Item({ Tile(k.icon) }, "“$w ${app.hishab.core.Currencies.example(money.code)}”", last = w == some.last()) }
            }
        }
        if (m.kinds.isNotEmpty()) item("most") {
            val (what, amount) = m.kinds[on]
            MostOf(state, m, what, amount, ::f) { onLook(Looking(month = m.month, kind = what, unsorted = what == null)) }
        }
        item("tip") { Tip(state, actions, "wheel", "Flick the wheel, or touch a part of it, to see what that went on.") }
        item("week") {
            val from = Week.startOf(state.today, state.settings.weekStart)
            val (week, before) = remember(state.entries, from) { Week(state, from) to Week(state, from.minusWeeks(1)) }
            Section("Your week", action = "Open the report" to { open(Over.Week) }) {
                Column(Modifier.padding(horizontal = Side)) {
                    Text(f(week.spent), style = Type.number)
                    Text(state.sayWeek(week, before), color = colors.dim, style = Type.small)
                }
            }
        }
        item("budget") { BudgetInsight(state, open) }
        item("know") { WorthKnowing(state, actions, open, onLook) }
        if (m.kinds.isNotEmpty() && m.kinds[on].first != null) item("less") { SpendLess(state, months, m.kinds[on].first!!, actions) }
        if (state.entries.any { it.spending > 0 }) item("months") {
            Section(if (current) "Month by month" else "Spent in $name" + if (m.month.year != state.today.year) " ${m.month.year}" else "") {
                Column(Modifier.padding(horizontal = Side)) {
                    Text(f(m.spent), style = Type.number)
                    Text(compare(m, before, current, ::f) ?: "${f(m.income)} came in", Modifier.padding(top = 2.dp), colors.dim, style = Type.small)
                    if (months.size > 1) {
                        Bars(months.map { it.spent }, at, "What you spent each month", Modifier.padding(top = 18.dp).height(96.dp), fill = 0.6f) { picked = months.lastIndex - it }
                        Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                            months.forEachIndexed { i, x ->
                                Text(
                                    x.month.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH), Modifier.weight(1f), if (i == at) colors.text else colors.dim,
                                    style = Type.small.copy(fontWeight = if (i == at) Type.strong.fontWeight else Type.small.fontWeight), textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                }
            }
        }
        if (!current && (m.income > 0 || m.spent > 0)) item("back") { Another("Look back at $name", R.drawable.ic_right) { open(Over.Back(m.month)) } }
        if (m.income > 0 || m.spent > 0) item("inout") {
            Section("In and out") {
                val most = maxOf(m.income, m.spent).toFloat()
                Column(Modifier.padding(start = Side, end = Side, top = 4.dp), Arrangement.spacedBy(14.dp)) {
                    listOf("Came in" to m.income, "Spent" to m.spent).forEachIndexed { i, (label, amount) ->
                        Column {
                            Row(Modifier.padding(bottom = 7.dp)) { Text(label, Modifier.weight(1f)); Text(f(amount), style = Type.strong) }
                            Share(amount / most, color = if (i == 0) colors.accent else colors.touch)
                        }
                    }
                    val left = m.income - m.spent
                    if (m.income > 0) Text(if (left >= 0) "${f(left)} more came in than went out" else "${f(-left)} more went out than came in", color = colors.dim, style = Type.small)
                }
            }
        }
    }
}

/** The budget next to where the money went. Always here, also after "Not now". */
@Composable
private fun BudgetInsight(state: HomeState, open: (Over) -> Unit) = Section("Your plan", action = (if (state.settings.choice == null) "Make one" else "Open") to { open(Over.Budget) }) {
    val p = state.plan; val hidden = state.settings.hidden
    if (p.choice == null) Text("Say how much to save each month, or how much to spend at most, and I work out what that means for each day.", Modifier.padding(horizontal = Side), colors.dim, style = Type.small)
    else {
        val a = state.budget.advice.firstOrNull(); val over = p.over
        val more = if (hidden) "" else if (over != null) "${over.first.kind.label} is ${state.sum(-over.first.left)} over." + (over.second?.let { " ${it.kind.label} has ${state.sum(it.left)} to spare." } ?: "") else a?.let { "${it.title}. ${it.what}" } ?: "Nothing to do. Carry on like this."
        Item({ Tile((over?.first?.kind ?: a?.kind)?.icon ?: R.drawable.ic_check) }, if (hidden) (if (p.tight) "A bit fast so far" else "Going well") else p.verdict, more, last = true, onClick = { open(Over.Budget) })
    }
}

/** Three things people say that end up here. */
private fun Category.examples(state: HomeState): List<String> = when (base) {
    Category.FOOD -> listOf("coffee", "groceries", "lunch with Sam")
    Category.TRANSPORT -> listOf("bus", "taxi to work", "petrol")
    Category.SHOPPING -> listOf("shoes", "a book", "phone case")
    Category.BILLS -> listOf("rent", "internet", "electricity")
    Category.HEALTH -> listOf("dentist", "medicine", "gym")
    Category.FUN -> listOf("cinema", "a game", "concert ticket")
    Category.GIVING -> listOf("gift for mum", "charity", "gave my brother")
    Category.OTHER -> listOf("keys", "something", "a fine")
    else -> (state.book.sections.find { it.kind == this }?.words.orEmpty().filter { !it.startsWith("-") } + app.hishab.core.Ready.find(label)?.words.orEmpty() + label.lowercase()).distinct().take(3)
}

/** The same days of the month before, or that whole month when this one is over. */
private fun kindCompared(m: MonthView, before: MonthView?, current: Boolean, kind: Category?, f: (Long) -> String): String {
    val now = m.kinds.find { it.first == kind }?.second ?: 0
    val then = before?.let { (if (current) it.kindsBy(m.daily.size) else it.kinds).find { k -> k.first == kind }?.second } ?: 0
    val than = if (current) "by now last month" else "the month before"
    if (before == null) return " "
    if (then == 0L) return "Nothing on this ${if (current) "by now last month" else "the month before"}"
    val gap = now - then
    return if (abs(gap) * 20 < then) "About the same as $than" else "${f(abs(gap))} ${if (gap > 0) "more" else "less"} than $than"
}

/** What most of one kind went to, biggest first. */
@Composable
private fun MostOf(state: HomeState, m: MonthView, kind: Category?, all: Long, f: (Long) -> String, onAll: () -> Unit) {
    val some = remember(state.entries, m.month, kind) {
        state.entries.filter { it.spending > 0 && YearMonth.from(state.day(it)) == m.month && Months.kindOf(it) == kind }
            .groupBy { it.title(state.book).lowercase() }.map { (_, e) -> Triple(e[0].title(state.book), e.size, e.sumOf { it.spending }) }.sortedByDescending { it.third }.take(3)
    }
    Section("Most of ${kind?.label?.lowercase() ?: "the rest"}", action = "See all" to onAll) {
        Column(Modifier.padding(horizontal = Side), Arrangement.spacedBy(13.dp)) {
            some.forEachIndexed { i, (name, times, sum) ->
                Column(Modifier.semantics(mergeDescendants = true) {}) {
                    Row(Modifier.padding(bottom = 7.dp), verticalAlignment = Alignment.Bottom) {
                        Row(Modifier.weight(1f).padding(end = 10.dp), verticalAlignment = Alignment.Bottom) {
                            Text(name, Modifier.weight(1f, fill = false), style = Type.strong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(if (times == 1) "once" else if (times == 2) "twice" else "$times times", Modifier.padding(start = 8.dp), colors.dim, style = Type.small, maxLines = 1)
                        }
                        Text(f(sum), style = Type.strong)
                    }
                    Share(sum.toFloat() / (some.first().third).coerceAtLeast(1), color = if (i == 0) colors.touch else colors.heroBar)
                }
            }
        }
    }
}

/** A small "what if": how much a year it would keep. Nothing is changed by it. */
@Composable
private fun SpendLess(state: HomeState, months: List<MonthView>, kind: Category, actions: Actions) {
    val money = state.book.money
    // Whole months say more than half of this one.
    val whole = months.dropLast(1).takeLast(3).map { m -> m.kinds.find { it.first == kind }?.second ?: 0 }
    val now = months.last()
    val monthly = if (whole.isNotEmpty()) whole.average().toLong() else (now.kinds.find { it.first == kind }?.second ?: 0) * now.month.lengthOfMonth() / now.daily.size.coerceAtLeast(1)
    val limit = state.settings.limit(kind)
    if (limit != null) {
        val spent = now.kinds.find { it.first == kind }?.second ?: 0
        val days = now.month.lengthOfMonth() - state.today.dayOfMonth
        return Section("Your limit for ${kind.label.lowercase()}", action = "Remove it" to { actions.set(Settings.limitKey(kind), null) }) {
            Column(Modifier.padding(horizontal = Side)) {
                Text(if (state.settings.hidden) HIDDEN else Habits.limit(kind, limit, spent, money) + if (days > 0) ", $days ${if (days == 1) "day" else "days"} to go" else "", Modifier.padding(bottom = 12.dp))
                Share(spent.toFloat() / limit, color = if (spent > limit) colors.bad else colors.accent)
            }
        }
    }
    if (monthly <= 0) return
    var part by rememberSaveable { mutableStateOf(20f) }
    val percent = part.roundToInt() / 5 * 5
    val feel = LocalFeel.current
    Section("What if you spent less?") {
        Column(Modifier.padding(horizontal = Side)) {
            val yearly = monthly * percent / 100 * 12 / money.one * money.one
            Text(
                buildAnnotatedString {
                    val strong = SpanStyle(fontWeight = Type.strong.fontWeight)
                    withStyle(strong) { append("$percent% less") }
                    append(" on ${kind.label.lowercase()} keeps ")
                    withStyle(strong) { append(if (state.settings.hidden) HIDDEN else money.format(yearly)) }
                    append(" a year.")
                },
            )
            Handle(
                part, { val was = percent; part = it; if (it.roundToInt() / 5 * 5 != was) feel.tick() }, Modifier.fillMaxWidth().height(52.dp).semantics { contentDescription = "How much less, in percent" }, 0f..50f
            )
            // A round number is easier to keep to.
            val most = (monthly * (100 - percent) / 100).let { m -> val step = money.one * if (m >= 1000 * money.one) 50 else if (m >= 100 * money.one) 10 else 1; maxOf(m / step * step, step) }
            Small("Keep it to ${if (state.settings.hidden) HIDDEN else money.format(most)} a month", ground = colors.soft) { actions.set(Settings.limitKey(kind), most.toString()) }
        }
    }
}

private fun compare(m: MonthView, before: MonthView?, current: Boolean, f: (Long) -> String): String? {
    before ?: return null
    // Half a month next to a whole one says nothing, so the same days are compared.
    val then = if (current) before.daily.take(m.daily.size).sum() else before.spent
    if (then == 0L) return null
    val gap = m.spent - then
    val name = before.month.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
    return if (abs(gap) * 50 < then) "About the same as $name" else "${f(abs(gap))} ${if (gap > 0) "more" else "less"} than $name${if (current) " by now" else ""}"
}

private fun change(now: Long, then: Long): String {
    val percent = (now - then) * 100 / then
    return if (abs(percent) < 5) ", the same as before" else if (percent > 0) ", up $percent%" else ", down ${-percent}%"
}

@Composable
private fun WorthKnowing(state: HomeState, actions: Actions, open: (Over) -> Unit, onLook: (Looking) -> Unit) {
    val all = state.insights
    var more by rememberSaveable { mutableStateOf(false) }
    Section("Worth knowing") {
        if (all.isEmpty()) {
            val wait = state.insight.daysUntilReady()
            Text(
                if (wait > 0) "When you've used this for ${if (wait == 14) "two weeks" else if (wait == 1) "one more day" else "$wait more days"}, this tells you what goes up, what adds up, and where you could save." else "Nothing stands out. Your money is behaving.",
                Modifier.padding(start = Side, end = Side, top = 2.dp), colors.dim,
            )
        }
        val shown = if (more) all else all.take(3)
        shown.forEach { i ->
            Column(Modifier.fillMaxWidth().then(if (i == shown.last()) Modifier else Modifier.lineBelow(colors.line, Side + 52.dp)).padding(start = Side, end = 6.dp, top = 10.dp, bottom = 12.dp)) {
                Row(verticalAlignment = Alignment.Top) {
                    Tile(i.picture)
                    Column(Modifier.weight(1f).padding(start = 12.dp, top = 1.dp)) {
                        Text(i.title, style = Type.strong)
                        Text(i.detail, Modifier.padding(top = 2.dp), colors.dim, style = Type.small)
                        i.tip?.let { Text(it, Modifier.padding(top = 5.dp), colors.accent, style = Type.small.copy(fontWeight = Type.strong.fontWeight)) }
                        val go: Pair<String, () -> Unit>? = when {
                            i.person != null -> "Open ${i.person}" to { open(Over.Person(i.person!!)) }
                            i.key.startsWith("subs") || i.key.startsWith("last") && state.bills.isNotEmpty() -> "See the bills" to { open(Over.Bills) }
                            i.key.startsWith("small") -> "See them" to { onLook(Looking(text = i.key.removePrefix("small ").substringBeforeLast(" "))) }
                            i.category != null -> "See them" to { onLook(Looking(kind = i.category, month = java.time.YearMonth.from(state.today))) }
                            else -> null
                        }
                        if (go != null) Box(Modifier.padding(top = 2.dp)) { Text(go.first, Modifier.tap(onClick = go.second).padding(vertical = 8.dp), colors.text, style = Type.small.copy(textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline)) }
                    }
                    IconButton(R.drawable.ic_close, "Don't show this", color = colors.dim) { actions.turnDown(i.key) }
                }
            }
        }
        if (!more && all.size > 3) Another("${all.size - 3} more", R.drawable.ic_down) { more = true }
    }
}

private val Insight.picture: Int
    get() = when {
        person != null -> R.drawable.ic_people
        key.startsWith("saved") -> R.drawable.ic_savings
        key.startsWith("income") -> R.drawable.ic_money_in
        key.startsWith("last") -> R.drawable.ic_day
        key.startsWith("subs") || key.startsWith("dearer") -> R.drawable.ic_repeat
        category != null -> category.icon
        mood == Insight.Mood.GOOD -> R.drawable.ic_down_trend
        mood == Insight.Mood.WATCH -> R.drawable.ic_up
        else -> R.drawable.ic_bulb
    }

package app.hishab

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.hishab.core.Kind
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/** Seven days from the day the owner's week starts on. */
internal class Week(state: HomeState, val from: LocalDate) {
    val until: LocalDate = from.plusDays(6)
    val entries = state.entries.filter { state.day(it) in from..until }
    val days: List<Long> = (0L..6L).map { d -> entries.filter { state.day(it) == from.plusDays(d) }.sumOf { it.spending } }
    val spent = days.sum()
    val cameIn = entries.filter { it.kind == Kind.INCOME }.sumOf { it.amount }
    val kinds = entries.filter { it.spending > 0 }.groupBy { it.category }.map { (k, all) -> k to all.sumOf { it.spending } }.sortedByDescending { it.second }
    val biggest = entries.filter { it.spending > 0 }.sortedByDescending { it.spending }.take(3)

    companion object {
        fun startOf(day: LocalDate, first: DayOfWeek): LocalDate = day.with(TemporalAdjusters.previousOrSame(first))
    }
}

/** More or less than the week before, in words. While the week is still running it is held against the same days. */
internal fun HomeState.sayWeek(week: Week, before: Week): String {
    val money = book.money
    val running = today in week.from..week.until
    val gone = if (running) (today.toEpochDay() - week.from.toEpochDay()).toInt() + 1 else 7
    val then = before.days.take(gone).sum(); val gap = week.spent - then
    val when_ = if (running && gone < 7) "by now the week before" else "the week before"
    return when {
        settings.hidden -> "Your money is hidden"
        then == 0L && week.spent == 0L -> "Nothing written down yet"
        then == 0L -> "Nothing to compare it with yet"
        gap == 0L -> "The same as $when_"
        else -> "${money.format(kotlin.math.abs(gap))} ${if (gap > 0) "more" else "less"} than $when_"
    }
}

/** The weekly report, always here and not only in a notification. */
@Composable
internal fun WeekScreen(state: HomeState, open: (Over) -> Unit, onClose: () -> Unit) {
    val money = state.book.money
    fun f(n: Long) = if (state.settings.hidden) HIDDEN else money.format(n)
    var back by rememberSaveable { mutableIntStateOf(0) }
    val from = Week.startOf(state.today, state.settings.weekStart).minusWeeks(back.toLong())
    val week = remember(state.entries, from) { Week(state, from) }
    val before = remember(state.entries, from) { Week(state, from.minusWeeks(1)) }
    var picked by rememberSaveable(from) { mutableIntStateOf(if (back == 0) (state.today.toEpochDay() - from.toEpochDay()).toInt() else week.days.indices.maxBy { week.days[it] }) }
    val short = DateTimeFormatter.ofPattern("d MMMM")
    Page(if (back == 0) "This week" else if (back == 1) "Last week" else "$back weeks ago", "${from.format(short)} to ${week.until.format(short)}", onClose, top = {
        Text(f(week.spent), Modifier.padding(start = Side, end = Side, top = 10.dp), colors.onHero, style = Type.number)
        Text("spent. ${state.sayWeek(week, before)}", Modifier.padding(horizontal = Side), colors.heroDim, style = Type.small)
        Bars(week.days, picked, "What you spent each day of the week", Modifier.padding(start = Side, end = Side, top = 14.dp).height(84.dp), onTop = true) { picked = it }
        Row(Modifier.fillMaxWidth().padding(start = Side, end = Side, top = 6.dp)) {
            week.days.indices.forEach { i ->
                val on = i == picked
                Text(from.plusDays(i.toLong()).dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH), Modifier.weight(1f), if (on) colors.onHero else colors.heroDim, style = Type.small.copy(fontWeight = if (on) Type.strong.fontWeight else Type.small.fontWeight), textAlign = TextAlign.Center, maxLines = 1)
            }
        }
        Text("${state.sayDay(from.plusDays(picked.toLong()))}: ${f(week.days[picked])}", Modifier.fillMaxWidth().padding(top = 8.dp), colors.onHero, style = Type.strong, textAlign = TextAlign.Center)
    }) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Row(Modifier.padding(start = 9.dp, end = 9.dp, top = 4.dp), Arrangement.spacedBy(8.dp)) {
                BigButton("The week before", Modifier.weight(1f), quiet = true) { back++ }
                BigButton("The week after", Modifier.weight(1f), enabled = back > 0, quiet = true) { back-- }
            }
            if (back == 0 && state.plan.choice != null) Section("Your plan", action = "Open" to { open(Over.Budget) }) { Text(if (state.settings.hidden) (if (state.plan.tight) "A bit fast so far" else "Going well") else state.plan.verdict + ".", Modifier.padding(horizontal = Side), if (state.plan.tight) colors.bad else colors.text) }
            Section("What it went on") {
                if (week.kinds.isEmpty()) Text("Nothing was spent in these days.", Modifier.padding(horizontal = Side), colors.dim)
                week.kinds.take(6).forEach { (kind, sum) ->
                    Row(Modifier.padding(horizontal = Side - 5.dp, vertical = 7.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        Tile(kind.icon, size = 36.dp)
                        Column(Modifier.weight(1f)) {
                            Row(Modifier.padding(bottom = 5.dp)) { Text(kind?.label ?: "No section yet", Modifier.weight(1f), style = Type.strong); Text(f(sum), style = Type.strong) }
                            Share(sum.toFloat() / week.kinds.first().second.coerceAtLeast(1), color = ownColor(kind.icon).first)
                        }
                    }
                }
            }
            if (week.biggest.isNotEmpty()) Section("The biggest") { week.biggest.forEach { e -> EntryRow(state, e, e == week.biggest.last(), day = true) { open(Over.Fix(e.id)) } } }
            if (week.cameIn > 0) Section("Came in", side = f(week.cameIn)) {}
            Text("It comes as a notification too, every ${state.settings.reportDay.getDisplayName(TextStyle.FULL, Locale.ENGLISH)}. Change the day in Settings.", Modifier.padding(start = Side, end = Side, top = 14.dp), colors.dim, style = Type.small)
        }
    }
}

package app.hishab

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import app.hishab.core.Entry
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.hishab.core.LookBack
import kotlinx.coroutines.launch
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs

private class BackCard(val title: String, val big: String, val say: String, val under: @Composable () -> Unit = {})

/** A month that is over, told in a few cards. One thing on each, so that nobody has to read a report. */
@Composable
internal fun LookBackScreen(state: HomeState, month: YearMonth, onClose: () -> Unit) {
    val money = state.book.money
    fun name(m: YearMonth) = m.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
    fun f(minor: Long) = if (state.settings.hidden) HIDDEN else money.format(minor)
    val back = remember(state.entries, month) { LookBack.of(state.entries, month, state.zone) }
    if (back == null) return Page(name(month), "Nothing was written down in ${name(month)}.", onClose) {}
    val cards = listOfNotNull(
        BackCard(
            "What you spent", f(back.spent),
            back.before?.let { b -> (back.spent - b).let { d -> if (abs(d) * 20 < b) "About the same as ${name(month.minusMonths(1))}." else "${f(abs(d))} ${if (d < 0) "less" else "more"} than ${name(month.minusMonths(1))}." } } ?: "${f(back.spent / back.days)} a day.",
        ) {
            val most = maxOf(back.income, back.spent, 1).toFloat()
            Bars(back.daily, back.daily.indexOf(back.daily.max()), "What you spent each day", Modifier.padding(top = 26.dp).height(84.dp)) {}
            Text("${name(month)} ${back.daily.indexOf(back.daily.max()) + 1} was the most expensive day, with ${f(back.daily.max())}.", Modifier.padding(top = 10.dp), colors.dim, style = Type.small)
            Column(Modifier.padding(top = 22.dp), Arrangement.spacedBy(14.dp)) {
                (if (back.income > 0) listOf("Came in" to back.income, "Went out" to back.spent) else emptyList()).forEachIndexed { i, (label, sum) ->
                    Column {
                        Row(Modifier.padding(bottom = 7.dp)) { Text(label, Modifier.weight(1f)); Text(f(sum), style = Type.strong) }
                        Share(sum / most, color = if (i == 0) colors.accent else colors.touch)
                    }
                }
            }
        },
        back.kinds.firstOrNull()?.takeIf { back.kinds.size > 1 }?.let { (kind, sum) ->
            BackCard("Most of it went to", kind?.label ?: "No kind", "${f(sum)}, ${(sum * 100 + back.spent / 2) / back.spent.coerceAtLeast(1)}% of everything.") {
                PartsBar(back.kinds.map { it.second } + (back.spent - back.kinds.sumOf { it.second }).coerceAtLeast(0), Modifier.padding(top = 22.dp, bottom = 8.dp))
                back.kinds.forEachIndexed { i, (k, s) -> Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) { Tile(k.icon, size = 34.dp); Text(k?.label ?: "No kind", Modifier.weight(1f).padding(start = 12.dp)); Text(f(s), style = Type.strong) } }
            }
        },
        (back.grew ?: back.shrank)?.let { (kind, by) ->
            val up = back.grew != null
            BackCard("What changed the most", kind.label, "${f(by)} ${if (up) "more" else "less"} than in ${name(month.minusMonths(1))}.") {
                val most = back.changes.maxOf { maxOf(it.second, it.third) }.coerceAtLeast(1).toFloat()
                Column(Modifier.padding(top = 24.dp), Arrangement.spacedBy(22.dp)) {
                    back.changes.forEach { (k, then, now) ->
                        Column {
                            Row(Modifier.padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) { Tile(k.icon, size = 30.dp); Text(k.label, Modifier.padding(start = 10.dp), style = Type.strong) }
                            listOf(name(month.minusMonths(1)) to then, name(month) to now).forEachIndexed { i, (label, sum) ->
                                Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(label.take(3), Modifier.width(44.dp), colors.dim, style = Type.small)
                                    Share(sum / most, Modifier.weight(1f), if (i == 1) colors.accent else colors.dim.copy(alpha = 0.55f))
                                    Text(f(sum), Modifier.padding(start = 10.dp).widthIn(min = 72.dp), style = Type.small, textAlign = TextAlign.End)
                                }
                            }
                        }
                    }
                }
            }
        },
        back.often.firstOrNull()?.let { (what, times, sum) ->
            BackCard("What you bought most often", what.replaceFirstChar(Char::uppercase), "$times times, ${f(sum)} together.") {
                Column(Modifier.padding(top = 20.dp), Arrangement.spacedBy(14.dp)) {
                    back.often.forEach { (w, n, s) ->
                        Column {
                            Row(Modifier.padding(bottom = 7.dp)) { Text(w.replaceFirstChar(Char::uppercase), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis); Text("$n × ${f(s / n)}", color = colors.dim) }
                            Share(n / times.toFloat())
                        }
                    }
                }
                back.biggest?.let { Biggest(state, it, f(it.spending)) }
            }
        } ?: back.biggest?.let { b -> BackCard("The most expensive thing", b.title(state.book), f(b.spending)) },
        if (back.income <= 0) null else BackCard(
            if (back.kept >= 0) "What you kept" else "More went out than came in", f(abs(back.kept)),
            if (back.kept >= 0) "${back.kept * 100 / back.income}% of what came in is still yours." else "It came out of what you had before.",
        ) {
            if (back.kept >= 0) PartsBar(listOf(back.kept, back.spent), Modifier.padding(top = 22.dp))
            Text(when { back.quiet > 1 -> "On ${back.quiet} days you spent nothing at all."; back.quiet == 1 -> "On one day you spent nothing at all."; else -> "Your days" }, Modifier.padding(top = 26.dp))
            Days(back)
        },
    )
    Page("${name(month)}, looking back", if (cards.size > 1) "Swipe through it." else null, onClose) {
        val pager = rememberPagerState { cards.size }
        val scope = rememberCoroutineScope()
        HorizontalPager(pager, Modifier.weight(1f).padding(top = 18.dp), contentPadding = PaddingValues(horizontal = Side), pageSpacing = 12.dp) { at ->
            val c = cards[at]
            Column(Modifier.fillMaxWidth().fillMaxHeight().background(colors.field, RoundedCornerShape(26.dp)).verticalScroll(rememberScrollState()).padding(24.dp, 26.dp)) {
                Text(c.title, Modifier.semantics { heading() }, colors.dim, style = Type.strong)
                Text(c.big, Modifier.padding(top = 10.dp), style = Type.number)
                Text(c.say, Modifier.padding(top = 6.dp))
                c.under()
            }
        }
        // Where you are, and a way through for whoever doesn't swipe.
        Row(Modifier.fillMaxWidth().padding(top = 14.dp).semantics { contentDescription = "Card ${pager.currentPage + 1} of ${cards.size}" }, Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
            cards.indices.forEach { i -> Box(Modifier.size(if (i == pager.currentPage) 9.dp else 7.dp).background(if (i == pager.currentPage) colors.accent else colors.line, CircleShape)) }
        }
        val last = pager.currentPage == cards.lastIndex
        BigButton(if (last) "Done" else "Next", Modifier.padding(start = Side, end = Side, top = 14.dp, bottom = 14.dp).height(54.dp)) { if (last) onClose() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } }
    }
}

@Composable
private fun Biggest(state: HomeState, e: Entry, sum: String) = Row(Modifier.padding(top = 26.dp), verticalAlignment = Alignment.CenterVertically) {
    Mark(e)
    Column(Modifier.weight(1f).padding(start = 12.dp)) { Text(e.title(state.book), style = Type.strong, maxLines = 1, overflow = TextOverflow.Ellipsis); Text("The most expensive thing", color = colors.dim, style = Type.small) }
    Text(sum, style = Type.strong)
}

/** The month as a calendar of dots: full where money was spent, only a ring where nothing was. */
@Composable
private fun Days(back: LookBack) {
    val full = colors.accent; val ring = colors.dim
    val skip = back.month.atDay(1).dayOfWeek.value - 1
    Canvas(Modifier.padding(top = 14.dp).fillMaxWidth().height(156.dp).semantics { contentDescription = "${back.quiet} of ${back.days} days without spending" }) {
        val wide = size.width / 7; val tall = size.height / 6; val r = 8.dp.toPx()
        back.daily.forEachIndexed { i, spent ->
            val at = androidx.compose.ui.geometry.Offset(wide * ((i + skip) % 7) + r + 1.dp.toPx(), tall * ((i + skip) / 7) + tall / 2)
            if (spent > 0) drawCircle(full, r, at) else drawCircle(ring, r - 1.dp.toPx(), at, style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()))
        }
    }
}

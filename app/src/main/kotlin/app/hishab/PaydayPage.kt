package app.hishab

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.hishab.core.Payday
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale

/** When the money comes in: one touch on a day, and it is kept. */
@Composable
internal fun PaydayPage(state: HomeState, actions: Actions, onClose: () -> Unit) {
    val now = state.settings.paid
    var how by rememberSaveable { mutableIntStateOf(if (now is Payday.Weekly) 1 else if (now == Payday.Never) 2 else 0) }
    fun keep(p: Payday) = actions.set(Settings.PAID, p.write())
    @Composable fun day(label: String, on: Boolean, says: String, modifier: Modifier, p: Payday) = Box(
        modifier.semantics { selected = on; contentDescription = says }.tap { keep(p) }.height(46.dp).background(if (on) colors.touch else colors.soft, ControlShape), Alignment.Center,
    ) { Text(label, color = if (on) colors.onTouch else colors.text, style = Type.strong, maxLines = 1, softWrap = false) }
    Page("When do you get paid?", "It tells me how long your money has to last.", onClose) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Segments(listOf("Every month", "Every week", "It varies"), how, Modifier.padding(start = Side, end = Side, top = 12.dp, bottom = 14.dp)) { how = it; if (it == 2) keep(Payday.Never) }
            if (how < 2) Card {
                Column(Modifier.padding(12.dp), Arrangement.spacedBy(6.dp)) {
                    if (how == 0) {
                        (1..28).chunked(7).forEach { week -> Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) { week.forEach { d -> day("$d", now == Payday.Monthly(d), "Day $d", Modifier.weight(1f), Payday.Monthly(d)) } } }
                        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
                            for (d in 29..30) day("$d", now == Payday.Monthly(d), "Day $d", Modifier.weight(1f), Payday.Monthly(d))
                            day("Last day of the month", now == Payday.Monthly(31), "Last day of the month", Modifier.weight(5.4f), Payday.Monthly(31))
                        }
                    } else DayOfWeek.entries.chunked(4).forEach { some -> Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) { some.forEach { d -> day(d.getDisplayName(TextStyle.SHORT, Locale.ENGLISH), now == Payday.Weekly(d), d.getDisplayName(TextStyle.FULL, Locale.ENGLISH), Modifier.weight(1f), Payday.Weekly(d)) }; if (some.size < 4) Box(Modifier.weight(1f)) } }
                }
            }
            val a = state.ahead; val money = state.book.money
            Text(
                when {
                    now == null -> a.payday?.let { "It looks like ${state.sayDay(it)}, from what came in before. Pick a day if that's wrong." } ?: "Not picked yet."
                    now == Payday.Never -> "Okay. What you have is shared over the next thirty days."
                    else -> "Next on ${state.sayDay(a.payday!!)}." + if (state.settings.hidden) "" else " Until then you can spend about ${money.format(state.safe)} ${state.safeWhen}."
                }, Modifier.padding(horizontal = Side, vertical = 14.dp), colors.dim,
            )
            BigButton("Done", Modifier.padding(horizontal = Side), enabled = now != null || a.payday != null, onClick = onClose)
        }
    }
}

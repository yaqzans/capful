package app.hishab

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.hishab.core.Memo

/** What it was asked to remember, and a way to throw it out. */
@Composable
internal fun MemosPage(state: HomeState, actions: Actions, onClose: () -> Unit) = Page("What I remember", "Say “remember that my locker is 33”, and later “what is my locker number?”", onClose) {
    val all = state.settings.memos
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 6.dp, bottom = 24.dp)) {
        if (all.isEmpty()) Section("You can say") {
            Item({ Tile(R.drawable.ic_note) }, "“Remember the door code is 5512”", "It's kept on this phone and in your backup")
            Item({ Tile(R.drawable.ic_ask) }, "“What is the door code?”", "Any way you ask it")
            Item({ Tile(R.drawable.ic_erase) }, "“Forget the door code”", "Then it's gone", last = true)
        } else Card {
            all.reversed().forEachIndexed { i, m ->
                Row(Modifier.padding(start = Side, end = 6.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text(m.text); Text(state.sayDay(m.day), color = colors.dim, style = Type.small) }
                    IconButton(R.drawable.ic_trash, "Forget ${m.text}", color = colors.dim) { actions.set(Settings.MEMOS, (all - m).takeIf { it.isNotEmpty() }?.let(Memo::write)) }
                }
                if (i < all.lastIndex) Box(Modifier.padding(horizontal = Side).fillMaxWidth().height(1.dp).background(colors.line))
            }
        }
    }
}

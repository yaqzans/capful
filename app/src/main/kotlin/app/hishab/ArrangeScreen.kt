package app.hishab

import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.heightIn
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.hishab.core.Block
import app.hishab.core.Layout
import app.hishab.core.Shown

private val Block.icon: Int
    get() = when (this) {
        Block.LINE -> R.drawable.ic_line
        Block.PEOPLE -> R.drawable.ic_people
        Block.PLACES -> R.drawable.ic_wallet
        Block.RING -> R.drawable.ic_ring
        Block.DAILY -> R.drawable.ic_bars
        Block.BILLS -> R.drawable.ic_repeat
        Block.HELD -> R.drawable.ic_lock
        Block.BUDGET -> R.drawable.ic_savings
        Block.OWED -> R.drawable.ic_lend
        Block.DAYS -> R.drawable.ic_list
    }

/** Choose what is on the home screen, and in which order. Every touch is saved straight away. */
@Composable
internal fun ArrangeScreen(state: HomeState, actions: Actions, onClose: () -> Unit) {
    val layout = state.settings.layout
    Page("Your home screen", "Turn parts on or off. The arrows move them.", onClose) {
        LazyColumn(Modifier.weight(1f).padding(top = 10.dp)) {
            items(layout, key = { it.block }) { part ->
                PartRow(
                    part, Modifier.animateItem(),
                    up = Layout.move(layout, part.block, -1).takeIf { it != layout }, down = Layout.move(layout, part.block, 1).takeIf { it != layout },
                    onMove = actions::setLayout,
                ) { on -> actions.setLayout(layout.map { if (it.block == part.block) it.copy(on = on) else it }) }
            }
        }
    }
}

@Composable
private fun PartRow(part: Shown, modifier: Modifier, up: List<Shown>?, down: List<Shown>?, onMove: (List<Shown>) -> Unit, onSwitch: (Boolean) -> Unit) {
    OnCard {
    val name = part.block.label
    Row(modifier.padding(horizontal = 9.dp, vertical = 2.dp).clip(ControlShape).background(colors.ground).fillMaxWidth().heightIn(min = 60.dp).padding(start = 14.dp, end = 12.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (part.on) Tile(part.block.icon) else Tile(part.block.icon, ground = colors.soft, color = colors.dim)
        Text(name, Modifier.weight(1f).padding(start = 14.dp), if (part.on) colors.text else colors.dim, style = Type.strong, maxLines = if (roomy()) 2 else 4)
        if (part.block != Block.LINE) {
            Arrow("Move $name up", up, 180f, onMove)
            Arrow("Move $name down", down, 0f, onMove)
        }
        OnOff(part.on, name, onSwitch)
    }
    }
}

@Composable
private fun Arrow(label: String, to: List<Shown>?, turn: Float, onMove: (List<Shown>) -> Unit) {
    Box(
        Modifier.size(44.dp).semantics { contentDescription = label }.tap(to != null) { to?.let(onMove) }.alpha(if (to != null) 1f else 0.25f),
        Alignment.Center,
    ) { Picture(R.drawable.ic_down, colors.text, Modifier.rotate(turn)) }
}


package app.hishab

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.repeatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal const val PEEK = "peek.settings"

/**
 * The settings are a small picture in a corner, and nobody looks there. Once, the first time on the home screen, they unfold out
 * of that picture and show what is in them, and then fold back into it, so that everybody has seen where they are.
 */
@Composable
internal fun BoxScope.SettingsPeek(state: HomeState, open: (Over) -> Unit, onDone: () -> Unit) {
    val grown = remember { Animatable(0f) }
    val beat = remember { Animatable(1f) }
    var shown by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val what = listOf(
        Triple(R.drawable.ic_savings, "Budget" to "How much to keep each month", Over.Budget), Triple(R.drawable.ic_repeat, "Monthly bills" to "They write themselves down", Over.Bills),
        Triple(R.drawable.ic_own_tag, "Sections" to "Add, rename or remove them", Over.Sections), Triple(R.drawable.ic_own_palette, "Look and size" to "Eight looks, light and dark", Over.Settings),
        Triple(R.drawable.ic_cloud, "Backup" to "To your own Google Drive", Over.Backup), Triple(R.drawable.ic_list, "Home screen" to "What is on it", Over.Arrange),
    )
    LaunchedEffect(Unit) {
        delay(350)
        grown.animateTo(1f, tween(340, easing = Settle))
        for (n in 1..what.size) { shown = n; delay(90) }
        beat.animateTo(1.14f, repeatable(6, tween(420), RepeatMode.Reverse)); beat.snapTo(1f)
    }
    fun leave(to: Over?) { scope.launch { grown.animateTo(0f, tween(240, easing = Settle)); onDone(); to?.let(open) } }
    BackHandler { leave(null) }
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = grown.value }.background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.5f)).pointerInput(Unit) { detectTapGestures { leave(null) } })
    // Exactly on top of the picture in the corner.
    Box(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(end = 6.dp, top = 8.dp).size(48.dp).graphicsLayer { alpha = grown.value; scaleX = beat.value; scaleY = beat.value }.background(colors.touch, CircleShape), Alignment.Center) { Picture(R.drawable.ic_tune, colors.onTouch) }
    Box(Modifier.align(Alignment.TopEnd).statusBarsPadding().navigationBarsPadding().padding(start = 24.dp, end = 10.dp, top = 66.dp, bottom = 12.dp)) {
        Column(
            Modifier.widthIn(max = 330.dp).graphicsLayer { val g = grown.value; alpha = g.coerceIn(0f, 1f); scaleX = 0.15f + 0.85f * g; scaleY = 0.15f + 0.85f * g; transformOrigin = TransformOrigin(0.94f, 0f) }
                .pointerInput(Unit) { detectTapGestures { } }.background(colors.field, BlockShape).verticalScroll(rememberScrollState()).padding(vertical = 14.dp),
        ) {
            Text("Your settings are up here", Modifier.padding(horizontal = 16.dp).semantics { heading() }, style = Type.card)
            Text("Touch one to have a look, or come back any time.", Modifier.padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 6.dp), colors.dim, style = Type.small)
            what.forEachIndexed { i, (icon, words, over) ->
                val come by animateFloatAsState(if (i < shown) 1f else 0f, tween(260, easing = Settle), label = "row")
                Row(Modifier.fillMaxWidth().graphicsLayer { alpha = come; translationX = (1 - come) * 28.dp.toPx() }.tap(give = 0.02f) { leave(over) }.heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 5.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Tile(icon, size = 38.dp, nth = i)
                    Column { Text(words.first, style = Type.strong); Text(words.second, color = colors.dim, style = Type.small) }
                }
            }
            Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp), Arrangement.spacedBy(8.dp)) { Small("Got it", true) { leave(null) }; Small("All settings") { leave(Over.Settings) } }
        }
    }
}

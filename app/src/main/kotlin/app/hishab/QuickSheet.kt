package app.hishab

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The text box of the app on its own, over whatever is on the screen: from the notification, to say or write one thing and be
 * gone again. Android doesn't let a notification listen by itself, so this is the smallest thing that can.
 */
class QuickSheet : ComponentActivity() {
    private val home: HomeViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        val speak = savedInstanceState == null && intent.action == SPEAK
        setContent {
            val screen by home.screen.collectAsStateWithLifecycle()
            val state = (screen as? Screen.Ready)?.state
            LaunchedEffect(screen) { if (screen == Screen.Welcome) { open(Intent(this@QuickSheet, MainActivity::class.java)) } }
            LaunchedEffect(Unit) { home.refresh() }
            val theme = (state?.settings ?: Settings()).theme(LocalTime.now().hour)
            LaunchedEffect(theme) { val bars = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { true }; enableEdgeToEdge(bars, SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { theme.night }); if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false }
            val sounds = remember { Sounds(applicationContext) }
            DisposableEffect(sounds) { onDispose(sounds::release) }
            val touch = LocalHapticFeedback.current
            val sound = state?.settings?.sound ?: true
            if (state != null) HishabTheme(theme, remember(sound, touch) { sounds.with(touch, sound) }, state.settings.sizing) {
                val reply by home.reply.collectAsStateWithLifecycle()
                Locked(state.settings, { home.set(Settings.LOCK, null); home.set(Settings.LOCK_KEY, null) }) { Sheet(state, reply, home, speak, { open(Intent(this, MainActivity::class.java).setAction(it)) }) { finish(); quietly() } }
            }
        }
    }

    private fun open(what: Intent) { startActivity(what.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); finish() }

    @Suppress("DEPRECATION")
    private fun quietly() = if (Build.VERSION.SDK_INT >= 34) overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0) else overridePendingTransition(0, 0)

    override fun onStart() { super.onStart(); Lock.returns() }

    override fun onStop() {
        super.onStop()
        Lock.leaves()
        val app = applicationContext
        CoroutineScope(Dispatchers.IO).launch { runCatching { Reminders.payday(app, Store.get(app)) } }
        // Left for something else: next time it starts fresh.
        if (!isChangingConfigurations) finish()
    }

    companion object {
        const val SPEAK = "app.hishab.SPEAK"
        fun intent(context: Context, action: String): Intent = Intent(context, QuickSheet::class.java).setAction(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    }
}

/** Comes up from below, listens or lets you type, shows what it wrote down, and goes by itself unless it is touched. */
@Composable
internal fun Sheet(state: HomeState, reply: Reply?, actions: Actions, speak: Boolean, onApp: (String) -> Unit, onGone: () -> Unit) {
    val up = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var pulled by remember { mutableFloatStateOf(0f) }
    var leaving by remember { mutableStateOf(false) }
    // What was answered before this opened is not about this.
    val old = remember { reply?.at }
    val now = reply?.takeIf { it.at != old }
    fun leave() { if (!leaving) { leaving = true; scope.launch { up.animateTo(0f, tween(200, easing = Settle)); actions.closeReply(); onGone() } } }
    val voice = rememberVoice(state, actions::peek) { actions.say(it, spoken = true) }
    LaunchedEffect(Unit) { up.animateTo(1f, tween(280, easing = Settle)); if (speak && voice?.listening == false) voice.toggle() }
    // Written down, nothing to ask: long enough to read it and to take it back.
    var touched by remember(now?.at) { mutableStateOf(false) }
    LaunchedEffect(now?.at, touched) { if (now != null && now.ask == null && now.tone == Reply.Tone.DONE && !touched) { delay(4_500); leave() } }
    BackHandler { leave() }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = up.value }.background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.45f)).pointerInput(Unit) { detectTapGestures { leave() } })
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().imePadding().graphicsLayer { translationY = size.height * (1 - up.value) + pulled }
                .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial); touched = true } }
                .clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)).background(colors.ground).navigationBarsPadding(),
        ) {
            Column(Modifier.fillMaxWidth().pointerInput(Unit) { detectVerticalDragGestures({ }, { if (pulled > 60.dp.toPx()) leave() else pulled = 0f }, { pulled = 0f }) { c, by -> c.consume(); pulled = (pulled + by).coerceAtLeast(0f) } }) {
                Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 10.dp).size(38.dp, 4.dp).background(colors.line, CircleShape))
                Row(Modifier.fillMaxWidth().padding(start = Side, end = 8.dp, top = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(if (state.settings.hidden) "Write something down" else "${state.book.money.format(state.summary.todaySpending)} spent today", Modifier.semantics { heading() }, style = Type.card)
                        if (!state.settings.hidden && state.ahead.everyday > 0 && state.safe > 0) Text("You can spend about ${state.book.money.format(state.safe)} ${state.safeWhen}", color = colors.dim, style = Type.small)
                    }
                    IconButton(R.drawable.ic_home, "Open Capful", color = colors.dim) { onApp(Intent.ACTION_MAIN) }
                    IconButton(R.drawable.ic_close, "Close", color = colors.dim) { leave() }
                }
            }
            Composer(state, now, actions, null, {}, voice, false, { onApp(MainActivity.ADD) }, { onApp(Intent.ACTION_MAIN) }) { onApp(Intent.ACTION_MAIN) }
        }
    }
}

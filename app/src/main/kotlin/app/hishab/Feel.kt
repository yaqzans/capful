package app.hishab

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType

/** What touching the app feels and sounds like. */
interface Feel {
    /** Any key or button. */
    fun tick()

    /** A place worth stopping at while sliding: today, everything, nothing. */
    fun stop() = tick()

    /** Something was written down. */
    fun saved()

    /** Money came in. */
    fun moneyIn()

    /** It wasn't understood. */
    fun no()

    object None : Feel {
        override fun tick() = Unit
        override fun saved() = Unit
        override fun moneyIn() = Unit
        override fun no() = Unit
    }
}

val LocalFeel = staticCompositionLocalOf<Feel> { Feel.None }

/** Sounds follow the phone: on silent there are none. */
class Sounds(context: Context) {
    private val pool = SoundPool.Builder().setMaxStreams(2).setAudioAttributes(
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
    ).build()
    private val saved = pool.load(context, R.raw.saved, 1)
    private val moneyIn = pool.load(context, R.raw.money_in, 1)

    fun with(touch: HapticFeedback, sound: Boolean): Feel = object : Feel {
        private fun play(id: Int) { if (sound) pool.play(id, 0.6f, 0.6f, 1, 0, 1f) }
        override fun tick() = touch.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        override fun stop() = touch.performHapticFeedback(HapticFeedbackType.LongPress)
        override fun saved() { touch.performHapticFeedback(HapticFeedbackType.LongPress); play(saved) }
        override fun moneyIn() { touch.performHapticFeedback(HapticFeedbackType.LongPress); play(moneyIn) }
        override fun no() = touch.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    fun release() = pool.release()
}

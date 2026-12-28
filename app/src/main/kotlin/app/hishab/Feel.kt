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

    /** Something was pressed: the tick, and the soft sound of a key. The [big] ones sound a little deeper. */
    fun key(big: Boolean = false) = tick()

    /** The wheel goes past one of its pegs, [speed] in degrees a second. */
    fun peg(speed: Float) = Unit

    /** A place worth stopping at while sliding: today, everything, nothing. */
    fun stop() = tick()

    /** Something was written down. */
    fun saved()

    /** Money came in. */
    fun moneyIn()

    /** It wasn't understood. */
    fun no()

    /** The microphone got something. */
    fun heard() = stop()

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
    private val pool = SoundPool.Builder().setMaxStreams(6).setAudioAttributes(
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
    ).build()
    private val saved = pool.load(context, R.raw.saved, 1)
    private val moneyIn = pool.load(context, R.raw.money_in, 1)
    private val keys = listOf(R.raw.key_1, R.raw.key_2, R.raw.key_3).map { pool.load(context, it, 1) }
    private val bigKey = pool.load(context, R.raw.key_big, 1)
    private val peg = pool.load(context, R.raw.peg, 1)
    private var count = 0

    fun with(touch: HapticFeedback, sound: Boolean): Feel = object : Feel {
        private fun play(id: Int) { if (sound) pool.play(id, 0.6f, 0.6f, 1, 0, 1f) }
        override fun tick() = touch.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        // Never quite the same twice, or it sounds like a machine.
        override fun key(big: Boolean) {
            tick()
            if (!sound) return
            count++
            val high = 1f + ((count * 7) % 5 - 2) * 0.018f
            if (big) pool.play(bigKey, 0.42f, 0.42f, 1, 0, high) else pool.play(keys[count % keys.size], 0.34f, 0.34f, 1, 0, high)
        }
        override fun peg(speed: Float) {
            if (sound) (0.16f + kotlin.math.abs(speed) / 6000f).coerceAtMost(0.4f).let { pool.play(peg, it, it, 1, 0, 0.94f + ((count++ * 3) % 4) * 0.02f) }
        }
        override fun stop() = touch.performHapticFeedback(HapticFeedbackType.LongPress)
        override fun saved() { touch.performHapticFeedback(HapticFeedbackType.LongPress); play(saved) }
        override fun moneyIn() { touch.performHapticFeedback(HapticFeedbackType.LongPress); play(moneyIn) }
        // Told apart without looking: one firm tap for yes, a double one for no. Older phones only know the firm one.
        private fun say(what: HapticFeedbackType) = touch.performHapticFeedback(if (android.os.Build.VERSION.SDK_INT >= 30) what else HapticFeedbackType.LongPress)
        override fun heard() = say(HapticFeedbackType.Confirm)
        override fun no() = say(HapticFeedbackType.Reject)
    }

    fun release() = pool.release()
}

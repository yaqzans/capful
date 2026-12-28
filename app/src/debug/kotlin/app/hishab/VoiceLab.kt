package app.hishab

import android.app.Activity
import android.media.AudioFormat
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.widget.TextView
import androidx.annotation.RequiresApi
import java.io.File
import java.util.Locale
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Speaks every line of files/say.txt into a sound file, lets the phone's own listener hear that file, and
 * writes what it heard and what the app made of it to files/heard.txt. Nothing is played and the
 * microphone isn't used.
 */
@RequiresApi(33)
class VoiceLab : Activity() {
    private val scope = MainScope()
    private var began = 0L
    private var times = ""
    private lateinit var view: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        view = TextView(this).also { it.setPadding(40, 160, 40, 40); setContentView(it) }
        if (Build.VERSION.SDK_INT >= 33) scope.launch { run() }
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    private suspend fun run() {
        val out = File(filesDir, "heard.txt").also { it.writeText("") }
        // A made-up life for testing by touch, in the shape of a backup.
        if (intent.hasExtra("seed")) {
            Store.get(this).import(File(filesDir, "seed.json").readText())
            out.appendText("# seeded\n")
            return
        }
        val state = Store.get(this).state.first() ?: return
        if (intent.hasExtra("time")) {
            val lines = File(filesDir, "say.txt").readLines().filter { it.isNotBlank() }
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                repeat(3) { round ->
                    val all = lines.flatMap { l -> (4..l.length step 3).map { l.take(it) } }.map { val t = System.nanoTime(); Store.get(this@VoiceLab).chat.peek(state, it); (System.nanoTime() - t) / 1e6 }.sorted()
                    out.appendText("round $round: ${all.size} keystrokes, middle ${all[all.size / 2]} ms, slow ${all[all.size * 95 / 100]} ms, worst ${all.last()} ms\n")
                }
            }
            out.appendText("# done\n")
            return
        }
        // Recordings of real people, put in the app's own folder on the phone: clips/00.wav and so on. What was heard, word for word.
        if (intent.hasExtra("clips")) {
            getExternalFilesDir("clips")!!.listFiles().orEmpty().filter { it.name.endsWith(".wav") }.sortedBy { it.name }.forEach { f ->
                began = System.currentTimeMillis()
                val heard = withTimeoutOrNull(40_000) { hear(state, f) } ?: listOf("TIMEOUT")
                out.appendText("${f.name}\t${heard.joinToString(" / ")}\n"); view.text = "${f.name}\n\n${heard.firstOrNull()}"
            }
            out.appendText("# done\n")
            out.copyTo(File(getExternalFilesDir("clips"), "heard-${intent.getStringExtra("clips")}.txt"), overwrite = true)
            return
        }
        lateinit var tts: TextToSpeech
        suspendCancellableCoroutine { c -> tts = TextToSpeech(this) { c.resume(it) } }
        val voices = tts.voices.orEmpty().filter { it.locale.language == "en" && !it.isNetworkConnectionRequired && "notInstalled" !in it.features }.sortedBy { it.name }
        out.appendText("# ${voices.size} voices: ${voices.joinToString { it.name }}\n")
        File(filesDir, "say.txt").readLines().filter { it.isNotBlank() }.forEachIndexed { i, line ->
            if (voices.isNotEmpty()) tts.voice = voices[(i * 7) % voices.size] else tts.language = Locale.US
            began = System.currentTimeMillis()
            val wav = File(cacheDir, "say.wav")
            suspendCancellableCoroutine { c ->
                tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) = Unit
                    override fun onDone(id: String?) { c.resume(Unit) }
                    @Deprecated("Old") override fun onError(id: String?) { c.resume(Unit) }
                })
                tts.synthesizeToFile(line, Bundle(), wav, "x")
            }
            val heard = withTimeoutOrNull(15_000) { hear(state, wav) } ?: listOf("TIMEOUT")
            val best = Listening.best(state, heard) { Store.get(this).chat.peek(state, it) }
            val h = best?.let { Store.get(this).chat.peek(state, it) }
            val what = when (h) {
                is app.hishab.core.Talk.Heard.Save -> h.result.entries.joinToString(" + ") { e -> "${e.kind.name.lowercase()} ${state.book.money.plain(e.amount)} ${e.title(state.book)}, ${e.how(state)}" }
                is app.hishab.core.Talk.Heard.Asks -> "? ${h.ask.question}"
                else -> h?.toString()
            }
            out.appendText("$line\t$best\t$what\t${heard.joinToString(" / ")}\t$times\n")
            view.text = "$line\n\n$best"
        }
        out.appendText("# done\n")
        tts.shutdown()
    }

    private suspend fun hear(state: HomeState, wav: File): List<String> = suspendCancellableCoroutine { c ->
        val bytes = wav.readBytes()
        val from = java.nio.ByteBuffer.wrap(bytes, 24, 4).order(java.nio.ByteOrder.LITTLE_ENDIAN).int
        val rate = 16_000
        val sound = ByteArray(rate * intent.getIntExtra("lead", 5) / 5 * 2) + slower(bytes.copyOfRange(44, bytes.size), from, rate) + ByteArray(rate * 8)
        val (source, into) = ParcelFileDescriptor.createPipe()
        // At the speed someone talks.
        val feed = kotlin.concurrent.thread(start = false) {
            runCatching { ParcelFileDescriptor.AutoCloseOutputStream(into).use { o -> for (at in sound.indices step rate / 10 * 2) { o.write(sound, at, minOf(rate / 10 * 2, sound.size - at)); Thread.sleep(95) } } }
        }
        val by = intent.getStringExtra("by")
        val ear = when (by) { null -> Listening.ear(this, Listening.inside(this)); else -> SpeechRecognizer.createSpeechRecognizer(this, android.content.ComponentName.unflattenFromString(by)) }
        fun end(all: List<String>) { ear.destroy(); source.close(); if (c.isActive) c.resume(all) }
        var words = ""
        ear.setRecognitionListener(object : RecognitionListener {
            override fun onResults(b: Bundle?) = end(b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty().ifEmpty { listOf(words) })
            override fun onPartialResults(b: Bundle?) { b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { if (words != it) times += " [$it ${System.currentTimeMillis() - began}]"; words = it } }
            override fun onError(error: Int) = end(listOf("ERROR $error $words"))
            override fun onReadyForSpeech(p: Bundle?) { times = "ready ${System.currentTimeMillis() - began}"; feed.start() }
            override fun onBeginningOfSpeech() { times += " begin ${System.currentTimeMillis() - began}" }
            override fun onRmsChanged(r: Float) = Unit
            override fun onBufferReceived(b: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit
            override fun onEvent(t: Int, p: Bundle?) = Unit
        })
        ear.startListening(
            Listening.ask(this, state).apply { intent.getStringExtra("lang")?.let { putExtra(RecognizerIntent.EXTRA_LANGUAGE, it) }; if (intent.hasExtra("plain")) removeExtra(RecognizerIntent.EXTRA_BIASING_STRINGS) }.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, source).putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, rate).putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1),
        )
    }

    /** Averages neighbouring samples, so that it sounds like a phone's microphone: 16,000 a second. */
    private fun slower(sound: ByteArray, from: Int, to: Int): ByteArray {
        val a = ShortArray(sound.size / 2).also { java.nio.ByteBuffer.wrap(sound).order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(it) }
        val out = java.nio.ByteBuffer.allocate((a.size.toLong() * to / from * 2).toInt()).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        val step = from.toDouble() / to
        for (i in 0 until out.capacity() / 2) {
            val mid = i * step
            var sum = 0.0
            var weight = 0.0
            for (j in (mid - step * 2).toInt()..(mid + step * 2).toInt() + 1) if (j in a.indices) {
                val x = (j - mid) / step
                val w = if (x == 0.0) 1.0 else if (kotlin.math.abs(x) >= 2) 0.0 else kotlin.math.sin(Math.PI * x) / (Math.PI * x) * (0.5 + 0.5 * kotlin.math.cos(Math.PI * x / 2))
                sum += a[j] * w; weight += w
            }
            out.putShort((sum / weight).toInt().coerceIn(-32768, 32767).toShort())
        }
        return out.array()
    }
}

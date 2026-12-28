package app.hishab

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.LocaleList
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import app.hishab.core.Kind
import app.hishab.core.Misheard
import app.hishab.core.Talk
import java.util.Locale

/** Stands in for the real microphone in tests. */
val LocalVoice = staticCompositionLocalOf<Voice?> { null }

object Listening {
    /**
     * The phone offers several versions of what it heard. The one that makes sense as money wins:
     * "coffee 5" beats "coffee fight", even when the phone thought the other was a bit likelier.
     */
    fun best(state: HomeState, heard: List<String>, peek: (String) -> Talk.Heard?): String? {
        val own = hints(state)
        val people = (state.people + (state.summary.owed + state.summary.owes).map { it.first }).distinct()
        return heard.filter { it.isNotBlank() }.withIndex().flatMap { (i, text) -> listOfNotNull(text to i * 0.35, Misheard.mend(text, own, people)?.let { it to i * 0.35 - 0.1 }) }
            .maxByOrNull { (text, late) -> worth(state, text, peek(text)) - late }?.first
    }

    private fun worth(state: HomeState, text: String, heard: Talk.Heard?): Double = when (heard) {
        is Talk.Heard.Save -> 3.0 + (if (heard.result.entries.all { it.kind != Kind.EXPENSE || it.category != null }) 0.6 else 0.0) + known(state, text)
        is Talk.Heard.Day -> 3.0 + 0.5 * heard.told.items.size
        is Talk.Heard.Change, is Talk.Heard.Count, is Talk.Heard.Rule, Talk.Heard.Undo, Talk.Heard.Back -> 3.0
        is Talk.Heard.Asks -> 1.8 + known(state, text)
        Talk.Heard.Dropped -> 1.5
        is Talk.Heard.Lost -> 0.0
        null -> if (state.answer(text) != null) 2.5 else 0.0
    }

    /** Names of the owner's own places and people are likelier than words that only sound like them. */
    private fun known(state: HomeState, text: String): Double {
        val low = " ${text.lowercase()} "
        return if ((state.book.accounts.map { it.name } + state.people).any { " ${it.lowercase()} " in low }) 0.5 else 0.0
    }

    /** Words worth expecting. */
    fun hints(state: HomeState): ArrayList<String> = ArrayList(
        (state.book.accounts.map { it.name } + state.book.pots.map { it.name } + state.people + state.entries.asSequence().map { it.note }.filter { it.isNotBlank() }.distinct().take(60)).distinct(),
    )

    /**
     * Many phones have two listeners. The one inside the phone understood every test sentence and needs no
     * internet, while the usual one lost half the words. So the one inside goes first.
     */
    fun inside(context: Context) = Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)

    fun ear(context: Context, inside: Boolean): SpeechRecognizer =
        if (inside && Build.VERSION.SDK_INT >= 31) SpeechRecognizer.createOnDeviceSpeechRecognizer(context) else SpeechRecognizer.createSpeechRecognizer(context)

    /** The English of this phone. Only that one is sure to be ready to use. */
    private fun english() = LocaleList.getDefault().let { all -> (0 until all.size()).map { all[it] }.firstOrNull { it.language == "en" && it.country in KNOWN } ?: Locale.US }.toLanguageTag()
    private val KNOWN = setOf("US", "GB", "IN", "AU", "CA")

    fun ask(context: Context, state: HomeState): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, english()).putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true).putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 8)
        // People think halfway through a sentence.
        .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1800L).putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
        .apply { if (Build.VERSION.SDK_INT >= 33) putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, hints(state)) }
}

private class PhoneVoice(private val context: Context, private val onHeard: (List<String>) -> Unit) : Voice, RecognitionListener {
    override var listening by mutableStateOf(false)
    override var words by mutableStateOf("")
    override var level by mutableFloatStateOf(0f)
    private var ear: SpeechRecognizer? = null
    private var inside = Listening.inside(context)
    private var asked: Intent? = null

    /** True once the phone really listens. Before that the first words would be lost. */
    override var ready by mutableStateOf(false)
    var start: () -> Unit = {}

    /** Everything heard before the last pause, and whether the owner said it is enough. */
    private var told = ""
    private var enough = false
    private var silences = 0
    override var long by mutableStateOf(false)

    override fun toggle() {
        if (!listening) { long = false; start() }
        else if (!long) ear?.stopListening() ?: stop()
        else { enough = true; if (words == told) finish() else ear?.stopListening() ?: finish() }
    }
    override fun listenLong() { long = true; start() }

    /** Hands over everything that was told, one sentence for each pause. */
    private fun finish() {
        val all = words.ifBlank { told }.trim()
        ear?.cancel(); stop()
        if (all.isNotBlank()) onHeard(listOf(all)) else say("I didn't hear anything")
    }

    /** A pause in a long story: remember what was said and listen on. */
    private fun goOn(heard: String?) {
        if (heard.isNullOrBlank()) silences++ else { silences = 0; told = (if (told.isEmpty()) "" else "$told. ") + heard.trim().trimEnd('.'); words = told }
        if (enough || silences >= 4 || told.length > 1_500) finish() else asked?.let { ear?.startListening(it) } ?: finish()
    }

    fun listen(ask: Intent) {
        words = ""
        told = ""; enough = false; silences = 0
        level = 0f
        listening = true
        asked = ask
        val e = ear ?: Listening.ear(context, inside).also { it.setRecognitionListener(this); ear = it }
        e.startListening(ask)
    }

    private fun stop() { listening = false; ready = false; level = 0f; long = false }

    fun release() { ear?.destroy(); ear = null; stop() }

    private fun Bundle?.texts() = this?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()

    override fun onPartialResults(partial: Bundle?) { partial.texts().firstOrNull()?.takeIf { it.isNotBlank() }?.let { words = if (told.isEmpty()) it else "$told. $it" } }
    override fun onRmsChanged(db: Float) { level = ((db + 2f) / 12f).coerceIn(0f, 1f) }
    override fun onResults(results: Bundle?) {
        // Some phones send the last words only as part of what was heard so far.
        if (long) return goOn(results.texts().firstOrNull() ?: words.removePrefix(told).trimStart('.', ' '))
        val all = results.texts().ifEmpty { listOf(words) }.filter { it.isNotBlank() }
        stop()
        if (all.isNotEmpty()) onHeard(all) else say("I didn't hear anything")
    }

    override fun onError(error: Int) {
        // Nothing said for a moment is only a pause.
        if (long && (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)) return goOn(words.removePrefix(told).trimStart('.', ' '))
        val got = words
        // The one inside the phone may not have English yet. The usual one takes over, this time and from now on.
        if (inside && got.isBlank() && error !in setOf(SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT, SpeechRecognizer.ERROR_CLIENT, SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)) {
            if (Build.VERSION.SDK_INT >= 33) runCatching { asked?.let { ear?.triggerModelDownload(it) } }
            inside = false
            release()
            asked?.let(::listen)
            return
        }
        stop()
        when {
            got.isNotBlank() && error != SpeechRecognizer.ERROR_CLIENT -> onHeard(listOf(got))
            error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> say("I didn't hear anything")
            error == SpeechRecognizer.ERROR_NETWORK || error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> say("Listening needs the internet on this phone")
            error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> say("The microphone is turned off for this app")
            error != SpeechRecognizer.ERROR_CLIENT -> { release(); say("That didn't work. Try once more") }
        }
    }

    private fun say(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

    override fun onReadyForSpeech(params: Bundle?) { ready = true }
    override fun onBeginningOfSpeech() = Unit
    override fun onBufferReceived(buffer: ByteArray?) = Unit
    override fun onEndOfSpeech() { level = 0f }
    override fun onEvent(eventType: Int, params: Bundle?) = Unit
}

/** Listens inside the app. Where that isn't possible it opens the phone's own listening screen, and is null when there is none. */
@Composable
internal fun rememberVoice(state: HomeState, peek: (HomeState, String) -> Talk.Heard?, onHeard: (String) -> Unit): Voice? {
    LocalVoice.current?.let { return it }
    val context = LocalContext.current
    val now by rememberUpdatedState(state)
    val say by rememberUpdatedState(onHeard)
    fun pick(all: List<String>) { Listening.best(now, all) { peek(now, it) }?.let(say) }
    val screen = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) pick(r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS).orEmpty())
    }
    val inside = remember { SpeechRecognizer.isRecognitionAvailable(context) || Listening.inside(context) }
    val outside = remember { Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).resolveActivity(context.packageManager) != null }
    val voice = remember { PhoneVoice(context) { pick(it) } }
    val allow = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { yes ->
        if (yes) voice.listen(Listening.ask(context, now)) else Toast.makeText(context, "I can't listen without the microphone. Typing works too.", Toast.LENGTH_LONG).show()
    }
    voice.start = {
        when {
            !inside -> runCatching { screen.launch(Listening.ask(context, now)) }
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED -> voice.listen(Listening.ask(context, now))
            else -> allow.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    DisposableEffect(voice) { onDispose { voice.release() } }
    return if (inside || outside) voice else null
}

package app.hishab

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.os.SystemClock
import android.util.Base64
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.size
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.runtime.mutableLongStateOf
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.password
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.getSystemService
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Keeps others out of an unlocked phone: with the finger or PIN of the phone, or with a password of its own. Only on this phone, and
 * never in a backup. The password itself is not kept anywhere, only what is left of it after grinding it down.
 */
internal object Lock {
    const val PHONE = "phone"
    const val OWN = "own"

    /** Going to another app for a moment, to look up a sum, is no reason to ask again. */
    const val GRACE = 45_000L
    var open by mutableStateOf(false)
    private var left = 0L

    fun leaves() { left = SystemClock.elapsedRealtime() }
    fun returns() { if (open && left > 0 && SystemClock.elapsedRealtime() - left > GRACE) open = false }

    fun secure(context: Context) = context.getSystemService<KeyguardManager>()?.isDeviceSecure == true
    /** A finger, a face, whatever the phone knows somebody by. */
    fun known(context: Context): Boolean = when {
        Build.VERSION.SDK_INT >= 30 -> context.getSystemService<BiometricManager>()?.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS
        Build.VERSION.SDK_INT >= 29 -> @Suppress("DEPRECATION") (context.getSystemService<BiometricManager>()?.canAuthenticate() == BiometricManager.BIOMETRIC_SUCCESS)
        else -> false
    }

    /** What is kept of a password: salt and hash. */
    fun ground(password: String, salt: ByteArray = ByteArray(16).also(SecureRandom()::nextBytes)): String {
        val hash = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(password.toCharArray(), salt, 120_000, 256)).encoded
        return "${Base64.encodeToString(salt, Base64.NO_WRAP)}:${Base64.encodeToString(hash, Base64.NO_WRAP)}"
    }
    fun fits(password: String, kept: String): Boolean = runCatching {
        MessageDigest.isEqual(ground(password, Base64.decode(kept.substringBefore(':'), Base64.NO_WRAP)).toByteArray(), kept.toByteArray())
    }.getOrDefault(false)

    /** The phone's own question. [fingerOnly] leaves the PIN out, for when there is a password of its own. */
    fun ask(activity: Activity, fingerOnly: Boolean, /** Straight to the PIN. */ pin: Boolean = false, onNo: () -> Unit = {}, onYes: () -> Unit) {
        if (Build.VERSION.SDK_INT < 29) return onNo()
        val b = BiometricPrompt.Builder(activity).setTitle("Open Capful")
        if (fingerOnly) b.setNegativeButton("Use the password", activity.mainExecutor) { _, _ -> onNo() }
        else if (Build.VERSION.SDK_INT >= 30) b.setAllowedAuthenticators(if (pin) BiometricManager.Authenticators.DEVICE_CREDENTIAL else BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
        else @Suppress("DEPRECATION") b.setDeviceCredentialAllowed(true)
        runCatching {
            b.build().authenticate(CancellationSignal(), activity.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) = onYes()
                override fun onAuthenticationError(code: Int, message: CharSequence?) = onNo()
            })
        }.onFailure { onNo() }
    }

    /** What is on the screen doesn't show in the list of open apps either. */
    fun cover(activity: Activity, on: Boolean) {
        if (Build.VERSION.SDK_INT >= 33) activity.setRecentsScreenshotEnabled(!on)
        else if (on) activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
}

private tailrec fun Context.activity(): Activity? = when (this) { is Activity -> this; is android.content.ContextWrapper -> baseContext.activity(); else -> null }

/** Shows [content] once it is open. Before that nothing of it is even made. */
@Composable
internal fun Locked(settings: Settings, onForgot: () -> Unit, content: @Composable () -> Unit) {
    val activity = LocalContext.current.activity()
    LaunchedEffect(settings.lock) { activity?.let { Lock.cover(it, settings.lock != null) } }
    if (settings.lock == null || Lock.open) content() else LockScreen(settings, onForgot) { Lock.open = true }
}

/**
 * One row of keys, like the bottom row of a keyboard, and the name. The wide key lies where the finger goes, so with a sensor under the
 * glass there is nothing else to press by accident. The numbers only come up when they are asked for.
 */
@Composable
internal fun LockScreen(settings: Settings, onForgot: () -> Unit, onOpen: () -> Unit) {
    val context = LocalContext.current; val activity = context.activity(); val feel = LocalFeel.current
    val own = settings.lock == Lock.OWN && settings.lockKey != null; val digits = settings.lockDigits
    val finger = remember { Finger.known(context) }; val known = remember { finger || Lock.known(context) }
    var open by remember { mutableStateOf(own && !known) }
    var passed by remember { mutableLongStateOf(0L) }; var forgot by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }; var broken by remember { mutableStateOf(false) }
    var misses by remember { mutableIntStateOf(0) }; var tired by remember { mutableStateOf(false) }
    fun yes() { if (passed == 0L) { passed = SystemClock.elapsedRealtime(); feel.stop() } }
    // Whoever got in and left in that very moment is asked again.
    fun opened() { if (SystemClock.elapsedRealtime() - passed < 3_000) { if (forgot) onForgot(); onOpen() } else passed = 0 }
    val old = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { asking = false; if (it.resultCode == Activity.RESULT_OK) yes() }
    /** Android's own window: with the finger or face and the PIN, or only one of them. */
    fun phone(fingerOnly: Boolean = false, pin: Boolean = false, onYes: () -> Unit = ::yes) {
        if (activity == null) return
        asking = true
        if (Build.VERSION.SDK_INT >= 29) Lock.ask(activity, fingerOnly, pin, { asking = false; if (fingerOnly) open = true }) { asking = false; onYes() }
        else @Suppress("DEPRECATION") context.getSystemService<KeyguardManager>()?.createConfirmDeviceCredentialIntent("Open Capful", null)?.takeIf { !fingerOnly }?.let(old::launch) ?: run { asking = false; open = own }
    }
    LaunchedEffect(Unit) {
        // If the phone has no lock any more, nobody could ever get in.
        if (!own && !Lock.secure(context)) onOpen()
        // Nothing to listen for by ourselves: Android asks at once, that is what somebody opened it for.
        else if (!finger) { if (!own) phone() else if (known) phone(fingerOnly = true) }
    }
    if (finger && !asking && !broken && !tired && passed == 0L) LifecycleResumeEffect(Unit) {
        val stop = Finger.listen(context) { when (it) { Finger.Heard.YES -> yes(); Finger.Heard.WRONG -> misses++; Finger.Heard.TIRED -> { misses++; tired = true }; Finger.Heard.BROKEN -> { broken = true; phone(fingerOnly = own) } } }
        onPauseOrDispose { stop.cancel() }
    }
    // The phone doesn't listen for half a minute after five wrong ones.
    LaunchedEffect(tired) { if (tired) { delay(31_000); tired = false; misses = 0 } }

    // ---- the PIN or password of its own
    var typed by remember { mutableStateOf("") }; var wrong by remember { mutableIntStateOf(0) }; var wait by remember { mutableIntStateOf(0) }; var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(wait > 0) { while (wait > 0) { delay(1_000); wait-- } }
    fun check() {
        if (busy || wait > 0 || typed.isEmpty() || !own) return
        busy = true
        scope.launch {
            val right = withContext(Thinking.on) { Lock.fits(typed, settings.lockKey!!) }
            busy = false; typed = ""
            if (right) yes() else { wrong++; misses = 0; if (wrong % 5 == 0) wait = 30 }
        }
    }
    val canProve = Lock.secure(context) && Build.VERSION.SDK_INT >= 29
    // The owner of the phone can always prove it: with the phone's own lock.
    fun lost() = phone { forgot = true; yes() }
    val says = when {
        wait > 0 -> "Too many tries. Again in $wait seconds."
        tired -> "Too many tries. Wait half a minute."
        misses > 0 -> "Not recognised. Try again."
        wrong > 0 && typed.isEmpty() -> "That's not it. Try again."
        else -> null
    }
    val aside = remember { Animatable(0f) }
    LaunchedEffect(misses, wrong) { if (misses > 0 || wrong > 0) { feel.no(); for (x in listOf(1f, -0.8f, 0.5f, -0.25f, 0f)) aside.animateTo(x, tween(55, easing = LinearEasing)) } }

    val c = colors; val (key, quiet, strong) = c.lockKeys(); val ink = if (c.hero.luminance() < 0.2f) c.hero else c.field
    BoxWithConstraints(Modifier.fillMaxSize().background(c.hero).imePadding(), Alignment.TopCenter) {
        val tall = maxHeight; val bar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(); val high = 64.dp
        val under = remember { if (finger) Finger.under(context) else null }
        // Under the glass the wide key lies right on the sensor.
        val below = if (open && digits == null) 12.dp + bar else (under?.let { tall * (1 - it) - high / 2 } ?: (bar + 28.dp)).coerceAtLeast(bar + 8.dp)
        val each = ((tall - high - below - 250.dp) / 4).coerceIn(38.dp, 54.dp)
        Column(Modifier.fillMaxSize().widthIn(max = 420.dp).statusBarsPadding().padding(horizontal = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.weight(1f).fillMaxWidth(), BiasAlignment(0f, -0.2f)) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(Modifier.semantics(mergeDescendants = true) { heading(); contentDescription = "Capful is locked" }, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                        SmallCap(30.dp, passed != 0L, ::opened)
                        Text("Capful", Modifier.clearAndSetSemantics {}, c.onHero, style = Type.total.copy(fontSize = 44.sp, lineHeight = 50.sp, letterSpacing = (-1.7).sp), maxLines = 1)
                    }
                    // What is typed, or what went wrong. The name doesn't move for it.
                    Box(Modifier.padding(top = 8.dp).heightIn(min = 30.dp).semantics { liveRegion = LiveRegionMode.Polite }, Alignment.Center) {
                        if (says != null) Text(says, color = c.onHero, textAlign = TextAlign.Center)
                        else if (open && digits != null) Row(Modifier.clearAndSetSemantics { contentDescription = "${typed.length} of $digits" }, Arrangement.spacedBy(12.dp)) {
                            repeat(digits) { n -> Box(Modifier.size(13.dp).then(if (n < typed.length) Modifier.background(c.touch, DotShape) else Modifier.border(2.dp, c.heroDim, DotShape))) }
                        }
                    }
                }
            }
            if (open && digits != null) {
                val up = remember { Animatable(0f) }; LaunchedEffect(Unit) { up.animateTo(1f, tween(260, easing = Settle)) }
                Column(Modifier.graphicsLayer { translationY = (1 - up.value) * 60.dp.toPx(); alpha = up.value }, Arrangement.spacedBy(8.dp)) {
                    for (line in listOf("123", "456", "789", "?0<")) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                        for (k in line) when (k) {
                            '?' -> if (canProve) LockKey("Forgot", quiet, c.onHero, Modifier.weight(1f).height(each), small = true) { lost() } else Box(Modifier.weight(1f))
                            '<' -> LockKey("Erase", strong, ink, Modifier.weight(1f).height(each), R.drawable.ic_erase) { typed = typed.dropLast(1) }
                            else -> LockKey(k.toString(), key, c.onHero, Modifier.weight(1f).height(each)) { if (!busy && wait == 0 && typed.length < digits) { typed += k; if (typed.length == digits) check() } }
                        }
                    }
                }
            } else if (open) {
                val focus = remember { FocusRequester() }
                LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
                Password(typed, "Password", { typed = it }, Modifier.focusRequester(focus), key, onDone = ::check)
                if (wrong > 0 && canProve) TextLink("Forgot it?", color = c.onHero) { lost() }
            }
            Row(Modifier.padding(top = 8.dp).fillMaxWidth().height(high).graphicsLayer { translationX = aside.value * 10.dp.toPx() }, Arrangement.spacedBy(8.dp)) {
                if (known) LockKey(if (own && digits == null) "Abc" else "PIN", if (open) key else strong, if (open) c.onHero else ink, Modifier.width(66.dp).fillMaxHeight(), small = true) { if (own) { open = !open; typed = ""; misses = 0; if (wait == 0) wrong = 0 } else phone(pin = true) }
                LockKey("Unlock", c.touch, c.onTouch, Modifier.weight(1f).fillMaxHeight(), small = true) { if (own && typed.isNotEmpty()) check() else if (!own) phone() else if (known) phone(fingerOnly = true) else open = true }
            }
            Box(Modifier.height(below))
        }
    }
}

/** A number, a key that is seldom needed, and a dark one. On a dark page the dark one is light. */
internal fun Colors.lockKeys(): Triple<Color, Color, Color> = hero.luminance().let { l -> val key = if (l < 0.2f) lerp(hero, onHero, 0.15f) else field; Triple(key, lerp(key, hero, 0.45f), onHero) }

private val DotShape = RoundedCornerShape(4.dp)

/** A key of the lock: flat, like the ones on a keyboard. */
@Composable
private fun LockKey(label: String, paint: Color, ink: Color, modifier: Modifier = Modifier, icon: Int? = null, small: Boolean = false, onClick: () -> Unit) =
    Box(modifier.tap(give = 0.05f, onClick = onClick).background(paint, ControlShape).then(if (icon != null) Modifier.semantics { contentDescription = label } else Modifier), Alignment.Center) {
        if (icon != null) Picture(icon, ink) else Text(label, color = ink, style = if (small) Type.strong else Type.key, maxLines = 1, softWrap = false, autoSize = TextAutoSize.StepBased(11.sp, (if (small) Type.strong else Type.key).fontSize, 0.5.sp))
    }

@Composable
private fun Password(value: String, label: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, ground: Color = colors.field, numbers: Boolean = false, onDone: () -> Unit) = BasicTextField(
    value, { onChange(it.take(64)) }, modifier.widthIn(max = 420.dp).fillMaxWidth().semantics { contentDescription = label; password() }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
    textStyle = Type.body.copy(color = colors.text), cursorBrush = SolidColor(colors.accent), keyboardOptions = KeyboardOptions(keyboardType = if (numbers) KeyboardType.NumberPassword else KeyboardType.Password, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { onDone() }),
    decorationBox = { field -> Box(Modifier.background(ground, ControlShape).heightIn(min = 54.dp).padding(horizontal = 18.dp, vertical = 14.dp), Alignment.CenterStart) { if (value.isEmpty()) Text(label, color = colors.dim); field() } },
)

/** Which lock, if any. */
@Composable
internal fun LockPage(state: HomeState, actions: Actions, onClose: () -> Unit) {
    val context = LocalContext.current
    val now = state.settings.lock
    var making by remember { mutableStateOf(false) }; var letters by remember { mutableStateOf(false) }
    var first by remember { mutableStateOf("") }; var again by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun off() { actions.set(Settings.LOCK, null); actions.set(Settings.LOCK_KEY, null); actions.set(Settings.LOCK_DIGITS, null) }
    if (making) return Page(if (letters) "Your password" else "Your PIN", if (letters) "Only for Capful, at least 4 letters or numbers." else "Only for Capful, 4 numbers or more.", { making = false; first = ""; again = "" }) {
        val good = first.length >= 4 && first == again
        Column(Modifier.padding(horizontal = Side, vertical = 10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
            Password(first, if (letters) "Password" else "PIN", { first = if (letters) it else it.filter(Char::isDigit) }, numbers = !letters) {}
            Password(again, "Once more", { again = if (letters) it else it.filter(Char::isDigit) }, numbers = !letters) {}
            Text(if (again.isNotEmpty() && !first.startsWith(again)) "They aren't the same yet." else if (Lock.secure(context)) "If you forget it, the lock of your phone opens it." else "Your phone has no lock of its own, so nobody can help you if you forget this one. A backup in Google Drive still has everything.", color = colors.dim, style = Type.small)
            BigButton(if (letters) "Use this password" else "Use this PIN", enabled = good && !busy) {
                busy = true
                scope.launch { val kept = withContext(Thinking.on) { Lock.ground(first) }; Lock.open = true; actions.set(Settings.LOCK_DIGITS, first.length.toString().takeIf { first.all(Char::isDigit) && first.length <= 8 }); actions.set(Settings.LOCK_KEY, kept); actions.set(Settings.LOCK, Lock.OWN); busy = false; making = false; first = ""; again = "" }
            }
            TextLink(if (letters) "Only numbers" else "Use letters too") { letters = !letters; first = ""; again = "" }
        }
    }
    Page("Lock Capful", "For when somebody else has your phone in their hands.", onClose) {
        val phone = Lock.secure(context)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Card {
                @Composable fun pick(icon: Int, title: String, text: String, on: Boolean, last: Boolean = false, does: () -> Unit) = Item({ Tile(icon, nth = if (icon == R.drawable.ic_skip) 3 else if (last) 0 else 2) }, title, text, last = last, tick = on, onClick = does)
                pick(R.drawable.ic_skip, "No lock", "Whoever has the phone can open it", now == null) { off() }
                pick(R.drawable.ic_own_phone, "The lock of this phone", if (phone) "Your fingerprint, face, PIN or pattern" else "Set a PIN on your phone first", now == Lock.PHONE) { if (phone) { Lock.open = true; actions.set(Settings.LOCK_KEY, null); actions.set(Settings.LOCK, Lock.PHONE) } }
                pick(R.drawable.ic_lock, "A PIN or password of its own", if (now == Lock.OWN) "Touch to change it" else "Also when others know the PIN of your phone", now == Lock.OWN, true) { making = true }
            }
            if (now != null) Section("What it does") { Text("It asks when you open Capful, and again after you've been away for a while. The notification and the widget show no sums, and you can still write things down there. The lock stays on this phone and isn't in your backup.", Modifier.padding(horizontal = Side), colors.dim, style = Type.small) }
        }
    }
}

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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
    fun finger(context: Context): Boolean = when {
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
    fun ask(activity: Activity, fingerOnly: Boolean, onNo: () -> Unit = {}, onYes: () -> Unit) {
        if (Build.VERSION.SDK_INT < 29) return onNo()
        val b = BiometricPrompt.Builder(activity).setTitle("Open Capful")
        if (fingerOnly) b.setNegativeButton("Use the password", activity.mainExecutor) { _, _ -> onNo() }
        else if (Build.VERSION.SDK_INT >= 30) b.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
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

@Composable
internal fun LockScreen(settings: Settings, onForgot: () -> Unit, onOpen: () -> Unit) {
    val context = LocalContext.current; val activity = context.activity()
    val own = settings.lock == Lock.OWN && settings.lockKey != null
    val feel = LocalFeel.current
    val old = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { if (it.resultCode == Activity.RESULT_OK) onOpen() }
    fun phone() {
        if (activity == null) return
        if (Build.VERSION.SDK_INT >= 29) Lock.ask(activity, false) { onOpen() }
        else @Suppress("DEPRECATION") context.getSystemService<KeyguardManager>()?.createConfirmDeviceCredentialIntent("Open Capful", null)?.let(old::launch)
    }
    val finger = remember { Lock.finger(context) }
    // Asked for at once: that is what somebody opened it for. If the phone has no lock any more, nobody could ever get in.
    LaunchedEffect(Unit) { if (own) { if (finger && activity != null) Lock.ask(activity, true) { onOpen() } } else if (!Lock.secure(context)) onOpen() else phone() }
    // The same caps as on the very first page, and the one that is tossed is locked.
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().background(colors.ground).imePadding()) {
    val room = maxHeight
    Column(Modifier.fillMaxSize()) {
    androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().background(colors.hero).statusBarsPadding()) { if (room > 380.dp) CapToss(remember { app.hishab.core.Money(app.hishab.core.Currencies.CAPS) }, Modifier.padding(top = 18.dp).fillMaxWidth().height(minOf(room * 0.44f, 380.dp)), minOf(room * 0.19f, 164.dp), R.drawable.ic_lock) }
    Column(Modifier.weight(1f).fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = Side), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Capful is locked", Modifier.padding(top = 26.dp).semantics { heading() }, style = Type.title)
        Text(if (own) "Your password opens it." else "Your fingerprint or the PIN of this phone opens it.", Modifier.padding(top = 4.dp, bottom = 18.dp), colors.dim, textAlign = TextAlign.Center)
        if (own) {
            var wrong by remember { mutableIntStateOf(0) }; var wait by remember { mutableIntStateOf(0) }; var busy by remember { mutableStateOf(false) }
            val scope = rememberCoroutineScope(); var typed by remember { mutableStateOf("") }
            LaunchedEffect(wait > 0) { while (wait > 0) { delay(1_000); wait-- } }
            fun check() {
                if (busy || wait > 0 || typed.isEmpty()) return
                busy = true
                scope.launch {
                    val yes = withContext(Thinking.on) { Lock.fits(typed, settings.lockKey!!) }
                    busy = false; typed = ""
                    if (yes) onOpen() else { feel.no(); wrong++; if (wrong % 5 == 0) wait = 30 }
                }
            }
            Password(typed, "Password", { typed = it }, if (colors.night) colors.soft else colors.field, ::check)
            Text(if (wait > 0) "Too many tries. Again in $wait seconds." else if (wrong > 0) "That's not it. Try again." else " ", Modifier.padding(top = 8.dp), if (wrong > 0) colors.bad else colors.dim, style = Type.small)
            BigButton("Open", Modifier.padding(top = 8.dp).widthIn(max = 420.dp), typed.isNotEmpty() && wait == 0 && !busy) { check() }
            if (finger && activity != null) TextLink("Use my finger", Modifier.padding(top = 6.dp)) { Lock.ask(activity, true) { onOpen() } }
            // The owner of the phone can always prove it: with the phone's own lock.
            if (wrong > 0 && Lock.secure(context) && Build.VERSION.SDK_INT >= 29) TextLink("Forgot it? Use the lock of your phone", Modifier.padding(top = 2.dp)) { activity?.let { Lock.ask(it, false) { onForgot(); onOpen() } } }
        } else BigButton("Unlock", Modifier.widthIn(max = 420.dp)) { phone() }
    }
    } }
}

@Composable
private fun Password(value: String, label: String, onChange: (String) -> Unit, ground: androidx.compose.ui.graphics.Color = colors.field, onDone: () -> Unit) = BasicTextField(
    value, { onChange(it.take(64)) }, Modifier.widthIn(max = 420.dp).fillMaxWidth().semantics { contentDescription = label; password() }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
    textStyle = Type.body.copy(color = colors.text, textAlign = TextAlign.Center), cursorBrush = SolidColor(colors.accent), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { onDone() }),
    decorationBox = { field ->
        androidx.compose.foundation.layout.Box(Modifier.background(ground, ControlShape).heightIn(min = 54.dp).padding(horizontal = 16.dp, vertical = 14.dp), Alignment.Center) { if (value.isEmpty()) Text(label, color = colors.dim); field() }
    },
)

/** Which lock, if any. */
@Composable
internal fun LockPage(state: HomeState, actions: Actions, onClose: () -> Unit) {
    val context = LocalContext.current
    val now = state.settings.lock
    var making by remember { mutableStateOf(false) }
    var first by remember { mutableStateOf("") }; var again by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun off() { actions.set(Settings.LOCK, null); actions.set(Settings.LOCK_KEY, null) }
    if (making) return Page("Your password", "Only for Capful, at least 4 letters or numbers.", { making = false; first = ""; again = "" }) {
        val good = first.length >= 4 && first == again
        Column(Modifier.padding(horizontal = Side, vertical = 10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
            Password(first, "Password", { first = it }) {}
            Password(again, "Once more", { again = it }) {}
            Text(if (again.isNotEmpty() && !first.startsWith(again)) "They aren't the same yet." else if (Lock.secure(context)) "If you forget it, the lock of your phone opens it." else "Your phone has no lock of its own, so nobody can help you if you forget this one. A backup in Google Drive still has everything.", color = colors.dim, style = Type.small)
            BigButton("Use this password", enabled = good && !busy) {
                busy = true
                scope.launch { val kept = withContext(Thinking.on) { Lock.ground(first) }; Lock.open = true; actions.set(Settings.LOCK_KEY, kept); actions.set(Settings.LOCK, Lock.OWN); busy = false; making = false; first = ""; again = "" }
            }
        }
    }
    Page("Lock Capful", "For when somebody else has your phone in their hands.", onClose, top = { CapToss(remember { app.hishab.core.Money(app.hishab.core.Currencies.CAPS) }, Modifier.padding(top = 10.dp).fillMaxWidth().height(190.dp), 84.dp, if (now == null) null else R.drawable.ic_lock) }) {
        val phone = Lock.secure(context)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Card {
                @Composable fun pick(icon: Int, title: String, text: String, on: Boolean, last: Boolean = false, does: () -> Unit) = Item({ Tile(icon, nth = if (icon == R.drawable.ic_skip) 3 else if (last) 0 else 2) }, title, text, last = last, tick = on, onClick = does)
                pick(R.drawable.ic_skip, "No lock", "Whoever has the phone can open it", now == null) { off() }
                pick(R.drawable.ic_own_phone, "The lock of this phone", if (phone) "Your fingerprint, face, PIN or pattern" else "Set a PIN on your phone first", now == Lock.PHONE) { if (phone) { Lock.open = true; actions.set(Settings.LOCK_KEY, null); actions.set(Settings.LOCK, Lock.PHONE) } }
                pick(R.drawable.ic_lock, "A password of its own", if (now == Lock.OWN) "Touch to change it" else "Also when others know the PIN of your phone", now == Lock.OWN, true) { making = true }
            }
            if (now != null) Section("What it does") { Text("It asks when you open Capful, and again after you've been away for a while. The notification and the widget show no sums, and you can still write things down there. The lock stays on this phone and isn't in your backup.", Modifier.padding(horizontal = Side), colors.dim, style = Type.small) }
        }
    }
}

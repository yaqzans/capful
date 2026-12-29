package app.hishab

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performTextReplacement
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Nobody gets in without it, nothing shows outside, and the owner is never shut out by accident. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h852dp-xhdpi")
class LockTest : Screens() {
    @After fun reset() { Lock.open = false }
    private fun fill(text: String, field: Int = 0) { compose.onAllNodes(hasSetTextAction())[field].performTextReplacement(text); settle() }

    @Test fun passwords() {
        val kept = Lock.ground("caps 1234")
        assertTrue(Lock.fits("caps 1234", kept)); for (no in listOf("caps 1235", "Caps 1234", "", "caps1234")) assertFalse(no, Lock.fits(no, kept))
        assertFalse("the password itself is nowhere in it", "1234" in kept || "caps" in kept); assertTrue("never twice the same", kept != Lock.ground("caps 1234")); assertFalse(Lock.fits("x", "nonsense"))
    }

    private fun isShut() = compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Capful is locked")).fetchSemanticsNodes().isNotEmpty()
    private fun opens() { val end = System.currentTimeMillis() + 8_000; while (!there("You have") && System.currentTimeMillis() < end) settle(); need("You have"); assertTrue(Lock.open) }
    private fun keys(pin: String) { if (!there("5")) tap("PIN"); pin.forEach { tap(it.toString()) }; settle() }

    @Test fun aPinOfItsOwn() {
        usualLife(); show(); say("set a password"); need("Lock Capful"); picture("lock-page"); tap("A PIN or password of its own"); picture("lock-new")
        fill("12a34"); fill("1235", 1); need("They aren't the same yet"); fill("1234", 1); tap("Use this PIN"); settle()
        assertEquals(Lock.OWN, state().settings.lock); assertEquals(4, state().settings.lockDigits); picture("lock-on")
        val copy = kotlinx.coroutines.runBlocking { store.export()!! }; assertFalse("not in a backup", Settings.LOCK_KEY in copy || Settings.LOCK_DIGITS in copy)
    }

    @Test fun lettersToo() {
        usualLife(); show(); say("lock the app"); tap("A PIN or password of its own"); tap("Use letters too"); fill("caps"); fill("caps", 1); tap("Use this password"); settle()
        assertEquals(Lock.OWN, state().settings.lock); assertNull(state().settings.lockDigits)
    }

    private fun locked(theme: Theme = Theme.SADDLE, key: String = "2580") {
        usualLife(mapOf(Settings.LOCK to Lock.OWN, Settings.LOCK_KEY to Lock.ground(key)) + if (key.all(Char::isDigit)) mapOf(Settings.LOCK_DIGITS to "${key.length}") else emptyMap()); model.refresh()
        compose.setContent { HishabTheme(theme) { val s by model.screen.collectAsState(); (s as? Screen.Ready)?.let { r -> Locked(r.state.settings, {}) { AppScreen(r.state, null, model, null) } } } }
        val end = System.currentTimeMillis() + 20_000; while (model.screen.value == Screen.Loading && System.currentTimeMillis() < end) settle(); settle(); assertTrue(isShut())
    }

    @Test fun nobodyGetsIn() {
        locked(); keys("25"); picture("locked"); assertFalse(there("You have")); assertFalse(there("caps this month")); press("Erase"); press("Erase")
        repeat(4) { keys("1111"); need("That's not it") }; keys("1111"); need("Too many tries"); picture("locked-wait"); keys("2580"); assertTrue("also not with the right one before the wait is over", isShut()); assertFalse(there("You have"))
    }

    @Test fun theOwnerDoes() { locked(Theme.HEARTH_NIGHT); picture("locked-night"); keys("2580"); opens() }

    @Test fun withLetters() { locked(key = "caps 12"); if (!there("Password")) tap("Abc"); picture("locked-letters"); fill("caps 13"); tap("Unlock"); need("That's not it"); fill("caps 12"); tap("Unlock"); opens() }

    @Suppress("DEPRECATION")
    private fun fingers(): org.robolectric.shadows.ShadowFingerprintManager {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
        org.robolectric.Shadows.shadowOf(app.packageManager).setSystemFeature(android.content.pm.PackageManager.FEATURE_FINGERPRINT, true)
        org.robolectric.Shadows.shadowOf(app.getSystemService(android.app.KeyguardManager::class.java)).setIsDeviceSecure(true)
        return org.robolectric.shadow.api.Shadow.extract<org.robolectric.shadows.ShadowFingerprintManager>(app.getSystemService("fingerprint")).apply { setIsHardwareDetected(true); setDefaultFingerprints(1) }
    }

    /** Listens by itself, says so when it is somebody else's, and opens for the right one. The numbers stay one touch away. */
    @Test fun theFinger() {
        val reader = fingers(); locked(); assertFalse("no numbers before they are asked for", there("5")); picture("lock-finger")
        reader.authenticationFails(); settle(); need("Not recognised"); picture("lock-finger-wrong"); assertFalse(there("You have"))
        tap("PIN"); need("5"); need("Forgot"); picture("lock-finger-pin"); tap("PIN"); assertFalse(there("5"))
        reader.authenticationSucceeds(); opens()
    }

    private fun finger(theme: Theme, name: String = theme.name.lowercase(), sizing: Sizing = Sizing.NORMAL) {
        fingers(); compose.setContent { HishabTheme(theme, sizing = sizing) { LockScreen(Settings(mapOf(Settings.LOCK to Lock.OWN, Settings.LOCK_KEY to "a:b", Settings.LOCK_DIGITS to "4")), {}, {}) } }; settle(); need("Unlock"); picture("lock-in-$name"); tap("PIN"); keys("25"); need("Forgot"); need("9"); picture("lock-pin-$name")
    }
    @Test fun fingerHearth() = finger(Theme.HEARTH)
    @Test fun fingerDusk() = finger(Theme.DUSK)
    @Test fun fingerBone() = finger(Theme.BONE)
    @Test fun fingerSaddleNight() = finger(Theme.SADDLE_NIGHT)
    @Test fun fingerHearthNight() = finger(Theme.HEARTH_NIGHT)
    @Test fun fingerOxblood() = finger(Theme.OXBLOOD)
    @Test fun fingerNightMarket() = finger(Theme.NIGHT_MARKET)
    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 1.3f) fun fingerSmall() = finger(Theme.SADDLE, "small", Sizing.LARGE)

    /** With the lock on nothing outside the app says how much. */
    @Test fun nothingShowsOutside() {
        usualLife(mapOf(Settings.LOCK to Lock.PHONE)); assertTrue(state().settings.quiet); assertFalse(state().settings.hidden)
        // Half a setting, without the password, locks nobody out.
        assertNull(Settings(mapOf(Settings.LOCK to Lock.OWN)).lock)
    }

    /** Banks, wallets and businesses that text. Not friends, chats or shops. */
    @Test fun onlyPayments() {
        for ((pack, label, title) in listOf(Triple("com.bKash.customerapp", "bKash", "Payment"), Triple("com.citi.mobile", "Citi Mobile", "Alert"), Triple("com.paypal.android", "PayPal", "You paid"), Triple("com.konasl.nagad", "Nagad", ""), Triple("com.my.online", "Online Banking", ""))) assertTrue(label, PaymentNotes.worthReading(pack, label, title, false))
        for ((pack, label) in listOf("com.facebook.orca" to "Messenger", "com.whatsapp" to "WhatsApp", "com.google.android.gm" to "Gmail", "com.amazon.shop" to "Amazon", "com.shop.app" to "Purchases", "org.telegram.messenger" to "Telegram")) assertFalse(label, PaymentNotes.worthReading(pack, label, "Sam", false))
        assertTrue(PaymentNotes.worthReading("sms", "Messages", "bKash", true)); assertFalse(PaymentNotes.worthReading("sms", "Messages", "+8801712345678", true))
    }

    @Test fun aPaymentThatWasShown() = kotlinx.coroutines.runBlocking {
        life(opening, currency = "USD"); val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>(); val text = "Payment USD 12.50 to STARBUCKS successful. Balance USD 100.00"
        PaymentNotes.take(app, store, "bKash Payment", text); assertEquals("not turned on", opening.size, state().entries.size)
        store.set(Settings.NOTES, "yes"); PaymentNotes.take(app, store, "bKash Payment", text); PaymentNotes.take(app, store, "bKash Payment", text); PaymentNotes.take(app, store, "bKash", "Get 20% cashback on Friday!")
        latest().single().let { assertEquals(1_250L to 4L, it.amount to it.account) }; assertEquals("once, and no advertising", opening.size + 1, state().entries.size)
    }
}

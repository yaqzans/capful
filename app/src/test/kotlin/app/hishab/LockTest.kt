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

    @Test fun aPasswordOfItsOwn() {
        usualLife(); show(); say("set a password"); need("Lock Capful"); picture("lock-page"); tap("A password of its own"); picture("lock-new")
        fill("caps"); fill("cap5", 1); need("They aren't the same yet"); fill("caps", 1); tap("Use this password"); settle()
        assertEquals(Lock.OWN, state().settings.lock); picture("lock-on"); assertFalse("not in a backup", "caps" in kotlinx.coroutines.runBlocking { store.export()!! } && Settings.LOCK_KEY in kotlinx.coroutines.runBlocking { store.export()!! })
    }

    private fun locked(theme: Theme = Theme.SADDLE) {
        usualLife(mapOf(Settings.LOCK to Lock.OWN, Settings.LOCK_KEY to Lock.ground("caps"))); model.refresh()
        compose.setContent { HishabTheme(theme) { val s by model.screen.collectAsState(); (s as? Screen.Ready)?.let { r -> Locked(r.state.settings, {}) { AppScreen(r.state, null, model, null) } } } }
        val end = System.currentTimeMillis() + 20_000; while (model.screen.value == Screen.Loading && System.currentTimeMillis() < end) settle(); settle()
    }

    @Test fun nobodyGetsIn() {
        locked(); need("Capful is locked"); picture("locked"); assertFalse(there("You have")); assertFalse(there("caps this month"))
        repeat(5) { fill("wrong$it"); tap("Open") }; need("Too many tries"); picture("locked-wait"); fill("caps"); tap("Open"); assertFalse("also not with the right one before the wait is over", there("You have"))
    }

    @Test fun theOwnerDoes() { locked(Theme.HEARTH_NIGHT); picture("locked-night"); fill("caps"); tap("Open"); need("You have"); assertTrue(Lock.open) }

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

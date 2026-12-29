package app.hishab

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings as Phone
import android.provider.Telephony
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import app.hishab.core.MessageReader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Payments that a bank or wallet app shows as a notification, or that come as a text message. Only when the owner turned it on, and
 * Android asks once more. Everything that isn't a bank, a wallet or a business that texts is let go without reading what it says.
 */
class PaymentNotes : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val n = sbn.notification ?: return
        if (sbn.packageName == packageName || sbn.isOngoing || n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val title = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val label = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(sbn.packageName, 0)).toString() }.getOrDefault("")
        val sms = sbn.packageName == Telephony.Sms.getDefaultSmsPackage(this)
        if (!worthReading(sbn.packageName, label, title, sms)) return
        val text = (n.extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: n.extras.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
        val app = applicationContext
        CoroutineScope(Dispatchers.IO).launch { runCatching { take(app, Store.get(app), if (sms) title else "$label $title", text, if (sms) "sms:${title.trim().lowercase()}" else "app:${sbn.packageName}") } }
    }

    companion object {
        /** Banks and wallets by what they are called. Chats, mail and shops are none of our business, also when they talk about money. */
        private val MONEY = Regex("bank|wallet|credit ?union|\\b(?:finance|bkash|nagad|rocket|upay|paypal|venmo|cash ?app|revolut|wise|monzo|starling|n26|chime|zelle|paytm|phonepe|google ?pay|gpay|apple ?pay|samsung ?pay|m-?pesa|gcash|maya|gopay|ovo|dana|grabpay|momo|alipay|easypaisa|jazzcash|esewa|khalti|opay|palmpay|kuda|mercado ?pago|nubank|picpay|nequi|yape|swish|vipps|twint|klarna|amex|american express|visa|mastercard|capital ?one|citi|hsbc|barclays|chase)\\b", RegexOption.IGNORE_CASE)
        private val TALK = Regex("\\b(?:messenger|whatsapp|telegram|signal|viber|imo|discord|instagram|facebook|snapchat|wechat|line|gmail|outlook|mail|slack|teams|twitter|x|reddit|tiktok|youtube)\\b", RegexOption.IGNORE_CASE)

        fun worthReading(packageName: String, label: String, title: String, sms: Boolean): Boolean =
            if (sms) title.isNotBlank() && MessageReceiver.fromBusiness(title) else !TALK.containsMatchIn(label) && (MONEY.containsMatchIn(label) || MONEY.containsMatchIn(packageName.substringAfter('.')))

        suspend fun take(context: Context, store: Store, from: String, text: String, source: String = "app:$from") {
            val state = store.state.first() ?: return
            if (!state.settings.notes || !MessageReader.looksLikeOne(text)) return
            // Text messages are read as they come in when that is on, so what the message app shows of them is nothing new.
            if (source.startsWith("sms:") && state.settings.messages && context.checkSelfPermission(android.Manifest.permission.RECEIVE_SMS) == android.content.pm.PackageManager.PERMISSION_GRANTED) return
            MessageReceiver.write(context, store, from, text, source)
        }

        fun allowed(context: Context): Boolean = Phone.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty().split(":").any { ComponentName.unflattenFromString(it)?.packageName == context.packageName }

        /** Android's own page for it. Nobody can give this permission from inside an app. */
        fun askAndroid(context: Context) {
            val me = ComponentName(context, PaymentNotes::class.java).flattenToString()
            val straight = if (Build.VERSION.SDK_INT >= 30) Intent(Phone.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(Phone.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, me) else Intent(Phone.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            runCatching { context.startActivity(straight) }.onFailure { runCatching { context.startActivity(Intent(Phone.ACTION_NOTIFICATION_LISTENER_SETTINGS)) } }
        }
    }
}

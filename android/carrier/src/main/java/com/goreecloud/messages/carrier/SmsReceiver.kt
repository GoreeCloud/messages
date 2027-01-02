package com.goreecloud.messages.carrier

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.provider.Telephony
import android.telephony.SubscriptionManager
import android.util.Log

internal data class IncomingSms(
    val sender: String,
    val body: String,
    val sentMs: Long,
    val receivedMs: Long,
    val subscription: Int,
) {
    /** Keeps text and number out of logs. */
    override fun toString() = "IncomingSms([hidden])"
}

/**
 * Stores every SMS that Android delivers while this is the default SMS app.
 *
 * Android may deliver a message a second time after a crash. It is then stored twice, on purpose: two equal messages
 * can also be two real ones, and a lost message is worse than a double one.
 */
internal class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_DELIVER_ACTION) return
        val message = read(intent) ?: return
        CarrierMessages.get(context).handle(this) {
            for (pause in PAUSES_MS) {
                if (pause > 0) SystemClock.sleep(pause)
                if (provider.addIncoming(message) > 0) return@handle
            }
            Log.e("Messages", "Android's message store did not accept an incoming SMS")
        }
    }

    private fun read(intent: Intent): IncomingSms? {
        val parts = try {
            Telephony.Sms.Intents.getMessagesFromIntent(intent).orEmpty().filterNotNull()
        } catch (_: RuntimeException) {
            emptyList()
        }
        val first = parts.firstOrNull() ?: return null
        return IncomingSms(
            sender = first.displayOriginatingAddress?.takeIf { it.isNotBlank() } ?: UNKNOWN_SENDER,
            body = parts.joinToString("") { it.displayMessageBody.orEmpty() },
            sentMs = first.timestampMillis,
            receivedMs = System.currentTimeMillis(),
            subscription = intent.getIntExtra(
                SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX, SubscriptionManager.INVALID_SUBSCRIPTION_ID,
            ),
        )
    }

    private companion object {
        const val UNKNOWN_SENDER = "Unknown sender"

        /** Together well below the ten seconds that Android gives a receiver. */
        val PAUSES_MS = longArrayOf(0, 300, 1_500)
    }
}

package com.goreecloud.messages.carrier

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.telephony.SmsManager
import java.util.UUID

/** One part of one attempt, written into the address of the answer so that answers can never be mixed up. */
internal data class PartAddress(val dispatch: UUID, val attempt: Int, val number: Int) {
    fun toUri(): Uri = Uri.Builder().scheme(SCHEME).authority("part")
        .appendPath(dispatch.toString()).appendPath(attempt.toString()).appendPath(number.toString()).build()

    companion object {
        private const val SCHEME = "messages-dispatch"

        fun parse(uri: Uri?): PartAddress? {
            if (uri?.scheme != SCHEME || uri.pathSegments.size != 3) return null
            val (id, attempt, number) = uri.pathSegments
            val dispatch = try { UUID.fromString(id) } catch (_: IllegalArgumentException) { return null }
            return PartAddress(dispatch, attempt.toIntOrNull() ?: return null, number.toIntOrNull() ?: return null)
        }
    }
}

internal interface SmsRadio {
    fun divide(subscription: Int, body: String): List<String>

    /** Hands the parts to Android. Returning says nothing about sending. The answers come to [SmsResultReceiver]. */
    fun send(draft: Draft, attempt: Int, parts: List<String>)
}

internal class AndroidSmsRadio(private val context: Context) : SmsRadio {
    override fun divide(subscription: Int, body: String): List<String> = manager(subscription).divideMessage(body).orEmpty()

    override fun send(draft: Draft, attempt: Int, parts: List<String>) {
        val sent = ArrayList<PendingIntent>(parts.size)
        val arrived = ArrayList<PendingIntent>(parts.size)
        for (number in parts.indices) {
            val address = PartAddress(draft.id, attempt, number)
            sent += answer(SmsResultReceiver.SENT, address, PendingIntent.FLAG_IMMUTABLE)
            // Android adds the network's report to this one, so it must stay changeable. It names our own private
            // receiver, which nobody can redirect.
            arrived += answer(
                SmsResultReceiver.ARRIVED, address,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0,
            )
        }
        manager(draft.subscription)
            .sendMultipartTextMessage(draft.recipient.number, null, ArrayList(parts), sent, arrived)
    }

    private fun answer(action: String, address: PartAddress, flag: Int): PendingIntent = PendingIntent.getBroadcast(
        context, 0, Intent(action, address.toUri(), context, SmsResultReceiver::class.java), flag,
    )

    private fun manager(subscription: Int): SmsManager =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(SmsManager::class.java).createForSubscriptionId(subscription)
        } else {
            @Suppress("DEPRECATION")
            SmsManager.getSmsManagerForSubscriptionId(subscription)
        }
}

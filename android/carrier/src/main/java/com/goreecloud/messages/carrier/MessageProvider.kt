package com.goreecloud.messages.carrier

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.provider.Telephony
import android.provider.Telephony.Sms

/** Android's shared message store. Only the default SMS app may write to it, and other apps can read it. */
internal class MessageProvider(private val context: Context) {
    private val resolver get() = context.contentResolver

    fun thread(recipient: Recipient): Long = Telephony.Threads.getOrCreateThreadId(context, recipient.number)

    /** Stores a message that is about to be sent. Returns its row, or 0 when Android did not accept it. */
    fun addOutgoing(draft: Draft): Long = insert(
        ContentValues().apply {
            put(Sms.THREAD_ID, draft.thread)
            put(Sms.ADDRESS, draft.recipient.number)
            put(Sms.BODY, draft.body)
            put(Sms.DATE, System.currentTimeMillis())
            put(Sms.SUBSCRIPTION_ID, draft.subscription)
            put(Sms.READ, 1)
            put(Sms.SEEN, 1)
            put(Sms.TYPE, Sms.MESSAGE_TYPE_OUTBOX)
            put(Sms.STATUS, Sms.STATUS_NONE)
        },
    )

    fun addIncoming(message: IncomingSms): Long = insert(
        ContentValues().apply {
            put(Sms.ADDRESS, message.sender)
            put(Sms.BODY, message.body)
            put(Sms.DATE, message.receivedMs)
            put(Sms.DATE_SENT, message.sentMs)
            put(Sms.SUBSCRIPTION_ID, message.subscription)
            put(Sms.READ, 0)
            put(Sms.SEEN, 0)
            put(Sms.TYPE, Sms.MESSAGE_TYPE_INBOX)
        },
    )

    /** Shows the state in Android's store. "Unknown" stays in the outbox, because neither "sent" nor "failed" is true. */
    fun show(row: Long, state: DispatchState, arrival: Arrival? = null): Boolean {
        if (row <= 0) return false
        val values = ContentValues().apply {
            put(
                Sms.TYPE,
                when (state) {
                    DispatchState.Sent, DispatchState.Delivered -> Sms.MESSAGE_TYPE_SENT
                    DispatchState.Failed -> Sms.MESSAGE_TYPE_FAILED
                    else -> Sms.MESSAGE_TYPE_OUTBOX
                },
            )
            when (arrival) {
                Arrival.Arrived -> put(Sms.STATUS, Sms.STATUS_COMPLETE)
                Arrival.Lost -> put(Sms.STATUS, Sms.STATUS_FAILED)
                else -> Unit
            }
        }
        return guarded(0) { resolver.update(ContentUris.withAppendedId(Sms.CONTENT_URI, row), values, null, null) } == 1
    }

    private fun insert(values: ContentValues): Long = guarded(0L) {
        resolver.insert(Sms.CONTENT_URI, values)?.let(ContentUris::parseId)?.takeIf { it > 0 } ?: 0L
    }

    /** The role can be lost between two lines of code. Then Android refuses, or silently does nothing. */
    private inline fun <T> guarded(otherwise: T, block: () -> T): T = try {
        block()
    } catch (_: RuntimeException) {
        otherwise
    }
}

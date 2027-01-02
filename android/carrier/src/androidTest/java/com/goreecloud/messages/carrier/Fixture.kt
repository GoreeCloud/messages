package com.goreecloud.messages.carrier

import android.content.ContentUris
import android.content.Context
import android.os.SystemClock
import android.provider.Telephony.Sms
import android.telephony.SubscriptionManager
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID

internal val app: Context get() = InstrumentationRegistry.getInstrumentation().targetContext

/** From the range that is reserved for invented numbers. */
internal val INVENTED = Recipient.parse("+1 555 555 0100")!!

internal data class Row(val type: Int, val body: String, val address: String, val subscription: Int, val read: Int)

internal fun row(id: Long): Row? = rows("_id=?", id.toString()).singleOrNull()

internal fun rows(where: String, vararg values: String): List<Row> = app.contentResolver.query(
    Sms.CONTENT_URI, arrayOf(Sms.TYPE, Sms.BODY, Sms.ADDRESS, Sms.SUBSCRIPTION_ID, Sms.READ), where, values, null,
)!!.use { c -> List(c.count) { c.moveToPosition(it); Row(c.getInt(0), c.getString(1), c.getString(2), c.getInt(3), c.getInt(4)) } }

internal fun activeSim(): Int = AndroidCarrierState(app).read().active.first()

internal fun waitFor(what: String, seconds: Int = 60, done: () -> Boolean) {
    val end = SystemClock.elapsedRealtime() + seconds * 1_000L
    while (!done()) {
        check(SystemClock.elapsedRealtime() < end) { "Waited $seconds seconds for: $what" }
        SystemClock.sleep(200)
    }
}

/** Counts what would reach the radio, without reaching it. */
internal class FakeRadio(private val onSend: () -> Unit = {}) : SmsRadio {
    @Volatile var sends = 0
    override fun divide(subscription: Int, body: String) = body.chunked(150)
    override fun send(draft: Draft, attempt: Int, parts: List<String>) {
        synchronized(this) { sends++ }
        onSend()
    }
}

internal fun sender(
    store: DispatchStore, radio: SmsRadio, carrier: CarrierState = AndroidCarrierState(app),
) = SmsSender(store, MessageProvider(app), carrier, radio, NativeAdmission)

internal fun draft(sender: SmsSender, text: String, encrypted: Boolean = false, sim: Int = activeSim()): Draft =
    (sender.prepare(INVENTED, text, sim, encrypted) as Prepared.Ready).draft

internal fun consent(draft: Draft, retry: Boolean = true) = Consent(
    draft.id, draft.thread, draft.subscription, Transport.Sms, previous = null, retry = retry, downgrade = false,
)

internal fun record(id: UUID = UUID.randomUUID(), sim: Int = SubscriptionManager.INVALID_SUBSCRIPTION_ID) =
    DispatchRecord(id, 1, sim, Transport.Sms, null, false, "print", DispatchState.Ready, 0, 0)

/** Android's own helper can be used with `use` only since version 10. */
internal inline fun <T> DispatchStore.using(block: (DispatchStore) -> T): T = try {
    block(this)
} finally {
    close()
}

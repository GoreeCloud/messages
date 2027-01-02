package com.goreecloud.messages.carrier

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.SmsMessage

/** Hears from Android what became of each part. Not reachable for other apps. */
internal class SmsResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val part = PartAddress.parse(intent.data) ?: return
        when (intent.action) {
            SENT -> {
                val outcome = PartOutcome.fromResult(resultCode)
                CarrierMessages.get(context).handle(this) {
                    store.recordSent(part.dispatch, part.attempt, part.number, outcome)
                        ?.let { provider.show(it.providerRow, it.state) }
                }
            }

            ARRIVED -> {
                val arrival = arrival(intent)
                CarrierMessages.get(context).handle(this) {
                    store.recordArrival(part.dispatch, part.attempt, part.number, arrival)
                        ?.let { (record, result) -> provider.show(record.providerRow, record.state, result) }
                }
            }
        }
    }

    /** A report that cannot be read proves nothing. */
    private fun arrival(intent: Intent): Arrival = try {
        val report = intent.getByteArrayExtra("pdu")
            ?.let { SmsMessage.createFromPdu(it, intent.getStringExtra("format")) }
        if (report == null) Arrival.Waiting else Arrival.fromStatus(report.status)
    } catch (_: RuntimeException) {
        Arrival.Waiting
    }

    internal companion object {
        const val SENT = "com.goreecloud.messages.carrier.SENT"
        const val ARRIVED = "com.goreecloud.messages.carrier.ARRIVED"
    }
}

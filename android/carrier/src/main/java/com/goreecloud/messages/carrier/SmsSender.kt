package com.goreecloud.messages.carrier

import android.os.Looper
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.UUID

/** One message as the person wrote it. */
data class Draft(
    val id: UUID,
    val thread: Long,
    val recipient: Recipient,
    val body: String,
    val subscription: Int,
    /** SMS cannot be encrypted, so a message that demands it is refused instead of being sent readable. */
    val requireEncryption: Boolean,
) {
    /** Keeps text and number out of logs. */
    override fun toString() = "Draft($id)"
}

sealed interface Prepared {
    data class Ready(val draft: Draft) : Prepared
    data class Refused(val reason: Denial) : Prepared
}

sealed interface SendResult {
    /** Android has the message. Whether it was sent comes later, as a new [DispatchState]. */
    data class HandedOver(val parts: Int) : SendResult
    data class Refused(val reason: Denial) : SendResult

    /** Something broke while handing it over. It may or may not go out, and is never sent again by itself. */
    data object Uncertain : SendResult
}

/** Sends SMS. Every step can wait for the disk or the system, so nothing here may run on the main thread. */
class SmsSender internal constructor(
    private val store: DispatchStore,
    private val provider: MessageProvider,
    private val carrier: CarrierState,
    private val radio: SmsRadio,
    private val admission: Admission,
) {
    /** Gives a message its lasting identity. Sending the same draft twice sends one message. */
    fun prepare(recipient: Recipient, body: String, subscription: Int, requireEncryption: Boolean = false): Prepared {
        offMainThread()
        if (body.isBlank()) return Prepared.Refused(Denial.InvalidIntent)
        // Android creates the conversation, and lets only the default SMS app do so reliably.
        if (!carrier.read().role) return Prepared.Refused(Denial.Role)
        val thread = try {
            provider.thread(recipient)
        } catch (_: RuntimeException) {
            return Prepared.Refused(Denial.Storage)
        }
        val draft = Draft(UUID.randomUUID(), thread, recipient, body, subscription, requireEncryption)
        store.create(
            DispatchRecord(
                draft.id, thread, subscription, Transport.Sms, previous = null, requireEncryption,
                fingerprint(draft), DispatchState.Ready, attempt = 0, providerRow = 0,
            ),
        )
        return Prepared.Ready(draft)
    }

    fun state(id: UUID): DispatchState? {
        offMainThread()
        return store.find(id)?.state
    }

    fun send(draft: Draft, consent: Consent? = null): SendResult {
        offMainThread()
        val seen = store.find(draft.id) ?: return SendResult.Refused(Denial.InvalidIntent)
        if (seen.payload != fingerprint(draft)) return SendResult.Refused(Denial.PayloadChanged)
        refusal(seen, consent)?.let { return SendResult.Refused(it) }

        val parts = try {
            radio.divide(seen.subscription, draft.body)
        } catch (_: RuntimeException) {
            return SendResult.Refused(Denial.Subscription)
        }
        if (parts.isEmpty() || parts.size > MOST_PARTS) return SendResult.Refused(Denial.InvalidIntent)

        // From here on the message counts as possibly sent, until something proves otherwise.
        if (!store.reserve(seen, parts.size)) return SendResult.Refused(Denial.AlreadySubmitted)
        val attempt = seen.attempt + 1

        val row = if (seen.providerRow > 0 && provider.show(seen.providerRow, DispatchState.Reserved)) {
            seen.providerRow
        } else {
            provider.addOutgoing(draft).also { if (it > 0) store.keepProviderRow(draft.id, it) }
        }
        // Role, permission and SIM can be taken away at any time, so they are read once more right before the radio.
        val late = if (row <= 0) Denial.Storage else refusal(seen, consent)
        if (late != null) return givenBack(draft.id, attempt, row, late)

        try {
            radio.send(draft, attempt, parts)
        } catch (_: SecurityException) {
            return givenBack(draft.id, attempt, row, Denial.Permission)
        } catch (_: IllegalArgumentException) {
            return givenBack(draft.id, attempt, row, Denial.InvalidIntent)
        } catch (_: RuntimeException) {
            store.settle(draft.id, attempt, DispatchState.Unknown)
            return SendResult.Uncertain
        }
        store.settle(draft.id, attempt, DispatchState.Submitted)
        return SendResult.HandedOver(parts.size)
    }

    /** Nothing reached the radio, so this attempt is a clear failure. */
    private fun givenBack(id: UUID, attempt: Int, row: Long, reason: Denial): SendResult {
        store.settle(id, attempt, DispatchState.Failed)
        provider.show(row, DispatchState.Failed)
        return SendResult.Refused(reason)
    }

    private fun refusal(record: DispatchRecord, consent: Consent?): Denial? = admission.refuse(
        AdmissionRequest(
            record.id, record.thread, record.subscription, record.transport, record.previous,
            record.requireEncryption, record.state, carrier.read(), consent,
        ),
    )

    internal companion object {
        /** One message cannot have more parts: their count is a single byte. */
        const val MOST_PARTS = 255

        /** Ties the stored record to one exact message. The random identifier keeps equal messages apart. */
        fun fingerprint(draft: Draft): String {
            val digest = MessageDigest.getInstance("SHA-256")
            for (field in listOf(draft.id.toString(), draft.recipient.number, draft.body)) {
                val bytes = field.toByteArray()
                digest.update(ByteBuffer.allocate(Int.SIZE_BYTES).putInt(bytes.size).array())
                digest.update(bytes)
            }
            digest.update(
                ByteBuffer.allocate(Long.SIZE_BYTES + Int.SIZE_BYTES + 1)
                    .putLong(draft.thread).putInt(draft.subscription).put(if (draft.requireEncryption) 1 else 0).array(),
            )
            return digest.digest().joinToString("") { "%02x".format(it) }
        }

        fun offMainThread() =
            check(Looper.myLooper() != Looper.getMainLooper()) { "Messages are never handled on the main thread" }
    }
}

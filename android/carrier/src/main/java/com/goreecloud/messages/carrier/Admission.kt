package com.goreecloud.messages.carrier

import java.util.UUID

/** Why a message was not sent. The numbers are shared with android/native/src/lib.rs. */
enum class Denial(internal val code: Int) {
    InvalidIntent(1),
    Role(2),
    Permission(3),
    Subscription(4),
    RcsUnavailable(5),
    Encryption(6),
    Downgrade(7),
    AlreadySubmitted(8),
    UnknownDelivery(9),
    RetryConsent(10),

    /** The rules could not be asked, or gave an answer this version does not know. */
    RulesUnavailable(-1),

    /** The text or recipient is not the one this message was prepared with. */
    PayloadChanged(-2),

    /** Android's message store did not accept the message, so it was not sent. */
    Storage(-3),
    ;

    internal companion object {
        /** Null means admitted. That is exactly 0, and nothing else. */
        fun fromCode(code: Int): Denial? =
            if (code == 0) null else entries.firstOrNull { it.code == code && code > 0 } ?: RulesUnavailable
    }
}

/** What carries a message. The numbers are shared with the Rust side. */
enum class Transport(internal val code: Int) { Sms(0), Mms(1), Rcs(2) }

/**
 * A person's yes to one exact message. It names everything it applies to, so it can never be used for another
 * message, chat or SIM.
 */
data class Consent(
    val dispatch: UUID,
    val thread: Long,
    val subscription: Int,
    val transport: Transport,
    val previous: Transport?,
    val retry: Boolean,
    val downgrade: Boolean,
)

internal data class AdmissionRequest(
    val dispatch: UUID,
    val thread: Long,
    val subscription: Int,
    val transport: Transport,
    val previous: Transport?,
    val requireEncryption: Boolean,
    val state: DispatchState,
    val carrier: CarrierSnapshot,
    val consent: Consent?,
)

internal fun interface Admission {
    /** Null means admitted. */
    fun refuse(request: AdmissionRequest): Denial?
}

/** Asks the Rust rules. Without them nothing is ever sent. */
internal object NativeAdmission : Admission {
    private val loaded = try {
        System.loadLibrary("messages_android")
        true
    } catch (_: UnsatisfiedLinkError) {
        false
    }

    override fun refuse(request: AdmissionRequest): Denial? {
        val active = request.carrier.active
        if (!loaded || active.size > SIM_PLACES) return Denial.RulesUnavailable
        fun sim(place: Int) = active.getOrElse(place) { NO_SIM }
        val consent = request.consent
        val code = try {
            admit(
                request.dispatch.mostSignificantBits, request.dispatch.leastSignificantBits,
                request.thread, request.subscription, request.transport.code, request.previous.code(),
                request.requireEncryption, request.state.submission, request.carrier.role, request.carrier.permission,
                sim(0), sim(1), sim(2), sim(3), System.currentTimeMillis(),
                consent != null,
                consent?.dispatch?.mostSignificantBits ?: 0, consent?.dispatch?.leastSignificantBits ?: 0,
                consent?.thread ?: 0, consent?.subscription ?: NO_SIM,
                (consent?.transport ?: Transport.Sms).code, consent?.previous.code(),
                consent?.retry ?: false, consent?.downgrade ?: false,
            )
        } catch (_: UnsatisfiedLinkError) {
            return Denial.RulesUnavailable
        }
        return Denial.fromCode(code)
    }

    private fun Transport?.code() = this?.code ?: -1

    private external fun admit(
        dispatchHigh: Long, dispatchLow: Long,
        thread: Long, subscription: Int, transport: Int, previous: Int,
        requireEncryption: Boolean, submission: Int, role: Boolean, permission: Boolean,
        active0: Int, active1: Int, active2: Int, active3: Int, nowMs: Long,
        hasConsent: Boolean,
        consentDispatchHigh: Long, consentDispatchLow: Long,
        consentThread: Long, consentSubscription: Int,
        consentTransport: Int, consentPrevious: Int,
        consentRetry: Boolean, consentDowngrade: Boolean,
    ): Int

    private const val SIM_PLACES = 4
    private const val NO_SIM = -1
}

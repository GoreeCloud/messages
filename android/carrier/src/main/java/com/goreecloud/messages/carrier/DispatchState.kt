package com.goreecloud.messages.carrier

import android.app.Activity

/**
 * Where one message stands. [code] is stored, so a number never changes its meaning. [submission] is what the Rust
 * rules are told.
 */
enum class DispatchState(internal val code: Int, internal val submission: Int) {
    Ready(0, 0),

    /** Claimed for sending. If the app dies here, nobody knows whether Android got it, so the rules hear "unknown". */
    Reserved(1, 2),

    /** Android has it. */
    Submitted(2, 1),

    /** The network took every part. */
    Sent(3, 1),

    /** The network reported that every part arrived. */
    Delivered(4, 3),

    /** Android refused every part before anything was transmitted. Only this may be tried again. */
    Failed(5, 4),

    /** Some or all of it may have gone out. Never sent again by itself. */
    Unknown(6, 2),
    ;

    internal companion object {
        /** A number this version does not know counts as uncertain. */
        fun fromCode(code: Int) = entries.firstOrNull { it.code == code } ?: Unknown
    }
}

/** What Android said about one part of a message. */
internal enum class PartOutcome(val code: Int) {
    Waiting(0),
    Sent(1),
    Refused(2),
    Uncertain(3),
    ;

    companion object {
        fun fromCode(code: Int) = entries.firstOrNull { it.code == code } ?: Uncertain

        /**
         * Only reasons for which Android never used the radio count as refused. A general radio error or a rejection
         * by the network can follow a transmission, so those stay uncertain.
         */
        fun fromResult(resultCode: Int) = when (resultCode) {
            Activity.RESULT_OK -> Sent
            in NEVER_TRANSMITTED -> Refused
            else -> Uncertain
        }

        /** Null while a part is still waiting. */
        fun combine(parts: List<PartOutcome>): DispatchState? = when {
            parts.isEmpty() -> DispatchState.Unknown
            Waiting in parts -> null
            parts.all { it == Sent } -> DispatchState.Sent
            parts.all { it == Refused } -> DispatchState.Failed
            else -> DispatchState.Unknown
        }

        /** Written as numbers, because Android names some of them only since version 11. */
        private val NEVER_TRANSMITTED = setOf(
            2, // RESULT_ERROR_RADIO_OFF
            3, // RESULT_ERROR_NULL_PDU
            4, // RESULT_ERROR_NO_SERVICE
            5, // RESULT_ERROR_LIMIT_EXCEEDED
            6, // RESULT_ERROR_FDN_CHECK_FAILURE
            7, // RESULT_ERROR_SHORT_CODE_NOT_ALLOWED
            8, // RESULT_ERROR_SHORT_CODE_NEVER_ALLOWED
            9, // RESULT_RADIO_NOT_AVAILABLE
            11, // RESULT_INVALID_ARGUMENTS
        )
    }
}

/** What the network said about the arrival of one part. */
internal enum class Arrival(val code: Int) {
    Waiting(0),
    Arrived(1),
    Lost(2),
    ;

    companion object {
        fun fromCode(code: Int) = entries.firstOrNull { it.code == code } ?: Waiting

        /** Status values of 3GPP TS 23.040, 9.2.3.15. Above 0x3F the service center has given up. */
        fun fromStatus(status: Int) = when (status) {
            in 0x00..0x1F -> Arrived
            in 0x20..0x3F -> Waiting
            in 0x40..0x7F -> Lost
            else -> Waiting
        }
    }
}

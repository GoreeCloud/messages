package com.goreecloud.messages.carrier

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.UUID

class CarrierRulesTest {
    @Test fun onlyZeroAdmits() {
        assertNull(Denial.fromCode(0))
        for (code in 1..10) assertEquals(code, Denial.fromCode(code)?.code)
        for (code in listOf(-3, -2, -1, 11, 100, Int.MIN_VALUE, Int.MAX_VALUE)) {
            assertEquals(Denial.RulesUnavailable, Denial.fromCode(code))
        }
    }

    @Test fun onlyReasonsBeforeTheRadioCountAsRefused() {
        assertEquals(PartOutcome.Sent, PartOutcome.fromResult(-1))
        for (code in listOf(2, 3, 4, 5, 6, 7, 8, 9, 11)) assertEquals(PartOutcome.Refused, PartOutcome.fromResult(code))
        // 1 is a general radio error and 10 a rejection by the network: the message may have gone out.
        for (code in listOf(0, 1, 10, 12, 16, 31, 100, 111, 999)) {
            assertEquals(PartOutcome.Uncertain, PartOutcome.fromResult(code))
        }
    }

    @Test fun aPartlySentMessageIsNeverAFailure() {
        val (waiting, sent, refused, uncertain) = PartOutcome.entries
        assertNull(PartOutcome.combine(listOf(sent, waiting)))
        assertEquals(DispatchState.Sent, PartOutcome.combine(listOf(sent, sent)))
        assertEquals(DispatchState.Failed, PartOutcome.combine(listOf(refused, refused)))
        assertEquals(DispatchState.Unknown, PartOutcome.combine(listOf(sent, refused)))
        assertEquals(DispatchState.Unknown, PartOutcome.combine(listOf(refused, uncertain)))
        assertEquals(DispatchState.Unknown, PartOutcome.combine(emptyList()))
    }

    @Test fun readsDeliveryReports() {
        assertEquals(Arrival.Arrived, Arrival.fromStatus(0x00))
        assertEquals(Arrival.Waiting, Arrival.fromStatus(0x20))
        assertEquals(Arrival.Waiting, Arrival.fromStatus(0x30))
        assertEquals(Arrival.Lost, Arrival.fromStatus(0x40))
        assertEquals(Arrival.Lost, Arrival.fromStatus(0x60))
        assertEquals(Arrival.Waiting, Arrival.fromStatus(-1))
    }

    @Test fun aClaimCountsAsUncertainForTheRules() {
        assertEquals(DispatchState.Unknown.submission, DispatchState.Reserved.submission)
        assertEquals(DispatchState.Unknown, DispatchState.fromCode(77))
        assertEquals(DispatchState.entries.size, DispatchState.entries.map { it.code }.toSet().size)
    }

    @Test fun acceptsExactlyOneNumber() {
        assertEquals("+15555550123", Recipient.parse(" +1 (555) 555-0123 ")?.number)
        assertEquals("72345", Recipient.parse("72345")?.number)
        for (bad in listOf("", "  ", "+", "5550123,5550124", "5550123;5550124", "5550123\n5550124", "nora", "5550123x4", "1+2", "1".repeat(33))) {
            assertNull(bad, Recipient.parse(bad))
        }
    }

    @Test fun theFingerprintCoversEverything() {
        val draft = Draft(UUID(1, 2), 3, Recipient.parse("5550123")!!, "Dinner at six", 1, false)
        val print = SmsSender.fingerprint(draft)
        assertEquals(64, print.length)
        assertEquals(print, SmsSender.fingerprint(draft.copy()))
        for (other in listOf(
            draft.copy(id = UUID(1, 3)), draft.copy(thread = 4), draft.copy(recipient = Recipient.parse("5550124")!!),
            draft.copy(body = "Dinner at seven"), draft.copy(subscription = 2), draft.copy(requireEncryption = true),
        )) assertNotEquals(print, SmsSender.fingerprint(other))
    }

    @Test fun nothingPrivateIsPrinted() {
        val draft = Draft(UUID(1, 2), 3, Recipient.parse("5550123")!!, "Dinner at six", 1, false)
        val incoming = IncomingSms("5550123", "Dinner at six", 0, 0, 1)
        for (text in listOf("$draft", "${draft.recipient}", "${Prepared.Ready(draft)}", "$incoming")) {
            assertFalse(text, "5550123" in text || "Dinner" in text)
        }
    }
}

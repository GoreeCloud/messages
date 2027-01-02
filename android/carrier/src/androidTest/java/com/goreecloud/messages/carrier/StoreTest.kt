package com.goreecloud.messages.carrier

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class StoreTest {
    private val name = "store-test.db"

    @Before @After fun clean() {
        app.deleteDatabase(name)
    }

    private fun run(run: String, boot: Int, block: DispatchStore.() -> Unit) =
        DispatchStore(app, name, run, boot).using { it.block() }

    private fun DispatchStore.state(of: DispatchRecord) = find(of.id)?.state

    @Test fun aClaimFromACrashedRunBecomesUncertain() {
        val claimed = record()
        run("first", 1) {
            create(claimed)
            assertTrue(reserve(claimed, 1))
            assertEquals("its own claim stays", 0, settleLeftovers())
        }
        run("second", 1) {
            assertEquals(1, settleLeftovers())
            assertEquals(DispatchState.Unknown, state(claimed))
            assertFalse("never again by itself", reserve(find(claimed.id)!!, 1))
        }
    }

    @Test fun aHandedOverMessageIsLostOnlyWithTheBoot() {
        val handed = record()
        run("first", 1) { create(handed); reserve(handed, 1); settle(handed.id, 1, DispatchState.Submitted) }
        run("second", 1) { assertEquals(0, settleLeftovers()); assertEquals(DispatchState.Submitted, state(handed)) }
        run("third", 2) {
            assertEquals(1, settleLeftovers())
            assertEquals(DispatchState.Unknown, state(handed))
            // Android's late answer is still believed.
            assertEquals(DispatchState.Sent, recordSent(handed.id, 1, 0, PartOutcome.Sent)?.state)
        }
    }

    @Test fun onlyOneClaimWins() = run("one", 1) {
        val message = record()
        create(message)
        assertTrue(reserve(message, 2))
        assertFalse(reserve(message, 2))
        assertEquals(1, find(message.id)?.attempt)
    }

    @Test fun anAnswerThatIsFasterThanTheSenderStands() = run("one", 1) {
        val message = record()
        create(message)
        reserve(message, 1)
        assertEquals(DispatchState.Sent, recordSent(message.id, 1, 0, PartOutcome.Sent)?.state)
        assertFalse(settle(message.id, 1, DispatchState.Submitted))
        assertEquals(DispatchState.Sent, state(message))
    }

    @Test fun answersCountOncePerPartAndAttempt() = run("one", 1) {
        val message = record()
        create(message)
        reserve(message, 2)
        settle(message.id, 1, DispatchState.Submitted)
        assertNull("one part waits", recordSent(message.id, 1, 0, PartOutcome.Refused))
        assertNull("the same answer again", recordSent(message.id, 1, 0, PartOutcome.Sent))
        assertNull("no such part", recordSent(message.id, 1, 7, PartOutcome.Sent))
        assertEquals(DispatchState.Failed, recordSent(message.id, 1, 1, PartOutcome.Refused)?.state)

        assertTrue(reserve(find(message.id)!!, 1))
        assertNull("answer to the old attempt", recordSent(message.id, 1, 0, PartOutcome.Sent))
        assertEquals(DispatchState.Reserved, state(message))
        assertEquals(DispatchState.Sent, recordSent(message.id, 2, 0, PartOutcome.Sent)?.state)
    }

    @Test fun deliveredNeedsEveryPart() = run("one", 1) {
        val message = record()
        create(message)
        reserve(message, 2)
        recordSent(message.id, 1, 0, PartOutcome.Sent)
        recordSent(message.id, 1, 1, PartOutcome.Sent)
        assertNull(recordArrival(message.id, 1, 0, Arrival.Arrived))
        assertNull(recordArrival(message.id, 1, 1, Arrival.Waiting))
        assertEquals(DispatchState.Sent, state(message))
        assertEquals(Arrival.Lost, recordArrival(message.id, 1, 1, Arrival.Lost)?.second)
        assertEquals("sent stays true", DispatchState.Sent, state(message))
        assertNotNull(recordArrival(message.id, 1, 1, Arrival.Arrived))
        assertEquals(DispatchState.Delivered, state(message))
    }

    @Test fun keepsNoTextAndNoNumber() {
        run("one", 1) { create(record()) }
        val columns = DispatchStore(app, name, "one", 1).using { store ->
            store.readableDatabase.rawQuery("SELECT * FROM dispatch", null).use { it.columnNames.toSet() }
        }
        val known = setOf(
            "id", "thread", "subscription", "transport", "previous", "require_encryption", "payload", "state",
            "attempt", "run", "boot", "provider_row", "updated_ms",
        )
        assertEquals(known, columns)
    }
}

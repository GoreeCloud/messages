package com.goreecloud.messages.carrier

import android.provider.Telephony.Sms
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Collections
import java.util.UUID
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread

/** Runs as the default SMS app of an emulator. Messages go through Android's real telephony into an invented network. */
class SendTest {
    private val messages = CarrierMessages.get(app)
    private val sms = messages.sms

    @Before fun ready() = waitFor("role, permission and SIM") {
        AndroidCarrierState(app).read().let { it.role && it.permission && it.active.isNotEmpty() }
    }

    private fun sendsFor(text: String, parts: Int) {
        val draft = draft(sms, text)
        assertEquals(SendResult.HandedOver(parts), sms.send(draft))
        waitFor("the network to take the message") { sms.state(draft.id) == DispatchState.Sent }
        val stored = messages.store.find(draft.id)!!
        waitFor("Android's store to follow") { row(stored.providerRow)?.type == Sms.MESSAGE_TYPE_SENT }
        val row = row(stored.providerRow)!!
        assertEquals(text, row.body)
        assertEquals(draft.subscription, row.subscription)
        assertEquals(SendResult.Refused(Denial.AlreadySubmitted), sms.send(draft))
        assertEquals("a yes does not reopen it", SendResult.Refused(Denial.AlreadySubmitted), sms.send(draft, consent(draft)))
        assertEquals("one message, one row", 1, rows("body=?", text).size)
    }

    @Test fun sendsAShortMessage() = sendsFor("Dinner at six? ${UUID.randomUUID()}", 1)

    @Test fun sendsALongMessage() = sendsFor("Packing list for the lake. ${UUID.randomUUID()} ".repeat(5), 3)

    @Test fun sendsOtherAlphabets() = sendsFor("Grüße 晩ご飯 🎉 ${UUID.randomUUID().toString().take(8)}", 1)

    @Test fun manyTapsSendOnce() = DispatchStore(app, name = "taps-test.db").using { store ->
        val radio = FakeRadio()
        val sender = sender(store, radio)
        val draft = draft(sender, "One message ${UUID.randomUUID()}")
        val results = Collections.synchronizedList(mutableListOf<SendResult>())
        val go = CountDownLatch(1)
        val taps = List(12) { thread { go.await(); results += sender.send(draft) } }
        go.countDown()
        taps.forEach { it.join() }
        assertEquals(12, results.size)
        assertEquals(1, results.count { it is SendResult.HandedOver })
        assertEquals(1, radio.sends)
        app.deleteDatabase("taps-test.db")
        Unit
    }

    @Test fun refusesWhatTheRulesForbid() {
        val plain = draft(sms, "Refused ${UUID.randomUUID()}")
        assertEquals(SendResult.Refused(Denial.PayloadChanged), sms.send(plain.copy(body = "Something else")))
        val otherNumber = Recipient.parse("+15555550101")!!
        assertEquals(SendResult.Refused(Denial.PayloadChanged), sms.send(plain.copy(recipient = otherNumber)))
        assertEquals(DispatchState.Ready, sms.state(plain.id))

        val secret = draft(sms, "Secret ${UUID.randomUUID()}", encrypted = true)
        assertEquals(SendResult.Refused(Denial.Encryption), sms.send(secret))
        val noSim = draft(sms, "No SIM ${UUID.randomUUID()}", sim = 4_321)
        assertEquals(SendResult.Refused(Denial.Subscription), sms.send(noSim))
        assertEquals(Prepared.Refused(Denial.InvalidIntent), sms.prepare(INVENTED, " \n", activeSim()))
        assertEquals(SendResult.Refused(Denial.InvalidIntent), sms.send(plain.copy(id = UUID.randomUUID())))
        for (text in listOf(plain.body, secret.body, noSim.body)) assertTrue(rows("body=?", text).isEmpty())
    }

    @Test fun refusesRcs() {
        val carrier = AndroidCarrierState(app).read()
        val request = AdmissionRequest(
            UUID.randomUUID(), 1, activeSim(), Transport.Rcs, null, false, DispatchState.Ready, carrier, null,
        )
        assertEquals(Denial.RcsUnavailable, NativeAdmission.refuse(request))
        val downgrade = request.copy(transport = Transport.Sms, previous = Transport.Rcs)
        assertEquals(Denial.Downgrade, NativeAdmission.refuse(downgrade))
        assertEquals(
            "more SIMs than the rules can hear about", Denial.RulesUnavailable,
            NativeAdmission.refuse(request.copy(carrier = carrier.copy(active = listOf(1, 2, 3, 4, 5)))),
        )
    }

    @Test fun losingTheRoleInTheLastMomentStopsTheMessage() = DispatchStore(app, name = null).using { store ->
        val radio = FakeRadio()
        var reads = 0
        // Reads: preparing, the first check, then the check right before the radio.
        val carrier = CarrierState { AndroidCarrierState(app).read().let { if (++reads > 2) it.copy(role = false) else it } }
        val sender = sender(store, radio, carrier)
        val draft = draft(sender, "Too late ${UUID.randomUUID()}")
        assertEquals(SendResult.Refused(Denial.Role), sender.send(draft))
        assertEquals(0, radio.sends)
        assertEquals(DispatchState.Failed, sender.state(draft.id))
        assertEquals(Sms.MESSAGE_TYPE_FAILED, rows("body=?", draft.body).single().type)
    }

    @Test fun aBreakWhileHandingOverStaysUncertain() = DispatchStore(app, name = null).using { store ->
        val sender = sender(store, FakeRadio { throw IllegalStateException("the phone process died") })
        val draft = draft(sender, "Perhaps ${UUID.randomUUID()}")
        assertEquals(SendResult.Uncertain, sender.send(draft))
        assertEquals(DispatchState.Unknown, sender.state(draft.id))
        assertEquals(SendResult.Refused(Denial.UnknownDelivery), sender.send(draft, consent(draft)))
        assertEquals(Sms.MESSAGE_TYPE_OUTBOX, rows("body=?", draft.body).single().type)
    }

    @Test fun aFailedMessageNeedsAYesForExactlyThisMessage() = DispatchStore(app, name = null).using { store ->
        var broken = true
        val radio = FakeRadio { if (broken) throw IllegalArgumentException("refused") }
        val sender = sender(store, radio)
        val draft = draft(sender, "Again ${UUID.randomUUID()}")
        assertEquals(SendResult.Refused(Denial.InvalidIntent), sender.send(draft))
        assertEquals(DispatchState.Failed, sender.state(draft.id))
        broken = false
        val other = draft(sender, "Other ${UUID.randomUUID()}")
        assertEquals(SendResult.Refused(Denial.RetryConsent), sender.send(draft))
        assertEquals(SendResult.Refused(Denial.RetryConsent), sender.send(draft, consent(other)))
        assertEquals(SendResult.Refused(Denial.RetryConsent), sender.send(draft, consent(draft, retry = false)))
        assertEquals(1, radio.sends)
        assertEquals(SendResult.HandedOver(1), sender.send(draft, consent(draft)))
        assertEquals("the same row is used again", 1, rows("body=?", draft.body).size)
    }
}

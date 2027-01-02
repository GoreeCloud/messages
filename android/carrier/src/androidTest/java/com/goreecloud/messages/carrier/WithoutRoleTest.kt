package com.goreecloud.messages.carrier

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** Runs before the SMS role is given and again after it was taken away. */
class WithoutRoleTest {
    @Test fun nothingCanBePreparedOrSent() {
        assertFalse(AndroidCarrierState(app).read().role)
        val sms = CarrierMessages.get(app).sms
        assertEquals(Prepared.Refused(Denial.Role), sms.prepare(INVENTED, "Never sent", 1))

        // Even a message that was prepared earlier, while the app still had the role.
        DispatchStore(app, name = null).using { store ->
            val radio = FakeRadio()
            val old = Draft(record().id, 1, INVENTED, "Never sent", 1, false)
            store.create(record(old.id, 1).copy(payload = SmsSender.fingerprint(old)))
            assertEquals(SendResult.Refused(Denial.Role), sender(store, radio).send(old))
            assertEquals(DispatchState.Ready, store.find(old.id)?.state)
            assertEquals(0, radio.sends)
        }
    }

    @Test fun anIncomingMessageCannotBeWritten() {
        assertEquals(0, MessageProvider(app).addIncoming(IncomingSms("5550100", "Not ours", 1, 1, 1)))
    }
}

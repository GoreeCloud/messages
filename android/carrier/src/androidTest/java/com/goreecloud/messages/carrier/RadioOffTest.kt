package com.goreecloud.messages.carrier

import android.provider.Telephony.Sms
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

/** Runs in flight mode. */
class RadioOffTest {
    @Test fun aMessageWithoutRadioIsNeverCalledSent() {
        val messages = CarrierMessages.get(app)
        val sms = messages.sms
        val prepared = sms.prepare(INVENTED, "In the air ${UUID.randomUUID()}", activeSim()) as Prepared.Ready
        val draft = prepared.draft
        assertTrue(sms.send(draft) is SendResult.HandedOver)
        waitFor("Android's refusal") { sms.state(draft.id) != DispatchState.Submitted }
        assertEquals(DispatchState.Failed, sms.state(draft.id))
        waitFor("Android's store to follow") { rows("body=?", draft.body).single().type == Sms.MESSAGE_TYPE_FAILED }
        assertEquals(SendResult.Refused(Denial.RetryConsent), sms.send(draft))
    }
}

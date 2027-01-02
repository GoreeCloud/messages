package com.goreecloud.messages.carrier

import android.provider.Telephony.Sms
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test

/** The messages came from outside, through the emulated network, while the app was not running. */
class ReceivedTest {
    @Test fun everyMessageIsStoredOnceAndUnread() {
        val arguments = InstrumentationRegistry.getArguments()
        val sender = arguments.getString("sender")!!
        val lengths = arguments.getString("lengths")!!.split("-").map(String::toInt)
        waitFor("${lengths.size} messages") { rows("address LIKE ?", "%$sender").size >= lengths.size }
        val stored = rows("address LIKE ?", "%$sender")
        assertEquals(lengths.sorted(), stored.map { it.body.length }.sorted())
        for (row in stored) {
            assertEquals(Sms.MESSAGE_TYPE_INBOX, row.type)
            assertEquals(0, row.read)
            assertEquals(activeSim(), row.subscription)
        }
    }
}

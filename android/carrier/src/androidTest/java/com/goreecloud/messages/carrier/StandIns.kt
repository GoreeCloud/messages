package com.goreecloud.messages.carrier

import android.app.Activity
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.IBinder

/** Empty. Android only asks whether they exist before it gives the test the SMS role. */
class StandInActivity : Activity()

class StandInMmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Unit
}

class StandInReplyService : Service() {
    override fun onBind(intent: Intent): IBinder? = null
}

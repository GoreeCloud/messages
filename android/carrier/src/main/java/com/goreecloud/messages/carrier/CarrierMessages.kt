package com.goreecloud.messages.carrier

import android.content.BroadcastReceiver
import android.content.Context
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** The one place where the parts meet. Use [get] from any thread and the rest away from the main thread. */
class CarrierMessages private constructor(context: Context) {
    internal val store: DispatchStore by lazy { DispatchStore(context).also { it.settleLeftovers() } }
    internal val provider = MessageProvider(context)

    val sms: SmsSender by lazy {
        SmsSender(store, provider, AndroidCarrierState(context), AndroidSmsRadio(context), NativeAdmission)
    }

    /** One worker, so that answers for the same message are handled in order. */
    private val worker: ExecutorService = Executors.newSingleThreadExecutor { Thread(it, "carrier-messages") }

    internal fun handle(receiver: BroadcastReceiver, block: CarrierMessages.() -> Unit) {
        val pending = receiver.goAsync()
        worker.execute {
            try {
                block()
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        @Volatile
        private var instance: CarrierMessages? = null

        fun get(context: Context): CarrierMessages = instance ?: synchronized(this) {
            instance ?: CarrierMessages(context.applicationContext).also { instance = it }
        }
    }
}

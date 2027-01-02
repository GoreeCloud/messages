package com.goreecloud.messages.carrier

import android.Manifest.permission.SEND_SMS
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.provider.Telephony
import android.telephony.SubscriptionManager

/** What Android allows at this moment. Read again for every decision and never kept. */
internal data class CarrierSnapshot(val role: Boolean, val permission: Boolean, val active: List<Int>)

internal fun interface CarrierState {
    fun read(): CarrierSnapshot
}

internal class AndroidCarrierState(private val context: Context) : CarrierState {
    override fun read() = CarrierSnapshot(
        role = Telephony.Sms.getDefaultSmsPackage(context) == context.packageName,
        permission = context.checkSelfPermission(SEND_SMS) == PERMISSION_GRANTED,
        active = activeSubscriptions(),
    )

    /** Without the permission Android names no SIM, and then none counts as active. */
    @SuppressLint("MissingPermission")
    private fun activeSubscriptions(): List<Int> = try {
        context.getSystemService(SubscriptionManager::class.java)
            ?.activeSubscriptionInfoList.orEmpty().map { it.subscriptionId }.distinct()
    } catch (_: SecurityException) {
        emptyList()
    }
}

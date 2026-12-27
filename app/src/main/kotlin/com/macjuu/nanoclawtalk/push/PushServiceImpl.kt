package com.macjuu.nanoclawtalk.push

import dagger.hilt.android.AndroidEntryPoint
import org.unifiedpush.android.connector.FailedReason
import org.unifiedpush.android.connector.PushService
import org.unifiedpush.android.connector.data.PushEndpoint
import org.unifiedpush.android.connector.data.PushMessage
import javax.inject.Inject

/**
 * Internal UnifiedPush event sink. The connector library's exported receiver forwards
 * distributor events here; the actual work lives in the singleton [PushManager] so it
 * outlives the connector's short binding to this service.
 */
@AndroidEntryPoint
class PushServiceImpl : PushService() {
    @Inject
    lateinit var pushManager: PushManager

    override fun onNewEndpoint(
        endpoint: PushEndpoint,
        instance: String,
    ) {
        pushManager.onNewEndpoint(endpoint.url)
    }

    override fun onMessage(
        message: PushMessage,
        instance: String,
    ) {
        pushManager.onPushMessage()
    }

    override fun onRegistrationFailed(
        reason: FailedReason,
        instance: String,
    ) {
        pushManager.onRegistrationFailed(reason)
    }

    override fun onUnregistered(instance: String) {
        pushManager.onUnregistered()
    }
}

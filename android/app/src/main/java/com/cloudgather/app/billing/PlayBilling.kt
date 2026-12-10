package com.cloudgather.app.billing

import android.app.Activity
import android.content.Context
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Thin coroutine wrapper around Google Play Billing.
 *
 * The client only reports purchase tokens; the *server* verifies each token
 * against the Play Developer API before entitlements change. Acknowledgement
 * happens after verification so Google does not auto-refund a subscription the
 * server never applied.
 */
class PlayBilling(private val context: Context) {

    data class Offer(
        val productId: String,
        val formattedPrice: String,
        val period: String,
        val offerToken: String,
        val details: ProductDetails,
    )

    data class Owned(val productId: String, val token: String, val acknowledged: Boolean)

    private var client: BillingClient? = null
    private var listener: ((BillingResult, List<Purchase>) -> Unit)? = null

    suspend fun connect(): BillingClient {
        client?.let { if (it.isReady) return it }
        val billing = BillingClient.newBuilder(context)
            .setListener(PurchasesUpdatedListener { result, purchases ->
                // Cancellations arrive with an empty list, so pass the result through too.
                listener?.invoke(result, purchases.orEmpty())
            })
            // Billing 8 reconnects on its own; manual retry loops are no longer needed.
            .enableAutoServiceReconnection()
            .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
            .build()
        val connected = suspendCancellableCoroutine { continuation ->
            billing.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(result: BillingResult) {
                    if (continuation.isActive) continuation.resume(result.responseCode == BillingClient.BillingResponseCode.OK)
                }

                override fun onBillingServiceDisconnected() {
                    if (continuation.isActive) continuation.resume(false)
                }
            })
        }
        check(connected) { "Google Play billing is unavailable on this device. Check your Play Store account." }
        client = billing
        return billing
    }

    suspend fun offers(productIds: List<String>): List<Offer> {
        if (productIds.isEmpty()) return emptyList()
        val billing = connect()
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(
                productIds.map {
                    QueryProductDetailsParams.Product.newBuilder()
                        .setProductId(it)
                        .setProductType(BillingClient.ProductType.SUBS)
                        .build()
                }
            )
            .build()
        // Billing 8 hands back a QueryProductDetailsResult, not a bare list.
        val result = suspendCancellableCoroutine<Pair<BillingResult, List<ProductDetails>>> { continuation ->
            billing.queryProductDetailsAsync(params) { billingResult, details ->
                if (continuation.isActive) continuation.resume(billingResult to details.productDetailsList)
            }
        }
        check(result.first.responseCode == BillingClient.BillingResponseCode.OK) {
            "Google Play could not load these products (${result.first.responseCode})."
        }
        return result.second.flatMap { product ->
            product.subscriptionOfferDetails.orEmpty().map { offer ->
                val phase = offer.pricingPhases.pricingPhaseList.lastOrNull()
                Offer(
                    productId = product.productId,
                    formattedPrice = phase?.formattedPrice ?: product.name,
                    period = phase?.billingPeriod ?: "",
                    offerToken = offer.offerToken,
                    details = product,
                )
            }
        }
    }

    /** Launches the Play purchase sheet; resolves with whatever Play reports back. */
    suspend fun launch(activity: Activity, offer: Offer): List<Purchase> {
        val billing = connect()
        val params = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(
                listOf(
                    BillingFlowParams.ProductDetailsParams.newBuilder()
                        .setProductDetails(offer.details)
                        .setOfferToken(offer.offerToken)
                        .build()
                )
            )
            .build()
        return suspendCancellableCoroutine { continuation ->
            listener = { result, purchases ->
                listener = null
                if (continuation.isActive) {
                    when (result.responseCode) {
                        BillingClient.BillingResponseCode.USER_CANCELED ->
                            continuation.resumeWithException(IllegalStateException("Purchase cancelled. Nothing was charged."))
                        BillingClient.BillingResponseCode.OK -> continuation.resume(purchases)
                        else -> continuation.resumeWithException(
                            IllegalStateException("Google Play could not complete the purchase (${result.responseCode}).")
                        )
                    }
                }
            }
            val started = billing.launchBillingFlow(activity, params)
            if (started.responseCode != BillingClient.BillingResponseCode.OK) {
                listener = null
                if (continuation.isActive) {
                    continuation.resumeWithException(
                        IllegalStateException(
                            if (started.responseCode == BillingClient.BillingResponseCode.USER_CANCELED) "Purchase cancelled."
                            else "Google Play rejected the purchase (${started.responseCode})."
                        )
                    )
                }
            }
        }
    }

    /** Active subscriptions on the Play account, for the restore flow. */
    suspend fun owned(): List<Owned> {
        val billing = connect()
        val params = QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.SUBS).build()
        val result = suspendCancellableCoroutine<Pair<BillingResult, List<Purchase>?>> { continuation ->
            billing.queryPurchasesAsync(params) { billingResult, purchases ->
                if (continuation.isActive) continuation.resume(billingResult to purchases)
            }
        }
        check(result.first.responseCode == BillingClient.BillingResponseCode.OK) { "Could not read Play purchases." }
        return result.second.orEmpty().flatMap { purchase ->
            purchase.products.map { Owned(it, purchase.purchaseToken, purchase.isAcknowledged) }
        }
    }

    suspend fun acknowledge(token: String) {
        val billing = connect()
        val params = AcknowledgePurchaseParams.newBuilder().setPurchaseToken(token).build()
        val result = suspendCancellableCoroutine<BillingResult> { continuation ->
            billing.acknowledgePurchase(params) { if (continuation.isActive) continuation.resume(it) }
        }
        check(result.responseCode == BillingClient.BillingResponseCode.OK) { "Google Play did not confirm the purchase." }
    }

    fun close() {
        client?.endConnection()
        client = null
    }
}

package com.cloudgather.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.cloudgather.app.data.*
import com.cloudgather.app.ui.*
import com.cloudgather.app.billing.PlayBilling
import org.json.JSONObject

/**
 * Plan selection and subscription management.
 *
 * The purchase path is chosen from server-reported capability, never guessed:
 *  • Play billing configured → the app collects a Play purchase token and the
 *    *server* verifies it against the Play Developer API before any entitlement
 *    changes.
 *  • Stripe configured → checkout happens in a Custom Tab and activates on the
 *    server webhook.
 *  • Neither → the screen says so plainly rather than showing a dead button.
 */
@Composable
fun BillingScreen(vm: AppViewModel) {
    val context = LocalContext.current
    val activity = context.findActivity()
    // Play Billing client for this screen only; closed with the composition.
    val billing = remember { PlayBilling(context) }
    DisposableEffect(Unit) { onDispose { billing.close() } }
    val subscription = remote(vm, "/billing/subscription")
    val plans = remote(vm, "/billing/plans")
    val playConfig = remote(vm, "/stores/play/config")
    var interval by rememberSaveable { mutableIntStateOf(0) }
    var pendingPlan by remember { mutableStateOf<PlanOption?>(null) }
    var busyPlan by remember { mutableStateOf<String?>(null) }
    var offerFor by remember { mutableStateOf<PlanOption?>(null) }

    val playEnabled = playConfig.data?.optBoolean("configured") == true
    val stripeEnabled = plans.data?.optBoolean("billing_enabled") == true

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Plan & billing") },
            actions = {
                IconButton(onClick = { subscription.retry++; plans.retry++; playConfig.retry++ }) { Icon(Icons.Outlined.Refresh, "Refresh") }
            },
        )
        LazyColumnContent {
            item {
                RemoteContent(subscription) { data ->
                    val view = SubscriptionView.from(data)
                    Card(
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    ) {
                        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row {
                                Column(Modifier.weight(1f)) {
                                    Text("Current plan", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
                                    Text(view.plan.replaceFirstChar(Char::uppercase), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                                }
                                StatusPill(
                                    if (view.active) view.status.replaceFirstChar(Char::uppercase) else "Free",
                                    if (view.active) "success" else "info",
                                )
                            }
                            if (view.renewsAt.isNotBlank()) {
                                Text(
                                    (if (view.cancelAt.isNotBlank()) "Access ends " else "Renews ") + prettyDate(view.renewsAt),
                                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                            if (view.active) {
                                Text(
                                    when (view.store) {
                                        "play" -> "Billed through Google Play"
                                        "stripe" -> "Billed on the web"
                                        else -> "Store: ${view.store.replaceFirstChar(Char::uppercase)}"
                                    },
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                            if (view.active) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (view.store != "play" && stripeEnabled) {
                                        FilledTonalButton(onClick = {
                                            vm.task {
                                                val result = vm.api.post("/billing/portal")
                                                val url = result.optString("url")
                                                if (url.startsWith("https://")) browser(context, url)
                                                else vm.say("The billing portal is not available for this subscription.")
                                            }
                                        }) { Text("Manage billing") }
                                    }
                                    if (view.cancelAt.isBlank()) {
                                        TextButton(onClick = {
                                            vm.task { vm.api.post("/billing/cancel"); vm.say("Renewal cancelled."); subscription.retry++ }
                                        }) { Text("Cancel renewal", color = MaterialTheme.colorScheme.error) }
                                    } else {
                                        TextButton(onClick = {
                                            vm.task { vm.api.post("/billing/resume"); vm.say("Renewal resumed."); subscription.retry++ }
                                        }) { Text("Resume renewal") }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = interval == 0, onClick = { interval = 0 },
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    ) { Text("Monthly") }
                    SegmentedButton(
                        selected = interval == 1, onClick = { interval = 1 },
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    ) { Text("Yearly") }
                }
            }

            item {
                SectionTitle(
                    "Choose a plan",
                    when {
                        playEnabled -> "Purchases are verified with Google Play"
                        stripeEnabled -> "Secure checkout in your browser"
                        else -> "This deployment has no payment provider configured"
                    },
                )
            }

            item {
                RemoteContent(plans) { data ->
                    val options = data.rows("plans").map(PlanOption::from)
                    val current = SubscriptionView.from(subscription.data ?: JSONObject()).plan
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        options.filter { it.id != "free" }.forEach { plan ->
                            PlanCard(
                                plan = plan,
                                yearly = interval == 1,
                                isCurrent = current == plan.id,
                                busy = busyPlan == plan.id,
                                onChoose = {
                                    if (!stripeEnabled && !playEnabled) vm.say("Payments aren't configured on this server yet.")
                                    else pendingPlan = plan
                                },
                            )
                        }
                    }
                }
            }

            item {
                InfoCard(
                    "Restore a Google Play purchase",
                    if (playEnabled) "Reinstalled the app or switched phones? Verify your subscription again."
                    else "Google Play billing isn't configured on this server.",
                    leading = Icons.Outlined.Restore,
                    onClick = {
                        if (!playEnabled) {
                            vm.say("This server has not enabled Google Play billing.")
                        } else {
                            vm.task {
                                val owned = runCatching { billing.owned() }.getOrElse { emptyList() }
                                if (owned.isEmpty()) {
                                    vm.say("Google Play shows no subscriptions for this account. Use the purchase button above.")
                                    return@task
                                }
                                val result = vm.api.post(
                                    "/stores/play/restore",
                                    json("purchases" to owned.map { item ->
                                        JSONObject().apply {
                                            put("product_id", item.productId)
                                            put("purchase_token", item.token)
                                        }
                                    }),
                                )
                                val verified = result.optJSONArray("results")?.let { arr ->
                                    (0 until arr.length()).count { arr.optJSONObject(it)?.optBoolean("verified") == true }
                                } ?: 0
                                vm.say(
                                    when {
                                        verified > 0 -> "Restored $verified subscription(s). Plan: ${result.optString("plan")}."
                                        else -> "Google did not confirm an active subscription for this account."
                                    }
                                )
                                subscription.retry++
                                plans.retry++
                            }
                        }
                    },
                )
            }

            item {
                Text(
                    "Prices are shown exactly as this deployment's catalogue reports them. Play subscriptions are managed in the Play Store; " +
                        "web subscriptions can be cancelled from the billing portal.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    pendingPlan?.let { plan ->
        AlertDialog(
            onDismissRequest = { pendingPlan = null },
            icon = { Icon(Icons.Outlined.ShoppingCart, null) },
            title = { Text("Upgrade to ${plan.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (interval == 0) formatMoney(plan.monthly) + " per month" else formatMoney(plan.yearly) + " per year")
                    Text(
                        if (playEnabled) "Complete the purchase in the Google Play sheet, then CloudGather verifies it with Google before enabling your plan."
                        else "You'll finish checkout in a secure browser window. Your plan activates when payment confirms.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val chosen = plan
                    pendingPlan = null
                    busyPlan = chosen.id
                    vm.task {
                        try {
                            if (playEnabled && activity != null) {
                                val catalogue = playConfig.data?.rows("products") ?: emptyList()
                                val match = catalogue.firstOrNull { it.text("plan_id") == chosen.id }
                                    ?: error("This plan is not sold through Google Play.")
                                val offer = billing.offers(listOf(match.text("product_id"))).firstOrNull()
                                    ?: error("Google Play did not return a price for this plan.")
                                // Launch the real Play purchase sheet, then verify the token server-side.
                                val purchases = billing.launch(activity, offer)
                                val pending = purchases.firstOrNull {
                                    it.purchaseState == com.android.billingclient.api.Purchase.PurchaseState.PENDING
                                }
                                val purchase = purchases.firstOrNull {
                                    it.purchaseState == com.android.billingclient.api.Purchase.PurchaseState.PURCHASED
                                } ?: run {
                                    // Deferred payment methods (cash, bank transfer) settle later.
                                    if (pending != null) {
                                        vm.say("Payment is pending with Google Play. Your plan activates as soon as it clears.")
                                        subscription.retry++
                                        return@task
                                    }
                                    error("The purchase did not complete. Nothing was charged.")
                                }
                                val result = vm.api.post(
                                    "/stores/play/verify",
                                    json("product_id" to match.text("product_id"), "purchase_token" to purchase.purchaseToken),
                                )
                                if (result.optBoolean("verified") && !purchase.isAcknowledged) {
                                    runCatching { billing.acknowledge(purchase.purchaseToken) }
                                }
                                vm.say(
                                    if (result.optBoolean("verified")) "Purchase verified. Your plan is now ${result.optString("plan_id")}."
                                    else "Google reports this purchase is not active yet."
                                )
                                subscription.retry++
                                plans.retry++
                            } else if (playEnabled) {
                                // No Activity to host the Play sheet (preview/tests):
                                // fall back to entering a purchase token manually.
                                offerFor = chosen
                            } else {
                                val result = vm.api.post(
                                    "/billing/checkout",
                                    json("plan" to chosen.id, "interval" to if (interval == 0) "monthly" else "yearly"),
                                )
                                val url = result.optString("url")
                                if (url.startsWith("https://")) browser(context, url) else error("Checkout is not available right now.")
                            }
                        } finally {
                            busyPlan = null
                        }
                    }
                }) { Text("Continue") }
            },
            dismissButton = { TextButton(onClick = { pendingPlan = null }) { Text("Not now") } },
        )
    }

    offerFor?.let { plan ->
        // Kept for builds without an attached Activity; normally the Play sheet runs directly.
        FormDialog(
            Form(
                "Finish the ${plan.name} purchase",
                listOf(Field("purchase_token", "Purchase token", type = "multiline")),
                message = "Google must confirm the purchase before your plan changes.",
            ) { body ->
                offerFor = null
                vm.task {
                    val match = playConfig.data?.rows("products")?.firstOrNull { it.text("plan_id") == plan.id }
                        ?: error("This plan is not sold through Google Play.")
                    val result = vm.api.post(
                        "/stores/play/verify",
                        json("product_id" to match.text("product_id"), "purchase_token" to body.getString("purchase_token")),
                    )
                    vm.say(
                        if (result.optBoolean("verified")) "Purchase verified — welcome to ${result.optString("plan_id")}."
                        else "The purchase is not active yet. Finish payment in Play, then restore it here.",
                    )
                    subscription.retry++
                    plans.retry++
                }
            },
        ) { offerFor = null }
    }
}

/** Compose wraps the Activity in themed contexts; peel the wrappers to reach it. */
private tailrec fun android.content.Context.findActivity(): android.app.Activity? =
    when (this) {
        is android.app.Activity -> this
        is android.content.ContextWrapper -> baseContext.findActivity()
        else -> null
    }

@Composable
private fun LazyColumnContent(content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    androidx.compose.foundation.lazy.LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        content = content,
    )
}

@Composable
private fun PlanCard(plan: PlanOption, yearly: Boolean, isCurrent: Boolean, busy: Boolean, onChoose: () -> Unit) {
    val price = if (yearly) plan.yearly else plan.monthly
    Card(
        Modifier.fillMaxWidth().clickable(enabled = !isCurrent && !busy, onClick = onChoose),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isCurrent) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
        ),
        border = if (!isCurrent && plan.popular) androidx.compose.foundation.BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(plan.name, style = MaterialTheme.typography.titleLarge)
                        if (plan.popular) StatusPill("Popular", "warning")
                        if (isCurrent) StatusPill("Current", "success")
                    }
                    if (plan.tagline.isNotBlank()) {
                        Text(plan.tagline, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
            }
            Text(
                when {
                    price <= 0 -> "Included with every account"
                    yearly -> formatMoney(price) + "/year"
                    else -> formatMoney(price) + "/month"
                },
                style = MaterialTheme.typography.headlineSmall,
            )
            if (yearly && price > 0 && plan.monthly > 0) {
                val saved = plan.monthly * 12 - plan.yearly
                if (saved > 0) Text("Save ${formatMoney(saved)} a year", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.tertiary)
            }
            plan.features.take(6).forEach { feature ->
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Check, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.tertiary)
                    Spacer(Modifier.width(8.dp))
                    Text(feature, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

package com.sihirli.offline;

import android.app.Activity;
import com.android.billingclient.api.*;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class PlaySubscription {
    private static final String PRODUCT = "revelyra_premium";
    private static final String MONTHLY_PLAN = "monthly";
    interface View {
        void entitlement(boolean active);
        void offer(String formattedPrice, String status);
        void message(String text);
    }

    private final Activity activity;
    private final View view;
    private final BillingClient client;
    private final Set<String> acknowledging = new HashSet<>();
    private boolean connecting, closed, checkout, restoreRequested;
    private int purchaseUpdate, ownershipRequest;
    private ProductDetails details;
    private ProductDetails.SubscriptionOfferDetails monthly;

    PlaySubscription(Activity activity, View view) {
        this.activity = activity;
        this.view = view;
        client = BillingClient.newBuilder(activity)
            .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
            .enableAutoServiceReconnection()
            .setListener((result, purchases) -> dispatch(() -> updated(result, purchases)))
            .build();
    }

    void refresh(boolean restore) {
        restoreRequested |= restore;
        if (client.isReady()) {
            queryOwnership();
            if (!restore) queryOffer();
            return;
        }
        if (connecting || closed) return;
        connecting = true;
        client.startConnection(new BillingClientStateListener() {
            @Override public void onBillingSetupFinished(BillingResult result) {
                dispatch(() -> {
                    connecting = false;
                    if (ok(result)) {
                        queryOwnership();
                        queryOffer();
                    } else {
                        unavailable();
                        finishRestore("Google Play’e bağlanılamadı.");
                    }
                });
            }
            @Override public void onBillingServiceDisconnected() {
                dispatch(() -> connecting = false);
            }
        });
    }

    private void queryOffer() {
        QueryProductDetailsParams.Product product = QueryProductDetailsParams.Product.newBuilder()
            .setProductId(PRODUCT).setProductType(BillingClient.ProductType.SUBS).build();
        QueryProductDetailsParams query = QueryProductDetailsParams.newBuilder()
            .setProductList(Collections.singletonList(product)).build();
        client.queryProductDetailsAsync(query, (result, products) -> dispatch(() -> {
            details = null;
            monthly = null;
            if (ok(result) && products != null) {
                for (ProductDetails detail : products.getProductDetailsList()) {
                    List<ProductDetails.SubscriptionOfferDetails> offers = detail.getSubscriptionOfferDetails();
                    if (offers == null) continue;
                    for (ProductDetails.SubscriptionOfferDetails offer : offers) {
                        List<ProductDetails.PricingPhase> phases = offer.getPricingPhases().getPricingPhaseList();
                        if (!MONTHLY_PLAN.equals(offer.getBasePlanId()) || offer.getOfferId() != null ||
                                phases.size() != 1 || !"P1M".equals(phases.get(0).getBillingPeriod()) ||
                                phases.get(0).getRecurrenceMode() != ProductDetails.RecurrenceMode.INFINITE_RECURRING) continue;
                        details = detail;
                        monthly = offer;
                        view.offer(phases.get(0).getFormattedPrice(), "");
                        return;
                    }
                }
            }
            unavailable();
        }));
    }

    void buy() {
        if (checkout || closed) return;
        if (!client.isReady() || details == null || monthly == null) {
            refresh(false);
            view.message("Aylık plan Google Play’den henüz alınamadı.");
            return;
        }
        BillingFlowParams.ProductDetailsParams product = BillingFlowParams.ProductDetailsParams.newBuilder()
            .setProductDetails(details).setOfferToken(monthly.getOfferToken()).build();
        BillingResult result = client.launchBillingFlow(activity, BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(Collections.singletonList(product)).build());
        checkout = ok(result);
        if (!checkout) updated(result, null);
    }

    private void updated(BillingResult result, List<Purchase> purchases) {
        checkout = false;
        if (ok(result) && purchases != null) {
            purchaseUpdate++;
            reconcile(purchases, false);
            queryOwnership();
        } else if (result.getResponseCode() == BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED) {
            refresh(true);
        } else if (result.getResponseCode() != BillingClient.BillingResponseCode.USER_CANCELED) {
            view.message("Google Play satın alma işlemi açılamadı.");
        }
    }

    private void queryOwnership() {
        int request = ++ownershipRequest;
        int update = purchaseUpdate;
        QueryPurchasesParams query = QueryPurchasesParams.newBuilder()
            .setProductType(BillingClient.ProductType.SUBS).build();
        client.queryPurchasesAsync(query, (result, purchases) -> dispatch(() -> {
            if (request != ownershipRequest || update != purchaseUpdate) return;
            if (ok(result)) reconcile(purchases, true);
            else finishRestore("Abonelik Google Play’den doğrulanamadı.");
        }));
    }

    private void reconcile(List<Purchase> purchases, boolean authoritative) {
        boolean active = false, pending = false;
        for (Purchase purchase : purchases) {
            if (!purchase.getProducts().contains(PRODUCT)) continue;
            if (purchase.getPurchaseState() == Purchase.PurchaseState.PURCHASED) {
                active = true;
                acknowledge(purchase);
            } else if (purchase.getPurchaseState() == Purchase.PurchaseState.PENDING) {
                pending = true;
            }
        }
        if (active || authoritative) view.entitlement(active);
        if (pending && !active && !authoritative) view.message("Ödeme onayı bekleniyor.");
        if (authoritative) finishRestore(active ? "Premium abonelik geri yüklendi."
            : pending ? "Ödeme onayı bekleniyor." : "Etkin Revelyra aboneliği bulunamadı.");
    }

    private void acknowledge(Purchase purchase) {
        String token = purchase.getPurchaseToken();
        if (purchase.isAcknowledged() || !acknowledging.add(token)) return;
        client.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(token).build(),
            result -> dispatch(() -> {
                acknowledging.remove(token);
                if (!ok(result)) view.message("Satın alma onayı tamamlanamadı. Uygulama tekrar açıldığında yeniden denenecek.");
            }));
    }

    private void finishRestore(String status) {
        if (!restoreRequested) return;
        restoreRequested = false;
        view.message(status);
    }

    private void unavailable() {
        view.offer("", "Aylık plan şu anda Google Play’de kullanılamıyor.");
    }

    private static boolean ok(BillingResult result) {
        return result.getResponseCode() == BillingClient.BillingResponseCode.OK;
    }

    private void dispatch(Runnable action) {
        activity.runOnUiThread(() -> { if (!closed && !activity.isDestroyed()) action.run(); });
    }

    void close() {
        closed = true;
        client.endConnection();
    }
}

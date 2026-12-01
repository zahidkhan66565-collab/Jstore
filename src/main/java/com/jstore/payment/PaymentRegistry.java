package com.jstore.payment;

import java.util.LinkedHashMap;
import java.util.Map;

public final class PaymentRegistry {
    private final Map<String, PaymentProvider> providers = new LinkedHashMap<>();

    public void register(PaymentProvider provider) {
        providers.put(provider.id(), provider);
    }

    /** First enabled provider, or null if payments are disabled. */
    public PaymentProvider defaultProvider() {
        for (PaymentProvider provider : providers.values()) {
            if (provider.isEnabled()) {
                return provider;
            }
        }
        return null;
    }
}

package com.jstore.payment;

import com.jstore.JStorePlugin;
import com.jstore.config.Configs;
import com.jstore.model.Order;
import com.jstore.util.Ph;
import com.jstore.util.Placeholders;

import java.util.List;

/** Static UPI ID / QR code. The player pays outside the game; an administrator verifies and approves. */
public final class ManualPaymentProvider implements PaymentProvider {
    private final JStorePlugin plugin;

    public ManualPaymentProvider(JStorePlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public String id() {
        return "manual";
    }

    @Override
    public boolean isEnabled() {
        return plugin.configs().settings().manualEnabled();
    }

    @Override
    public boolean verifiesAutomatically() {
        return false;
    }

    @Override
    public List<String> instructions(Order order) {
        Configs cfg = plugin.configs();
        Ph ph = Placeholders.order(order, cfg.settings())
                .put("upi_id", cfg.settings().upiId())
                .put("qr", (cfg.settings().qrMode() == com.jstore.config.Settings.QrMode.DYNAMIC || plugin.qr().isStaticAvailable()) ? "yes" : "no");
        return cfg.messages().lines("payment-instructions", ph);
    }
}

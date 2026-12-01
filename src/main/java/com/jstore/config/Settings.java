package com.jstore.config;

import com.jstore.util.Money;

public record Settings(
        String currencyFormat,
        String databaseType,
        String databaseFile,
        boolean manualEnabled,
        String upiId,
        String qrImage,
        boolean rejectDuplicateReferences,
        int maxPendingPerPlayer,
        boolean adminRequireShift,
        boolean notifyNewOrder,
        boolean notifyPendingOnJoin) {

    public String money(double value) {
        return currencyFormat.replace("{amount}", Money.plain(value));
    }
}

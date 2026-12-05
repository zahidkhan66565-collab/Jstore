package com.jstore.database;

import com.jstore.model.LedgerEntry;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Wallet balances are stored in cents (whole numbers) so no rounding errors can build up. */
public interface WalletRepository {

    CompletableFuture<Long> balance(UUID player);

    /** Adds (positive) or removes (negative) money. Removing more than the balance fails and changes nothing. */
    CompletableFuture<AdjustResult> adjust(UUID player, long deltaCents, String reason, String actor);

    CompletableFuture<List<LedgerEntry>> ledger(UUID player, int limit);
}

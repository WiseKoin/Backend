package com.wisekoin.backend.module.wallet;

import com.wisekoin.backend.module.common.event.TransactionCreatedEvent;
import com.wisekoin.backend.module.common.event.TransactionDeletedEvent;
import com.wisekoin.backend.module.common.event.TransactionUpdatedEvent;
import com.wisekoin.backend.module.transaction.Transaction;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@RequiredArgsConstructor
public class WalletEventListener {
    private final WalletService walletService;

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    public void handleTransactionCreated(TransactionCreatedEvent event) {
        Map<Long, BigDecimal> changes = new HashMap<>();
        add(changes, event.getWalletId(), balanceEffect(event.getAmount(), event.getType()));
        add(changes, event.getDestinationWalletId(), event.getAmount());
        walletService.applyBalanceChanges(changes);
    }

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    public void handleTransactionUpdated(TransactionUpdatedEvent event) {
        Map<Long, BigDecimal> changes = new HashMap<>();
        add(
                changes,
                event.getOldWalletId(),
                balanceEffect(event.getOldAmount(), event.getOldType()).negate());
        add(changes, event.getOldDestinationWalletId(), negate(event.getOldAmount()));
        add(
                changes,
                event.getNewWalletId(),
                balanceEffect(event.getNewAmount(), event.getNewType()));
        add(changes, event.getNewDestinationWalletId(), event.getNewAmount());
        walletService.applyBalanceChanges(changes);
    }

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    public void handleTransactionDeleted(TransactionDeletedEvent event) {
        Map<Long, BigDecimal> changes = new HashMap<>();
        add(
                changes,
                event.getWalletId(),
                balanceEffect(event.getAmount(), event.getType()).negate());
        add(changes, event.getDestinationWalletId(), negate(event.getAmount()));
        walletService.applyBalanceChanges(changes);
    }

    private static void add(Map<Long, BigDecimal> changes, Long walletId, BigDecimal amount) {
        if (walletId != null && amount != null) {
            changes.merge(walletId, amount, BigDecimal::add);
        }
    }

    private static BigDecimal negate(BigDecimal amount) {
        return amount == null ? null : amount.negate();
    }

    private BigDecimal balanceEffect(BigDecimal amount, Transaction.TransactionType type) {
        if (Transaction.TransactionType.EXPENSE.equals(type)
                || Transaction.TransactionType.TRANSFER.equals(type)) {
            return amount.negate();
        }
        return amount;
    }
}

package com.wisekoin.backend.module.transaction;

import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.wisekoin.backend.module.common.event.TransactionCreatedEvent;
import com.wisekoin.backend.module.common.event.TransactionDeletedEvent;
import com.wisekoin.backend.module.common.event.TransactionUpdatedEvent;
import com.wisekoin.backend.module.debt.DebtEventListener;
import com.wisekoin.backend.module.debt.DebtService;
import com.wisekoin.backend.module.goal.GoalEventListener;
import com.wisekoin.backend.module.goal.GoalService;
import com.wisekoin.backend.module.wallet.WalletEventListener;
import com.wisekoin.backend.module.wallet.WalletService;
import java.math.BigDecimal;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

class TransactionCompensationListenerTest {
    @Test
    void updateReversesOldWalletEffectBeforeApplyingNewEffect() {
        WalletService walletService = mock(WalletService.class);
        WalletEventListener listener = new WalletEventListener(walletService);
        TransactionUpdatedEvent event =
                new TransactionUpdatedEvent(
                        1L,
                        null,
                        new BigDecimal("25.00"),
                        Transaction.TransactionType.EXPENSE,
                        null,
                        null,
                        2L,
                        null,
                        new BigDecimal("40.00"),
                        Transaction.TransactionType.INCOME,
                        null,
                        null);

        listener.handleTransactionUpdated(event);

        verify(walletService)
                .applyBalanceChanges(
                        Map.of(1L, new BigDecimal("25.00"), 2L, new BigDecimal("40.00")));
    }

    @Test
    void sameWalletEditAppliesOnlyTheNetChange() {
        WalletService walletService = mock(WalletService.class);
        WalletEventListener listener = new WalletEventListener(walletService);

        // Lowering an income from 100 to 60 on wallet 1 must debit 40 once, not debit 100 then
        // credit 60 (which could fail on an intermediate negative balance).
        listener.handleTransactionUpdated(
                new TransactionUpdatedEvent(
                        1L,
                        null,
                        new BigDecimal("100.00"),
                        Transaction.TransactionType.INCOME,
                        null,
                        null,
                        1L,
                        null,
                        new BigDecimal("60.00"),
                        Transaction.TransactionType.INCOME,
                        null,
                        null));

        verify(walletService).applyBalanceChanges(Map.of(1L, new BigDecimal("-40.00")));
    }

    @Test
    void deleteReversesWalletDebtAndGoalEffects() {
        WalletService walletService = mock(WalletService.class);
        DebtService debtService = mock(DebtService.class);
        GoalService goalService = mock(GoalService.class);
        BigDecimal amount = new BigDecimal("15.00");

        new WalletEventListener(walletService)
                .handleTransactionDeleted(
                        new TransactionDeletedEvent(
                                1L, null, amount, Transaction.TransactionType.EXPENSE, null, null));
        new DebtEventListener(debtService)
                .handleTransactionDeleted(
                        new TransactionDeletedEvent(
                                1L, null, amount, Transaction.TransactionType.INCOME, 3L, null));
        new GoalEventListener(goalService)
                .handleTransactionDeleted(
                        new TransactionDeletedEvent(
                                1L, null, amount, Transaction.TransactionType.TRANSFER, null, 4L));

        verify(walletService).applyBalanceChanges(Map.of(1L, amount));
        verify(debtService).adjustRepayment(3L, amount.negate());
        verify(goalService).adjustFund(4L, amount.negate());
    }

    @Test
    void updateMovesRepaymentAndFundingBetweenLinkedEntities() {
        DebtService debtService = mock(DebtService.class);
        GoalService goalService = mock(GoalService.class);
        TransactionUpdatedEvent event =
                new TransactionUpdatedEvent(
                        1L,
                        null,
                        new BigDecimal("10.00"),
                        Transaction.TransactionType.INCOME,
                        3L,
                        null,
                        1L,
                        null,
                        new BigDecimal("12.00"),
                        Transaction.TransactionType.TRANSFER,
                        null,
                        4L);

        new DebtEventListener(debtService).handleTransactionUpdated(event);
        new GoalEventListener(goalService).handleTransactionUpdated(event);

        verify(debtService).adjustRepayment(3L, new BigDecimal("-10.00"));
        verify(goalService).adjustFund(4L, new BigDecimal("12.00"));
    }

    @Test
    void walletTransferDebitsSourceAndCreditsDestinationAndDeleteReversesBoth() {
        WalletService walletService = mock(WalletService.class);
        WalletEventListener listener = new WalletEventListener(walletService);
        BigDecimal amount = new BigDecimal("30.00");

        listener.handleTransactionCreated(
                new TransactionCreatedEvent(
                        1L, 2L, amount, Transaction.TransactionType.TRANSFER, null, null));
        listener.handleTransactionDeleted(
                new TransactionDeletedEvent(
                        1L, 2L, amount, Transaction.TransactionType.TRANSFER, null, null));

        InOrder calls = inOrder(walletService);
        calls.verify(walletService).applyBalanceChanges(Map.of(1L, amount.negate(), 2L, amount));
        calls.verify(walletService).applyBalanceChanges(Map.of(1L, amount, 2L, amount.negate()));
    }
}

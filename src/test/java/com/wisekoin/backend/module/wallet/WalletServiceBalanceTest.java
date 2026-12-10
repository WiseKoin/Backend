package com.wisekoin.backend.module.wallet;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wisekoin.backend.module.common.exception.InsufficientBalanceException;
import com.wisekoin.backend.module.common.exception.ResourceNotFoundException;
import com.wisekoin.backend.module.recurring.RecurringTransactionRepository;
import com.wisekoin.backend.module.transaction.TransactionRepository;
import com.wisekoin.backend.module.user.UserRepository;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

class WalletServiceBalanceTest {
    private WalletRepository walletRepository;
    private WalletService walletService;

    @BeforeEach
    void setUp() {
        walletRepository = mock(WalletRepository.class);
        walletService =
                new WalletService(
                        walletRepository,
                        mock(UserRepository.class),
                        mock(TransactionRepository.class),
                        mock(RecurringTransactionRepository.class));
    }

    @Test
    void balanceChangeIsAppliedWithOneAtomicUpdate() {
        when(walletRepository.adjustBalance(7L, new BigDecimal("-25.00"))).thenReturn(1);

        walletService.updateBalance(7L, new BigDecimal("-25.00"));

        verify(walletRepository).adjustBalance(7L, new BigDecimal("-25.00"));
        verify(walletRepository, never()).findById(any());
        verify(walletRepository, never()).save(any());
    }

    @Test
    void rejectedUpdateOnExistingWalletMeansInsufficientBalance() {
        when(walletRepository.adjustBalance(7L, new BigDecimal("-25.00"))).thenReturn(0);
        when(walletRepository.existsById(7L)).thenReturn(true);

        assertThrows(
                InsufficientBalanceException.class,
                () -> walletService.updateBalance(7L, new BigDecimal("-25.00")));
    }

    @Test
    void rejectedUpdateOnMissingWalletMeansNotFound() {
        when(walletRepository.adjustBalance(7L, new BigDecimal("10.00"))).thenReturn(0);
        when(walletRepository.existsById(7L)).thenReturn(false);

        assertThrows(
                ResourceNotFoundException.class,
                () -> walletService.updateBalance(7L, new BigDecimal("10.00")));
    }

    @Test
    void zeroChangeSkipsTheDatabase() {
        walletService.updateBalance(7L, new BigDecimal("0.00"));

        verify(walletRepository, never()).adjustBalance(any(), any());
    }

    @Test
    void multiWalletChangesAreAppliedInAscendingIdOrderToAvoidDeadlocks() {
        when(walletRepository.adjustBalance(any(), any())).thenReturn(1);
        Map<Long, BigDecimal> changes = new LinkedHashMap<>();
        changes.put(9L, new BigDecimal("30.00"));
        changes.put(2L, new BigDecimal("-30.00"));

        walletService.applyBalanceChanges(changes);

        InOrder calls = inOrder(walletRepository);
        calls.verify(walletRepository).adjustBalance(2L, new BigDecimal("-30.00"));
        calls.verify(walletRepository).adjustBalance(9L, new BigDecimal("30.00"));
    }
}

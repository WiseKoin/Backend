package com.wisekoin.backend.module.transaction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.wisekoin.backend.module.ai.adaptive.AiAdaptationService;
import com.wisekoin.backend.module.category.CategoryRepository;
import com.wisekoin.backend.module.debt.DebtRepository;
import com.wisekoin.backend.module.goal.GoalRepository;
import com.wisekoin.backend.module.transaction.dto.MonthlyStatsResponse;
import com.wisekoin.backend.module.user.UserRepository;
import com.wisekoin.backend.module.wallet.WalletRepository;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

class TransactionServiceStatsTest {

    @Test
    void yearlyStatsMapsDatabaseTotalsAndFillsMissingMonthsWithZero() {
        TransactionRepository transactionRepository = mock(TransactionRepository.class);
        TransactionService service =
                new TransactionService(
                        transactionRepository,
                        mock(UserRepository.class),
                        mock(WalletRepository.class),
                        mock(CategoryRepository.class),
                        mock(DebtRepository.class),
                        mock(GoalRepository.class),
                        mock(ApplicationEventPublisher.class),
                        mock(AiAdaptationService.class));

        when(transactionRepository.sumByMonth(
                        eq(9L),
                        eq(LocalDateTime.of(2026, 1, 1, 0, 0)),
                        eq(LocalDateTime.of(2027, 1, 1, 0, 0)),
                        eq(Transaction.TransactionType.INCOME),
                        eq(Transaction.TransactionType.EXPENSE),
                        eq(Transaction.TransactionType.TRANSFER)))
                .thenReturn(List.of(totals(2, "100.00", "35.00"), totals(12, "5.00", "0")));

        List<MonthlyStatsResponse> stats = service.getYearlyStats(9L, 2026);

        assertEquals(12, stats.size());
        assertEquals(new BigDecimal("100.00"), stats.get(1).getTotalIncome());
        assertEquals(new BigDecimal("35.00"), stats.get(1).getTotalExpense());
        assertEquals(new BigDecimal("5.00"), stats.get(11).getTotalIncome());
        assertEquals(BigDecimal.ZERO, stats.get(0).getTotalIncome());
        assertEquals(BigDecimal.ZERO, stats.get(0).getTotalExpense());
        assertEquals(2026, stats.get(5).getYear());
    }

    private MonthlyTotals totals(int month, String income, String expense) {
        return new MonthlyTotals() {
            @Override
            public Integer getMonth() {
                return month;
            }

            @Override
            public BigDecimal getIncome() {
                return new BigDecimal(income);
            }

            @Override
            public BigDecimal getExpense() {
                return new BigDecimal(expense);
            }
        };
    }
}

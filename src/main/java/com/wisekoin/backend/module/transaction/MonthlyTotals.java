package com.wisekoin.backend.module.transaction;

import java.math.BigDecimal;

/** Per-month income and expense totals computed by the database. */
public interface MonthlyTotals {
    Integer getMonth();

    BigDecimal getIncome();

    BigDecimal getExpense();
}

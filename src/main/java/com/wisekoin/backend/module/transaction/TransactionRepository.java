package com.wisekoin.backend.module.transaction;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TransactionRepository
        extends JpaRepository<Transaction, Long>, JpaSpecificationExecutor<Transaction> {

    @EntityGraph(attributePaths = {"wallet", "category", "debt", "goal", "destinationWallet"})
    Page<Transaction> findAllByUserIdOrderByTransactionDateDesc(Long userId, Pageable pageable);

    @EntityGraph(attributePaths = {"wallet", "category", "debt", "goal", "destinationWallet"})
    List<Transaction> findAllByUserIdAndTransactionDateBetween(
            Long userId, LocalDateTime startDate, LocalDateTime endDate);

    @Override
    @EntityGraph(attributePaths = {"wallet", "category", "debt", "goal", "destinationWallet"})
    Page<Transaction> findAll(Specification<Transaction> spec, Pageable pageable);

    /**
     * Aggregates income and expense per month in the database instead of loading every transaction
     * of the year. Goal funding (a TRANSFER linked to a goal) counts as an expense;
     * wallet-to-wallet transfers are excluded. The end bound is exclusive.
     */
    @Query(
            "select extract(month from t.transactionDate) as month, "
                    + "coalesce(sum(case when t.type = :income then t.amount else 0 end), 0) as income, "
                    + "coalesce(sum(case when t.type = :expense "
                    + "or (t.type = :transfer and t.goal is not null) "
                    + "then t.amount else 0 end), 0) as expense "
                    + "from Transaction t "
                    + "where t.user.id = :userId "
                    + "and t.transactionDate >= :start and t.transactionDate < :end "
                    + "group by extract(month from t.transactionDate)")
    List<MonthlyTotals> sumByMonth(
            @Param("userId") Long userId,
            @Param("start") LocalDateTime start,
            @Param("end") LocalDateTime end,
            @Param("income") Transaction.TransactionType income,
            @Param("expense") Transaction.TransactionType expense,
            @Param("transfer") Transaction.TransactionType transfer);

    boolean existsByWalletId(Long walletId);

    boolean existsByDestinationWalletId(Long walletId);

    boolean existsByCategoryId(Long categoryId);

    boolean existsByDebtId(Long debtId);

    boolean existsByGoalId(Long goalId);

    @EntityGraph(attributePaths = {"wallet", "category", "debt", "goal", "destinationWallet"})
    Optional<Transaction> findByUserIdAndIdempotencyKeyHash(Long userId, String idempotencyKeyHash);

    @EntityGraph(attributePaths = {"wallet"})
    List<Transaction> findAllByGoalId(Long goalId);

    @Modifying
    @Query("delete from Transaction transaction where transaction.user.id = :userId")
    void deleteAllByUserId(@Param("userId") Long userId);
}

package com.wisekoin.backend.module.wallet;

import java.math.BigDecimal;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface WalletRepository extends JpaRepository<Wallet, Long> {
    List<Wallet> findAllByUserId(Long userId);

    /**
     * Atomically applies {@code delta} to a wallet balance in a single conditional UPDATE, so
     * concurrent transactions cannot overwrite each other's changes (no read-modify-write) and the
     * balance can never go negative.
     *
     * @return 1 when applied; 0 when the wallet does not exist or the balance is insufficient
     */
    @Modifying(flushAutomatically = true)
    @Query(
            "update Wallet wallet set wallet.balance = wallet.balance + :delta "
                    + "where wallet.id = :walletId and wallet.balance + :delta >= 0")
    int adjustBalance(@Param("walletId") Long walletId, @Param("delta") BigDecimal delta);

    @Modifying
    @Query("delete from Wallet wallet where wallet.user.id = :userId")
    void deleteAllByUserId(@Param("userId") Long userId);
}

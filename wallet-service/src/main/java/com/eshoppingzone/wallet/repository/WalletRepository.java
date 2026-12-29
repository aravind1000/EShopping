package com.eshoppingzone.wallet.repository;

import com.eshoppingzone.wallet.enums.UserRole;
import com.eshoppingzone.wallet.entity.Wallet;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface WalletRepository extends JpaRepository<Wallet, Long> {

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    Optional<Wallet> findByUserId(Long userId);

    List<Wallet> findByRole(UserRole role);

    @Query("SELECT w FROM Wallet w WHERE w.role = 'ADMIN' ORDER BY CASE WHEN w.userId > 0 THEN 0 ELSE 1 END, w.id ASC")
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    List<Wallet> findAdminWallets();
}

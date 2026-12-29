package com.eshoppingzone.auth.repository;

import com.eshoppingzone.auth.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByUsername(String username);

    Optional<User> findByEmail(String email);

    @Query("SELECT u FROM User u WHERE u.username = :input OR u.email = :input")
    Optional<User> findByUsernameOrEmail(@Param("input") String input);

    boolean existsByUsername(String username);

    boolean existsByEmail(String email);

    java.util.List<User> findByRole(com.eshoppingzone.auth.enums.UserRole role);

    java.util.List<User> findByRoleAndEnabledTrue(com.eshoppingzone.auth.enums.UserRole role);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM User u WHERE u.role = com.eshoppingzone.auth.enums.UserRole.ADMIN AND u.enabled = true AND u.accountStatus = com.eshoppingzone.auth.enums.AccountStatus.ACTIVE ORDER BY u.id")
    java.util.List<User> findActiveAdministratorsForUpdate();
}

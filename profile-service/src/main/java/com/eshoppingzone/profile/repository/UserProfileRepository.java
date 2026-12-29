package com.eshoppingzone.profile.repository;

import com.eshoppingzone.profile.entity.UserProfile;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import jakarta.persistence.LockModeType;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface UserProfileRepository extends JpaRepository<UserProfile, Long> {

    Optional<UserProfile> findByUserId(Long userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM UserProfile p WHERE p.userId = :userId")
    Optional<UserProfile> findByUserIdForUpdate(@Param("userId") Long userId);

    @Modifying
    @Query(value = "INSERT INTO user_profiles (user_id, username, email, full_name, phone_number, created_at, updated_at) " +
            "VALUES (:userId, :username, :email, :fullName, '', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP) " +
            "ON DUPLICATE KEY UPDATE user_id = VALUES(user_id)", nativeQuery = true)
    void ensureProfileExists(@Param("userId") Long userId, @Param("username") String username,
                             @Param("email") String email, @Param("fullName") String fullName);

    @Query("SELECT p FROM UserProfile p LEFT JOIN FETCH p.addresses WHERE p.userId = :userId")
    Optional<UserProfile> findByUserIdWithAddresses(@Param("userId") Long userId);
}

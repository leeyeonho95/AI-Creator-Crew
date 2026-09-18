package com.ssafy.aicc.identity.repository;

import java.util.Optional;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.ssafy.aicc.identity.domain.User;

public interface UserRepository extends JpaRepository<User, Long> {

	boolean existsByNicknameIgnoreCase(String nickname);

	boolean existsByNicknameIgnoreCaseAndIdNot(String nickname, Long id);

	boolean existsByWalletAddress(String walletAddress);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select u from User u where u.id = :userId")
	Optional<User> findByIdForWalletUpdate(@Param("userId") Long userId);
}

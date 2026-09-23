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

	/**
	 * {@code IgnoreCase} 파생 쿼리를 쓰지 않는다. Hibernate 가 {@code upper(handle)} 로 풀어서
	 * {@code lower(handle)} 인덱스(uk_users_handle)를 못 탄다. 직접 {@code lower} 로 적는다.
	 */
	@Query("select count(u) > 0 from User u where lower(u.handle) = lower(:handle)")
	boolean existsByHandleIgnoringCase(@Param("handle") String handle);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select u from User u where u.id = :userId")
	Optional<User> findByIdForWalletUpdate(@Param("userId") Long userId);
}

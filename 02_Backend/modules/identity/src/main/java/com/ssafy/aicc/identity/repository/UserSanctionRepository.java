package com.ssafy.aicc.identity.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.ssafy.aicc.identity.domain.UserSanction;

public interface UserSanctionRepository extends JpaRepository<UserSanction, Long> {

	/** 제재가 쥔 정지 표시만 지운다. 판정 시각({@code decided_at})은 바꾸지 않는다 — 새 판정이 아니다 */
	@Modifying(clearAutomatically = true)
	@Query("update UserSanction s set s.accountSuspendedBySanction = false where s.userId = :userId"
			+ " and s.accountSuspendedBySanction = true")
	int releaseSuspensionHold(@Param("userId") long userId);
}

package com.ssafy.aicc.identity.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.ssafy.aicc.identity.domain.User;

public interface UserRepository extends JpaRepository<User, Long> {

	boolean existsByNicknameIgnoreCase(String nickname);

	boolean existsByNicknameIgnoreCaseAndIdNot(String nickname, Long id);
}

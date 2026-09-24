package com.ssafy.aicc.identity.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.ssafy.aicc.identity.domain.UserSanction;

public interface UserSanctionRepository extends JpaRepository<UserSanction, Long> {
}

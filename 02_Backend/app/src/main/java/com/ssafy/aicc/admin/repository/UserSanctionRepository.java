package com.ssafy.aicc.admin.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.ssafy.aicc.admin.domain.UserSanction;

public interface UserSanctionRepository extends JpaRepository<UserSanction, Long> {
}

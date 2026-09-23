package com.ssafy.aicc.identity.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.ssafy.aicc.identity.domain.AuthIdentity;
import com.ssafy.aicc.identity.domain.AuthProvider;

public interface AuthIdentityRepository extends JpaRepository<AuthIdentity, Long> {

	Optional<AuthIdentity> findByProviderAndProviderUserId(AuthProvider provider, String providerUserId);
}

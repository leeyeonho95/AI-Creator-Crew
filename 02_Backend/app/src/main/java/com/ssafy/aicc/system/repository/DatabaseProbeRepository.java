package com.ssafy.aicc.system.repository;

import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Repository;

@Repository
public class DatabaseProbeRepository {

	private final EntityManager entityManager;

	public DatabaseProbeRepository(EntityManager entityManager) {
		this.entityManager = entityManager;
	}

	public void verifyConnection() {
		entityManager.createNativeQuery("SELECT 1").getSingleResult();
	}
}

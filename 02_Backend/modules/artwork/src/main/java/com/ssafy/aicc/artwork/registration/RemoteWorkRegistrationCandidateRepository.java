package com.ssafy.aicc.artwork.registration;

import java.util.List;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(prefix = "aicc.blockchain.remote", name = "enabled", havingValue = "true")
class RemoteWorkRegistrationCandidateRepository {
	private final JdbcClient jdbcClient;

	RemoteWorkRegistrationCandidateRepository(JdbcClient jdbcClient) {
		this.jdbcClient = jdbcClient;
	}

	List<Long> findCandidateArtworkIds(long afterArtworkId, int limit) {
		return jdbcClient.sql("""
				SELECT id
				FROM artworks
				WHERE id > :afterArtworkId
				  AND status = 'ACTIVE'
				  AND hidden = false
				  AND onchain_work_id IS NULL
				ORDER BY id
				LIMIT :limit
				""")
				.param("afterArtworkId", afterArtworkId)
				.param("limit", limit)
				.query(Long.class)
				.list();
	}
}
